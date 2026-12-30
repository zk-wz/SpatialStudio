#define _GNU_SOURCE
#include <sys/stat.h>
#include <sys/wait.h>
#include <sys/inotify.h>
#include <stdio.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <fcntl.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "link case line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
static const char a[] = "/fixture/one", b[] = "/fixture/two", c[] = "/fixture/three";

static int fifo(void) {
    CHECK(!mkfifo(a, 0600) && !link(a, b));
    pid_t reader = fork();
    CHECK(reader >= 0);
    if (!reader) {
        int fd = open(a, O_RDONLY);
        char byte;
        _exit(fd < 0 || read(fd, &byte, 1) != 1 || byte != 'f');
    }
    pid_t writer = fork();
    CHECK(writer >= 0);
    if (!writer) {
        usleep(50000);
        if (rename(b, c)) _exit(2);
        int fd = open(c, O_WRONLY);
        _exit(fd < 0 || write(fd, "f", 1) != 1);
    }
    int pending = 2, failures = 0;
    for (int i = 0; pending && i < 300; ++i) {
        int status;
        pid_t pid = waitpid(-1, &status, WNOHANG);
        if (pid <= 0) { usleep(10000); continue; }
        if (pid == reader) reader = 0;
        if (pid == writer) writer = 0;
        if (status) ++failures;
        --pending;
    }
    if (reader) { kill(reader, SIGKILL); waitpid(reader, NULL, 0); }
    if (writer) { kill(writer, SIGKILL); waitpid(writer, NULL, 0); }
    CHECK(!pending && !failures);
    CHECK(!unlink(a) && !unlink(c));
    return 0;
}

static int read_stable(ino_t inode) {
    for (int i = 0; i < 512; ++i) {
        struct stat st;
        char byte;
        int fd = open(a, O_RDONLY | O_NOFOLLOW);
        CHECK(fd >= 0);
        CHECK(read(fd, &byte, 1) == 1 && byte == 'x' && !close(fd));
        CHECK(!lstat(a, &st));
        CHECK(S_ISREG(st.st_mode) && st.st_ino == inode && (st.st_nlink == 1 || st.st_nlink == 2));
    }
    return 0;
}

static int race(void) {
    unlink(a); unlink(b); unlink(c);
    struct stat st;
    int fd = open(a, O_CREAT | O_EXCL | O_WRONLY, 0600);
    CHECK(fd >= 0 && write(fd, "x", 1) == 1 && !fstat(fd, &st) && !close(fd));
    CHECK(link(a, "/fixture/missing-parent/child") == -1 && errno == ENOENT);
    struct stat after;
    CHECK(!stat(a, &after) && after.st_ino == st.st_ino && after.st_nlink == 1);
    pid_t readers[2];
    int gate[2];
    CHECK(!pipe(gate));
    for (int i = 0; i < 2; ++i) {
        readers[i] = fork();
        CHECK(readers[i] >= 0);
        if (!readers[i]) {
            close(gate[1]);
            char byte;
            if (read(gate[0], &byte, 1) != 1) _exit(2);
            close(gate[0]);
            _exit(read_stable(st.st_ino));
        }
    }
    close(gate[0]);
    CHECK(write(gate[1], "xx", 2) == 2);
    close(gate[1]);
    int failures = 0;
    for (int i = 0; i < 128; ++i) {
        if (link(a, b) || rename(b, c) || unlink(c)) {
            ++failures;
            break;
        }
    }
    for (int i = 0; i < 2; ++i) {
        int status;
        if (waitpid(readers[i], &status, 0) != readers[i] || status) ++failures;
    }
    struct stat last;
    CHECK(!stat(a, &last) && last.st_ino == st.st_ino && last.st_nlink == 1);
    CHECK(!failures);
    CHECK(!link(a, b));
    int old = open(b, O_RDONLY | O_NOFOLLOW);
    CHECK(old >= 0 && rename(c, b) == -1 && errno == ENOENT);
    CHECK(!stat(b, &last) && last.st_ino == st.st_ino && last.st_nlink == 2);
    int replacement = open(c, O_CREAT | O_EXCL | O_WRONLY, 0600);
    CHECK(replacement >= 0 && write(replacement, "y", 1) == 1 && !close(replacement));
    CHECK(!rename(c, b));
    char value;
    CHECK(!fstat(old, &last) && last.st_ino == st.st_ino && last.st_nlink == 1);
    CHECK(read(old, &value, 1) == 1 && value == 'x');
    replacement = open(b, O_RDONLY);
    CHECK(replacement >= 0 && read(replacement, &value, 1) == 1 && value == 'y');
    CHECK(!close(replacement) && !unlink(b) && !unlink(a));
    CHECK(!fstat(old, &last) && last.st_nlink == 0);
    CHECK(pread(old, &value, 1, 0) == 1 && value == 'x' && !close(old));
    CHECK(!fifo());
    puts("concurrent links ok");
    return 0;
}

