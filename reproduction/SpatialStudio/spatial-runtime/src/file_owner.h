// The host UID is shared by the session. Store Guest ownership on private
// inodes so that aliases, renames and subsequent sessions see the same IDs.
// These attributes never determine the credentials used by exec.
struct file_ids { unsigned uid, gid; };
static const char owner_attr[] = "user.srt.owner";

// Return the logical path only for SRT's private filesystems. External
// Android storage, procfs, devpts and the host runtime retain their mapping.
static const char *private_name(const char *path, char *guest) {
    if (!path || *path != '/') return NULL;
    if (prefix_at(path, root_path, root_size)) return path + root_size;
    if (home_links.path && prefix_at(path, home_links.path, home_links.length)) return "/home";
    if (guest_name(guest, path) < 0) return NULL;
    const struct binding *b = binding_at(guest);
    if (!b || b->native || prefix_at(guest, "/run/spatialdesktop", 19)) return NULL;
    return guest;
}

// /run stores system state, including pre-upgrade PAM and sudo timestamps.
// Only the account's runtime subtree belongs to that user by default.
static int user_runtime(const char *guest) {
    if (!prefix_at(guest, "/run/user", 9) || guest[9] != '/') return 0;
    char uid[11];
    char *end = write_id(uid, account_uid) - 1;
    *end = 0;
    return prefix_at(guest + 10, uid, end - uid);
}

static struct file_ids original_owner(const char *guest) {
    // No ownership metadata was stored by the old extractor. Keep existing
    // user trees and temporary workspaces assigned to the ordinary account.
    if (prefix_at(guest, "/home", 5) || prefix_at(guest, "/tmp", 4) ||
        prefix_at(guest, "/var/tmp", 8) || user_runtime(guest) ||
        prefix_at(guest, "/dev/shm", 8))
        return (struct file_ids){account_uid, account_gid};
    return (struct file_ids){0, 0};
}

static struct file_ids file_owner(long fd, const char *path, const char *guest) {
    struct file_ids ids;
    long n = fd >= 0 ? invoke(SYS_fgetxattr, fd, (long)owner_attr, (long)&ids, sizeof ids, 0)
                     : invoke(SYS_lgetxattr, (long)path, (long)owner_attr, (long)&ids, sizeof ids, 0);
    // O_PATH descriptors do not support fgetxattr.
    if (n == -EBADF && fd >= 0)
        n = invoke(SYS_lgetxattr, (long)path, (long)owner_attr, (long)&ids, sizeof ids, 0);
    if (n == sizeof ids) return ids;
    return original_owner(guest);
}

static long store_owner(long fd, const char *path, struct file_ids ids) {
    return fd >= 0 ? invoke(SYS_fsetxattr, fd, (long)owner_attr, (long)&ids, sizeof ids, 0)
                   : invoke(SYS_lsetxattr, (long)path, (long)owner_attr, (long)&ids, sizeof ids, 0);
}

static struct file_ids mapped_owner(long fd, const char *path, mode_t mode, uid_t uid, gid_t gid) {
    const struct identity *who = current_identity();
    struct file_ids ids = {who->user.saved, who->group.saved};
    if (uid == host_uid && (S_ISREG(mode) || S_ISDIR(mode))) {
        char guest[PATH_MAX];
        const char *name = private_name(path, guest);
        if (name) ids = file_owner(fd, path, name);
    }
    if (uid != host_uid) ids.uid = uid;
    if (gid != host_gid) ids.gid = gid;
    return ids;
}

static int member_of(const struct identity *who, unsigned primary, unsigned group) {
    if (primary == group) return 1;
    for (unsigned i = 0; i < who->count; ++i)
        if (who->groups[i] == group) return 1;
    return 0;
}

// Keep the kernel operation on the Android owner. Commit Guest IDs only
// after it succeeds, including when a Guest group has no host equivalent.
struct ownership_change { struct file_ids ids; int changed; };
static long prepare_chown(long fd, const char *path, unsigned uid, unsigned gid,
                          mcontext_t *mc, int off, struct ownership_change *change) {
    char guest[PATH_MAX];
    const char *name = private_name(path, guest);
    if (!name) return 0;
    struct stat st;
    long rc = fd >= 0 ? invoke(SYS_fstat, fd, (long)&st, 0, 0, 0)
                      : invoke(SYS_newfstatat, AT_FDCWD, (long)path, (long)&st, AT_SYMLINK_NOFOLLOW, 0);
    if (rc || st.st_uid != host_uid || (!S_ISREG(st.st_mode) && !S_ISDIR(st.st_mode))) return rc;
    struct file_ids ids = file_owner(fd, path, name);
    const struct identity *who = current_identity();
    if (who->user.fs && (who->user.fs != ids.uid ||
        (uid != (unsigned)-1 && uid != ids.uid) ||
        (gid != (unsigned)-1 && gid != ids.gid && !member_of(who, who->group.fs, gid))))
        return -EPERM;
    change->ids = ids;
    if (uid != (unsigned)-1) mc->regs[off] = st.st_uid, change->ids.uid = uid;
    if (gid != (unsigned)-1) mc->regs[off + 1] = st.st_gid, change->ids.gid = gid;
    change->changed = ids.uid != change->ids.uid || ids.gid != change->ids.gid;
    return 0;
}

