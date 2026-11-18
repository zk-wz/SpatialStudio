#ifndef SPATIAL_PACKAGE_LOCK_H
#define SPATIAL_PACKAGE_LOCK_H

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

/* Read fd links, not the unrelated socket/device/anonymous objects behind them.
 * The O_PATH reference gives the same kernel-visible name as another process's
 * fd under PRoot, without reading or changing the mode-0000 ALPM lock. */
static int package_lock_users(uid_t owner, int reference, const char *target, const char **detail) {
    DIR *processes = opendir("/proc");
    if (!processes) { *detail = "lock_inspection_unavailable"; return 7007; }
    struct dirent *process;
    int result = 0;
    while (!result && (process = readdir(processes))) {
        if (!process->d_name[0] || strspn(process->d_name, "0123456789") != strlen(process->d_name)) continue;
        char path[512];
        snprintf(path, sizeof(path), "/proc/%s/status", process->d_name);
        FILE *status = fopen(path, "r");
        if (!status) continue; /* Other Android UIDs are outside the private rootfs. */
        char line[256];
        unsigned uid = (unsigned)-1;
        while (fgets(line, sizeof(line), status)) {
            if (sscanf(line, "Uid: %u", &uid) == 1) break;
        }
        fclose(status);
        if (uid != owner) continue;
        snprintf(path, sizeof(path), "/proc/%s/fd", process->d_name);
        DIR *fds = opendir(path);
        if (!fds) {
            if (errno != ENOENT && errno != ESRCH) {
                *detail = "lock_inspection_unavailable"; result = 7007;
            }
            continue;
        }
        struct dirent *fd;
        while (!result && (fd = readdir(fds))) {
            if (!fd->d_name[0] || strspn(fd->d_name, "0123456789") != strlen(fd->d_name)) continue;
            if (strtol(process->d_name, NULL, 10) == getpid() && strtol(fd->d_name, NULL, 10) == reference) continue;
            char opened[PATH_MAX + 1];
            ssize_t n = readlinkat(dirfd(fds), fd->d_name, opened, PATH_MAX);
            if (n < 0) {
                if (errno != ENOENT && errno != ESRCH) {
                    *detail = "lock_inspection_unavailable"; result = 7007;
                }
            } else {
                opened[n] = 0;
                if (!strcmp(opened, target)) { *detail = "lock_in_use"; result = 7002; }
            }
        }
        closedir(fds);
    }
    closedir(processes);
    return result;
}

/* Explicit repair only. Opening O_PATH does not acquire an ALPM transaction. */
static int package_release_unused_lock(const char *path, uid_t owner, const char **detail) {
    struct stat before, reference_state, after;
    *detail = "lock_release_failed";
    if (lstat(path, &before)) return errno == ENOENT ? 0 : 7007;
    int reference = open(path, O_PATH | O_NOFOLLOW | O_CLOEXEC);
    if (reference < 0) {
        *detail = "lock_inspection_unavailable";
        return errno == ENOENT ? 0 : 7007;
    }
    int result = 0;
    char reference_path[64], target[PATH_MAX + 1];
    snprintf(reference_path, sizeof(reference_path), "/proc/self/fd/%d", reference);
    ssize_t n = readlink(reference_path, target, PATH_MAX);
    if (n < 0 || fstat(reference, &reference_state)) {
        *detail = "lock_inspection_unavailable"; result = 7007;
    } else if (before.st_dev != reference_state.st_dev || before.st_ino != reference_state.st_ino) {
        *detail = "lock_changed"; result = 7002;
    } else {
        target[n] = 0;
        result = package_lock_users(owner, reference, target, detail);
    }
    close(reference);
    if (result) return result;
    if (lstat(path, &after)) return errno == ENOENT ? 0 : 7007;
    if (before.st_dev != after.st_dev || before.st_ino != after.st_ino) {
        *detail = "lock_changed"; return 7002;
    }
    if (unlink(path) == 0 || errno == ENOENT) return 0;
    *detail = errno == EACCES || errno == EPERM ? "lock_release_permission_denied" : "lock_release_failed";
    return 7007;
}

#endif
