#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>

// Feishu 8.4.23 calls fscanf and fclose even when the preceding fopen64 failed.
// Preserve the actual open result and let the caller reject the incomplete sample.
static _Thread_local int sample_error;
static _Thread_local int close_error;

FILE *fopen64(const char *path, const char *mode) {
    FILE *(*next_open)(const char *, const char *) = dlsym(RTLD_NEXT, "fopen64");
    FILE *stream = next_open(path, mode);
    sample_error = !stream && strcmp(path, "/proc/stat") == 0 && strcmp(mode, "r") == 0
        ? errno : 0;
    return stream;
}

// Use separate C declarations: libc marks the stream non-null and the
// compiler can otherwise optimize away the very failure path we need.
int scan_sample(FILE *, const char *, ...) __asm__("__isoc99_fscanf");
int close_sample(FILE *) __asm__("fclose");

int scan_sample(FILE *stream, const char *format, ...) {
    if (!stream && sample_error && strcmp(format, "cpu %lu %lu %lu %lu") == 0) {
        close_error = sample_error;
        sample_error = 0;
        errno = close_error;
        return EOF;
    }
    va_list args;
    va_start(args, format);
    int result = vfscanf(stream, format, args);
    va_end(args);
    return result;
}

int close_sample(FILE *stream) {
    if (!stream && close_error) {
        errno = close_error;
        close_error = 0;
        return EOF;
    }
    int (*next_close)(FILE *) = dlsym(RTLD_NEXT, "fclose");
    return next_close(stream);
}
