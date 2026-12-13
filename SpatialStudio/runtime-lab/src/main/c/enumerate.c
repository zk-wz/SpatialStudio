// Public and shared-library interfaces used by the distribution's device scan.
#define _GNU_SOURCE
#include <stdio.h>
#include <dlfcn.h>
#include <errno.h>
#include <time.h>
#include <sys/resource.h>

typedef struct sd_device_enumerator Enumerator;
extern int sd_device_enumerator_new(Enumerator **);
extern int sd_device_enumerator_allow_uninitialized(Enumerator *);
extern int device_enumerator_scan_devices(Enumerator *);
extern Enumerator *sd_device_enumerator_unref(Enumerator *);

// Count real resolver results without recording names or changing arguments.
static int calls, resolved, denied, missing, other;
static int (*resolve)(int, int, const char *, unsigned, char **, int *);

int chaseat(int root, int dir, const char *path, unsigned flags, char **out, int *fd) {
    int rc = resolve(root, dir, path, flags, out, fd);
    calls++;
    if (rc >= 0) resolved++;
    else if (rc == -EACCES) denied++;
    else if (rc == -ENOENT) missing++;
    else other++;
    return rc;
}

int main(void) {
    resolve = dlsym(RTLD_NEXT, "chaseat");
    if (!resolve) return 2;
    struct timespec start, stop;
    struct rusage before, after;
    Enumerator *e = NULL;
    getrusage(RUSAGE_SELF, &before);
    clock_gettime(CLOCK_MONOTONIC, &start);
    int rc = sd_device_enumerator_new(&e);
    if (rc < 0 || sd_device_enumerator_allow_uninitialized(e) < 0) return 1;
    rc = device_enumerator_scan_devices(e);
    clock_gettime(CLOCK_MONOTONIC, &stop);
    getrusage(RUSAGE_SELF, &after);
    printf("systemd rc=%d ns=%lld switches=%ld\n", rc,
           (stop.tv_sec - start.tv_sec) * 1000000000LL + stop.tv_nsec - start.tv_nsec,
           after.ru_nvcsw - before.ru_nvcsw);
    printf("chaseat %d/%d denied=%d missing=%d other=%d\n", resolved, calls, denied, missing, other);
    sd_device_enumerator_unref(e);
    return !calls;
}
