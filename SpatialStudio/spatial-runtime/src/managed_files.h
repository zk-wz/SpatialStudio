// Session metadata supplied by the launcher. Never infer setuid from the
// command name, a guest-writable xattr or Android file permissions.
#include <stdlib.h>
#include <sys/sysmacros.h>

struct managed_file {
    dev_t device;
    ino_t inode;
    struct timespec changed;
    unsigned setuid;
};
static struct managed_file *managed;
static size_t managed_count;
static const char *managed_arg;

void setup_managed_files(const char *arg) {
    managed_arg = arg;
    const char *p = arg + sizeof("--root-inodes=") - 1;
    size_t count = 0;
    for (const char *q = p; *q; ++q) if (*q == ';') ++count;
    if (!count) return;
    managed = calloc(count, sizeof *managed);
    if (!managed) { perror("managed files"); exit(1); }
    while (managed_count < count) {
        struct managed_file *f = &managed[managed_count];
        int used = 0;
        if (sscanf(p, "%lu,%lu,%ld,%ld,%u;%n", &f->device, &f->inode,
                   &f->changed.tv_sec, &f->changed.tv_nsec, &f->setuid, &used) != 5 || !used) break;
        p += used;
        ++managed_count;
    }
}

static const struct managed_file *managed_inode(dev_t dev, ino_t ino, long sec, long nsec) {
    for (size_t i = 0; i < managed_count; ++i) {
        const struct managed_file *f = &managed[i];
        if (f->inode == ino && f->device == dev && f->changed.tv_sec == sec &&
            f->changed.tv_nsec == nsec) return f;
    }
    return NULL;
}

static const struct managed_file *managed_stat(const struct stat *st) {
    return managed_inode(st->st_dev, st->st_ino, st->st_ctim.tv_sec, st->st_ctim.tv_nsec);
}
