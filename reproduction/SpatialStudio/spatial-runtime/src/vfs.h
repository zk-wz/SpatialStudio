// Included in the dispatcher's translation unit. All path scratch belongs to one call.
struct binding { const char *guest, *host; size_t length, host_length; int native; };
static struct binding *mounts;
static int mount_count;
static char **mount_args;
static size_t root_size;
struct link_store { const char *path; size_t length; };
static struct link_store root_links, home_links;
static const struct binding *home_mount;

static long directory_name(int dir, char *out);

void setup_paths(const char *root, char **args, int count) {
    root_path = root;
    root_size = strlen(root);
    mount_args = args;
    mount_count = count - 1;
    root_links.path = args[0] + sizeof("--links=") - 1;
    root_links.length = strlen(root_links.path);
    ++args;
    mounts = calloc(count, sizeof *mounts);
    for (int i = 0; i < mount_count; ++i) {
        int native = !strncmp(args[i], "--bind=", 7);
        const char *guest = args[i] + (native ? 7 : 8);
        const char *host = strchr(guest, ':') + 1;
        char canonical[PATH_MAX];
        if (!native) {
            int fd = open(host, O_DIRECTORY | O_PATH | O_CLOEXEC);
            if (fd >= 0) {
                if (directory_name(fd, canonical) > 0) host = strdup(canonical);
                close(fd);
            }
        }
        mounts[i] = (struct binding){guest, host, strchr(guest, ':') - guest, strlen(host), native};
        if (!native && mounts[i].length == 5 && !memcmp(guest, "/home", 5)) {
            // Home survives rootfs replacement. Keep its backing files outside both trees.
            size_t n = mounts[i].host_length;
            char *storage = malloc(n + sizeof ".srt-links");
            memcpy(storage, host, n);
            memcpy(storage + n, ".srt-links", sizeof ".srt-links");
            home_links = (struct link_store){storage, n + sizeof ".srt-links" - 1};
            home_mount = &mounts[i];
        }
    }
}

static int prefix_at(const char *s, const char *prefix, size_t n) {
    for (size_t i = 0; i < n; ++i) if (!s[i] || s[i] != prefix[i]) return 0;
    return !s[n] || s[n] == '/';
}

static size_t path_length(const char *s) {
    size_t n = 0;
    while (n < PATH_MAX && s[n]) ++n;
    return n;
}

static int append(char *out, size_t *n, const char *src, size_t len) {
    if (*n + len >= PATH_MAX) return -ENAMETOOLONG;
    for (size_t i = 0; i < len; ++i) out[(*n)++] = src[i];
    out[*n] = 0;
    return 0;
}

static const struct binding *binding_at(const char *guest) {
    const struct binding *best = NULL;
    for (int i = 0; i < mount_count; ++i) {
        const struct binding *b = mounts + i;
        if ((!best || best->length < b->length) && prefix_at(guest, b->guest, b->length)) best = b;
    }
    return best;
}

static long host_name(char *dst, const char *guest, const struct binding *b) {
    const char *base = b ? b->host : root_path;
    const char *tail = b ? guest + b->length : guest;
    size_t n = 0;
    if (*tail == '/' && base[0] == '/' && !base[1]) ++tail;
    if (append(dst, &n, base, path_length(base))) return -ENAMETOOLONG;
    return append(dst, &n, tail, path_length(tail));
}

static long directory_name(int dir, char *out) {
    if (dir == AT_FDCWD) return invoke(SYS_getcwd, (long)out, PATH_MAX, 0, 0, 0);
    if (dir < 0) return -EBADF;
    char buf[32], *p = buf + sizeof buf;
    *--p = 0;
    do { *--p = '0' + dir % 10; dir /= 10; } while (dir);
    const char prefix[] = "/proc/self/fd/";
    for (int i = sizeof prefix - 2; i >= 0; --i) *--p = prefix[i];
    long n = invoke(SYS_readlinkat, AT_FDCWD, (long)p, (long)out, PATH_MAX, 0);
    if (n >= PATH_MAX) return -ENAMETOOLONG;
    if (n >= 0) out[n] = 0;
    return n;
}

// Longest backing directory wins, including nested shared-memory mounts.
static long guest_name(char *out, const char *host) {
    size_t prefix = prefix_at(host, root_path, root_size) ? root_size : 0;
    const struct binding *best = NULL;
    for (int i = 0; i < mount_count; ++i) {
        const struct binding *b = mounts + i;
        if (b->host_length > prefix && prefix_at(host, b->host, b->host_length)) {
            best = b;
            prefix = b->host_length;
        }
    }
    if (!prefix) return -ENOENT;
    size_t n = 0;
    if (best && append(out, &n, best->guest, best->length)) return -ENAMETOOLONG;
    if (append(out, &n, host + prefix, path_length(host + prefix))) return -ENAMETOOLONG;
    return n;
}

static const struct link_store *mount_store(const struct binding *mount) {
    if (!mount) return &root_links;
    return mount == home_mount ? &home_links : NULL;
}

#include "links.h"

