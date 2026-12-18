// Compatibility with the rootfs .l2s representation. The stable intermediary
// points to an inode whose four-digit suffix is the current name count.
struct saved_link {
    const struct link_store *store;
    char middle[PATH_MAX], data[PATH_MAX];
    int count;
};

static const struct link_store *target_store(const char *path) {
    if (home_links.path && prefix_at(path, home_links.path, home_links.length)) return &home_links;
    if (root_links.path && (prefix_at(path, root_links.path, root_links.length) ||
        (prefix_at(path, root_path, root_size) && prefix_at(path + root_size, "/.l2s", 5))))
        return &root_links;
    return NULL;
}

static int read_target(const struct link_store *store, const char *name, char *out, int *was_file) {
    long n = invoke(SYS_readlinkat, AT_FDCWD, (long)name, (long)out, PATH_MAX - 1, 0);
    if (was_file) *was_file = n == -EINVAL;
    if (n <= 0) return 0;
    out[n] = 0;
    return target_store(out) == store;
}

static int stored_count(const char *path) {
    if (!target_store(path)) return 0;
    size_t len = path_length(path);
    if (path[len - 5] != '.') return 0;
    int count = 0;
    for (int i = 4; i; --i) {
        char c = path[len - i];
        if (c < '0' || c > '9') return 0;
        count = count * 10 + c - '0';
    }
    return count;
}

static int saved(const char *name, struct saved_link *l) {
    if (!read_target(l->store, name, l->middle, NULL) ||
        !read_target(l->store, l->middle, l->data, NULL)) return 0;
    l->count = stored_count(l->data);
    return l->count;
}

static void digits(char *dst, int n) {
    dst[4] = 0;
    for (int i = 3; i >= 0; --i, n /= 10) dst[i] = '0' + n % 10;
}

static long move_file(const char *from, const char *to, int flags) {
    return invoke(SYS_renameat2, AT_FDCWD, (long)from, AT_FDCWD, (long)to, flags);
}

static long make_alias(const char *name, const char *target) {
    return invoke(SYS_symlinkat, (long)target, AT_FDCWD, (long)name, 0, 0);
}

static long remove_file(const char *name) {
    return invoke(SYS_unlinkat, AT_FDCWD, (long)name, 0, 0, 0);
}

// Prepare all new directory entries before publishing a name change.
// For additions .op is the alias itself. For removals it identifies the
// name to observe if the caller exits between unlink/rename and commit.
static long update_names(struct saved_link *l, int nr, const char *from, const char *to, long flags) {
    int adding = nr == SYS_linkat;
    int count = l->count + (adding ? 1 : -1);
    if (!count) {
        long rc = nr == SYS_unlinkat ? remove_file(from) : move_file(from, to, flags);
        if (!rc) rc = remove_file(l->data);
        return rc ? rc : remove_file(l->middle);
    }
    if (count > 9999) return -EMLINK;
    char next[PATH_MAX], staging[PATH_MAX], pending[PATH_MAX];
    size_t n = 0;
    if (append(next, &n, l->data, path_length(l->data))) return -ENAMETOOLONG;
    digits(next + n - 4, count);
    n = 0;
    if (append(staging, &n, l->middle, path_length(l->middle)) || append(staging, &n, ".next", 5))
        return -ENAMETOOLONG;
    n = 0;
    if (append(pending, &n, l->middle, path_length(l->middle)) || append(pending, &n, ".op", 3))
        return -ENAMETOOLONG;
    // Host unlink uses a basename in a pinned cwd, but recovery needs the absolute name.
    const char *affected = to ? to : from;
    long rc = make_alias(pending, adding ? l->middle : affected);
    if (rc) return rc;
    rc = make_alias(staging, next);
    if (rc) {
        remove_file(pending);
        return rc;
    }
    if (adding) rc = move_file(pending, to, RENAME_NOREPLACE);
    else if (nr == SYS_unlinkat) rc = remove_file(from);
    else rc = move_file(from, to, flags);
    if (rc) {
        if (!remove_file(staging)) remove_file(pending);
        return rc;
    }
    // After the visible change, leave .next for the next accessor if
    // either rename cannot complete. Never undo an observed unlink.
    if (!adding && (rc = remove_file(pending))) return rc;
    rc = move_file(l->data, next, RENAME_NOREPLACE);
    return rc ? rc : move_file(staging, l->middle, 0);
}

// A .next entry without a pending alias records a committed name change.
// A writer may exit before or after the data rename. Replay sibling names
// through the locked directory fd, never a path supplied by a symlink.
static int sibling_count(const char *middle, const char *path) {
    size_t len = path_length(middle);
    if (path_length(path) != len + 5) return 0;
    for (size_t i = 0; i < len; ++i) if (path[i] != middle[i]) return 0;
    return stored_count(path);
}

