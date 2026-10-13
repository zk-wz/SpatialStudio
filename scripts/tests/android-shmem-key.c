/* Exercise the real Android shmem shim, including an unwritable key directory. */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <sys/wait.h>
#include "shm.h"

static int check(int condition, const char *name)
{
    printf("SHMEM_KEY %s ok=%d errno=%d\n", name, condition, errno);
    return !condition;
}
int main(int argc, char **argv)
{
    if (argc != 3) return 2;
    setvbuf(stdout, NULL, _IONBF, 0);
    alarm(10);
    int failures = 0;
    key_t key = 0x5b000000 ^ getpid();
    setenv("PROOT_TMP_DIR", argv[1], 1);
    errno = 0;
    failures += check(shmget(key, 0, 0600) == -1 && errno == ENOENT, "absent-no-create");
    int id = shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    failures += check(id >= 0, "create");
    if (id >= 0) {
        failures += check(shmget(key, 0, 0600) == id, "lookup");
        errno = 0;
        failures += check(shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600) == -1 && errno == EEXIST, "exclusive");
        errno = 0;
        failures += check(shmget(key, 8192, 0600) == -1 && errno == EINVAL, "oversize");
        failures += check(shmctl(id, IPC_RMID, NULL) == 0, "remove");
        errno = 0;
        failures += check(shmget(key, 0, 0600) == -1 && errno == ENOENT, "absent-after-remove");
        int next = shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600);
        failures += check(next >= 0 && next != id, "recreate");
        if (next >= 0) failures += check(shmctl(next, IPC_RMID, NULL) == 0, "remove-recreated");
    }
    errno = 0;
    failures += check(shmget(IPC_PRIVATE, 0, 0600) == -1 && errno == EINVAL, "private-zero");
    setenv("PROOT_TMP_DIR", argv[2], 1);
    errno = 0;
    int denied = shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    failures += check(denied == -1 && (errno == EACCES || errno == EPERM || errno == EROFS), "permission-no-retry");
    printf("ANDROID_SHMEM_KEY_COMPLETE failed=%d\n", failures);
    return failures ? 1 : 0;
}
