#define _GNU_SOURCE
#include <gio/gio.h>
#include <glib-unix.h>
#include "curl.h"
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

/* One observer, one connection to the existing session bus. No shell, activation, polling or logs. */
#define PREFIX "org.mpris.MediaPlayer2."
#define ROOT "org.mpris.MediaPlayer2"
#define PLAYER ROOT ".Player"
#define PATH "/org/mpris/MediaPlayer2"
#define DBUS "org.freedesktop.DBus"
#define DBUS_PATH "/org/freedesktop/DBus"
#define PROPS DBUS ".Properties"
#define NO_TRACK PATH "/TrackList/NoTrack"
#define MAX_ART (16u * 1024 * 1024)
#define MAX_TEXT (64u * 1024)

enum { UPDATE=1, REMOVE, ARTWORK, SEEKED };
enum { PREVIOUS=1, NEXT, PLAY_PAUSE, SEEK, MODE, READ_ART };
enum { LIST, TRACK, PLAYLIST, SHUFFLE };
enum { PREV_OK=1, NEXT_OK=2, TOGGLE_OK=4, SEEK_OK=8, PLAYING=16 };
typedef struct {
    char *name, *owner, *identity, *art_url, *track;
    guint32 token, art_generation, caps, modes;
    gboolean loop_rw, shuffle_rw, shuffle, can_pause, has_loop, loop_rejected, shuffle_rejected;
    int loop_mode;
} Player;
static GDBusConnection *bus;
static GMainLoop *loop;
static GHashTable *players;
static guint32 next_token;
static int peer;
static GCancellable *pending_art;
static guint32 pending_token;

static void cancel_art(guint32 token) {
    if (pending_art && (!token || token == pending_token)) {
        g_cancellable_cancel(pending_art); g_clear_object(&pending_art);
    }
}

static GVariant *call(const char *owner, const char *path, const char *iface, const char *method, GVariant *args, const char *reply) {
    return g_dbus_connection_call_sync(bus, owner, path, iface, method, args, G_VARIANT_TYPE(reply), G_DBUS_CALL_FLAGS_NO_AUTO_START, 2000, NULL, NULL);
}
static gboolean exact_io(int fd, void *buffer, size_t len, gboolean writing) {
    char *p = buffer;
    while (len) {
        ssize_t n = writing ? send(fd, p, len, MSG_NOSIGNAL) : read(fd, p, len);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return FALSE;
        p += n; len -= (size_t)n;
    }
    return TRUE;
}
static void u32(GByteArray *b, guint32 v) { v = GUINT32_TO_BE(v); g_byte_array_append(b, (guint8 *)&v, 4); }
static void u64(GByteArray *b, guint64 v) { v = GUINT64_TO_BE(v); g_byte_array_append(b, (guint8 *)&v, 8); }
static void text(GByteArray *b, const char *s) {
    size_t n = s ? strlen(s) : 0;
    if (n > MAX_TEXT) { n = MAX_TEXT; while (n && (((guchar)s[n] & 0xc0) == 0x80)) --n; }
    u32(b, (guint32)n); if (n) g_byte_array_append(b, (const guint8 *)s, n);
}
static GByteArray *event(guint8 kind, Player *p) {
    GByteArray *b = g_byte_array_new(); g_byte_array_append(b, &kind, 1); u32(b, p->token); return b;
}
static void send_event(GByteArray *b) {
    if (!exact_io(peer, b->data, b->len, TRUE)) g_main_loop_quit(loop);
    g_byte_array_unref(b);
}
static void destroy_player(gpointer item) {
    Player *p = item; cancel_art(p->token); g_free(p->name); g_free(p->owner); g_free(p->identity); g_free(p->art_url); g_free(p->track); g_free(p);
}
static const char *str_value(GVariant *map, const char *key, const char *format) {
    const char *s = NULL; if (map) g_variant_lookup(map, key, format, &s); return s ? s : "";
}
static gboolean flag(GVariant *props, const char *key) {
    gboolean b = FALSE; g_variant_lookup(props, key, "b", &b); return b;
}
static gboolean writable(GDBusInterfaceInfo *info, const char *prop) {
    GDBusPropertyInfo *i = info ? g_dbus_interface_info_lookup_property(info, prop) : NULL;
    return i && (i->flags & G_DBUS_PROPERTY_INFO_FLAGS_WRITABLE);
}
static void identity(Player *p) {
    g_autoptr(GVariant) reply = call(p->owner, PATH, PROPS, "Get", g_variant_new("(ss)", ROOT, "Identity"), "(v)");
    g_autoptr(GVariant) v = NULL;
    if (reply) g_variant_get(reply, "(v)", &v);
    g_free(p->identity); p->identity = g_strdup(v && g_variant_is_of_type(v, G_VARIANT_TYPE_STRING) ? g_variant_get_string(v, NULL) : p->name + strlen(PREFIX));
}
static guint64 elapsed_ms(void) {
    struct timespec now; clock_gettime(CLOCK_BOOTTIME, &now); return (guint64)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}
