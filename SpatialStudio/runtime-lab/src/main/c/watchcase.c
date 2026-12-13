#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/inotify.h>
#include <unistd.h>

// Simulate an editor saving a new file via a temporary sibling and rename.
int main(void) {
    const char *tmp = "/fixture/save.tmp", *dst = "/fixture/save.txt";
    unlink(tmp);
    unlink(dst);
    int fd = inotify_init1(IN_CLOEXEC | IN_NONBLOCK);
    if (fd < 0) { perror("init"); return 1; }
    int wd = inotify_add_watch(fd, "/fixture", IN_CREATE | IN_CLOSE_WRITE | IN_MOVE | IN_DELETE);
    if (wd < 0) { perror("watch"); return 2; }
    int out = open(tmp, O_CREAT | O_WRONLY | O_EXCL, 0600);
    if (out < 0 || write(out, "x", 1) != 1 || close(out) || rename(tmp, dst) || unlink(dst)) {
        perror("save");
        return 3;
    }
    const unsigned events[] = {IN_CREATE, IN_CLOSE_WRITE, IN_MOVED_FROM, IN_MOVED_TO, IN_DELETE};
    _Alignas(struct inotify_event) char buf[4096];
    ssize_t size = read(fd, buf, sizeof buf);
    unsigned index = 0, cookie = 0;
    for (ssize_t pos = 0; pos < size;) {
        const struct inotify_event *ev = (const void *)(buf + pos);
        if (index >= 5 || ev->wd != wd || ev->mask != events[index] ||
            strcmp(ev->name, index < 3 ? "save.tmp" : "save.txt")) return 4;
        if (index == 2) cookie = ev->cookie;
        if (index == 3 && (!cookie || ev->cookie != cookie)) return 5;
        pos += sizeof *ev + ev->len;
        ++index;
    }
    if (index != 5 || inotify_rm_watch(fd, wd) || close(fd)) return 6;
    puts("save events ok");
    return 0;
}
