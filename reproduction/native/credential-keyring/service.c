#define _GNU_SOURCE
#define SECRET_API_SUBJECT_TO_CHANGE
#include <libsecret/secret.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <poll.h>
#include <fcntl.h>
#include <unistd.h>
#include <signal.h>
#include <errno.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stddef.h>
#include <stdio.h>

/* SKR1: Host sends magic + 36 byte installation id + 32 random bytes.
 * Reply is magic + status (0=ready, 1=error, 2=legacy locked). Requests: 0=ensure.
 * No secret is sent over the bus without libsecret's encrypted session. */
#define MAGIC 0x534b5231u
#define KEYRING_INTERNAL "org.gnome.keyring.InternalUnsupportedGuiltRiddenInterface"
static int channel = -1;
static SecretService *service;
static char *managed_path;
static char label[64];
static unsigned char password[32];
static const char *stage = "startup";

static gboolean exact(void *buffer, size_t size, gboolean writing) {
    unsigned char *p = buffer;
    while (size) {
        ssize_t n;
        if (writing) n = send(channel, p, size, MSG_NOSIGNAL);
        else {
            struct iovec data = { .iov_base = p, .iov_len = size };
            char controls[CMSG_SPACE(4 * sizeof(int))];
            struct msghdr message = { .msg_iov = &data, .msg_iovlen = 1, .msg_control = controls, .msg_controllen = sizeof(controls) };
            n = recvmsg(channel, &message, 0);
            gboolean unexpected = message.msg_flags & (MSG_CTRUNC | MSG_TRUNC);
            for (struct cmsghdr *c = CMSG_FIRSTHDR(&message); n >= 0 && c; c = CMSG_NXTHDR(&message, c)) {
                unexpected = TRUE;
                if (c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS) {
                    size_t count = (c->cmsg_len - CMSG_LEN(0)) / sizeof(int);
                    int *fds = (int *)CMSG_DATA(c);
                    for (size_t i = 0; i < count; ++i) close(fds[i]);
                }
            }
            if (unexpected) return FALSE;
        }
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return FALSE;
        p += n; size -= (size_t)n;
    }
    return TRUE;
}

static GVariant *call(const char *iface, const char *method, GVariant *parameters, const GVariantType *type) {
    g_autofree char *owner = g_dbus_proxy_get_name_owner(G_DBUS_PROXY(service));
    if (!owner) return NULL;
    GError *error = NULL;
    GVariant *reply = g_dbus_connection_call_sync(g_dbus_proxy_get_connection(G_DBUS_PROXY(service)),
        owner, "/org/freedesktop/secrets",
        iface, method, parameters, type, G_DBUS_CALL_FLAGS_NO_AUTO_START, 5000, NULL, &error);
    if (error) {
        char *name = g_dbus_error_get_remote_error(error);
        fprintf(stderr, "credential_call_failed method=%s domain=%s code=%d remote=%s\n", method,
            g_quark_to_string(error->domain), error->code, name ? name : "none");
        g_free(name); g_error_free(error);
    }
    return reply;
}

static gboolean unlocked(const char *path) {
    g_autofree char *owner = g_dbus_proxy_get_name_owner(G_DBUS_PROXY(service));
    if (!owner) return FALSE;
    GVariant *result = g_dbus_connection_call_sync(g_dbus_proxy_get_connection(G_DBUS_PROXY(service)),
        owner, path, "org.freedesktop.DBus.Properties", "Get",
        g_variant_new("(ss)", "org.freedesktop.Secret.Collection", "Locked"), G_VARIANT_TYPE("(v)"),
        G_DBUS_CALL_FLAGS_NO_AUTO_START, 5000, NULL, NULL);
    if (!result) return FALSE;
    GVariant *value; g_variant_get(result, "(v)", &value);
    gboolean ready = g_variant_is_of_type(value, G_VARIANT_TYPE_BOOLEAN) && !g_variant_get_boolean(value);
    g_variant_unref(value); g_variant_unref(result); return ready;
}

static gboolean open_managed(void) {
    stage = "collections_load";
    if (!secret_service_load_collections_sync(service, NULL, NULL)) return FALSE;
    GList *collections = secret_service_get_collections(service);
    for (GList *p = collections; p; p = p->next) {
        char *name = secret_collection_get_label(p->data);
        if (g_strcmp0(name, label) == 0) {
            if (managed_path) { g_free(name); g_list_free_full(collections, g_object_unref); return FALSE; }
            managed_path = g_strdup(g_dbus_proxy_get_object_path(G_DBUS_PROXY(p->data)));
        }
        g_free(name);
    }
    g_list_free_full(collections, g_object_unref);
    SecretValue *key = secret_value_new((const char *)password, sizeof(password), "application/octet-stream");
    GVariant *encoded = secret_service_encode_dbus_secret(service, key);
    secret_value_unref(key);
    if (!encoded) return FALSE;
    GVariant *reply;
    if (!managed_path) {
        stage = "collection_create";
        GVariantBuilder props; g_variant_builder_init(&props, G_VARIANT_TYPE("a{sv}"));
        g_variant_builder_add(&props, "{sv}", "org.freedesktop.Secret.Collection.Label", g_variant_new_string(label));
        reply = call(KEYRING_INTERNAL, "CreateWithMasterPassword",
            g_variant_new("(@a{sv}@(oayays))", g_variant_builder_end(&props), encoded), G_VARIANT_TYPE("(o)"));
        if (!reply) return FALSE;
        g_variant_get(reply, "(o)", &managed_path); g_variant_unref(reply);
    } else {
        stage = "collection_unlock";
        reply = call(KEYRING_INTERNAL, "UnlockWithMasterPassword",
            g_variant_new("(o@(oayays))", managed_path, encoded), G_VARIANT_TYPE("()"));
        if (!reply) return FALSE;
        g_variant_unref(reply);
    }
    stage = "collection_verify";
    return unlocked(managed_path);
}