static void snapshot(Player *p, gint64 seeked) {
    if (seeked >= 0) {
        GByteArray *delta = event(SEEKED, p); u64(delta, seeked); u64(delta, elapsed_ms()); send_event(delta); return;
    }
    g_autoptr(GVariant) reply = call(p->owner, PATH, PROPS, "GetAll", g_variant_new("(s)", PLAYER), "(a{sv})");
    g_autoptr(GVariant) props = reply ? g_variant_get_child_value(reply, 0) : NULL;
    const char *status = str_value(props, "PlaybackStatus", "&s");
    if (!*status) { p->caps = p->modes = 0; cancel_art(p->token); send_event(event(REMOVE, p)); return; }
    g_autoptr(GVariant) meta = g_variant_lookup_value(props, "Metadata", G_VARIANT_TYPE_VARDICT);
    const char *track = str_value(meta, "mpris:trackid", "&o");
    if (g_str_equal(track, NO_TRACK)) track = "";
    const char *url = str_value(meta, "mpris:artUrl", "&s");
    if (g_strcmp0(p->art_url, url) || g_strcmp0(p->track, track)) {
        cancel_art(p->token);
        g_free(p->art_url); p->art_url = g_strdup(url); ++p->art_generation;
        g_free(p->track); p->track = g_strdup(track);
    }
    g_auto(GStrv) artists = NULL;
    if (meta) g_variant_lookup(meta, "xesam:artist", "^as", &artists);
    g_autofree char *artist = artists ? g_strjoinv(", ", artists) : NULL;
    gint64 duration = -1, position = -1; double rate = 1.0;
    if (meta) g_variant_lookup(meta, "mpris:length", "x", &duration);
    g_variant_lookup(props, "Position", "x", &position); g_variant_lookup(props, "Rate", "d", &rate);
    gboolean playing = g_str_equal(status, "Playing"), control = flag(props, "CanControl");
    p->can_pause = flag(props, "CanPause");
    p->caps = playing ? PLAYING : 0;
    if (control) {
        if (flag(props, "CanGoPrevious")) p->caps |= PREV_OK;
        if (flag(props, "CanGoNext")) p->caps |= NEXT_OK;
        if (playing ? p->can_pause : flag(props, "CanPlay")) p->caps |= TOGGLE_OK;
        if (*track && position >= 0 && duration > 0 && flag(props, "CanSeek")) p->caps |= SEEK_OK;
    }
    const char *loop_status = str_value(props, "LoopStatus", "&s");
    p->has_loop = *loop_status != 0;
    p->loop_mode = g_str_equal(loop_status, "Track") ? TRACK : g_str_equal(loop_status, "Playlist") ? PLAYLIST : LIST;
    p->shuffle = FALSE;
    gboolean has_shuffle = g_variant_lookup(props, "Shuffle", "b", &p->shuffle);
    gboolean set_loop = p->has_loop && p->loop_rw && !p->loop_rejected;
    gboolean set_shuffle = has_shuffle && p->shuffle_rw && !p->shuffle_rejected;
    p->modes = 0;
    if (control) {
        if (!p->shuffle || set_shuffle) {
            if (set_loop || (set_shuffle && p->loop_mode == LIST)) p->modes |= 1 << LIST;
            if (set_loop || (set_shuffle && p->loop_mode == TRACK)) p->modes |= 1 << TRACK;
            if (set_loop || (set_shuffle && p->loop_mode == PLAYLIST)) p->modes |= 1 << PLAYLIST;
        }
        if (set_shuffle && (p->loop_mode == LIST || set_loop)) p->modes |= 1 << SHUFFLE;
    }
    GByteArray *b = event(UPDATE, p);
    text(b, p->name); text(b, p->identity); text(b, track); text(b, str_value(meta, "xesam:title", "&s")); text(b, artist); text(b, str_value(meta, "xesam:album", "&s"));
    u64(b, duration); u64(b, position); u64(b, elapsed_ms());
    guint64 bits; memcpy(&bits, &rate, 8); u64(b, bits);
    u32(b, p->caps); u32(b, p->shuffle ? SHUFFLE : p->loop_mode); u32(b, p->modes); u32(b, *url ? p->art_generation : 0);
    send_event(b);
}
static char *current_owner(const char *name) {
    g_autoptr(GVariant) result = call(DBUS, DBUS_PATH, DBUS, "GetNameOwner", g_variant_new("(s)", name), "(s)");
    char *owner = NULL; if (result) g_variant_get(result, "(s)", &owner); return owner;
}
static void reconcile(const char *name) {
    if (!g_str_has_prefix(name, PREFIX)) return;
    g_autofree char *owner = current_owner(name);
    Player *p = g_hash_table_lookup(players, name);
    if (p && !g_strcmp0(owner, p->owner)) return;
    if (p) { send_event(event(REMOVE, p)); g_hash_table_remove(players, name); }
    if (!owner) return;
    p = g_new0(Player, 1); p->name = g_strdup(name); p->owner = g_steal_pointer(&owner); p->token = ++next_token;
    g_hash_table_insert(players, p->name, p);
    g_autoptr(GVariant) desc = call(p->owner, PATH, DBUS ".Introspectable", "Introspect", NULL, "(s)");
    const char *xml = NULL; if (desc) g_variant_get(desc, "(&s)", &xml);
    g_autoptr(GDBusNodeInfo) node = xml ? g_dbus_node_info_new_for_xml(xml, NULL) : NULL;
    GDBusInterfaceInfo *info = node ? g_dbus_node_info_lookup_interface(node, PLAYER) : NULL;
    p->loop_rw = writable(info, "LoopStatus"); p->shuffle_rw = writable(info, "Shuffle");
    identity(p); snapshot(p, -1);
}
static gboolean visible_key(const char *key, gboolean root) {
    if (root) return g_str_equal(key, "Identity");
    return g_str_equal(key, "PlaybackStatus") || g_str_equal(key, "Metadata") || g_str_equal(key, "Position") ||
        g_str_equal(key, "Rate") || g_str_equal(key, "LoopStatus") || g_str_equal(key, "Shuffle") ||
        g_str_equal(key, "CanGoNext") || g_str_equal(key, "CanGoPrevious") || g_str_equal(key, "CanSeek") ||
        g_str_equal(key, "CanPlay") || g_str_equal(key, "CanPause") || g_str_equal(key, "CanControl");
}
static gboolean visible_change(GVariant *args, gboolean root) {
    for (int i = 1; i <= 2; ++i) {
        g_autoptr(GVariant) group = g_variant_get_child_value(args, i);
        GVariantIter it; g_variant_iter_init(&it, group); GVariant *next;
        while ((next = g_variant_iter_next_value(&it))) {
            g_autoptr(GVariant) entry = next; const char *name;
            if (i == 1) g_variant_get_child(entry, 0, "&s", &name); else name = g_variant_get_string(entry, NULL);
            if (visible_key(name, root)) return TRUE;
        }
    }
    return FALSE;
}
static void signal_received(GDBusConnection *c, const char *sender, const char *path, const char *iface, const char *member, GVariant *args, gpointer data) {
    (void)c; (void)path; (void)data;
    if (g_str_equal(iface, DBUS)) {
        const char *name; g_variant_get_child(args, 0, "&s", &name); reconcile(name); return;
    }
    gint64 seeked = -1; gboolean root_changed = FALSE;
    if (g_str_equal(member, "PropertiesChanged")) {
        if (!g_variant_is_of_type(args, G_VARIANT_TYPE("(sa{sv}as)"))) return;
        const char *changed; g_variant_get_child(args, 0, "&s", &changed);
        root_changed = g_str_equal(changed, ROOT); if (!root_changed && !g_str_equal(changed, PLAYER)) return;
        if (!visible_change(args, root_changed)) return;
    } else if (g_variant_is_of_type(args, G_VARIANT_TYPE("(x)"))) g_variant_get(args, "(x)", &seeked); else return;
    GHashTableIter it; gpointer value; g_hash_table_iter_init(&it, players);
    while (g_hash_table_iter_next(&it, NULL, &value)) {
        Player *p = value; if (!g_str_equal(p->owner, sender)) continue;
        if (root_changed) identity(p);
        snapshot(p, seeked);
    }
}

