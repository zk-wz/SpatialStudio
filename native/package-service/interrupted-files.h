#ifndef SPATIAL_INTERRUPTED_FILES_H
#define SPATIAL_INTERRUPTED_FILES_H

#include <archive.h>
#include <archive_entry.h>

/* Only the user-confirmed commit owns this list. Keep the original paths
 * under the interrupted package directory. */
struct saved_file {
    struct saved_file *next;
    char path[];
};

struct file_repair {
    struct file_repair *next;
    int directory;
    char record[NAME_MAX + 1];
    struct saved_file *saved;
    char location[];
};

static int repair_filelists_available(void) {
    alpm_list_t *packages = alpm_db_get_pkgcache(alpm_get_localdb(handle));
    if (!packages && alpm_errno(handle) != ALPM_ERR_OK) return 0;
    for (alpm_list_t *i = packages; i; i = i->next) {
        size_t expected;
        if (!local_files_readable(i->data, &expected)) return 0;
        alpm_filelist_t *files = alpm_pkg_get_files(i->data);
        if (!files || files->count != expected || (expected && !files->files)) return 0;
    }
    return 1;
}

static int repair_file_owned(const char *path) {
    for (alpm_list_t *i = alpm_db_get_pkgcache(alpm_get_localdb(handle)); i; i = i->next) {
        if (alpm_filelist_contains(alpm_pkg_get_files(i->data), path)) return 1;
    }
    return 0;
}

/* Open the parent without following directory links, including when putting
 * a file back after a failed transaction. Only create quarantine directories. */
static int repair_parent(int base, const char *path, int create) {
    char copy[PATH_MAX];
    if (strncmp(path, "usr/", 4) || strlen(path) >= sizeof(copy)) return -1;
    strcpy(copy, path);
    int fd = base < 0 ? open(alpm_option_get_root(handle), O_DIRECTORY | O_RDONLY | O_CLOEXEC) : dup(base);
    char *part = copy, *slash;
    while (fd >= 0) {
        slash = strchr(part, '/');
        if (slash) *slash = 0;
        if (!*part || !strcmp(part, "..") || !strcmp(part, ".")) { close(fd); return -1; }
        if (!slash) return fd;
        if (create && mkdirat(fd, part, 0700) && errno != EEXIST) { close(fd); return -1; }
        int child = openat(fd, part, O_DIRECTORY | O_NOFOLLOW | O_RDONLY | O_CLOEXEC);
        close(fd);
        fd = child;
        part = slash + 1;
    }
    return -1;
}

/* Identify files written before interruption. A cut-off file must match
 * every byte that survived. Never dereference a symlink as a regular file. */