/* Snapshot only metadata; it detects concurrent writes before changing the alias.
 * The old encrypted collection is always retained, including on partial failure. */
static char *snapshot(SecretCollection *collection) {
    if (!secret_collection_load_items_sync(collection, NULL, NULL)) return NULL;
    GList *items = secret_collection_get_items(collection);
    GString *result = g_string_new(NULL);
    for (GList *p = items; p; p = p->next) {
        g_string_append_printf(result, "%s:%" G_GUINT64_FORMAT ";",
            g_dbus_proxy_get_object_path(G_DBUS_PROXY(p->data)), secret_item_get_modified(p->data));
    }
    g_list_free_full(items, g_object_unref);
    return g_string_free(result, FALSE);
}

static gboolean copy_legacy(SecretCollection *source, SecretCollection *target) {
    char *before = snapshot(source);
    if (!before) return FALSE;
    gboolean ok = TRUE;
    GList *items = secret_collection_get_items(source);
    for (GList *p = items; p && ok; p = p->next) {
        SecretItem *item = p->data;
        if (!secret_item_load_secret_sync(item, NULL, NULL)) { ok = FALSE; break; }
        SecretValue *secret = secret_item_get_secret(item);
        GHashTable *attrs = secret_item_get_attributes(item);
        char *name = secret_item_get_label(item);
        if (!secret || !attrs || !name) { ok = FALSE; }
        else {
            /* Idempotent retry after a partially copied collection; matching
             * remains compatible with application attribute searches. */
            g_hash_table_replace(attrs, g_strdup("x-spatialstudio-source"),
                g_strdup(g_dbus_proxy_get_object_path(G_DBUS_PROXY(item))));
            SecretItem *copy = secret_item_create_sync(target, NULL, attrs, name, secret, SECRET_ITEM_CREATE_REPLACE, NULL, NULL);
            ok = copy && secret_item_load_secret_sync(copy, NULL, NULL);
            if (ok) {
                SecretValue *verified = secret_item_get_secret(copy);
                gsize a = 0, b = 0;
                const char *original = secret_value_get(secret, &a);
                const char *stored = verified ? secret_value_get(verified, &b) : NULL;
                ok = stored && a == b && memcmp(original, stored, a) == 0;
                if (verified) secret_value_unref(verified);
            }
            g_clear_object(&copy);
        }
        if (secret) secret_value_unref(secret);
        if (attrs) g_hash_table_unref(attrs);
        g_free(name);
    }
    g_list_free_full(items, g_object_unref);
    /* Construct a new proxy to fetch current Items and Modified properties. */
    SecretCollection *fresh = secret_collection_new_for_dbus_path_sync(service,
        g_dbus_proxy_get_object_path(G_DBUS_PROXY(source)), SECRET_COLLECTION_LOAD_ITEMS, NULL, NULL);
    char *after = fresh ? snapshot(fresh) : NULL;
    ok = ok && after && g_str_equal(before, after);
    g_free(before); g_free(after); g_clear_object(&fresh);
    return ok;
}

static unsigned char ensure_default(void) {
    if (!managed_path || !unlocked(managed_path)) {
        g_clear_pointer(&managed_path, g_free);
        if (!open_managed()) return 1;
    }
    GError *alias_error = NULL;
    stage = "default_alias_read";
    char *path = secret_service_read_alias_dbus_path_sync(service, "default", NULL, &alias_error);
    if (alias_error) { g_clear_error(&alias_error); return 1; }
    if (!path) path = g_strdup("/");
    unsigned char status = 0;
    if (strcmp(path, "/") && strcmp(path, managed_path)) {
        if (!unlocked(path)) status = 2;
        else {
            SecretCollection *source = secret_collection_new_for_dbus_path_sync(service, path, SECRET_COLLECTION_LOAD_ITEMS, NULL, NULL);
            SecretCollection *target = secret_collection_new_for_dbus_path_sync(service, managed_path, SECRET_COLLECTION_LOAD_ITEMS, NULL, NULL);
            if (!source || !target || !copy_legacy(source, target)) status = 1;
            g_clear_object(&source); g_clear_object(&target);
            char *current = secret_service_read_alias_dbus_path_sync(service, "default", NULL, NULL);
            if (g_strcmp0(path, current)) status = 1;
            g_free(current);
        }
    }
    if (!status && strcmp(path, managed_path)) {
        stage = "default_alias_set";
        if (!secret_service_set_alias_to_dbus_path_sync(service, "default", managed_path, NULL, NULL)) status = 1;
    }
    if (!status) {
        stage = "default_alias_verify";
        char *current = secret_service_read_alias_dbus_path_sync(service, "default", NULL, NULL);
        if (g_strcmp0(current, managed_path) || !unlocked(managed_path)) status = 1;
        g_free(current);
    }
    g_free(path); return status;
}

