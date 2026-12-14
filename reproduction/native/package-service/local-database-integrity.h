#ifndef SPATIAL_LOCAL_DATABASE_INTEGRITY_H
#define SPATIAL_LOCAL_DATABASE_INTEGRITY_H
#include "local-desc-metadata.h"

#define MAX_LOCAL_AUDIT_PACKAGES 100000u
#define MAX_LOCAL_AUDIT_BYTES (128u * 1024u * 1024u)
struct local_audit_entry { char *name, *version; };

/* alpm_initialize itself can create this file for an empty DB. */
static int local_database_version_present(const char *dbpath) {
    char path[4096];
    int n = snprintf(path, sizeof(path), "%s/local/ALPM_DB_VERSION", dbpath);
    if (n < 0 || (size_t)n >= sizeof(path)) return 0;
    int fd = open(path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return 0;
    struct stat st;
    int valid = fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= 32;
    close(fd);
    return valid;
}

/* Preflight all descriptors before calling lazy-loading libalpm getters.
 * Must run while owning the ALPM lock; it never edits metadata. */
static int local_database_integrity(alpm_handle_t *owner) {
    char path[4096];
    int n = snprintf(path, sizeof(path), "%slocal", alpm_option_get_dbpath(owner));
    if (n < 0 || (size_t)n >= sizeof(path)) return 0;
    int directory = open(path, O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    if (directory < 0) return 0;
    DIR *dir = fdopendir(directory);
    if (!dir) { close(directory); return 0; }
    struct local_audit_entry *entries = NULL;
    size_t count = 0, capacity = 0, total = 0;
    int ok = 0;
    /* libalpm must not create a missing version file while auditing an empty DB. */
    int version_fd = openat(directory, "ALPM_DB_VERSION", O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC);
    struct stat st;
    if (version_fd < 0) goto done;
    int valid_version_file = fstat(version_fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= 32;
    close(version_fd);
    if (!valid_version_file) goto done;
    for (;;) {
        errno = 0;
        struct dirent *entry = readdir(dir);
        if (!entry) { if (errno) goto done; break; }
        if (!strcmp(entry->d_name, ".") || !strcmp(entry->d_name, "..")) continue;
        if (fstatat(directory, entry->d_name, &st, AT_SYMLINK_NOFOLLOW)) goto done;
        if (S_ISREG(st.st_mode)) continue; /* upstream ignores non-package regular entries */
        if (!S_ISDIR(st.st_mode) || count == MAX_LOCAL_AUDIT_PACKAGES) goto done;
        int package_fd = openat(directory, entry->d_name, O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
        if (package_fd < 0) goto done;
        int desc_fd = openat(package_fd, "desc", O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC);
        close(package_fd);
        if (desc_fd < 0) goto done;
        int regular = fstat(desc_fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_size >= 0 &&
            (uint64_t)st.st_size <= MAX_DESC_BYTES && (uint64_t)st.st_size <= MAX_LOCAL_AUDIT_BYTES - total;
        if (!regular) { close(desc_fd); goto done; }
        total += (size_t)st.st_size;
        FILE *file = fdopen(desc_fd, "r");
        if (!file) { close(desc_fd); goto done; }
        char name[1024], version[1024], expected[2048];
        int valid = local_desc_metadata_check(file, name, version);
        if (fclose(file)) valid = 0;
        if (!valid || strchr(name, '/') || strchr(version, '/')) goto done;
        n = snprintf(expected, sizeof(expected), "%s-%s", name, version);
        if (n < 0 || (size_t)n >= sizeof(expected) || strcmp(expected, entry->d_name)) goto done;
        if (count == capacity) {
            size_t next = capacity ? capacity * 2 : 128;
            if (next > MAX_LOCAL_AUDIT_PACKAGES) next = MAX_LOCAL_AUDIT_PACKAGES;
            void *memory = realloc(entries, next * sizeof(*entries));
            if (!memory) goto done;
            entries = memory; capacity = next;
        }
        entries[count].name = strdup(name); entries[count].version = strdup(version);
        if (!entries[count].name || !entries[count].version) {
            free(entries[count].name); free(entries[count].version); goto done;
        }
        count++;
    }
    alpm_db_t *local = alpm_get_localdb(owner);
    if (alpm_db_get_valid(local)) goto done;
    alpm_list_t *cache = alpm_db_get_pkgcache(local);
    if ((!cache && alpm_errno(owner) != ALPM_ERR_OK) || alpm_list_count(cache) != count) goto done;
    for (size_t i = 0; i < count; i++) {
        alpm_pkg_t *p = alpm_db_get_pkg(local, entries[i].name);
        if (!p || strcmp(alpm_pkg_get_version(p), entries[i].version)) goto done;
    }
    ok = 1;
done:
    for (size_t i = 0; i < count; i++) { free(entries[i].name); free(entries[i].version); }
    free(entries);
    if (closedir(dir)) ok = 0;
    return ok;
}
#endif
