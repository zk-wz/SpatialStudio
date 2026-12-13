#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <stdlib.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

static long long ns(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000000000LL + t.tv_nsec;
}

static int attempts, ok, denied, absent, other, dirs_failed;

// Compare in memory after the timed section. No device names in the report.
struct entry_result { char *path; int error; };
static struct entry_result *rows;
static size_t capacity;

static void devices(const char *root, const char *suffix) {
    DIR *top = opendir(root);
    if (!top) { dirs_failed++; return; }
    struct dirent *sub, *item;
    while ((sub = readdir(top))) {
        if (sub->d_name[0] == '.') continue;
        char group[512], path[1024];
        snprintf(group, sizeof group, "%s/%s%s", root, sub->d_name, suffix);
        DIR *d = opendir(group);
        if (!d) { dirs_failed++; continue; }
        while ((item = readdir(d))) {
            if (item->d_name[0] == '.' || (item->d_type != DT_LNK && item->d_type != DT_DIR)) continue;
            snprintf(path, sizeof path, "%s/%s", group, item->d_name);
            if (attempts == (int)capacity) {
                capacity += 1024;
                rows = realloc(rows, capacity * sizeof *rows);
            }
            rows[attempts].path = strdup(path);
            int fd = open(path, O_PATH);
            struct stat st;
            int error = fd >= 0 && fstat(fd, &st) == 0 ? 0 : errno;
            rows[attempts++].error = error;
            if (!error) ok++;
            else if (error == EACCES) denied++;
            else if (error == ENOENT) absent++;
            else other++;
            if (fd >= 0) close(fd);
        }
        closedir(d);
    }
    closedir(top);
}

static int fixture(void) {
    int failures = 0;
    setvbuf(stdout, NULL, _IONBF, 0);
    int dir = open("/fixture", O_DIRECTORY | O_RDONLY);
    int fd = openat(dir, "file", O_RDONLY);
    if (dir < 0 || fd < 0) { perror("fixture"); return 1; }
    struct stat st;
    struct statx sx;
    char buf[4096];
    const int count = 2000;
#define RUN(name, expr) do { \
    int passed = 0; \
    long long start = ns(); \
    for (int i = 0; i < count; ++i) passed += !!(expr); \
    long long elapsed = ns() - start; \
    printf("%s %d/%d ns=%lld\n", name, passed, count, elapsed); \
    failures += count - passed; \
} while (0)
    RUN("pread64", pread(fd, buf, 1, 0) == 1 && buf[0] == 'x');
    RUN("statx", syscall(SYS_statx, AT_FDCWD, "/fixture/file", 0, STATX_BASIC_STATS, &sx) == 0 && sx.stx_size == 1 && S_ISREG(sx.stx_mode));
    RUN("statx-empty", syscall(SYS_statx, fd, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx) == 0 && sx.stx_size == 1);
    RUN("fstatat", fstatat(dir, "file", &st, 0) == 0 && st.st_size == 1);
    RUN("nofollow", fstatat(dir, "link", &st, AT_SYMLINK_NOFOLLOW) == 0 && S_ISLNK(st.st_mode));
    RUN("readlinkat", readlinkat(dir, "link", buf, sizeof buf) == 4 && !memcmp(buf, "file", 4));
    RUN("missing", fstatat(dir, "absent", &st, 0) == -1 && errno == ENOENT);
    RUN("notdir", fstatat(fd, "file", &st, 0) == -1 && errno == ENOTDIR);
    RUN("openat-close", ({ int f = openat(dir, "link", O_RDONLY); f >= 0 && close(f) == 0; }));
    RUN("getdents64", lseek(dir, 0, SEEK_SET) == 0 && syscall(SYS_getdents64, dir, buf, sizeof buf) > 0);
    int root = open("/", O_PATH | O_DIRECTORY);
    RUN("root-dirfd", fstatat(root, "sys/class", &st, 0) == 0 && S_ISDIR(st.st_mode));
    close(root);
    close(fd);
    close(dir);
    return failures;
}

int main(int argc, char **argv) {
    (void)argv;
    int failures = argc > 1 ? 0 : fixture();
    long long start = ns();
    devices("/sys/bus", "/devices");
    devices("/sys/class", "");
    printf("sysfs %d/%d denied=%d absent=%d other=%d dirs_failed=%d ns=%lld\n",
        ok, attempts, denied, absent, other, dirs_failed, ns() - start);
    for (int i = 0; i < attempts; ++i) {
        printf("@%d %s\n", rows[i].error, rows[i].path);
        free(rows[i].path);
    }
    free(rows);
    return failures || !ok;
}
