#ifndef SPATIAL_INSTALL_REPAIR_H
#define SPATIAL_INSTALL_REPAIR_H

/* Before ALPM writes desc/files, the directory may be empty or contain
 * only mtree. Neither shape alone establishes ownership of payload files. */
static int empty_or_mtree_only(int parent, const char *name) {
    int fd = openat(parent, name, O_RDONLY | O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    if (fd < 0) return 0;
    DIR *dir = fdopendir(fd);
    if (!dir) { close(fd); return 0; }
    int valid = 1;
    for (;;) {
        errno = 0;
        struct dirent *e = readdir(dir);
        if (!e) { if (errno) valid = 0; break; }
        if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, "..")) continue;
        struct stat st;
        if (strcmp(e->d_name, "mtree") || fstatat(fd, "mtree", &st, AT_SYMLINK_NOFOLLOW) ||
                !S_ISREG(st.st_mode)) { valid = 0; break; }
    }
    return closedir(dir) == 0 && valid;
}

/* Read the package identity from the current Host-staged repository. Sync
 * metadata may belong to the previous application until plan_install. */
static int staged_package_matches(alpm_handle_t *owner, const char *record) {
    alpm_list_t *dbs = alpm_get_syncdbs(owner);
    alpm_list_t *servers = dbs ? alpm_db_get_servers(dbs->data) : NULL;
    const char *url = servers ? servers->data : NULL;
    if (!url || strncmp(url, "file:///", 8)) return 0;
    const char *root = url + 7;
    DIR *dir = opendir(root);
    if (!dir) return 0;
    int match = 0;
    struct dirent *e;
    while (!match && (e = readdir(dir))) {
        if (strncmp(e->d_name, record, strlen(record)) || e->d_name[strlen(record)] != '-' ||
                !strstr(e->d_name, ".pkg.tar.") || strstr(e->d_name, ".sig")) continue;
        char path[PATH_MAX], identity[NAME_MAX + 1];
        int n = snprintf(path, sizeof(path), "%s/%s", root, e->d_name);
        alpm_pkg_t *pkg = NULL;
        if (n < 0 || (size_t)n >= sizeof(path) || alpm_pkg_load(owner, path, 0, 0, &pkg)) continue;
        n = snprintf(identity, sizeof(identity), "%s-%s", alpm_pkg_get_name(pkg), alpm_pkg_get_version(pkg));
        match = n > 0 && (size_t)n < sizeof(identity) && !strcmp(identity, record);
        alpm_pkg_free(pkg);
    }
    closedir(dir);
    return match;
}

static int isolate_interrupted_record(alpm_handle_t *owner) {
    const char *root = alpm_option_get_dbpath(owner);
    char local[PATH_MAX], backup[PATH_MAX], record[NAME_MAX + 1] = {0};
    if (snprintf(local, sizeof(local), "%slocal", root) >= (int)sizeof(local) ||
            snprintf(backup, sizeof(backup), "%sinterrupted.XXXXXX", root) >= (int)sizeof(backup)) return 7007;
    DIR *dir = opendir(local);
    if (!dir) return 7007;
    int result = 7007;
    for (;;) {
        errno = 0;
        struct dirent *e = readdir(dir);
        if (!e) { if (errno) goto done; break; }
        if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, "..")) continue;
        struct stat st;
        if (fstatat(dirfd(dir), e->d_name, &st, AT_SYMLINK_NOFOLLOW)) goto done;
        if (!S_ISDIR(st.st_mode)) continue;
        char desc[NAME_MAX + 8];
        snprintf(desc, sizeof(desc), "%s/desc", e->d_name);
        if (!fstatat(dirfd(dir), desc, &st, AT_SYMLINK_NOFOLLOW)) continue;
        if (errno != ENOENT || record[0] || !empty_or_mtree_only(dirfd(dir), e->d_name)) goto done;
        strcpy(record, e->d_name);
    }
    if (!record[0] || !staged_package_matches(owner, record) || !mkdtemp(backup)) goto done;
    int dest = open(backup, O_DIRECTORY | O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (dest < 0) { rmdir(backup); goto done; }
    if (!renameat(dirfd(dir), record, dest, record)) {
        alpm_handle_t *fresh = reopen_configured_handle();
        if (fresh) {
            alpm_release(fresh);
            invalidate_database_plan();
            result = 0;
        } else if (renameat(dest, record, dirfd(dir), record)) {
            pkglog("interrupted package record retained in quarantine");
        }
    }
    close(dest);
    if (result) rmdir(backup);
done:
    closedir(dir);
    return result;
}

static int repair_install_database(void) {
    if (recovery) return 7006;
    if (alpm_trans_init(handle, 0)) return alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
    alpm_handle_t *fresh = reopen_configured_handle();
    int result = fresh ? 0 : isolate_interrupted_record(handle);
    if (fresh) alpm_release(fresh);
    alpm_trans_release(handle);
    return result ? result : reconcile_database(0);
}
#endif