int main(int argc, char **argv) {
    if (argc > 1 && !strcmp(argv[1], "race")) return race();
    if (argc > 1 && !strcmp(argv[1], "exec")) {
        execl(a, a, NULL);
        CHECK(errno == EACCES);
    }
    if (argc > 1 && !strcmp(argv[1], "added")) CHECK(!unlink(c));
    if (argc > 1 && !strncmp(argv[1], "drop-", 5)) {
        struct stat st;
        int before = !strcmp(argv[1], "drop-intent") || !strcmp(argv[1], "drop-ready");
        CHECK(!stat(a, &st) && st.st_nlink == (before ? 3 : 2));
        if (before) {
            int monitor = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
            CHECK(monitor >= 0 && inotify_add_watch(monitor, "/fixture", IN_DELETE | IN_MOVE) >= 0);
            CHECK(!unlink(c));
            _Alignas(struct inotify_event) char events[128];
            CHECK(read(monitor, events, sizeof events) >= (ssize_t)sizeof(struct inotify_event));
            struct inotify_event *event = (void *)events;
            CHECK(event->mask == IN_DELETE && !strcmp(event->name, "three"));
            close(monitor);
        } else if (!strcmp(argv[1], "drop-replace")) {
            int fd = open(c, O_RDONLY);
            char byte;
            CHECK(fd >= 0 && read(fd, &byte, 1) == 1 && byte == 'y' && !close(fd) && !unlink(c));
        } else CHECK(lstat(c, &st) == -1 && errno == ENOENT);
    }
    if (argc > 1 && !strncmp(argv[1], "first-", 6) && strcmp(argv[1], "first-published")) {
        struct stat before, after;
        CHECK(!lstat(a, &before) && S_ISREG(before.st_mode) && before.st_nlink == 1);
        CHECK(lstat(b, &after) == -1 && errno == ENOENT);
        CHECK(!link(a, b));
        CHECK(!stat(b, &after) && after.st_ino == before.st_ino);
    }
    if (argc > 1 && !strcmp(argv[1], "seed")) {
        unlink(a); unlink(b); unlink(c);
        int fd = open(a, O_WRONLY | O_CREAT | O_EXCL, 0600);
        CHECK(fd >= 0 && write(fd, "x", 1) == 1 && !close(fd));
        CHECK(link(a, b) == 0);
        puts("created");
        return 0;
    }
    struct stat s, t;
    CHECK(!lstat(a, &s));
    CHECK(S_ISREG(s.st_mode));
    CHECK(s.st_nlink == 2);
    CHECK(!stat(b, &t) && t.st_ino == s.st_ino && t.st_nlink == 2);
    if (argc > 1 && !strcmp(argv[1], "inspect")) {
        puts("old reader ok");
        return 0;
    }
    int fd = open(b, O_RDWR | O_NOFOLLOW);
    char ch;
    CHECK(fd >= 0 && read(fd, &ch, 1) == 1 && ch == 'x');
    CHECK(!fstat(fd, &t) && t.st_nlink == 2);
    struct statx sx;
    CHECK(!statx(fd, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx) && sx.stx_nlink == 2);
    CHECK(link(a, b) == -1 && errno == EEXIST);
    CHECK(!link(b, c));
    CHECK(!stat(c, &t) && t.st_ino == s.st_ino && t.st_nlink == 3);
    CHECK(!fstat(fd, &t) && t.st_nlink == 3);
    CHECK(!unlink(a));
    CHECK(!rename(c, a));
    CHECK(!unlink(b));
    CHECK(!stat(a, &t) && t.st_nlink == 1 && t.st_ino == s.st_ino);
    CHECK(!unlink(a));
    CHECK(pread(fd, &ch, 1, 0) == 1 && ch == 'x');
    close(fd);
    if (argc > 1 && !strcmp(argv[1], "exercise")) CHECK(!fifo());
    puts("links ok");
    return 0;
}
