#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

static int errors;
#define EXPECT(test) do { if (!(test)) { fprintf(stderr, "path case line %d errno %d\n", __LINE__, errno); errors++; } } while (0)

static int reads_fixture(int dir, const char *name) {
    int fd = openat(dir, name, O_RDONLY);
    if (fd < 0) return 0;
    char c;
    int ok = read(fd, &c, 1) == 1 && c == 'x';
    close(fd);
    return ok;
}

static void unaligned_status(int dir) {
    unlinkat(dir, "first", 0);
    unlinkat(dir, "second", 0);
    int fd = openat(dir, "first", O_CREAT | O_EXCL | O_RDWR, 0600);
    EXPECT(fd >= 0);
    if (fd < 0) return;
    EXPECT(!linkat(dir, "first", dir, "second", 0));
    struct stat st, local;
    struct statx extended;
    _Alignas(8) unsigned char bytes[sizeof extended + 2];
    EXPECT(!fstat(fd, &st) && st.st_nlink == 2);
    memset(bytes, 0xa5, sizeof bytes);
    EXPECT(!syscall(SYS_fstat, fd, bytes + 1));
    memcpy(&local, bytes + 1, sizeof local);
    EXPECT(local.st_nlink == 2 && local.st_ino == st.st_ino && local.st_uid == st.st_uid &&
           local.st_gid == st.st_gid && bytes[0] == 0xa5 && bytes[sizeof local + 1] == 0xa5);
    memset(bytes, 0xa5, sizeof bytes);
    EXPECT(!syscall(SYS_newfstatat, dir, "second", bytes + 1, AT_SYMLINK_NOFOLLOW));
    memcpy(&local, bytes + 1, sizeof local);
    EXPECT(local.st_ino == st.st_ino && local.st_nlink == 2 && S_ISREG(local.st_mode));
    EXPECT(!syscall(SYS_statx, dir, "second", 0, STATX_BASIC_STATS, bytes + 1));
    memcpy(&extended, bytes + 1, sizeof extended);
    EXPECT(extended.stx_ino == st.st_ino && extended.stx_nlink == 2 &&
           extended.stx_uid == st.st_uid && extended.stx_gid == st.st_gid &&
           bytes[0] == 0xa5 && bytes[sizeof extended + 1] == 0xa5);
    EXPECT(!unlinkat(dir, "second", 0));
    EXPECT(!unlinkat(dir, "first", 0));
    close(fd);
}

