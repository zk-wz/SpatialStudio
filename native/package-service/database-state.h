#ifndef SPATIAL_DATABASE_STATE_H
#define SPATIAL_DATABASE_STATE_H

#include <dirent.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

/* Exact sorted metadata records, not a content hash or an inotify-only cache.
 * atime is excluded: querying libalpm must not invalidate its own snapshot. */
#define MAX_DATABASE_RECORDS 300256
struct database_record { char *path; struct stat st; int exists; };
struct database_state { struct database_record *records; size_t count, capacity; };

static void database_state_free(struct database_state *state) {
    for (size_t i = 0; i < state->count; i++) free(state->records[i].path);
    free(state->records);
    memset(state, 0, sizeof(*state));
}

static int database_record_add(struct database_state *state, const char *root,
        const char *path, int identity_only) {
    if (state->count == MAX_DATABASE_RECORDS) return -1;
    if (state->count == state->capacity) {
        size_t capacity = state->capacity ? state->capacity * 2 : 128;
        if (capacity > MAX_DATABASE_RECORDS) capacity = MAX_DATABASE_RECORDS;
        void *records = realloc(state->records, capacity * sizeof(*state->records));
        if (!records) return -1;
        state->records = records;
        state->capacity = capacity;
    }
    char full[4096];
    int n = snprintf(full, sizeof(full), "%s/%s", root, path);
    if (n < 0 || (size_t)n >= sizeof(full)) return -1;
    struct database_record record = {0};
    if (stat(full, &record.st) == 0) record.exists = 1;
    else if (errno != ENOENT && errno != ENOTDIR) return -1;
    if (identity_only) {
        /* db.lck creation/removal changes the parent dir, not the package DB. */
        record.st.st_size = 0;
        record.st.st_mtim = (struct timespec){0};
        record.st.st_ctim = (struct timespec){0};
        record.st.st_nlink = 0;
    }
    record.path = strdup(path);
    if (!record.path) return -1;
    state->records[state->count++] = record;
    return 0;
}

static int database_record_compare(const void *left, const void *right) {
    return strcmp(((const struct database_record *)left)->path,
        ((const struct database_record *)right)->path);
}

static int database_directory_scan(struct database_state *state, const char *root,
        const char *directory, int local) {
    char full[4096];
    int n = snprintf(full, sizeof(full), "%s/%s", root, directory);
    if (n < 0 || (size_t)n >= sizeof(full)) return -1;
    DIR *dir = opendir(full);
    if (!dir) return errno == ENOENT ? 0 : -1;
    int result = 0;
    struct dirent *entry;
    for (;;) {
        errno = 0;
        entry = readdir(dir);
        if (!entry) { if (errno) result = -1; break; }
        if (!strcmp(entry->d_name, ".") || !strcmp(entry->d_name, "..")) continue;
        char path[512];
        n = snprintf(path, sizeof(path), "%s/%s", directory, entry->d_name);
        if (n < 0 || (size_t)n >= sizeof(path) || database_record_add(state, root, path, 0)) {
            result = -1; break;
        }
        if (!local || !state->records[state->count - 1].exists ||
                !S_ISDIR(state->records[state->count - 1].st.st_mode)) continue;
        const char *files[] = {"desc", "files"};
        for (size_t i = 0; i < 2; i++) {
            n = snprintf(path, sizeof(path), "%s/%s/%s", directory, entry->d_name, files[i]);
            if (n < 0 || (size_t)n >= sizeof(path) || database_record_add(state, root, path, 0)) {
                result = -1; break;
            }
        }
        if (result) break;
    }
    if (closedir(dir)) result = -1;
    return result;
}

static int database_state_take(const char *root, struct database_state *out) {
    memset(out, 0, sizeof(*out));
    if (database_record_add(out, root, "", 1) ||
            database_record_add(out, root, "local", 0) ||
            database_record_add(out, root, "sync", 0) ||
            !out->records[0].exists || !S_ISDIR(out->records[0].st.st_mode) ||
            !out->records[1].exists || !S_ISDIR(out->records[1].st.st_mode) ||
            database_directory_scan(out, root, "local", 1) ||
            database_directory_scan(out, root, "sync", 0)) {
        database_state_free(out);
        return -1;
    }
    qsort(out->records, out->count, sizeof(*out->records), database_record_compare);
    return 0;
}

static int database_state_equal(const struct database_state *a, const struct database_state *b) {
    if (a->count != b->count) return 0;
    for (size_t i = 0; i < a->count; i++) {
        const struct database_record *x = &a->records[i], *y = &b->records[i];
        if (strcmp(x->path, y->path) || x->exists != y->exists) return 0;
        if (!x->exists) continue;
        if (x->st.st_dev != y->st.st_dev || x->st.st_ino != y->st.st_ino ||
                x->st.st_mode != y->st.st_mode || x->st.st_uid != y->st.st_uid ||
                x->st.st_gid != y->st.st_gid || x->st.st_nlink != y->st.st_nlink ||
                x->st.st_size != y->st.st_size ||
                x->st.st_mtim.tv_sec != y->st.st_mtim.tv_sec || x->st.st_mtim.tv_nsec != y->st.st_mtim.tv_nsec ||
                x->st.st_ctim.tv_sec != y->st.st_ctim.tv_sec || x->st.st_ctim.tv_nsec != y->st.st_ctim.tv_nsec) return 0;
    }
    return 1;
}

#endif
