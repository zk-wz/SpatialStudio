#define _GNU_SOURCE
#include <errno.h>
#include <stdio.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <sys/prctl.h>
#include <sys/msg.h>
#include <sys/wait.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "queue line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
struct packet { long type; int value; };
static int send_value(int id, long type, int value, int flags) {
    struct packet packet = {type, value};
    return msgsnd(id, &packet, sizeof value, flags);
}
static int receive_value(int id, long type, int flags, int expected) {
    struct packet packet;
    return msgrcv(id, &packet, sizeof packet.value, type, flags) == sizeof packet.value && packet.value == expected;
}
static volatile sig_atomic_t caught;
static void note(int sig) { caught = sig; }

static int mixed_queue(int id) {
    // Advance the head, delete from either side, compact the live window,
    // then append into a stale suffix. MSG_COPY indexes the live stream.
    for (int i = 1; i <= 8; ++i) CHECK(!send_value(id, i, i * 10, 0));
    CHECK(receive_value(id, 0, IPC_NOWAIT, 10));
    CHECK(receive_value(id, 3, IPC_NOWAIT, 30));
    CHECK(receive_value(id, 7, IPC_NOWAIT, 70));
    CHECK(receive_value(id, 2, MSG_COPY | IPC_NOWAIT, 50));
    CHECK(receive_value(id, 2, MSG_EXCEPT | IPC_NOWAIT, 40));
    CHECK(!send_value(id, 1, 90, 0));
    CHECK(receive_value(id, -8, IPC_NOWAIT, 90));
    CHECK(receive_value(id, -8, IPC_NOWAIT, 20));
    CHECK(receive_value(id, 0, IPC_NOWAIT, 50));
    CHECK(receive_value(id, 0, IPC_NOWAIT, 60));
    CHECK(receive_value(id, 0, IPC_NOWAIT, 80));
    struct packet empty = {9, 0};
    CHECK(!msgsnd(id, &empty, 0, 0));
    CHECK(!send_value(id, 5, 123, 0));
    CHECK(msgrcv(id, &empty, 0, 0, IPC_NOWAIT) == 0 && empty.type == 9);
    CHECK(receive_value(id, 0, IPC_NOWAIT, 123));
    return 0;
}

