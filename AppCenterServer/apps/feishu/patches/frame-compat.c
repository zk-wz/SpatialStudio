#include "cpu-sample.c"

// The main process loads libframe with RTLD_DEEPBIND, which resolves stdio
// from libc before considering the package's CPU sampling adapter.
void *dlopen(const char *path, int flags) {
    void *(*next_open)(const char *, int) = dlsym(RTLD_NEXT, "dlopen");
    if (path && (flags & RTLD_DEEPBIND)) {
        const char *base = strrchr(path, '/');
        if (strcmp(base ? base + 1 : path, "libframe.so") == 0)
            flags &= ~RTLD_DEEPBIND;
    }
    return next_open(path, flags);
}
