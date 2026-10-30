/* statx must preserve kernel errors and descriptor metadata under PRoot. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <sys/wait.h>
#include <unistd.h>

static int failures, checks;
static void check(const char *name, int ok)
{
    checks++;
    failures += !ok;
    printf("STATX %s %s\n", name, ok ? "PASS" : "FAIL");
}
static int query(int fd, const char *path, int flags, unsigned mask, struct statx *sx)
{
    memset(sx, 0, sizeof(*sx));
    return syscall(SYS_statx, fd, path, flags, mask, sx);
}
static int filter(unsigned action)
{
    struct sock_filter code[] = {
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_statx, 0, 1),
        BPF_STMT(BPF_RET | BPF_K, action),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    struct sock_fprog p = {sizeof(code) / sizeof(code[0]), code};
    return prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) || prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &p);
}
static int denied(unsigned error, const char *file)
{
    pid_t pid = fork();
    if (pid == 0) {
        if (filter(SECCOMP_RET_ERRNO | error)) _exit(2);
        struct statx sx;
        errno = 0;
        int r = query(AT_FDCWD, file, 0, STATX_BASIC_STATS, &sx);
        _exit(r == -1 && errno == (int) error ? 0 : 3);
    }
    int status;
    return pid > 0 && waitpid(pid, &status, 0) == pid && WIFEXITED(status) && WEXITSTATUS(status) == 0;
}
int main(int argc, char **argv)
{
    if (argc > 2 && !strcmp(argv[1], "--outer-statx-trap")) {
        if (filter(SECCOMP_RET_TRAP)) return 80;
        execv(argv[2], argv + 2);
        return 81;
    }
    int no_filters = argc > 1 && !strcmp(argv[1], "--without-filters");
    int compatibility = argc > 1 && !strcmp(argv[1], "--compatibility");
    char directory[4096];
    const char *temp = getenv("TMPDIR");
    snprintf(directory, sizeof(directory), "%s/statx-results-XXXXXX", temp ? temp : "tmp");
    if (!mkdtemp(directory)) return 90;
    char file[256], link[256], symbolic[256], missing[256];
    snprintf(file, sizeof(file), "%s/file", directory);
    snprintf(link, sizeof(link), "%s/link", directory);
    snprintf(symbolic, sizeof(symbolic), "%s/symbolic", directory);
    snprintf(missing, sizeof(missing), "%s/missing", directory);
    int fd = open(file, O_CREAT | O_RDWR | O_CLOEXEC, 0600);
    int dir = open(directory, O_PATH | O_DIRECTORY | O_CLOEXEC);
    if (fd < 0 || dir < 0) return 91;
    struct statx sx;
    struct stat st;
    int r = query(AT_FDCWD, file, 0, STATX_BASIC_STATS | STATX_BTIME, &sx);
    check("native metadata and virtual owner", r == 0 && sx.stx_uid == getuid() && fstat(fd, &st) == 0 && sx.stx_ino == st.st_ino && sx.stx_dev_major == major(st.st_dev) && sx.stx_dev_minor == minor(st.st_dev));
    if (compatibility) check("no fabricated birth timestamp", !(sx.stx_mask & STATX_BTIME));
    errno = 0;
    r = query(AT_FDCWD, file, 0x40000000, STATX_BASIC_STATS, &sx);
    check("invalid flags remain EINVAL", r == -1 && errno == EINVAL);
    errno = 0;
    r = query(AT_FDCWD, file, 0, 0x80000000U, &sx);
    check("reserved mask remains EINVAL", r == -1 && errno == EINVAL);
    errno = 0;
    r = query(dir, "file", 0x40000000, STATX_BASIC_STATS, &sx);
    check("directory-relative invalid flags remain EINVAL", r == -1 && errno == EINVAL);
    errno = 0;
    r = query(-1, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx);
    check("bad descriptor remains EBADF", r == -1 && errno == EBADF);
    errno = 0;
    r = query(AT_FDCWD, missing, 0, STATX_BASIC_STATS, &sx);
    check("missing path remains ENOENT", r == -1 && errno == ENOENT);
    r = query(AT_FDCWD, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx);
    check("empty path current directory", r == 0 && S_ISDIR(sx.stx_mode) && sx.stx_uid == getuid());
    r = query(dir, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx);
    check("directory descriptor identity", r == 0 && fstat(dir, &st) == 0 && sx.stx_ino == st.st_ino && sx.stx_nlink == st.st_nlink);
    check("create emulated hard link", linkat(AT_FDCWD, file, AT_FDCWD, link, 0) == 0);
    r = query(AT_FDCWD, link, 0, STATX_BASIC_STATS, &sx);
    check("pathname hard-link count", r == 0 && sx.stx_nlink == 2);
    r = query(fd, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx);
    check("descriptor hard-link count", r == 0 && sx.stx_nlink == 2);
    check("create symlink", symlink("file", symbolic) == 0);
    r = query(AT_FDCWD, symbolic, AT_SYMLINK_NOFOLLOW, STATX_BASIC_STATS, &sx);
    check("nofollow retains symlink type", r == 0 && S_ISLNK(sx.stx_mode));
    unlink(symbolic); unlink(link); unlink(file);
    r = query(fd, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx);
    check("unlinked descriptor still succeeds", r == 0 && S_ISREG(sx.stx_mode));
    if (!no_filters && !compatibility) {
        check("seccomp EACCES remains denied", denied(EACCES, directory));
        check("seccomp ENOSYS remains denied", denied(ENOSYS, directory));
    }
    close(fd); close(dir); rmdir(directory);
    printf("PROOT_STATX_RESULTS_COMPLETE checks=%d failed=%d\n", checks, failures);
    return failures != 0;
}