static int repair_match(int parent, const char *name, struct archive *input,
        struct archive_entry *entry, const struct stat *st) {
    if (S_ISLNK(st->st_mode) && archive_entry_filetype(entry) == AE_IFLNK) {
        char target[PATH_MAX];
        const char *expected = archive_entry_symlink(entry);
        ssize_t n = readlinkat(parent, name, target, sizeof(target));
        return expected && n > 0 && n < (ssize_t)sizeof(target) &&
            (size_t)n == strlen(expected) && !memcmp(target, expected, (size_t)n);
    }
    if (!S_ISREG(st->st_mode) || archive_entry_filetype(entry) != AE_IFREG ||
            archive_entry_hardlink(entry) || st->st_nlink != 1 || st->st_size > archive_entry_size(entry) ||
            (!st->st_size && archive_entry_size(entry))) return 0;
    int fd = openat(parent, name, O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return 0;
    char disk[16384], source[16384];
    off_t left = st->st_size;
    while (left) {
        ssize_t n = read(fd, disk, left < (off_t)sizeof(disk) ? (size_t)left : sizeof(disk));
        if (n <= 0 || archive_read_data(input, source, n) != n || memcmp(disk, source, n)) break;
        left -= n;
    }
    close(fd);
    return !left;
}

static void save_interrupted_file(struct file_repair *repair, struct archive *input,
        struct archive_entry *entry) {
    const char *path = archive_entry_pathname(entry);
    if (!path || (archive_entry_filetype(entry) != AE_IFREG && archive_entry_filetype(entry) != AE_IFLNK)) return;
    if (!strncmp(path, "./", 2)) path += 2;
    int from = repair_parent(-1, path, 0);
    if (from < 0) return;
    const char *name = strrchr(path, '/') + 1;
    struct stat before, now;
    if (!fstatat(from, name, &before, AT_SYMLINK_NOFOLLOW) && !repair_file_owned(path) &&
            repair_match(from, name, input, entry, &before)) {
        int to = repair_parent(repair->directory, path, 1);
        if (to >= 0) {
            struct saved_file *file = malloc(sizeof(*file) + strlen(path) + 1);
            if (file && !fstatat(from, name, &now, AT_SYMLINK_NOFOLLOW) &&
                    before.st_dev == now.st_dev && before.st_ino == now.st_ino &&
                    before.st_ctim.tv_sec == now.st_ctim.tv_sec && before.st_ctim.tv_nsec == now.st_ctim.tv_nsec &&
                    !renameat2(from, name, to, name, RENAME_NOREPLACE)) {
                strcpy(file->path, path);
                file->next = repair->saved;
                repair->saved = file;
            } else free(file);
            close(to);
        }
    }
    close(from);
}

/* Use the exact sync package in the prepared transaction, never an arbitrary
 * repository filename or a package that is already installed. */
static struct file_repair *stage_interrupted_files(void) {
    const char *root = alpm_option_get_dbpath(handle);
    DIR *db = opendir(root);
    if (!db) return NULL;
    struct file_repair *repairs = NULL;
    struct dirent *item;
    while ((item = readdir(db))) {
        if (strncmp(item->d_name, "interrupted.", 12)) continue;
        int dir = openat(dirfd(db), item->d_name, O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
        if (dir < 0) continue;
        for (alpm_list_t *i = alpm_trans_get_add(handle); i; i = i->next) {
            alpm_pkg_t *pkg = i->data;
            const char *name = alpm_pkg_get_name(pkg);
            char record[NAME_MAX + 1];
            int n = snprintf(record, sizeof(record), "%s-%s", name, alpm_pkg_get_version(pkg));
            if (n <= 0 || (size_t)n >= sizeof(record) || strchr(record, '/') ||
                    !empty_or_mtree_only(dir, record) || alpm_db_get_pkg(alpm_get_localdb(handle), name)) continue;
            alpm_db_t *source = alpm_pkg_get_db(pkg);
            alpm_list_t *servers = source ? alpm_db_get_servers(source) : NULL;
            const char *url = servers ? servers->data : NULL;
            const char *filename = alpm_pkg_get_filename(pkg);
            if (!url || strncmp(url, "file:///", 8) || !filename || strchr(filename, '/')) continue;
            char path[PATH_MAX];
            n = snprintf(path, sizeof(path), "%s/%s", url + 7, filename);
            if (n <= 0 || (size_t)n >= sizeof(path)) continue;
            if (!repairs && !repair_filelists_available()) {
                close(dir);
                closedir(db);
                return NULL;
            }
            size_t length = strlen(root) + strlen(item->d_name) + 1;
            if (length > PATH_MAX) continue;
            struct archive *input = archive_read_new();
            if (!input) break;
            archive_read_support_filter_all(input);
            archive_read_support_format_tar(input);
            struct file_repair *repair = calloc(1, sizeof(*repair) + length);
            if (repair && archive_read_open_filename(input, path, 65536) == ARCHIVE_OK) {
                repair->directory = dir;
                dir = -1;
                strcpy(repair->record, record);
                snprintf(repair->location, length, "%s%s", root, item->d_name);
                repair->next = repairs;
                repairs = repair;
                struct archive_entry *entry;
                while (archive_read_next_header(input, &entry) == ARCHIVE_OK)
                    save_interrupted_file(repair, input, entry);
            } else free(repair);
            archive_read_free(input);
            break;
        }
        if (dir >= 0) close(dir);
    }
    closedir(db);
    return repairs;
}

static int finish_interrupted_record(struct file_repair *repair, int installed) {
    int dir = repair->directory;
    int restored = 1;
    while (repair->saved) {
        struct saved_file *file = repair->saved;
        repair->saved = file->next;
        int from = repair_parent(dir, file->path, 0);
        int to = installed ? -1 : repair_parent(-1, file->path, 0);
        char *slash = strrchr(file->path, '/');
        const char *name = slash + 1;
        if (from < 0 || (installed ? unlinkat(from, name, 0) :
                (to < 0 || renameat2(from, name, to, name, RENAME_NOREPLACE)))) {
            if (!installed) restored = 0;
            pkglog("interrupted file retained in quarantine");
        }
        if (from >= 0) close(from);
        if (to >= 0) close(to);
        while (slash) {
            *slash = 0;
            if (unlinkat(dir, file->path, AT_REMOVEDIR)) break;
            slash = strrchr(file->path, '/');
        }
        free(file);
    }
    if (installed) {
        int record = openat(dir, repair->record, O_DIRECTORY | O_RDONLY | O_NOFOLLOW | O_CLOEXEC);
        if (record >= 0) {
            unlinkat(record, "mtree", 0);
            close(record);
            unlinkat(dir, repair->record, AT_REMOVEDIR);
        }
        rmdir(repair->location);
    }
    close(dir);
    return restored;
}

static int finish_interrupted_files(struct file_repair *repairs, int installed) {
    int restored = 1;
    while (repairs) {
        struct file_repair *repair = repairs;
        repairs = repair->next;
        if (!finish_interrupted_record(repair, installed)) restored = 0;
        free(repair);
    }
    return restored;
}

/* The mirrored subtree is the only persisted list. Never follow symlinks
 * through either tree or replace a file written after the interruption. */
static int restore_subtree(int base, const char *name, char *path, size_t length) {
    int fd = openat(base, name, O_DIRECTORY | O_NOFOLLOW | O_RDONLY | O_CLOEXEC);
    if (fd < 0) return errno == ENOENT;
    DIR *dir = fdopendir(fd);
    if (!dir) { close(fd); return 0; }
    int ok = 1;
    for (;;) {
        errno = 0;
        struct dirent *item = readdir(dir);
        if (!item) { if (errno) ok = 0; break; }
        const char *leaf = item->d_name;
        if (!strcmp(leaf, ".") || !strcmp(leaf, "..")) continue;
        struct stat st;
        int n = snprintf(path + length, PATH_MAX - length, "/%s", leaf);
        if (n < 0 || (size_t)n >= PATH_MAX - length || fstatat(fd, leaf, &st, AT_SYMLINK_NOFOLLOW)) {
            ok = 0;
            continue;
        }
        if (S_ISDIR(st.st_mode)) {
            if (!restore_subtree(fd, leaf, path, length + n)) ok = 0;
        } else if (S_ISREG(st.st_mode) || S_ISLNK(st.st_mode)) {
            int target = repair_parent(-1, path, 0);
            if (target < 0 || renameat2(fd, leaf, target, leaf, RENAME_NOREPLACE)) ok = 0;
            if (target >= 0) close(target);
        } else ok = 0;
    }
    closedir(dir);
    return ok && !unlinkat(base, name, AT_REMOVEDIR);
}

static int has_interrupted_record(int dir) {
    int fd = openat(dir, ".", O_DIRECTORY | O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    DIR *entries = fdopendir(fd);
    if (!entries) { close(fd); return -1; }
    int found = 0;
    while (!found) {
        errno = 0;
        struct dirent *item = readdir(entries);
        if (!item) { if (errno) found = -1; break; }
        if (!strcmp(item->d_name, ".") || !strcmp(item->d_name, "..") || !strcmp(item->d_name, "usr")) continue;
        found = empty_or_mtree_only(dir, item->d_name);
    }
    closedir(entries);
    return found;
}

static int file_recovery_required(void) {
    recovery = 1;
    snprintf(recovery_detail, sizeof(recovery_detail), "interrupted_files_not_restored");
    pkglog("interrupted files retained; recovery required");
    return 7006;
}

/* Defer to the existing lock confirmation if the previous process left
 * db.lck. Ordinary startup must never remove that lock. */
static int restore_pending;
static int resume_interrupted_files(void) {
    if (!restore_pending) return 0;
    DIR *db = opendir(alpm_option_get_dbpath(handle));
    if (!db) return 7007;
    int result = 0, locked = 0;
    for (;;) {
        errno = 0;
        struct dirent *item = readdir(db);
        if (!item) { if (errno && !result) result = 7007; break; }
        if (strncmp(item->d_name, "interrupted.", 12)) continue;
        int dir = openat(dirfd(db), item->d_name, O_DIRECTORY | O_NOFOLLOW | O_RDONLY | O_CLOEXEC);
        if (dir < 0) continue;
        struct stat st;
        if (!fstatat(dir, "usr", &st, AT_SYMLINK_NOFOLLOW) && S_ISDIR(st.st_mode)) {
            if (!locked) {
                if (alpm_trans_init(handle, 0)) {
                    result = alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
                    close(dir);
                    break;
                }
                locked = 1;
            }
            char path[PATH_MAX] = "usr";
            int record = has_interrupted_record(dir);
            if (record < 0 || (record && !restore_subtree(dir, "usr", path, 3))) result = 7006;
        }
        close(dir);
    }
    closedir(db);
    if (locked) alpm_trans_release(handle);
    restore_pending = result == 7002 || result == 7007;
    return result == 7006 ? file_recovery_required() : result;
}
#endif