/* Never interpret a player-supplied URL on Android. Read regular local Guest covers only;
 * walk each component without following links into SRT's /mnt/android, /proc or device binds. */
static GBytes *read_art(const char *url) {
    if (!url) return NULL;
    if (g_str_has_prefix(url, "data:image/")) {
        const char *data = strstr(url, ";base64,"); if (!data || strlen(data + 8) > (MAX_ART * 4 / 3 + 4)) return NULL;
        gsize n; guchar *bytes = g_base64_decode(data + 8, &n);
        if (n > MAX_ART) { g_free(bytes); return NULL; } return g_bytes_new_take(bytes, n);
    }
    g_autofree char *host = NULL, *path = g_filename_from_uri(url, &host, NULL);
    if (!path || (host && *host && !g_str_equal(host, "localhost"))) return NULL;
    if (!g_str_has_prefix(path, "/home/") && !g_str_has_prefix(path, "/tmp/") && !g_str_has_prefix(path, "/usr/share/")) return NULL;
    g_auto(GStrv) parts = g_strsplit(path + 1, "/", -1);
    int fd = open("/", O_DIRECTORY | O_CLOEXEC | O_RDONLY);
    for (char **part = parts; fd >= 0 && *part; ++part) {
        if (!**part || g_str_equal(*part, "..") || g_str_equal(*part, ".")) { close(fd); return NULL; }
        int next = openat(fd, *part, O_NOFOLLOW | O_CLOEXEC | O_RDONLY | O_NONBLOCK | (part[1] ? O_DIRECTORY : 0)); close(fd); fd = next;
    }
    if (fd < 0) return NULL;
    struct stat st; GBytes *result = NULL;
    if (!fstat(fd, &st) && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= MAX_ART) {
        g_autofree guint8 *bytes = g_malloc(st.st_size);
        if (exact_io(fd, bytes, st.st_size, FALSE)) result = g_bytes_new_take(g_steal_pointer(&bytes), st.st_size);
    }
    close(fd); return result;
}