static gboolean service_running(GDBusConnection *bus) {
    GVariant *reply = g_dbus_connection_call_sync(bus, "org.freedesktop.DBus", "/org/freedesktop/DBus",
        "org.freedesktop.DBus", "NameHasOwner", g_variant_new("(s)", "org.freedesktop.secrets"),
        G_VARIANT_TYPE("(b)"), G_DBUS_CALL_FLAGS_NONE, 1000, NULL, NULL);
    gboolean result = FALSE;
    if (reply) { g_variant_get(reply, "(b)", &result); g_variant_unref(reply); }
    return result;
}

int main(int argc, char **argv) {
    if (argc != 4 || strlen(argv[1]) > 100 || argv[3][0] != '/') return 2;
    prctl(PR_SET_DUMPABLE, 0); /* Do not put in-memory key material into core dumps. */
    struct rlimit core = {0, 0}; setrlimit(RLIMIT_CORE, &core);
    char *end = NULL; unsigned long uid = strtoul(argv[2], &end, 10);
    if (!end || *end || uid > UINT32_MAX) return 2;
    channel = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    struct sockaddr_un address = { .sun_family = AF_UNIX };
    memcpy(address.sun_path + 1, argv[1], strlen(argv[1]));
    if (channel < 0 || connect(channel, (struct sockaddr *)&address, offsetof(struct sockaddr_un, sun_path) + 1 + strlen(argv[1]))) return 3;
    struct ucred peer; socklen_t size = sizeof(peer);
    if (getsockopt(channel, SOL_SOCKET, SO_PEERCRED, &peer, &size) || peer.uid != (uid_t)uid) return 4;
    struct timeval timeout = { .tv_sec = 15 };
    setsockopt(channel, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(channel, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    guint32 magic; char identifier[37] = {0};
    if (!exact(&magic, 4, FALSE) || GUINT32_FROM_BE(magic) != MAGIC || !exact(identifier, 36, FALSE) ||
        !g_uuid_string_is_valid(identifier) || !exact(password, sizeof(password), FALSE)) return 5;
    g_snprintf(label, sizeof(label), "SpatialStudio %s", identifier);
    GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
    if (!bus) return 6;
    if (!service_running(bus)) {
        pid_t child = fork();
        if (child == 0) {
            int nullfd = open("/dev/null", O_RDWR | O_CLOEXEC);
            if (nullfd < 0) _exit(7);
            dup2(nullfd, 0); dup2(nullfd, 1); dup2(nullfd, 2); close(nullfd); close(channel);
            explicit_bzero(password, sizeof(password));
            char *binary = g_build_filename(argv[3], "usr/bin/gnome-keyring-daemon", NULL);
            char *libs = g_build_filename(argv[3], "usr/lib", NULL);
            setenv("LD_LIBRARY_PATH", libs, 1);
            execl(binary, binary, "--foreground", "--components=secrets", NULL);
            _exit(7);
        }
        if (child < 0) return 7;
        for (int i = 0; i < 100 && !service_running(bus); ++i) g_usleep(50000);
        if (!service_running(bus)) return 7;
    }
    g_object_unref(bus);
    service = secret_service_get_sync(SECRET_SERVICE_OPEN_SESSION | SECRET_SERVICE_LOAD_COLLECTIONS, NULL, NULL);
    if (!service || g_strcmp0(secret_service_get_session_algorithms(service), "dh-ietf1024-sha256-aes128-cbc-pkcs7")) return 8;
    g_dbus_proxy_set_default_timeout(G_DBUS_PROXY(service), 5000);
    unsigned char status = ensure_default();
    if (status == 1) fprintf(stderr, "credential_keyring_failed stage=%s\n", stage);
    magic = GUINT32_TO_BE(MAGIC);
    if (!exact(&magic, 4, TRUE) || !exact(&status, 1, TRUE)) goto done;
    for (;;) {
        struct pollfd event = { .fd = channel, .events = POLLIN };
        int ready = poll(&event, 1, status == 2 ? 1000 : -1);
        if (ready < 0 && errno == EINTR) continue;
        if (ready < 0 || (ready > 0 && event.revents & (POLLHUP | POLLERR | POLLNVAL))) break;
        while (g_main_context_iteration(NULL, FALSE));
        if (ready == 0) { status = ensure_default(); continue; }
        unsigned char request;
        if (!exact(&request, 1, FALSE) || request != 0) break;
        status = ensure_default();
        if (!exact(&magic, 4, TRUE) || !exact(&status, 1, TRUE)) break;
    }
done:
    explicit_bzero(password, sizeof(password));
    g_free(managed_path); g_clear_object(&service); close(channel); return 0;
}