int main(void) {
    int dir = open("/fixture", O_DIRECTORY | O_RDONLY);
    EXPECT(mkdir("/fixture/package/", 0700) == 0);
    EXPECT(rmdir("/fixture/package") == 0);
    if (dir < 0) return 1;
    unaligned_status(dir);
    const char *names[] = {"absolute", "relative", "directory", "loop", "renamed"};
    for (int i = 0; i < 5; i++) unlinkat(dir, names[i], 0);
    EXPECT(symlinkat("/fixture/file", dir, "absolute") == 0);
    EXPECT(symlinkat("absolute", dir, "relative") == 0);
    EXPECT(symlinkat("/fixture", dir, "directory") == 0);
    EXPECT(symlinkat("loop", dir, "loop") == 0);
    EXPECT(reads_fixture(AT_FDCWD, "/fixture/absolute"));
    EXPECT(reads_fixture(dir, "relative"));
    EXPECT(reads_fixture(dir, "directory/../fixture/file"));
    EXPECT(reads_fixture(dir, "../../fixture/file"));
    EXPECT(reads_fixture(AT_FDCWD, "/../../fixture/file"));
    EXPECT(fchdir(dir) == 0 && reads_fixture(AT_FDCWD, "absolute"));
    EXPECT(chdir("/") == 0);
    struct stat st;
    EXPECT(stat("/fixture/relative", &st) == 0 && S_ISREG(st.st_mode));
    EXPECT(lstat("/fixture/absolute", &st) == 0 && S_ISLNK(st.st_mode));
    EXPECT(lstat("/fixture/directory/", &st) == 0 && S_ISDIR(st.st_mode));
    EXPECT(stat("/fixture/file/../file", &st) < 0 && errno == ENOTDIR);
    EXPECT(stat("/fixture/loop", &st) < 0 && errno == ELOOP);
    EXPECT(openat(dir, "absolute", O_NOFOLLOW | O_RDONLY) < 0 && errno == ELOOP);
    char link[16];
    EXPECT(readlinkat(dir, "absolute", link, 8) == 8 && !memcmp(link, "/fixture", 8));
    EXPECT(renameat(dir, "absolute", dir, "renamed") == 0);
    EXPECT(reads_fixture(dir, "renamed"));
    for (int i = 1; i < 5; i++) EXPECT(unlinkat(dir, names[i], 0) == 0);
    int dev = open("/dev", O_DIRECTORY | O_PATH);
    struct stat shared, relative;
    EXPECT(dev >= 0 && !stat("/dev/shm", &shared));
    EXPECT(!fstatat(dev, "shm", &relative, 0) && relative.st_ino == shared.st_ino && relative.st_dev == shared.st_dev);
    EXPECT(!stat("/dev//./shm", &relative) && relative.st_ino == shared.st_ino && relative.st_dev == shared.st_dev);
    close(dev);
    int account = open("/account", O_RDONLY | O_DIRECTORY);
    EXPECT(account >= 0);
    if (account >= 0) {
        char buf[128] = {0}, fdname[64];
        EXPECT(fchdir(account) == 0 && getcwd(buf, sizeof buf) && !strcmp(buf, "/account"));
        EXPECT(reads_fixture(account, "../fixture/file"));
        unlinkat(account, "mapped", 0);
        EXPECT(!symlinkat("/fixture/file", account, "mapped"));
        EXPECT(reads_fixture(account, "mapped"));
        int tmp = openat(dir, "moving", O_WRONLY | O_CREAT | O_EXCL, 0600);
        EXPECT(tmp >= 0);
        if (tmp >= 0) {
            close(tmp);
            EXPECT(renameat(dir, "moving", account, "moved") == -1 && errno == EXDEV);
            EXPECT(!fstatat(dir, "moving", &st, 0));
            unlinkat(account, "moved", 0);
            unlinkat(dir, "moving", 0);
        }
        // The old backend can convert a successful link source into
        // a simulated hard link. Keep the shared fixture out of that test.
        tmp = openat(dir, "cross", O_WRONLY | O_CREAT | O_EXCL, 0600);
        EXPECT(tmp >= 0);
        if (tmp >= 0) {
            close(tmp);
            EXPECT(!symlinkat("/fixture/cross", account, "follow"));
            EXPECT(linkat(account, "follow", account, "alias", AT_SYMLINK_FOLLOW) == -1 && errno == EXDEV);
            unlinkat(account, "alias", 0);
            unlinkat(account, "follow", 0);
            EXPECT(linkat(dir, "cross", AT_FDCWD, "/dev/shm/alias", 0) == -1 && errno == EXDEV);
            unlink("/dev/shm/alias");
            EXPECT(!unlinkat(dir, "cross", 0));
        }
        EXPECT(!renameat(account, "mapped", account, "renamed"));
        EXPECT(reads_fixture(account, "renamed"));
        EXPECT(!unlinkat(account, "renamed", 0));
        snprintf(fdname, sizeof fdname, "/proc/self/fd/%d", account);
        EXPECT(readlink(fdname, buf, sizeof buf) == 8 && !memcmp(buf, "/account", 8));
        snprintf(fdname, sizeof fdname, "/proc/%d", getpid());
        int proc = open(fdname, O_RDONLY | O_DIRECTORY);
        EXPECT(proc >= 0);
        EXPECT(readlinkat(proc, "cwd", buf, sizeof buf) == 8 && !memcmp(buf, "/account", 8));
        close(proc);
        EXPECT(chdir("..") == 0 && getcwd(buf, sizeof buf) && !strcmp(buf, "/"));
        close(account);
    }
    close(dir);
    if (errors) return 2;
    puts("paths ok");
    return 0;
}
