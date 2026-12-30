#define _GNU_SOURCE
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/shm.h>
#include <sys/wait.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "shared memory line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
int main(int argc, char **argv) {
    struct shmid_ds data;
    if (argc == 2) {
        CHECK(!shmctl(atoi(argv[1]), IPC_STAT, &data) && data.shm_nattch == 1);
        return 0;
    }
    key_t key = 0x61000000 | getpid();
    int id = shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    CHECK(id >= 0);
    CHECK(shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600) == -1 && errno == EEXIST);
    CHECK(shmget(key, 8192, 0600) == -1 && errno == EINVAL);
    CHECK(shmget(key, 0, 0600) == id);
    CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_segsz == 4096);
    pid_t child = fork();
    CHECK(child >= 0);
    if (!child) {
        CHECK(!setgid(1000) && !setuid(1000));
        CHECK(shmat(id, NULL, SHM_RDONLY) == (void *)-1 && errno == EACCES);
        CHECK(shmctl(id, IPC_RMID, NULL) == -1 && errno == EPERM);
        _exit(0);
    }
    int denied;
    CHECK(waitpid(child, &denied, 0) == child && !denied);
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        int *p = shmat(id, NULL, 0);
        CHECK(p != (void *)-1 && !*p);
        *p = 42;
        CHECK(!shmdt(p));
        _exit(0);
    }
    int status;
    CHECK(waitpid(child, &status, 0) == child && !status);
    int *p = shmat(id, NULL, SHM_RDONLY);
    CHECK(p != (void *)-1 && *p == 42);
    CHECK(!shmctl(id, IPC_RMID, NULL) && *p == 42);
    CHECK(shmget(key, 0, 0600) == -1 && errno == ENOENT);
    CHECK(!shmctl(id, IPC_STAT, &data) && (data.shm_perm.mode & SHM_DEST) && data.shm_nattch == 1);
    int *second = shmat(id, NULL, SHM_RDONLY), *third = shmat(id, NULL, 0);
    CHECK(second != (void *)-1 && third != (void *)-1 && *second == 42 && *third == 42);
    CHECK(!shmdt(second));
    second = shmat(id, NULL, SHM_RDONLY);
    CHECK(second != (void *)-1 && !shmctl(id, IPC_STAT, &data) && data.shm_nattch == 3);
    CHECK(!shmdt(third) && !shmdt(second));
    CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_nattch == 1);
    int replacement = shmget(key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    CHECK(replacement >= 0 && replacement != id);
    CHECK(!shmctl(replacement, IPC_RMID, NULL));
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        CHECK(!shmdt(p));
        int *q = shmat(id, NULL, 0);
        CHECK(q != (void *)-1 && *q == 42);
        CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_nattch == 2);
        *q = 53;
        _exit(0);
    }
    CHECK(waitpid(child, &status, 0) == child && !status && *p == 53);
    CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_nattch == 1);
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        CHECK(!shmdt(p));
        CHECK(shmat(id, NULL, SHM_RDONLY) != (void *)-1);
        CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_nattch == 2);
        char number[16];
        snprintf(number, sizeof number, "%d", id);
        execl(argv[0], argv[0], number, NULL);
        _exit(2);
    }
    CHECK(waitpid(child, &status, 0) == child && !status);
    int fds[2];
    CHECK(!pipe(fds));
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        char token;
        close(fds[1]);
        CHECK(read(fds[0], &token, 1) == 1 && *p == 53);
        CHECK(!shmctl(id, IPC_STAT, &data) && data.shm_nattch == 1);
        _exit(0);
    }
    close(fds[0]);
    CHECK(!shmdt(p));
    CHECK(write(fds[1], "x", 1) == 1);
    close(fds[1]);
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(shmat(id, NULL, SHM_RDONLY) == (void *)-1 && errno == EINVAL);
    CHECK(shmctl(id, IPC_STAT, &data) == -1 && errno == EINVAL);
    id = shmget(IPC_PRIVATE, 4096, 0600);
    CHECK(id >= 0 && !shmctl(id, IPC_RMID, NULL));
    puts("shared memory ok");
    return 0;
}
