#include "frame-compat.c"
#include <unistd.h>

static int (*next_execvp)(const char *, char *const []);

// Resolve before Chromium forks. The launch path must not need the loader lock.
__attribute__((constructor)) static void init_execvp(void) {
    next_execvp = dlsym(RTLD_NEXT, "execvp");
}

int execvp(const char *file, char *const argv[]) {
    const char *base = strrchr(file, '/');
    if (strcmp(base ? base + 1 : file, "feishu") != 0)
        return next_execvp(file, argv);

    int media = 0, category = 0;
    size_t n = 0;
    for (; argv[n] && strcmp(argv[n], "--") != 0; ++n) {
        if (strcmp(argv[n], "--ozone-platform") == 0 ||
            strncmp(argv[n], "--ozone-platform=", sizeof("--ozone-platform=") - 1) == 0)
            return next_execvp(file, argv);
        media |= strcmp(argv[n], "--type=mediacenter") == 0;
        category |= strcmp(argv[n], "--category=mediacenter") == 0;
    }
    if (!media || !category)
        return next_execvp(file, argv);

    // Keep vendor switches, the option terminator and positional arguments intact.
    size_t count = n;
    while (argv[count]) ++count;
    char *args[count + 2];
    memcpy(args, argv, n * sizeof(*args));
    args[n] = "--ozone-platform=wayland";
    memcpy(args + n + 1, argv + n, (count - n + 1) * sizeof(*args));
    return next_execvp(file, args);
}
