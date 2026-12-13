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
    puts("metadata ok");
    return 0;
}