static long record_creation(long fd, const char *path) {
    const struct identity *who = current_identity();
    struct file_ids ids = {who->user.fs, who->group.fs};
    long rc = store_owner(fd, path, ids);
    if (rc != -EACCES) return rc;
    // user.* requires write access even for the owner. Only adjust a newly
    // created inode, via a stable descriptor, then restore its post-umask mode.
    long target = fd >= 0 ? fd : invoke(SYS_openat, AT_FDCWD, (long)path,
                                        O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC, 0, 0);
    if (target < 0) return target;
    struct stat st;
    if (!invoke(SYS_fstat, target, (long)&st, 0, 0, 0) && !(st.st_mode & S_IWUSR) &&
        !invoke(SYS_fchmod, target, st.st_mode | S_IWUSR, 0, 0, 0)) {
        rc = store_owner(target, path, ids);
        long restore = invoke(SYS_fchmod, target, st.st_mode, 0, 0, 0);
        if (restore) rc = restore;
    }
    if (fd < 0) invoke(SYS_close, target, 0, 0, 0, 0);
    return rc;
}

// Only constrain writes to the private Guest filesystem. A zero result
// leaves the actual operation and Android's access restrictions intact.
enum write_kind { WRITE_FILE, WRITE_PARENT, CREATE_FILE, CHANGE_OWNER };
static long write_access(long fd, const char *path, enum write_kind kind, int real) {
    const struct identity *who = current_identity();
    unsigned uid = real ? who->user.real : who->user.fs;
    if (!uid) return 0;
    char guest[PATH_MAX];
    const char *name = private_name(path, guest);
    if (!name) return 0;
    struct stat st;
    long rc = fd >= 0 ? invoke(SYS_fstat, fd, (long)&st, 0, 0, 0)
                      : invoke(SYS_newfstatat, AT_FDCWD, (long)path, (long)&st, AT_SYMLINK_NOFOLLOW, 0);
    if (rc == -ENOENT && kind == CREATE_FILE) return -ENOENT;
    if (rc || st.st_uid != host_uid || (!S_ISREG(st.st_mode) && !S_ISDIR(st.st_mode))) return 0;
    struct file_ids ids = file_owner(fd, path, name);
    if (kind == CHANGE_OWNER) return uid == ids.uid ? 0 : -EPERM;
    unsigned gid = real ? who->group.real : who->group.fs;
    int shift = uid == ids.uid ? 6 : member_of(who, gid, ids.gid) ? 3 : 0;
    unsigned needed = kind == WRITE_PARENT ? W_OK | X_OK : W_OK;
    return ((st.st_mode >> shift) & needed) == needed ? 0 : -EACCES;
}

static long parent_access(const char *path) {
    if (!current_identity()->user.fs || *path != '/') return 0;
    char parent[PATH_MAX];
    size_t n = path_length(path);
    while (n && path[n-1] != '/') --n;
    if (n <= 1) return 0;
    for (size_t i = 0; i < n-1; ++i) parent[i] = path[i];
    parent[n-1] = 0;
    return write_access(-1, parent, WRITE_PARENT, 0);
}

static long fd_access(long fd, enum write_kind kind) {
    char path[PATH_MAX];
    if (!current_identity()->user.fs || directory_name(fd, path) < 0) return 0;
    return write_access(fd, path, kind, 0);
}

// An O_CREAT reopen must not transfer ownership. Use the successful exclusive
// create itself to distinguish creation from an existing file, even on races.
static long open_owned(struct link_lock *lock, int nr, long dir, const char *path,
                       long flags, long mode, long size) {
    int modern = nr == SYS_openat2;
    const struct open_how *how = (const void *)flags;
    if (modern && (!how || mode != sizeof *how))
        return invoke_link(lock, nr, dir, path, flags, mode, size);
    long bits = modern ? (long)how->flags : flags;
    int temporary = (bits & O_TMPFILE) == O_TMPFILE;
    if (!(bits & O_PATH) && (bits & (O_ACCMODE | O_TRUNC | O_CREAT))) {
        long rc = write_access(-1, path, (bits & O_CREAT) ? CREATE_FILE : WRITE_FILE, 0);
        if (rc == -ENOENT) rc = parent_access(path);
        else if (!(bits & (O_ACCMODE | O_TRUNC))) rc = 0;
        if (rc) return rc;
    }
    char guest[PATH_MAX];
    if ((bits & O_PATH) || (!(bits & O_CREAT) && !temporary) || !private_name(path, guest))
        return invoke_link(lock, nr, dir, path, flags, mode, size);
    // Name-based link stores cannot publish an unnamed inode through
    // /proc/self/fd. Let clients use a named temporary and atomic rename.
    // O_EXCL explicitly asks for an inode that cannot be published.
    if (temporary && lock->store && !(bits & O_EXCL)) return -EOPNOTSUPP;
    long exclusive = bits | (temporary ? 0 : O_EXCL);
    struct open_how copy;
    if (modern) {
        copy = *how;
        copy.flags = exclusive;
    }
    long fd = invoke_link(lock, nr, dir, path, modern ? (long)&copy : exclusive, mode, size);
    if (fd == -EEXIST && exclusive != bits)
        return invoke_link(lock, nr, dir, path, flags, mode, size);
    if (fd >= 0) {
        long rc = record_creation(fd, path);
        if (rc) {
            invoke(SYS_close, fd, 0, 0, 0, 0);
            return rc;
        }
    }
    return fd;
}
