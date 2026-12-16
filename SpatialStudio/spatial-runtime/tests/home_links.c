// Linux host fixture: run in an empty temporary directory.
#define _GNU_SOURCE
#include <assert.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

// dispatch.c uses AArch64 svc; keep the same raw result convention on the host.
#define SYS_BIT (1UL << (SIGSYS - 1))
static const char *root_path;
static int equals(const char *a, const char *b) { return !strcmp(a, b); }
static long invoke(long nr, long a, long b, long c, long d, long e) {
    long rc = syscall(nr, a, b, c, d, e, 0);
    return rc == -1 ? -errno : rc;
}
#include "../src/vfs.h"

int main(int argc, char **argv) {
    if (argc == 4 && !strcmp(argv[1], "unlink-home")) return unlink_home(argv[2], argv[3]);
    char *root = getcwd(NULL, 0), *args[2];
    assert(mkdir("home", 0700) == 0 && mkdir("home/sub", 0700) == 0);
    assert(asprintf(args, "--links=%s/.l2s", root) > 0);
    assert(asprintf(args + 1, "--mount=/home:%s/home", root) > 0);
    setup_paths(root, args, 2);
    assert(close(creat("home/data", 0600)) == 0 && close(creat("home/sub/data", 0600)) == 0);
    assert(symlink("data", "home/link") == 0);
    char from[PATH_MAX], to[PATH_MAX];
    const struct binding *src, *dst;
    assert(map_name(AT_FDCWD, "/home/link", from, 0, &src) == from);
    assert(map_name(AT_FDCWD, "/home/sub/alias", to, 0, &dst) == to && src == dst);
    assert(!change_names(mount_store(src), SYS_linkat, from, to, 0));
    struct stat a, b;
    assert(!lstat(from, &a) && !lstat(to, &b) && S_ISLNK(a.st_mode) && a.st_ino == b.st_ino);
    assert(!stat(from, &a) && !stat(to, &b) && a.st_ino != b.st_ino);
    assert(map_name(AT_FDCWD, "/home/link", from, AT_SYMLINK_FOLLOW, &src) == from);
    assert(map_name(AT_FDCWD, "/home/final.txt", to, 0, &dst) == to && src == dst);
    assert(!change_names(mount_store(src), SYS_linkat, from, to, AT_SYMLINK_FOLLOW));
    assert(!change_names(mount_store(src), SYS_unlinkat, from, NULL, 0));
    assert(!stat(to, &b) && a.st_ino == b.st_ino);
    assert(map_name(AT_FDCWD, "/home/sub/second", from, 0, &dst) == from && src == dst);
    assert(!change_names(mount_store(src), SYS_linkat, to, from, 0));
    return 0;
}