static int exercise(int id, key_t key, char *program, int session) {
    CHECK(msgget(key, IPC_CREAT | IPC_EXCL | 0600) == -1 && errno == EEXIST);
    CHECK(msgget(key, 0600) == id);
    struct packet p;
    CHECK(msgrcv(id, &p, 4, 0, IPC_NOWAIT) == -1 && errno == ENOMSG);
    CHECK(!mixed_queue(id));
    CHECK(!send_value(id, 5, 11, 0) && !send_value(id, 3, 22, 0) && !send_value(id, 5, 33, 0));
    struct msqid_ds data;
    CHECK(!msgctl(id, IPC_STAT, &data) && data.msg_qnum == 3 && data.msg_cbytes == 12);
    CHECK(receive_value(id, -5, IPC_NOWAIT, 22));
    CHECK(msgrcv(id, &p, 1, 5, IPC_NOWAIT) == -1 && errno == E2BIG);
    CHECK(receive_value(id, 5, IPC_NOWAIT, 11));
    CHECK(msgrcv(id, &p, 1, 0, IPC_NOWAIT | MSG_NOERROR) == 1 && p.type == 5);
    CHECK(!msgctl(id, IPC_STAT, &data) && data.msg_qnum == 0);
    CHECK(!send_value(id, 7, 70, 0));
    sigset_t sig, previous;
    sigemptyset(&sig);
    sigaddset(&sig, SIGUSR1);
    CHECK(!sigprocmask(SIG_BLOCK, &sig, &previous));
    if (session) CHECK(!sigismember(&previous, SIGUSR1));
    pid_t client = fork();
    CHECK(client >= 0);
    if (!client) {
        char number[24];
        snprintf(number, sizeof number, "%d", id);
        execl(program, program, "client", number, NULL);
        _exit(3);
    }
    int status;
    CHECK(waitpid(client, &status, 0) == client && !status);
    CHECK(!msgctl(id, IPC_STAT, &data) && data.msg_lrpid == client && !data.msg_qnum);
    if (!getuid()) {
        pid_t other = fork();
        CHECK(other >= 0);
        if (!other) {
            CHECK(!setgid(1000) && !setuid(1000));
            CHECK(msgctl(id, IPC_STAT, &data) == -1 && errno == EACCES);
            CHECK(send_value(id, 1, 1, IPC_NOWAIT) == -1 && errno == EACCES);
            CHECK(msgctl(id, IPC_RMID, NULL) == -1 && errno == EPERM);
            _exit(0);
        }
        CHECK(waitpid(other, &status, 0) == other && !status);
    }
    struct sigaction action = { .sa_handler = note };
    CHECK(!sigaction(SIGUSR1, &action, NULL));
    CHECK(!sigprocmask(SIG_SETMASK, &previous, NULL));
    if (!session) CHECK(!sigprocmask(SIG_UNBLOCK, &sig, NULL));
    pid_t signaler = fork();
    CHECK(signaler >= 0);
    if (!signaler) {
        usleep(40000);
        CHECK(!kill(getppid(), SIGUSR1));
        _exit(0);
    }
    CHECK(msgrcv(id, &p, 4, 0, 0) == -1 && errno == EINTR && caught == SIGUSR1);
    CHECK(waitpid(signaler, &status, 0) == signaler && !status);
    CHECK(!sigprocmask(SIG_SETMASK, &previous, NULL));
    data.msg_qbytes = 4;
    CHECK(!msgctl(id, IPC_SET, &data));
    CHECK(!send_value(id, 1, 44, IPC_NOWAIT));
    CHECK(send_value(id, 2, 55, IPC_NOWAIT) == -1 && errno == EAGAIN);
    pid_t child = fork();
    CHECK(child >= 0);
    if (!child) {
        alarm(4);
        _exit(send_value(id, 2, 55, 0) || !receive_value(id, 3, 0, 66));
    }
    usleep(40000);
    // Peeking at a full queue cannot consume the head or free sender space.
    CHECK(receive_value(id, 0, MSG_COPY | IPC_NOWAIT, 44));
    CHECK(receive_value(id, 0, MSG_COPY | IPC_NOWAIT, 44));
    CHECK(!msgctl(id, IPC_STAT, &data) && data.msg_qnum == 1 && data.msg_cbytes == 4);
    CHECK(send_value(id, 2, 55, IPC_NOWAIT) == -1 && errno == EAGAIN);
    CHECK(receive_value(id, 0, IPC_NOWAIT, 44));
    CHECK(receive_value(id, 2, 0, 55));
    CHECK(!send_value(id, 3, 66, 0));
    CHECK(waitpid(child, &status, 0) == child && !status);
    child = fork();
    CHECK(child >= 0);
    if (!child) {
        alarm(4);
        _exit(!(msgrcv(id, &p, 4, 0, 0) == -1 && errno == EIDRM));
    }
    usleep(40000);
    CHECK(!msgctl(id, IPC_RMID, NULL));
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(msgget(key, 0) == -1 && errno == ENOENT);
    return 0;
}
int main(int argc, char **argv) {
    if (argc == 3 && !strcmp(argv[1], "client")) {
        sigset_t current;
        CHECK(!sigprocmask(SIG_SETMASK, NULL, &current) && sigismember(&current, SIGUSR1));
        return !receive_value(atoi(argv[2]), 7, IPC_NOWAIT, 70);
    }
    alarm(10);
    key_t key = 0x56000000 | getpid();
    int id = msgget(key, IPC_CREAT | IPC_EXCL | 0600);
    CHECK(id >= 0);
    if (exercise(id, key, argv[0], argc == 2)) { msgctl(id, IPC_RMID, NULL); return 1; }
    id = msgget(IPC_PRIVATE, 0600);
    CHECK(id >= 0 && !msgctl(id, IPC_RMID, NULL));
    if (argc == 2 && !strcmp(argv[1], "policy")) {
        pid_t pid = fork();
        CHECK(pid >= 0);
        if (!pid) {
            struct sigaction action = { .sa_handler = note };
            CHECK(!sigaction(SIGSYS, &action, NULL));
            struct sock_filter code[] = { BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW) };
            struct sock_fprog filter = { 1, code };
            CHECK(!prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &filter));
            caught = 0;
            msgget(key, IPC_CREAT | 0600);
            _exit(caught != SIGSYS);
        }
        int status;
        CHECK(waitpid(pid, &status, 0) == pid && !status);
        CHECK(msgget(key, 0) == -1 && errno == ENOENT);
    }
    puts("queue ok");
    return 0;
}