static int current_link(const char *name, struct saved_link *l, int dir, int shared) {
    char staging[NAME_MAX + 1], next[PATH_MAX];
    for (;;) {
        int count = saved(name, l);
        if (!count) return 0;
        const char *base = l->middle;
        for (const char *p = base; *p; ++p) if (*p == '/') base = p + 1;
        size_t len = path_length(base);
        if (len + 5 > NAME_MAX) return count;
        size_t n = 0;
        append(staging, &n, base, len);
        append(staging, &n, ".next", 5);
        long bytes = invoke(SYS_readlinkat, dir, (long)staging, (long)next, PATH_MAX - 1, 0);
        if (bytes < 0 && bytes != -ENOENT) return bytes;
        if (bytes == -ENOENT && shared) return count;
        if (bytes == -ENOENT) bytes = 0;
        next[bytes] = 0;
        int target = sibling_count(l->middle, next);
        if (bytes && (!target || (target != count + 1 && target != count - 1) ||
            sibling_count(l->middle, l->data) != count)) return count;
        if (shared) {
            long rc = invoke(SYS_flock, dir, LOCK_EX, 0, 0, 0);
            if (rc) return rc;
            shared = 0;
            continue; // Upgrading a flock can briefly drop it.
        }
        char pending[NAME_MAX + 1], original[PATH_MAX];
        n = 0;
        append(pending, &n, base, len);
        append(pending, &n, ".op", 3);
        long size = invoke(SYS_readlinkat, dir, (long)pending, (long)original, PATH_MAX - 1, 0);
        if (size > 0) {
            original[size] = 0;
            int cancel = !bytes || target > count;
            if (!cancel) {
                // Only inspect the affected path. All replay writes use
                // sibling entries in the locked store.
                char alias[PATH_MAX];
                long len = invoke(SYS_readlinkat, AT_FDCWD, (long)original, (long)alias, PATH_MAX - 1, 0);
                if (len > 0) {
                    alias[len] = 0;
                    cancel = equals(alias, l->middle);
                } else if (len != -ENOENT && len != -EINVAL) return len;
            }
            long rc = cancel && bytes ? invoke(SYS_unlinkat, dir, (long)staging, 0, 0, 0) : 0;
            if (!rc) rc = invoke(SYS_unlinkat, dir, (long)pending, 0, 0, 0);
            if (rc || cancel) return rc ? rc : count;
        } else if (size < 0 && size != -ENOENT) return size;
        if (!bytes) return count;
        size_t offset = base - l->middle;
        long rc = invoke(SYS_renameat2, dir, (long)(l->data + offset), dir,
                         (long)(next + offset), RENAME_NOREPLACE);
        if (rc == -ENOENT) {
            struct stat st;
            rc = invoke(SYS_newfstatat, dir, (long)(next + offset), (long)&st, AT_SYMLINK_NOFOLLOW, 0);
        }
        if (rc) return rc;
        rc = invoke(SYS_renameat2, dir, (long)staging, dir, (long)base, 0);
        if (rc) return rc;
        return saved(name, l);
    }
}

static long add_name(const struct link_store *store, const char *from, const char *to, int dir) {
    struct saved_link l;
    l.store = store;
    struct stat st;
    int count = current_link(from, &l, dir, 0);
    if (count < 0) return count;
    long rc = invoke(SYS_newfstatat, AT_FDCWD, (long)from, (long)&st, count ? 0 : AT_SYMLINK_NOFOLLOW, 0);
    if (rc) return rc;
    // map_name already resolved AT_SYMLINK_FOLLOW. Relocating a real
    // symlink to the store would change the base of its relative target.
    if (S_ISLNK(st.st_mode)) return invoke(SYS_linkat, AT_FDCWD, (long)from, AT_FDCWD, (long)to, 0);
    if (S_ISDIR(st.st_mode)) return -EPERM;
    rc = invoke(SYS_newfstatat, AT_FDCWD, (long)to, (long)&st, AT_SYMLINK_NOFOLLOW, 0);
    if (!rc) return -EEXIST;
    if (rc != -ENOENT) return rc;
    if (count) return update_names(&l, SYS_linkat, from, to, 0);
    size_t n = 0;
    const char *prefix = "/.l2s.srt";
    if (append(l.middle, &n, store->path, store->length) || append(l.middle, &n, prefix, path_length(prefix))
            || n + 9 >= PATH_MAX) return -ENAMETOOLONG;
    for (int i = 1; i <= 9999; ++i) {
        digits(l.middle + n, i);
        size_t len = 0;
        append(l.data, &len, l.middle, n + 4);
        append(l.data, &len, ".0001", 5);
        rc = make_alias(l.middle, l.data);
        if (rc == -EEXIST) continue;
        if (rc) return rc;
        // The exchange leaves exactly one reachable name. Publishing
        // the second one uses the same transaction as subsequent links.
        rc = make_alias(l.data, l.middle);
        if (!rc) {
            rc = move_file(from, l.data, RENAME_EXCHANGE);
            if (!rc) {
                l.count = 1;
                return update_names(&l, SYS_linkat, from, to, 0);
            }
            remove_file(l.data);
        }
        remove_file(l.middle);
        return rc;
    }
    return -ENOSPC;
}

struct link_lock { const struct link_store *store; long fd; unsigned long mask; int was_file; };

