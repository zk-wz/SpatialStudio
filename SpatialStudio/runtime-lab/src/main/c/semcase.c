#define _GNU_SOURCE
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/sem.h>
#include <sys/wait.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "semaphore line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
union semun { int val; struct semid_ds *buf; unsigned short *array; };

static int waiting(int id, int cmd) {
    for (int i = 0; i < 100; ++i) {
        if (semctl(id, 0, cmd) == 1) return 1;
        usleep(5000);
    }
    return 0;
}
static int exercise(int id, key_t key, char *program) {
    CHECK(semget(key, 0, 0600) == id);
    CHECK(semget(key, 2, IPC_CREAT | IPC_EXCL | 0600) == -1 && errno == EEXIST);
    struct semid_ds info;
    CHECK(!semctl(id, 0, IPC_STAT, (union semun){.buf=&info}) && info.sem_nsems == 2);
    unsigned short values[] = {1, 0};
    CHECK(!semctl(id, 0, SETALL, (union semun){.array=values}));
    struct sembuf failed[] = {{0, -1, 0}, {1, -1, IPC_NOWAIT}};
    CHECK(semop(id, failed, 2) == -1 && errno == EAGAIN);
    CHECK(semctl(id, 0, GETVAL) == 1);
    struct sembuf ops[] = {{0, -1, 0}, {0, 0, 0}, {1, 2, 0}, {1, -1, 0}};
    CHECK(!semop(id, ops, 4));
    CHECK(!semctl(id, 0, GETALL, (union semun){.array=values}) && !values[0] && values[1] == 1);
    CHECK(semctl(id, 1, GETPID) == getpid());
    struct timespec timeout = {.tv_nsec=20000000};
    struct sembuf take = {0, -1, 0}, give = {0, 1, 0}, zero = {0, 0, 0};
    CHECK(semtimedop(id, &take, 1, &timeout) == -1 && errno == EAGAIN);
    int status;
    pid_t child = fork();
    CHECK(child >= 0);
    if (!child) { alarm(3); _exit(semop(id, &take, 1) != 0); }
    CHECK(waiting(id, GETNCNT) && !semop(id, &give, 1));
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(!semctl(id, 0, SETVAL, (union semun){.val=1}));
    child = fork();
    CHECK(child >= 0);
    if (!child) { alarm(3); _exit(semop(id, &zero, 1) != 0); }
    CHECK(waiting(id, GETZCNT) && !semop(id, &take, 1));
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(!semop(id, &give, 1));
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        take.sem_flg = SEM_UNDO;
        CHECK(!semop(id, &take, 1));
        char number[20];
        snprintf(number, sizeof number, "%d", id);
        execl(program, program, number, NULL);
        _exit(2);
    }
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(semctl(id, 0, GETVAL) == 1);
    // Leave the owner unreaped while another process needs its unit.
    int ready[2];
    CHECK(!pipe(ready));
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        close(ready[0]);
        struct sembuf batch[] = {{0, -1, SEM_UNDO}, {1, -1, SEM_UNDO}};
        CHECK(!semop(id, batch, 2));
        struct sembuf cancel[] = {{0, 1, SEM_UNDO}, {0, -1, SEM_UNDO}};
        CHECK(!semop(id, cancel, 2));
        CHECK(write(ready[1], "x", 1) == 1);
        CHECK(!semctl(id, 0, GETALL, (union semun){.array=values}) && !values[0] && !values[1]);
        _exit(!waiting(id, GETNCNT));
    }
    close(ready[1]);
    char byte;
    CHECK(read(ready[0], &byte, 1) == 1);
    close(ready[0]);
    struct timespec bound = {.tv_sec=2};
    CHECK(!semtimedop(id, &take, 1, &bound));
    CHECK(semctl(id, 1, GETVAL) == 1);
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(!semop(id, &give, 1));
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        take.sem_flg = SEM_UNDO;
        CHECK(!semop(id, &take, 1));
        CHECK(!semctl(id, 0, SETVAL, (union semun){.val=1}));
        _exit(0);
    }
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(semctl(id, 0, GETVAL) == 1);
    if (!getuid()) {
        child = fork();
        CHECK(child >= 0);
        if (!child) {
            CHECK(!setgid(1000) && !setuid(1000));
            CHECK(semctl(id, 0, GETVAL) == -1 && errno == EACCES);
            CHECK(semop(id, &take, 1) == -1 && errno == EACCES);
            CHECK(semctl(id, 0, IPC_RMID) == -1 && errno == EPERM);
            _exit(0);
        }
        CHECK(waitpid(child, &status, 0) == child && !status);
    }
    child = fork();
    CHECK(child >= 0);
    if (!child) { alarm(3); _exit(!(semop(id, &zero, 1) == -1 && errno == EIDRM)); }
    CHECK(waiting(id, GETZCNT) && !semctl(id, 0, IPC_RMID));
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(semget(key, 0, 0) == -1 && errno == ENOENT);
    return 0;
}
int main(int argc, char **argv) {
    if (argc == 2) return semctl(atoi(argv[1]), 0, GETVAL) != 0;
    alarm(10);
    key_t key = 0x53000000 | getpid();
    int id = semget(key, 2, IPC_CREAT | IPC_EXCL | 0600);
    CHECK(id >= 0);
    if (exercise(id, key, argv[0])) { semctl(id, 0, IPC_RMID); return 1; }
    id = semget(IPC_PRIVATE, 1, 0600);
    CHECK(id >= 0 && !semctl(id, 0, IPC_RMID));
    puts("semaphore ok");
    return 0;
}