typedef struct { guint32 token, revision; char *url; } ArtRequest;
static void free_request(gpointer v) { ArtRequest *r = v; g_free(r->url); g_free(r); }
static size_t append_art(char *ptr, size_t size, size_t count, void *user) {
    GByteArray *b = user; size_t bytes = size * count;
    if (bytes > MAX_ART - b->len) return 0;
    g_byte_array_append(b, (const guint8 *)ptr, bytes); return bytes;
}
static int transfer_progress(void *user, curl_off_t dl, curl_off_t got, curl_off_t ul, curl_off_t sent) {
    (void)dl; (void)got; (void)ul; (void)sent; return g_cancellable_is_cancelled(user);
}
static GBytes *http_art(const char *url, GCancellable *cancel) {
    CURL *curl = curl_easy_init(); if (!curl) return NULL;
    g_autoptr(GByteArray) bytes = g_byte_array_new();
    /* Redirects cannot turn an album URL into a local file read. No cookie jar, cache or credentials. */
    if (curl_easy_setopt(curl, CURLOPT_PROTOCOLS_STR, "http,https") != CURLE_OK ||
        curl_easy_setopt(curl, CURLOPT_REDIR_PROTOCOLS_STR, "http,https") != CURLE_OK) { curl_easy_cleanup(curl); return NULL; }
    curl_easy_setopt(curl, CURLOPT_URL, url);
    curl_easy_setopt(curl, CURLOPT_FOLLOWLOCATION, 1L); curl_easy_setopt(curl, CURLOPT_MAXREDIRS, 5L);
    curl_easy_setopt(curl, CURLOPT_FAILONERROR, 1L); curl_easy_setopt(curl, CURLOPT_NOSIGNAL, 1L);
    curl_easy_setopt(curl, CURLOPT_CONNECTTIMEOUT_MS, 4000L); curl_easy_setopt(curl, CURLOPT_TIMEOUT_MS, 15000L);
    curl_easy_setopt(curl, CURLOPT_MAXFILESIZE_LARGE, (curl_off_t)MAX_ART);
    curl_easy_setopt(curl, CURLOPT_WRITEFUNCTION, append_art); curl_easy_setopt(curl, CURLOPT_WRITEDATA, bytes);
    curl_easy_setopt(curl, CURLOPT_NOPROGRESS, 0L); curl_easy_setopt(curl, CURLOPT_XFERINFOFUNCTION, transfer_progress);
    curl_easy_setopt(curl, CURLOPT_XFERINFODATA, cancel);
    CURLcode status = curl_easy_perform(curl); curl_easy_cleanup(curl);
    return status == CURLE_OK ? g_byte_array_free_to_bytes(g_steal_pointer(&bytes)) : NULL;
}
static void load_art(GTask *task, gpointer object, gpointer data, GCancellable *cancel) {
    (void)object; ArtRequest *r = data;
    if (g_task_return_error_if_cancelled(task)) return;
    gboolean http = !g_ascii_strncasecmp(r->url, "https://", 8) || !g_ascii_strncasecmp(r->url, "http://", 7);
    GBytes *bytes = http ? http_art(r->url, cancel) : read_art(r->url);
    g_task_return_pointer(task, bytes, (GDestroyNotify)g_bytes_unref);
}
static void art_ready(GObject *object, GAsyncResult *result, gpointer unused) {
    (void)object; (void)unused;
    GTask *task = G_TASK(result);
    if (g_task_get_cancellable(task) != pending_art) return;
    ArtRequest *r = g_task_get_task_data(task);
    g_clear_object(&pending_art);
    g_autoptr(GBytes) bytes = g_task_propagate_pointer(task, NULL);
    gsize n = bytes ? g_bytes_get_size(bytes) : 0;
    guint8 kind = ARTWORK; GByteArray *header = g_byte_array_new();
    g_byte_array_append(header, &kind, 1); u32(header, r->token); u32(header, r->revision); u32(header, n); send_event(header);
    if (n && !exact_io(peer, (void *)g_bytes_get_data(bytes, NULL), n, TRUE)) g_main_loop_quit(loop);
}
static void request_art(Player *p) {
    cancel_art(0);
    ArtRequest *r = g_new(ArtRequest, 1); r->token = p->token; r->revision = p->art_generation; r->url = g_strdup(p->art_url);
    pending_token = p->token; pending_art = g_cancellable_new();
    g_autoptr(GTask) task = g_task_new(NULL, pending_art, art_ready, NULL);
    g_task_set_task_data(task, r, free_request); g_task_run_in_thread(task, load_art);
}
static gboolean set_prop(Player *p, const char *prop, GVariant *v, gboolean *rejected) {
    g_autoptr(GError) error = NULL;
    g_autoptr(GVariant) reply = g_dbus_connection_call_sync(bus, p->owner, PATH, PROPS, "Set", g_variant_new("(ssv)", PLAYER, prop, v), G_VARIANT_TYPE_UNIT, G_DBUS_CALL_FLAGS_NO_AUTO_START, 2000, NULL, &error);
    if (error && (g_error_matches(error, G_DBUS_ERROR, G_DBUS_ERROR_PROPERTY_READ_ONLY) || g_error_matches(error, G_DBUS_ERROR, G_DBUS_ERROR_NOT_SUPPORTED) || g_error_matches(error, G_DBUS_ERROR, G_DBUS_ERROR_UNKNOWN_PROPERTY))) *rejected = TRUE;
    return reply != NULL;
}
static gboolean command(int fd, GIOCondition condition, gpointer data) {
    (void)data; guint8 kind; guint32 token, len; guint64 number;
    if ((condition & (G_IO_ERR | G_IO_HUP)) || !exact_io(fd, &kind, 1, FALSE) || !exact_io(fd, &token, 4, FALSE) || !exact_io(fd, &number, 8, FALSE) || !exact_io(fd, &len, 4, FALSE)) goto end;
    len = GUINT32_FROM_BE(len); token = GUINT32_FROM_BE(token); number = GUINT64_FROM_BE(number);
    if (len > MAX_TEXT || kind < PREVIOUS || kind > READ_ART) goto end;
    {
        g_autofree char *track = g_malloc0(len + 1); if (!exact_io(fd, track, len, FALSE)) goto end;
        if (kind == READ_ART && !token) { cancel_art(0); return G_SOURCE_CONTINUE; }
        GHashTableIter it; gpointer value; g_hash_table_iter_init(&it, players);
        while (g_hash_table_iter_next(&it, NULL, &value)) {
            Player *p = value; if (p->token != token) continue;
            g_autofree char *owner = current_owner(p->name); if (g_strcmp0(owner, p->owner)) break;
            const char *method = NULL; GVariant *params = NULL;
            if (kind == PREVIOUS && (p->caps & PREV_OK)) method = "Previous";
            if (kind == NEXT && (p->caps & NEXT_OK)) method = "Next";
            if (kind == PLAY_PAUSE && (p->caps & TOGGLE_OK)) method = p->can_pause ? "PlayPause" : "Play";
            if (kind == SEEK && (p->caps & SEEK_OK) && !g_strcmp0(track, p->track) && number <= G_MAXINT64) { method = "SetPosition"; params = g_variant_new("(ox)", track, (gint64)number); }
            if (method) {
                g_autoptr(GVariant) response = call(p->owner, PATH, PLAYER, method, params, "()");
                // SetPosition returns no position. Read the actual player state once; Seeked may follow asynchronously.
                if (kind == SEEK && response) snapshot(p, -1);
            }
            if (kind == MODE && number <= SHUFFLE && (p->modes & (1u << number))) {
                gboolean ok = TRUE;
                int repeat = number == SHUFFLE ? LIST : (int)number;
                if (p->loop_mode != repeat) {
                    const char *m[] = {"None", "Track", "Playlist"}; ok = set_prop(p, "LoopStatus", g_variant_new_string(m[repeat]), &p->loop_rejected);
                }
                if (ok && p->shuffle != (number == SHUFFLE)) set_prop(p, "Shuffle", g_variant_new_boolean(number == SHUFFLE), &p->shuffle_rejected);
                snapshot(p, -1); /* Observed values, not optimistic UI. */
            }
            if (kind == READ_ART && number == p->art_generation && p->art_url) request_art(p);
            break;
        }
    }
    return G_SOURCE_CONTINUE;
end:
    g_main_loop_quit(loop); return G_SOURCE_REMOVE;
}
static void closed(GDBusConnection *c, gboolean vanished, GError *e, gpointer data) {
    (void)c; (void)vanished; (void)e; (void)data; g_main_loop_quit(loop);
}
#include "tray.h"