static void unlock_store(struct link_lock *lock) {
    if (lock->fd < 0) return;
    invoke(SYS_flock, lock->fd, LOCK_UN, 0, 0, 0);
    invoke(SYS_close, lock->fd, 0, 0, 0, 0);
    lock->fd = -1;
    invoke(SYS_rt_sigprocmask, SIG_SETMASK, (long)&lock->mask, 0, sizeof lock->mask, 0);
}

static long lock_store(struct link_lock *lock, int mode) {
    const char *path = lock->store->path;
    int flags = O_RDONLY | O_DIRECTORY | O_CLOEXEC;
    long fd = invoke(SYS_openat, AT_FDCWD, (long)path, flags, 0, 0);
    if (fd == -ENOENT && home_mount && lock->store == &home_links && mode == LOCK_EX) {
        long made = invoke(SYS_mkdirat, AT_FDCWD, (long)path, 0700, 0, 0);
        if (made && made != -EEXIST) return made;
        fd = invoke(SYS_openat, AT_FDCWD, (long)path, flags, 0, 0);
    }
    if (fd < 0) return fd;
    // A guest signal handler can itself enter the filesystem dispatcher.
    unsigned long mask = ~SYS_BIT;
    long rc = invoke(SYS_rt_sigprocmask, SIG_BLOCK, (long)&mask, (long)&lock->mask, sizeof mask, 0);
    if (rc) {
        invoke(SYS_close, fd, 0, 0, 0, 0);
        return rc;
    }
    lock->fd = fd;
    rc = invoke(SYS_flock, fd, mode, 0, 0, 0);
    if (rc) unlock_store(lock);
    return rc;
}

// FileRepository launches this operation in the authorized parent directory.
// Match its physical path, then unlink only the leaf under the same lock as guest writers.
int unlink_home(const char *path, const char *middle) {
    char parent[PATH_MAX];
    const char *leaf = strrchr(path, '/'), *base = strrchr(middle, '/');
    if (!leaf || !base || !getcwd(parent, sizeof parent) ||
        strlen(parent) != (size_t)(leaf - path) || strncmp(parent, path, leaf - path)) return EINVAL;
    home_links.length = base - middle;
    home_links.path = strndup(middle, home_links.length);
    if (!home_links.path) return ENOMEM;
    struct link_lock lock = { .store = &home_links, .fd = -1 };
    long rc = lock_store(&lock, LOCK_EX);
    if (rc) return -rc;
    struct saved_link l = { .store = &home_links };
    int count = current_link(leaf + 1, &l, lock.fd, 0);
    if (count <= 0 || !equals(l.middle, middle) || sibling_count(middle, l.data) != count)
        rc = count < 0 ? count : -ESTALE;
    else rc = update_names(&l, SYS_unlinkat, leaf + 1, path, 0);
    unlock_store(&lock);
    return -rc;
}

static __attribute__((noinline)) long change_names(const struct link_store *store, long nr, const char *from, const char *to, long flags) {
    struct link_lock lock = { .store = store, .fd = -1 };
    long rc = lock_store(&lock, LOCK_EX);
    if (!rc) {
        struct saved_link l;
        l.store = store;
        if (nr == SYS_linkat) rc = add_name(store, from, to, lock.fd);
        else if (nr == SYS_unlinkat) {
            int count = current_link(from, &l, lock.fd, 0);
            if (count < 0) rc = count;
            else rc = count ? update_names(&l, nr, from, to, flags) : remove_file(from);
        } else {
            int count = current_link(to, &l, lock.fd, 0);
            char original[PATH_MAX];
            if (count < 0) rc = count;
            else if (!(count && !flags && read_target(store, from, original, NULL) && equals(original, l.middle))) {
                rc = count && !(flags & RENAME_EXCHANGE) ? update_names(&l, nr, from, to, flags)
                                                         : move_file(from, to, flags);
            }
        }
        unlock_store(&lock);
    }
    return rc;
}

static __attribute__((noinline)) int link_data(const char *path, char *dest, struct link_lock *lock) {
    struct saved_link l;
    l.store = lock->store;
    if (!read_target(l.store, path, l.middle, &lock->was_file)) return 0;
    long rc = lock_store(lock, LOCK_SH);
    if (rc) return rc;
    int count = current_link(path, &l, lock->fd, 1);
    if (count < 0) unlock_store(lock);
    if (count <= 0) return count;
    size_t n = 0;
    append(dest, &n, l.data, path_length(l.data));
    return l.count;
}

static long invoke_link(struct link_lock *lock, long nr, long dir, const char *path, long flags, long arg, long last) {
    // A FIFO reader can wait for a writer that first needs to rename a
    // file. Never keep the store locked or guest signals masked then.
    if (lock->fd >= 0 && (nr == SYS_openat || nr == SYS_openat2)) {
        struct stat st;
        if (invoke(SYS_newfstatat, AT_FDCWD, (long)path, (long)&st, AT_SYMLINK_NOFOLLOW, 0) ||
            !S_ISREG(st.st_mode)) unlock_store(lock);
    }
    return invoke(nr, dir, (long)path, flags, arg, last);
}
