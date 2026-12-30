/* Opt-in glibc interposition only; lifecycle, workers and aliases live in Rust. */
#define _GNU_SOURCE
#include "codec_device.h"
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#define NODE_NAME "video-spatialstudio-decoder"
#define NODE "/dev/" NODE_NAME
#define DIRECTORY_COUNT 16

extern void diagnostic_before_fork(void);
extern void diagnostic_after_fork(bool child);
extern int diagnostic_open(const char *, unsigned, int, __typeof__(sv4l2_create) *);
extern int diagnostic_ioctl(int, unsigned long, void *, bool, bool, __typeof__(sv4l2_ioctl) *, bool *);
extern void *diagnostic_mmap(void *, size_t, int, int, int, off_t);
extern bool diagnostic_is_media(int);
extern int diagnostic_close(int);
extern int diagnostic_in_range(unsigned, unsigned);
extern int diagnostic_dup(int, int, unsigned long);
extern int diagnostic_replace(int, int, int, bool);
extern int diagnostic_fcntl(int, int, unsigned long);
extern int diagnostic_ready(int);

struct directory {
    DIR *dir;
    bool emitted, virtual_only;
    struct dirent entry;
    struct dirent64 entry64;
};
static struct directory directories[DIRECTORY_COUNT];
static pthread_mutex_t directory_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t initialized = PTHREAD_ONCE_INIT;
static bool enabled;
static DIR *(*real_opendir)(const char *);
static struct dirent *(*real_readdir)(DIR *);
static struct dirent64 *(*real_readdir64)(DIR *);
static int (*real_closedir)(DIR *);

static void before_fork(void) {
    diagnostic_before_fork();
    pthread_mutex_lock(&directory_lock);
}
static void after_fork(void) {
    pthread_mutex_unlock(&directory_lock);
    diagnostic_after_fork(false);
}
static void child_after_fork(void) {
    pthread_mutex_unlock(&directory_lock);
    diagnostic_after_fork(true);
}
static void initialize(void) {
    const char *setting = getenv("SPATIAL_V4L2_DIAGNOSTIC");
    real_opendir = dlsym(RTLD_NEXT, "opendir");
    real_readdir = dlsym(RTLD_NEXT, "readdir");
    real_readdir64 = dlsym(RTLD_NEXT, "readdir64");
    real_closedir = dlsym(RTLD_NEXT, "closedir");
    enabled = setting && !strcmp(setting, "1") && real_opendir && real_readdir && real_closedir;
    if (enabled) fprintf(stderr, "SPATIAL_V4L2_DIAGNOSTIC enabled=1 rawSyscalls=unsupported physicalNode=0\n");
    pthread_atfork(before_fork, after_fork, child_after_fork);
}

static int reject(int code) {
    errno = code;
    return -1;
}
static int open_dispatch(int directory, const char *path, int flags, mode_t mode) {
    pthread_once(&initialized, initialize);
    if (!enabled || !path || strcmp(path, NODE)) return syscall(SYS_openat, directory, path, flags, mode);
    const char *endpoint = getenv("SPATIAL_CODEC_SOCKET"), *uid = getenv("SPATIAL_CODEC_UID");
    char *end;
    errno = 0;
    unsigned long owner = uid ? strtoul(uid, &end, 10) : 0;
    if (!endpoint || !uid || !*uid || *end || errno || owner > UINT_MAX) return reject(EINVAL);
    if ((flags & O_ACCMODE) != O_RDWR || !(flags & O_NONBLOCK) ||
        (flags & ~(O_ACCMODE | O_NONBLOCK | O_CLOEXEC | O_LARGEFILE))) return reject(EOPNOTSUPP);
    return diagnostic_open(endpoint, owner, flags, sv4l2_create);
}

#define WITH_MODE(flags) (((flags) & O_CREAT) || ((flags) & O_TMPFILE) == O_TMPFILE)
#define OPEN_BODY(directory) \
    mode_t mode = 0; \
    if (WITH_MODE(flags)) { \
        va_list args; va_start(args, flags); mode = va_arg(args, int); va_end(args); \
    } \
    return open_dispatch(directory, path, flags, mode)