int main(int argc, char **argv) {
    gboolean tray = argc == 4 && g_str_equal(argv[3], "--tray");
    if ((!tray && argc != 3) || strlen(argv[1]) > 100) return 2;
    struct sockaddr_un addr = { .sun_family = AF_UNIX }; size_t n = strlen(argv[1]); memcpy(addr.sun_path + 1, argv[1], n);
    peer = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (peer < 0 || connect(peer, (struct sockaddr *)&addr, offsetof(struct sockaddr_un, sun_path) + 1 + n)) return 3;
    struct ucred cred; socklen_t clen = sizeof(cred);
    if (getsockopt(peer, SOL_SOCKET, SO_PEERCRED, &cred, &clen) || cred.uid != (uid_t)strtoul(argv[2], NULL, 10)) return 4;
    struct timeval timeout = {.tv_sec = 5}; setsockopt(peer, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout)); setsockopt(peer, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    guint32 magic = GUINT32_TO_BE(tray ? 0x53535431u : 0x534D5031u); if (!exact_io(peer, &magic, 4, TRUE)) return 5;
    /* Fork registration precedes bind(). Only retry connecting the SAME helper to the SAME explicit bus; never spawn a bus. */
    const char *address = g_getenv("DBUS_SESSION_BUS_ADDRESS"); if (!address) return 6;
    gint64 deadline = g_get_monotonic_time() + 3000000;
    do {
        bus = g_dbus_connection_new_for_address_sync(address, G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT | G_DBUS_CONNECTION_FLAGS_MESSAGE_BUS_CONNECTION, NULL, NULL, NULL);
        if (bus || g_get_monotonic_time() >= deadline) break;
        g_usleep(50000);
    } while (TRUE);
    if (!bus) return 6;
    loop = g_main_loop_new(NULL, FALSE);
    g_signal_connect(bus, "closed", G_CALLBACK(closed), NULL);
    if (tray) {
        int result = run_tray();
        close(peer); g_object_unref(bus); g_main_loop_unref(loop); return result;
    }
    if (curl_global_init(CURL_GLOBAL_DEFAULT) != CURLE_OK) return 8;
    players = g_hash_table_new_full(g_str_hash, g_str_equal, NULL, destroy_player);
    g_dbus_connection_signal_subscribe(bus, DBUS, DBUS, "NameOwnerChanged", DBUS_PATH, ROOT, G_DBUS_SIGNAL_FLAGS_MATCH_ARG0_NAMESPACE, signal_received, NULL, NULL);
    g_dbus_connection_signal_subscribe(bus, NULL, PROPS, "PropertiesChanged", PATH, NULL, G_DBUS_SIGNAL_FLAGS_NONE, signal_received, NULL, NULL);
    g_dbus_connection_signal_subscribe(bus, NULL, PLAYER, "Seeked", PATH, NULL, G_DBUS_SIGNAL_FLAGS_NONE, signal_received, NULL, NULL);
    g_autoptr(GVariant) names = call(DBUS, DBUS_PATH, DBUS, "ListNames", NULL, "(as)"); if (!names) return 7;
    g_auto(GStrv) list = NULL; g_variant_get(names, "(^as)", &list); for (char **name = list; *name; ++name) reconcile(*name);
    g_unix_fd_add(peer, G_IO_IN | G_IO_HUP | G_IO_ERR, command, NULL);
    g_main_loop_run(loop); close(peer); g_hash_table_unref(players); g_object_unref(bus); g_main_loop_unref(loop); return 0;
}