static int parents(const char *s) {
    while (*s) {
        if (s[0] == '.' && s[1] == '.' && (!s[2] || s[2] == '/')) return 1;
        while (*s && *s != '/') ++s;
        while (*s == '/') ++s;
    }
    return 0;
}

// A native directory can contain a guest mount. Keep the kernel fast path
// until the next component could cross one of those boundaries.
static int enters_mount(const char *guest, size_t used, const char *tail) {
    for (;;) {
        while (*tail == '/') ++tail;
        if (tail[0] != '.' || tail[1] != '/') break;
        ++tail;
    }
    size_t len = 0;
    while (tail[len] && tail[len] != '/') ++len;
    if (!len) return 0;
    for (int i = 0; i < mount_count; ++i) {
        const struct binding *b = mounts + i;
        if (b->length < used + len + 1 || !prefix_at(b->guest, guest, used)) continue;
        if (b->length > used + len + 1 && b->guest[used + len + 1] != '/') continue;
        size_t j = 0;
        while (j < len && b->guest[used + 1 + j] == tail[j]) ++j;
        if (j == len) return 1;
    }
    return 0;
}

enum { KEEP_SYMLINKS = 2 };
// Return the original relative name for descriptor-only operations and native mounts.
// Only local filesystem components are expanded. proc magic links stay kernel-owned.
static __attribute__((noinline)) const char *map_name(long dir, const char *path, char *out, int follow, const struct binding **resolved) {
    if (!path || !*path) return path;
    char guest[PATH_MAX], work[PATH_MAX], link[PATH_MAX];
    size_t used = 0;
    guest[0] = 0;
    if (*path != '/') {
        if (directory_name(dir, out) < 0) return path;
        long base = guest_name(guest, out);
        if (base == -ENOENT) return path;
        if (base < 0) return (void *)base;
        used = base;
        const struct binding *mount = binding_at(guest);
        if (mount && mount->native && !parents(path) && !enters_mount(guest, used, path)) {
            if (resolved) *resolved = mount;
            return path;
        }
        if (used && dir != AT_FDCWD) {
            struct stat st;
            if (invoke(SYS_newfstatat, dir, (long)"", (long)&st, AT_EMPTY_PATH, 0) || !S_ISDIR(st.st_mode))
                return path;
        }
    }
    int hops = 0;
    const char *p = path;
    for (;;) {
        while (*p == '/') ++p;
        if (!*p) break;
        const char *start = p;
        while (*p && *p != '/') ++p;
        size_t len = p - start;
        if (len == 1 && *start == '.') continue;
        if (len == 2 && start[0] == '.' && start[1] == '.') {
            while (used && guest[--used] != '/') {}
            guest[used] = 0;
            continue;
        }
        size_t parent = used;
        if (append(guest, &used, "/", 1) || append(guest, &used, start, len)) return (void *)-ENAMETOOLONG;
        if (follow < 0) {
            const char *tail = p;
            while (*tail == '/') ++tail;
            if (!*tail) break;
        } else if (!*p && !follow) break;
        const struct binding *b = binding_at(guest);
        if (b && b->native && b->length == used && !parents(p)) {
            if (!enters_mount(guest, used, p)) {
                if (append(guest, &used, p, path_length(p))) return (void *)-ENAMETOOLONG;
                break;
            }
        }
        if (host_name(out, guest, b)) return (void *)-ENAMETOOLONG;
        long n = invoke(SYS_readlinkat, AT_FDCWD, (long)out, (long)link, PATH_MAX, 0);
        if (n == -EINVAL) {
            if (*p && (p[1] == '.' || p[1] == '/' || !p[1])) {
                struct stat st;
                long rc = invoke(SYS_newfstatat, AT_FDCWD, (long)out, (long)&st, 0, 0);
                if (rc < 0) return (void *)rc;
                if (!S_ISDIR(st.st_mode)) return (void *)-ENOTDIR;
            }
            continue;
        }
        if (n < 0) {
            if (!*p && n == -ENOENT) break;
            return (void *)n;
        }
        if (n < PATH_MAX) {
            link[n] = 0;
            const struct link_store *store = mount_store(b);
            if (store && target_store(link) == store) {
                if (*p) return (void *)-ENOTDIR;
                break;
            }
        }
        if (follow == KEEP_SYMLINKS) {
            if (append(guest, &used, p, path_length(p))) return (void *)-ENAMETOOLONG;
            break;
        }
        if (++hops > 40) return (void *)-ELOOP;
        size_t rest = path_length(p);
        if (n + rest >= PATH_MAX) return (void *)-ENAMETOOLONG;
        for (size_t i = 0; i <= rest; ++i) link[n + i] = p[i];
        for (size_t i = 0; i <= n + rest; ++i) work[i] = link[i];
        used = work[0] == '/' ? 0 : parent;
        guest[used] = 0;
        p = work;
    }
    const struct binding *final = binding_at(guest);
    if (resolved) *resolved = final;
    if (host_name(out, guest, final)) return (void *)-ENAMETOOLONG;
    return out;
}

static const char *map_at(long dir, const char *path, char *out, int follow) {
    return map_name(dir, path, out, follow, NULL);
}
