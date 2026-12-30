#define _GNU_SOURCE
#include <fcntl.h>
#include <errno.h>
#include <stdio.h>
#include <sys/stat.h>
#include <sys/xattr.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "mode line %d errno %d\n", __LINE__, errno); return 1; } } while (0)

int main(void) {
    const char path[] = "/fixture/mode", link[] = "/fixture/mode-link";
    unlink(path);
    unlink(link);
    int fd = open(path, O_CREAT | O_EXCL | O_WRONLY, 0600);
    CHECK(fd >= 0);
    CHECK(!fchmodat(AT_FDCWD, path, 0751, AT_SYMLINK_NOFOLLOW));
    CHECK(!symlink(path, link));
    CHECK(fchmodat(AT_FDCWD, link, 0700, AT_SYMLINK_NOFOLLOW) == -1 && errno == EOPNOTSUPP);
    struct stat st;
    CHECK(!fstat(fd, &st) && (st.st_mode & 0777) == 0751);
    CHECK(!fchownat(AT_FDCWD, path, getuid(), getgid(), AT_SYMLINK_NOFOLLOW));
    CHECK(!fchown(fd, 1000, 1000));
    CHECK(!fchownat(AT_FDCWD, path, 1000, 1000, AT_SYMLINK_NOFOLLOW));
    CHECK(!fchown(fd, getuid(), getgid()));
    CHECK(!lchown(link, getuid(), getgid()));
    CHECK(!fstat(fd, &st) && st.st_uid == getuid() && st.st_gid == getgid());
    CHECK(!truncate(link, 7) && !fstat(fd, &st) && st.st_size == 7);
    const char attr[] = "user.srt";
    char buf[64];
    CHECK(!setxattr(link, attr, "x", 1, XATTR_CREATE));
    CHECK(fgetxattr(fd, attr, buf, sizeof buf) == 1 && buf[0] == 'x');
    CHECK(getxattr(link, attr, buf, sizeof buf) == 1 && buf[0] == 'x');
    CHECK(lgetxattr(link, attr, buf, sizeof buf) < 0 && errno == ENODATA);
    CHECK(listxattr(path, NULL, 0) >= (ssize_t)sizeof attr);
    CHECK(!lremovexattr(path, attr));
    CHECK(fgetxattr(fd, attr, buf, sizeof buf) < 0 && errno == ENODATA);
    close(fd);
    CHECK(!unlink(link) && !unlink(path));
    // /tmp defaults to the user: UID 0 must come from the new inode itself.
    const char readonly[] = "/tmp/mode-readonly";
    unlink(readonly);
    mode_t mask = umask(0);
    fd = open(readonly, O_WRONLY | O_CREAT | O_EXCL, 0444);
    umask(mask);
    CHECK(fd >= 0 && !fstat(fd, &st) && (st.st_mode & 0777) == 0444);
    CHECK(st.st_uid == 0 && st.st_gid == 0 && !close(fd));
    CHECK(!stat(readonly, &st) && st.st_uid == 0 && (st.st_mode & 0777) == 0444 && !unlink(readonly));
    // Qt must choose a named temporary file before attempting to publish it.
    CHECK(open("/fixture", O_TMPFILE | O_RDWR, 0600) == -1 && errno == EOPNOTSUPP);
    fd = open("/fixture", O_TMPFILE | O_EXCL | O_RDWR, 0600);
    CHECK(fd >= 0 && !fstat(fd, &st) && !st.st_nlink && !close(fd));
    puts("metadata ok");
    return 0;
}
