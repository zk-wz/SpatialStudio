#define _GNU_SOURCE
#include <gio/gio.h>
#include <gio/gdesktopappinfo.h>
#include <glib-unix.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#include <errno.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

/* Version 1, big endian; only metadata travels over the UID-checked connection. */
#define MAGIC 0x53464131u
static int channel;
static GMainLoop *loop;
static GList *applications;
static guint64 generation = 1;
static gboolean exact(void *buffer, size_t length, gboolean writing) {
    unsigned char *p = buffer;
    while (length) {
        ssize_t n = writing ? send(channel, p, length, MSG_NOSIGNAL) : recv(channel, p, length, 0);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return FALSE;
        p += n; length -= (size_t)n;
    }
    return TRUE;
}
static char *read_string(void) {
    guint16 size;
    if (!exact(&size, 2, FALSE)) return NULL;
    size = GUINT16_FROM_BE(size);
    if (size > 4096) return NULL;
    char *s = g_malloc((size_t)size + 1);
    if (!exact(s, size, FALSE)) { g_free(s); return NULL; }
    s[size] = 0;
    if (strlen(s) != size || !g_utf8_validate(s, size, NULL)) { g_free(s); return NULL; }
    return s;
}
static gboolean desktop_id(const char *id) {
    size_t n = strlen(id);
    if (n <= 8 || n > 255 || !g_str_has_suffix(id, ".desktop") || strchr(id, '/') || strchr(id, '\\')) return FALSE;
    for (const char *p = id; *p; ++p) if ((unsigned char)*p < 32 || *p == 127) return FALSE;
    return TRUE;
}
static void append_string(GByteArray *out, const char *s) {
    guint16 n = GUINT16_TO_BE((guint16)strlen(s));
    g_byte_array_append(out, (const guint8 *)&n, 2);
    g_byte_array_append(out, (const guint8 *)s, strlen(s));
}
static void changed(GAppInfoMonitor *monitor, gpointer unused) {
    (void)monitor; (void)unused;
    g_list_free_full(applications, g_object_unref); applications = NULL; ++generation;
}
static gboolean request(gint fd, GIOCondition condition, gpointer unused) {
    (void)fd; (void)unused;
    if (condition & (G_IO_HUP | G_IO_ERR)) { g_main_loop_quit(loop); return G_SOURCE_REMOVE; }
    guint32 magic; guint8 operation;
    if (!exact(&magic, 4, FALSE) || GUINT32_FROM_BE(magic) != MAGIC || !exact(&operation, 1, FALSE) || operation > 1) goto disconnected;
    char *path = read_string();
    char *id = path ? read_string() : NULL;
    if (!path || !id || path[0] != '/' || (operation == 1 && !desktop_id(id))) { g_free(path); g_free(id); goto disconnected; }
    GFile *file = g_file_new_for_path(path);
    GFileInfo *info = g_file_query_info(file, G_FILE_ATTRIBUTE_STANDARD_CONTENT_TYPE, G_FILE_QUERY_INFO_NONE, NULL, NULL);
    const char *type = info ? g_file_info_get_content_type(info) : NULL;
    gboolean ok = type != NULL && strlen(type) < 256;
    if (ok && operation == 1) {
        GDesktopAppInfo *app = g_desktop_app_info_new(id);
        ok = app && g_app_info_set_as_default_for_type(G_APP_INFO(app), type, NULL);
        g_clear_object(&app);
    }
    GAppInfo *def = ok ? g_app_info_get_default_for_type(type, FALSE) : NULL;
    const char *default_id = def ? g_app_info_get_id(def) : NULL;
    if (operation == 1 && g_strcmp0(default_id, id)) ok = FALSE;
    if (!applications) applications = g_app_info_get_all();
    GByteArray *out = g_byte_array_new();
    guint32 signature = GUINT32_TO_BE(MAGIC);
    g_byte_array_append(out, (guint8 *)&signature, 4);
    guint8 status = ok ? 0 : 1; g_byte_array_append(out, &status, 1);
    guint64 revision = GUINT64_TO_BE(generation); g_byte_array_append(out, (guint8 *)&revision, 8);
    append_string(out, ok ? type : ""); append_string(out, default_id ? default_id : "");
    GPtrArray *ids = g_ptr_array_new();
    for (GList *it = applications; it && ids->len < 4096; it = it->next) {
        GAppInfo *app = it->data;
        const char *name = g_app_info_get_id(app);
        if (name && desktop_id(name)) g_ptr_array_add(ids, (gpointer)name);
    }
    guint16 count = GUINT16_TO_BE((guint16)ids->len); g_byte_array_append(out, (guint8 *)&count, 2);
    for (guint i = 0; i < ids->len; ++i) append_string(out, g_ptr_array_index(ids, i));
    guint32 bytes = GUINT32_TO_BE(out->len);
    gboolean sent = out->len <= 1048576 && exact(&bytes, 4, TRUE) && exact(out->data, out->len, TRUE);
    g_ptr_array_unref(ids); g_byte_array_unref(out);
    g_clear_object(&def); g_clear_object(&info); g_object_unref(file); g_free(path); g_free(id);
    if (sent) return G_SOURCE_CONTINUE;
disconnected:
    g_main_loop_quit(loop); return G_SOURCE_REMOVE;
}
int main(int argc, char **argv) {
    if (argc != 3 || strlen(argv[1]) > 100) return 2;
    char *end = NULL; unsigned long uid = strtoul(argv[2], &end, 10);
    if (!end || *end || uid > UINT32_MAX) return 2;
    channel = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    struct sockaddr_un address = { .sun_family = AF_UNIX };
    memcpy(address.sun_path + 1, argv[1], strlen(argv[1]));
    if (channel < 0 || connect(channel, (struct sockaddr *)&address, offsetof(struct sockaddr_un, sun_path) + 1 + strlen(argv[1]))) return 3;
    struct ucred peer; socklen_t size = sizeof(peer);
    if (getsockopt(channel, SOL_SOCKET, SO_PEERCRED, &peer, &size) || peer.uid != (uid_t)uid) return 4;
    struct timeval timeout = { .tv_sec = 3 };
    setsockopt(channel, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(channel, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    loop = g_main_loop_new(NULL, FALSE);
    GAppInfoMonitor *monitor = g_app_info_monitor_get();
    g_signal_connect(monitor, "changed", G_CALLBACK(changed), NULL);
    g_unix_fd_add(channel, G_IO_IN | G_IO_HUP | G_IO_ERR, request, NULL);
    g_main_loop_run(loop);
    g_list_free_full(applications, g_object_unref); g_object_unref(monitor); g_main_loop_unref(loop); close(channel);
    return 0;
}
