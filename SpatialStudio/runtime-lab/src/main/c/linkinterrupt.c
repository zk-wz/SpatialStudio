// Lab-only raw writer. Leave the on-disk state at a selected transaction step.
#define _GNU_SOURCE
#include <fcntl.h>
#include <linux/fs.h>
#include <sys/syscall.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/file.h>
#include <unistd.h>

int main(int argc, char **argv) {
    char *root = getcwd(NULL, 0);
    char *middle, *old, *next, *staging;
    if (argc != 2 || !root || asprintf(&middle, "%s/.l2s/.l2s.interrupted", root) < 0 ||
        asprintf(&old, "%s.0003", middle) < 0 || asprintf(&next, "%s.0002", middle) < 0 ||
        asprintf(&staging, "%s.next", middle) < 0) return 1;
    int store = open(".l2s", O_RDONLY | O_DIRECTORY);
    if (store < 0 || flock(store, LOCK_EX)) return 2;
    int fd = open(old, O_CREAT | O_EXCL | O_WRONLY, 0600);
    if (fd < 0 || write(fd, "x", 1) != 1 || close(fd)) return 3;
    if (!strncmp(argv[1], "first-", 6)) {
        char *one, *pending;
        if (asprintf(&one, "%s.0001", middle) < 0 || asprintf(&pending, "%s.op", middle) < 0) return 4;
        if (rename(old, "fixture/one") || symlink(one, middle) || symlink(middle, one) ||
            syscall(SYS_renameat2, AT_FDCWD, "fixture/one", AT_FDCWD, one, RENAME_EXCHANGE)) return 5;
        if (!strcmp(argv[1], "first-swap")) kill(getpid(), SIGKILL);
        if (symlink(middle, pending)) return 6;
        if (!strcmp(argv[1], "first-pending")) kill(getpid(), SIGKILL);
        if (symlink(next, staging)) return 7;
        if (!strcmp(argv[1], "first-ready")) kill(getpid(), SIGKILL);
        if (rename(pending, "fixture/two")) return 8;
        kill(getpid(), SIGKILL);
        return 9;
    }
    int added = !strcmp(argv[1], "added");
    if (added && rename(old, next)) return 4;
    if (symlink(added ? next : old, middle) || symlink(middle, "fixture/one") ||
        symlink(middle, "fixture/two") || symlink(middle, "fixture/three")) return 4;
    if (!strncmp(argv[1], "drop-", 5)) {
        char *pending, *name;
        if (asprintf(&pending, "%s.op", middle) < 0 || asprintf(&name, "%s/fixture/three", root) < 0 ||
            symlink(name, pending)) return 6;
        if (!strcmp(argv[1], "drop-intent")) kill(getpid(), SIGKILL);
        if (symlink(next, staging)) return 7;
        if (!strcmp(argv[1], "drop-ready")) kill(getpid(), SIGKILL);
        if (!strcmp(argv[1], "drop-replace")) {
            int replacement = open("fixture/replacement", O_CREAT | O_EXCL | O_WRONLY, 0600);
            if (replacement < 0 || write(replacement, "y", 1) != 1 || close(replacement) ||
                rename("fixture/replacement", name)) return 8;
        } else if (unlink(name)) return 9;
        kill(getpid(), SIGKILL);
        return 10;
    }
    if (!added && unlink("fixture/three")) return 4;
    if (symlink(added ? old : next, staging)) return 4;
    if (added && rename(next, old)) return 5;
    if (!added && strcmp(argv[1], "staged") && rename(old, next)) return 5;
    kill(getpid(), SIGKILL);
    return 6;
}