int open(const char *path, int flags, ...) { OPEN_BODY(AT_FDCWD); }
int open64(const char *path, int flags, ...) { OPEN_BODY(AT_FDCWD); }
int openat(int fd, const char *path, int flags, ...) { OPEN_BODY(fd); }
int openat64(int fd, const char *path, int flags, ...) { OPEN_BODY(fd); }
int __open_2(const char *path, int flags) {
    return WITH_MODE(flags) ? reject(EINVAL) : open_dispatch(AT_FDCWD, path, flags, 0);
}
int __open64_2(const char *path, int flags) { return __open_2(path, flags); }

int spatial_ioctl_dispatch(int fd, unsigned long req, void *argument) {
    bool control = req == VIDIOC_STREAMON || req == VIDIOC_STREAMOFF || req == VIDIOC_REQBUFS ||
                   req == VIDIOC_S_FMT || req == VIDIOC_DECODER_CMD;
    bool report = false;
    int result = diagnostic_ioctl(fd, req, argument, control, req == VIDIOC_STREAMON, sv4l2_ioctl, &report);
    if (report) {
        int saved = errno;
        if ((req == VIDIOC_TRY_FMT || req == VIDIOC_S_FMT) && argument) {
            struct v4l2_format *f = argument;
            fprintf(stderr, "SPATIAL_V4L2_FORMAT request=%lu type=%u width=%u height=%u pixel=%u errno=%d\n",
                    req, f->type, f->fmt.pix_mp.width, f->fmt.pix_mp.height, f->fmt.pix_mp.pixelformat, saved);
        } else fprintf(stderr, "SPATIAL_V4L2_IOCTL request=%lu errno=%d\n", req, saved);
        errno = saved;
    }
    return result;
}
int spatial_fcntl_dispatch(int fd, int command, unsigned long argument) {
    return diagnostic_fcntl(fd, command, argument);
}
/* Preserve the ABI third register without reading an absent variadic argument. */
__asm__(".globl ioctl\n.set ioctl, spatial_ioctl_dispatch\n"
        ".globl fcntl\n.set fcntl, spatial_fcntl_dispatch\n"
        ".globl fcntl64\n.set fcntl64, spatial_fcntl_dispatch");

void *mmap(void *a, size_t n, int p, int f, int fd, off_t offset) { return diagnostic_mmap(a, n, p, f, fd, offset); }
void *mmap64(void *a, size_t n, int p, int f, int fd, off64_t offset) { return diagnostic_mmap(a, n, p, f, fd, offset); }
int close(int fd) { return diagnostic_close(fd); }
int dup(int fd) { return diagnostic_dup(fd, -1, 0); }
int dup2(int old, int next) { return diagnostic_replace(old, next, 0, false); }
int dup3(int old, int next, int flags) { return diagnostic_replace(old, next, flags, true); }
int epoll_ctl(int epfd, int operation, int fd, struct epoll_event *event) {
    if (diagnostic_is_media(fd)) return reject(EOPNOTSUPP);
    return syscall(SYS_epoll_ctl, epfd, operation, fd, event);
}
int close_range(unsigned first, unsigned last, int flags) {
#ifdef SYS_close_range
    if (first > last) return reject(EINVAL);
    if (flags) {
        if (flags != 4 && diagnostic_in_range(first, last) >= 0) return reject(EOPNOTSUPP);
    } else {
        int fd;
        while ((fd = diagnostic_in_range(first, last)) >= 0) diagnostic_close(fd);
    }
    return syscall(SYS_close_range, first, last, flags);
#else
    (void)first; (void)last; (void)flags;
    return reject(ENOSYS);
#endif
}

