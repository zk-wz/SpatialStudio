#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/openat2.h>
#include <stdio.h>
#include <signal.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

static int errors, unsupported;
static volatile sig_atomic_t trapped;

static void on_sys(int sig, siginfo_t *info, void *frame) {
    (void)frame;
    if (sig == SIGSYS && info->si_syscall == SYS_openat2) trapped = 1;
}

static void check(int line, int dir, const char *name, int flags, int resolve, int expected) {
    struct open_how how = { .flags = flags, .resolve = resolve };
    int fd = syscall(SYS_openat2, dir, name, &how, sizeof how);
    int result = fd < 0 ? errno : 0;
    if (fd >= 0) {
        struct stat st;
        if (fstat(fd, &st) || (flags & O_NOFOLLOW ? !S_ISLNK(st.st_mode) : !S_ISREG(st.st_mode))) result = -1;
        close(fd);
    }
    if (unsupported) expected = ENOSYS;
    if (result != expected) {
        fprintf(stderr, "resolve line %d result %d expected %d\n", line, result, expected);
        ++errors;
    }
}

#define TRY(name, resolve, expected) check(__LINE__, dir, name, O_RDONLY, resolve, expected)
int main(int argc, char **argv) {
    unsupported = argc == 2 && !strcmp(argv[1], "android-srt");
    int dir = open("fixture", O_DIRECTORY | O_PATH);
    if (dir < 0) return 1;
    const char *links[] = {"local-file", "absolute-file", "local-dir"};
    const char *targets[] = {"file", "/file", "."};
    for (int i = 0; i < 3; ++i) {
        unlinkat(dir, links[i], 0);
        if (symlinkat(targets[i], dir, links[i])) return 2;
    }
    TRY("file", 0, 0);
    TRY("file", RESOLVE_BENEATH, 0);
    TRY("local-file", RESOLVE_BENEATH, 0);
    TRY("../fixture/file", RESOLVE_BENEATH, EXDEV);
    TRY("absolute-file", RESOLVE_BENEATH, EXDEV);
    TRY("/file", RESOLVE_IN_ROOT, 0);
    TRY("../file", RESOLVE_IN_ROOT, 0);
    TRY("absolute-file", RESOLVE_IN_ROOT, 0);
    TRY("local-file", RESOLVE_NO_SYMLINKS, ELOOP);
    TRY("local-dir/file", RESOLVE_NO_SYMLINKS, ELOOP);
    TRY("local-file", RESOLVE_NO_MAGICLINKS, 0);
    check(__LINE__, dir, "local-file", O_PATH | O_NOFOLLOW, RESOLVE_NO_SYMLINKS, 0);
    if (unsupported) {
        struct sigaction action = { .sa_sigaction = on_sys, .sa_flags = SA_SIGINFO };
        sigemptyset(&action.sa_mask);
        if (sigaction(SIGSYS, &action, NULL)) return 4;
        struct open_how how = { .resolve = RESOLVE_BENEATH };
        syscall(SYS_openat2, dir, "file", &how, sizeof how);
        if (!trapped) ++errors;
    }
    for (int i = 0; i < 3; ++i) unlinkat(dir, links[i], 0);
    close(dir);
    if (errors) return 3;
    puts(unsupported ? "unsupported and signal preserved" : "resolve ok");
    return 0;
}