static int64_t millis(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}
static int raw_poll(struct pollfd *fds, nfds_t count, int ms, const sigset_t *mask) {
    struct timespec t = {.tv_sec = ms / 1000, .tv_nsec = (ms % 1000) * 1000000L};
    return syscall(SYS_ppoll, fds, count, ms < 0 ? NULL : &t, mask, 8);
}
static int dispatch_poll(struct pollfd *fds, nfds_t count, int timeout, const sigset_t *mask) {
    if (count > 4096) return reject(EINVAL);
    nfds_t i = 0;
    while (i < count && !diagnostic_is_media(fds[i].fd)) i++;
    if (i == count) return raw_poll(fds, count, timeout, mask);
    struct pollfd *ordinary = calloc(count, sizeof *ordinary);
    if (!ordinary) return -1;
    int64_t deadline = timeout < 0 ? INT64_MAX : millis() + timeout;
    for (;;) {
        int ready = 0;
        for (i = 0; i < count; i++) {
            ordinary[i] = fds[i];
            fds[i].revents = 0;
            int events = diagnostic_ready(fds[i].fd);
            if (events < 0) continue;
            ordinary[i].fd = -1;
            fds[i].revents = events & (fds[i].events | POLLERR | POLLHUP);
            if (fds[i].revents) ready++;
        }
        int64_t left = deadline - millis();
        int wait = ready || !timeout || left <= 0 ? 0 : (left < 5 ? (int)left : 5);
        if (raw_poll(ordinary, count, wait, mask) < 0) {
            int saved = errno;
            free(ordinary);
            return reject(saved);
        }
        for (i = 0; i < count; i++) if (ordinary[i].revents) {
            fds[i].revents = ordinary[i].revents;
            ready++;
        }
        if (ready || !timeout || millis() >= deadline) { free(ordinary); return ready; }
    }
}
int poll(struct pollfd *fds, nfds_t count, int timeout) { return dispatch_poll(fds, count, timeout, NULL); }
int ppoll(struct pollfd *fds, nfds_t count, const struct timespec *t, const sigset_t *mask) {
    if (t && (t->tv_sec < 0 || t->tv_nsec < 0 || t->tv_nsec >= 1000000000)) return reject(EINVAL);
    int64_t ms = t ? (t->tv_sec > INT_MAX / 1000 ? INT_MAX :
                      (int64_t)t->tv_sec * 1000 + (t->tv_nsec + 999999) / 1000000) : -1;
    return dispatch_poll(fds, count, ms > INT_MAX ? INT_MAX : (int)ms, mask);
}

DIR *opendir(const char *path) {
    pthread_once(&initialized, initialize);
    if (!real_opendir) { errno = ENOSYS; return NULL; }
    DIR *dir = real_opendir(path);
    if (!enabled || strcmp(path, "/dev")) return dir;
    bool virtual_only = !dir && errno == EACCES;
    if (virtual_only) {
        dir = real_opendir("/");
        if (dir) fprintf(stderr, "SPATIAL_V4L2_DISCOVERY hostDirectoryReadable=0 view=virtual-provider-only\n");
    }
    if (!dir) return NULL;
    pthread_mutex_lock(&directory_lock);
    for (unsigned i = 0; i < DIRECTORY_COUNT; i++) if (!directories[i].dir) {
        directories[i] = (struct directory){.dir = dir, .virtual_only = virtual_only};
        pthread_mutex_unlock(&directory_lock);
        return dir;
    }
    pthread_mutex_unlock(&directory_lock);
    real_closedir(dir);
    errno = EMFILE;
    return NULL;
}

#define READ_DIR(name, type, field) \
struct type *name(DIR *dir) { \
    pthread_once(&initialized, initialize); \
    pthread_mutex_lock(&directory_lock); \
    for (unsigned i = 0; i < DIRECTORY_COUNT; i++) if (directories[i].dir == dir) { \
        struct directory *d = &directories[i]; \
        if (!d->emitted) { \
            d->emitted = true; \
            d->field.d_reclen = sizeof d->field; \
            strcpy(d->field.d_name, NODE_NAME); \
            pthread_mutex_unlock(&directory_lock); \
            return &d->field; \
        } \
        if (d->virtual_only) { pthread_mutex_unlock(&directory_lock); return NULL; } \
    } \
    pthread_mutex_unlock(&directory_lock); \
    if (!real_##name) { errno = ENOSYS; return NULL; } \
    return real_##name(dir); \
}
READ_DIR(readdir, dirent, entry)
READ_DIR(readdir64, dirent64, entry64)

int closedir(DIR *dir) {
    pthread_once(&initialized, initialize);
    pthread_mutex_lock(&directory_lock);
    for (unsigned i = 0; i < DIRECTORY_COUNT; i++) if (directories[i].dir == dir) directories[i].dir = NULL;
    pthread_mutex_unlock(&directory_lock);
    return real_closedir ? real_closedir(dir) : reject(ENOSYS);
}
