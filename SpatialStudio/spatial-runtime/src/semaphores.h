// Session-local SysV semaphore sets. Lock only while looking up or
// changing a set. Waiters sleep on its generation outside the lock.
#include <sys/sem.h>
#include <linux/futex.h>

enum { SETS = 512, CELLS = 512, OPS = 512, MAX_VALUE = 32767, ADJUSTMENTS = 32768 };
struct sem_cell { int value, pid, decreasing, zero; };
struct sem_set {
    struct semid_ds info;
    int id;
    unsigned change;
    struct sem_cell cells[CELLS];
};
struct adjustment { int id, pid, number, value; };
struct semaphore_table {
    unsigned next, used, entries;
    struct sem_set sets[SETS];
    struct adjustment undo[ADJUSTMENTS];
};
static struct semaphore_table *semaphores;

static void sem_changed(struct sem_set *set) {
    ++set->change;
    invoke(SYS_futex, (long)&set->change, FUTEX_WAKE, INT_MAX, 0, 0);
}

static long create_set(int key, int n, int flags) {
    if (n < 0 || n > CELLS) return -EINVAL;
    if (key != IPC_PRIVATE) {
        for (unsigned i = 0; i < semaphores->used; ++i) {
            struct sem_set *s = &semaphores->sets[i];
            if (!s->id || s->info.sem_perm.__key != key) continue;
            if ((flags & IPC_CREAT) && (flags & IPC_EXCL)) return -EEXIST;
            if (n > s->info.sem_nsems) return -EINVAL;
            if (!permits(&s->info.sem_perm, (flags | flags >> 3 | flags >> 6) & 7)) return -EACCES;
            return s->id;
        }
        if (!(flags & IPC_CREAT)) return -ENOENT;
    }
    if (!n) return -EINVAL;
    for (int i = 0; i < SETS; ++i) {
        int id = semaphores->next++ % INT_MAX + 1;
        unsigned index = (id - 1) % SETS;
        struct sem_set *s = &semaphores->sets[index];
        if (s->id) continue;
        if (index >= semaphores->used) semaphores->used = index + 1;
        s->info = (struct semid_ds){
            .sem_perm = ipc_owner(key, flags),
            .sem_ctime = seconds_now(), .sem_nsems = n
        };
        for (int j = 0; j < n; ++j) s->cells[j] = (struct sem_cell){0};
        s->id = id;
        return id;
    }
    return -ENOSPC;
}

static void drop_adjustment(unsigned i) {
    semaphores->undo[i] = semaphores->undo[--semaphores->entries];
}

// A zombie has already exited, even if its parent has not called waitpid.
static int owner_exited(int pid) {
    char name[40] = "/proc/", stat[128];
    char *end = write_id(name + 6, pid) - 1;
    const char suffix[] = "/stat";
    for (size_t j = 0; j < sizeof suffix; ++j) end[j] = suffix[j];
    long fd = invoke(SYS_openat, AT_FDCWD, (long)name, O_RDONLY | O_CLOEXEC, 0, 0);
    if (fd < 0) return fd == -ENOENT;
    long n = invoke(SYS_read, fd, (long)stat, sizeof stat, 0, 0);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    for (long i = n - 3; i >= 0; --i)
        if (stat[i] == ')') return stat[i+2] == 'Z' || stat[i+2] == 'X';
    return 0;
}

static int reap_adjustments(struct sem_set *s, int self) {
    int changed = 0, remaining = 0;
    for (unsigned i = 0; i < semaphores->entries;) {
        struct adjustment *e = semaphores->undo + i;
        if (e->id != s->id) { ++i; continue; }
        if (e->pid == self || !owner_exited(e->pid)) {
            ++i;
            remaining = 1;
            continue;
        }
        struct sem_cell *cell = &s->cells[e->number];
        int value = cell->value + e->value;
        cell->value = value < 0 ? 0 : value > MAX_VALUE ? MAX_VALUE : value;
        cell->pid = e->pid;
        drop_adjustment(i);
        changed = 1;
    }
    if (changed) {
        s->info.sem_otime = seconds_now();
        sem_changed(s);
    }
    return remaining;
}

static long control_set(struct sem_set *s, unsigned number, int cmd, long arg, int pid) {
    struct ipc_perm *perm = &s->info.sem_perm;
    struct semid_ds *info = (void *)arg;
    unsigned short *array = (void *)arg;
    unsigned count = s->info.sem_nsems;
    if (cmd == IPC_RMID || cmd == IPC_SET) {
        if (!can_control(perm)) return -EPERM;
    } else if (!permits(perm, cmd == SETVAL || cmd == SETALL ? 2 : 4)) return -EACCES;
    if (cmd == IPC_STAT || cmd == IPC_SET || cmd == GETALL || cmd == SETALL) {
        if (!arg) return -EFAULT;
    } else if (cmd != IPC_RMID && number >= count) return -EINVAL;
    switch (cmd) {
    case IPC_STAT: *info = s->info; return 0;
    case GETPID: return s->cells[number].pid;
    case GETVAL: return s->cells[number].value;
    case GETNCNT: return s->cells[number].decreasing;
    case GETZCNT: return s->cells[number].zero;
    case GETALL:
        for (unsigned i = 0; i < count; ++i) array[i] = s->cells[i].value;
        return 0;
    case IPC_SET:
        perm->uid = info->sem_perm.uid;
        perm->gid = info->sem_perm.gid;
        perm->mode = info->sem_perm.mode & 0777;
        break;
    case SETALL: case SETVAL: case IPC_RMID: {
        unsigned short values[CELLS];
        if (cmd == SETVAL && (unsigned)arg > MAX_VALUE) return -ERANGE;
        if (cmd == SETALL) for (unsigned i = 0; i < count; ++i)
            if ((values[i] = array[i]) > MAX_VALUE) return -ERANGE;
        for (unsigned i = 0; i < semaphores->entries;) {
            struct adjustment *e = semaphores->undo + i;
            if (e->id == s->id && (cmd != SETVAL || (unsigned)e->number == number)) drop_adjustment(i);
            else ++i;
        }
        if (cmd == IPC_RMID) s->id = 0;
        else for (unsigned i = 0; i < count; ++i) {
            if (cmd == SETVAL && i != number) continue;
            s->cells[i].value = cmd == SETVAL ? (unsigned)arg : values[i];
            s->cells[i].pid = pid;
        }
        break;
    }
    default: return -EINVAL;
    }
    s->info.sem_ctime = seconds_now();
    sem_changed(s);
    return 0;
}

// Simulate the batch in caller order, including repeated indices. No
// partial value or exit adjustment becomes visible if any step blocks.
static long apply_ops(struct sem_set *s, const struct sembuf *ops, unsigned n, int pid, int **wait) {
    int mode = 4;
    for (unsigned i = 0; i < n; ++i) {
        if (ops[i].sem_num >= s->info.sem_nsems) return -EFBIG;
        if (ops[i].sem_op) mode = 2;
    }
    if (!permits(&s->info.sem_perm, mode)) return -EACCES;
    int delta[CELLS] = {0}, undo[CELLS] = {0};
    unsigned char adjusted[CELLS] = {0};
    for (unsigned i = 0; i < n; ++i) {
        int j = ops[i].sem_num, op = ops[i].sem_op;
        struct sem_cell *cell = &s->cells[j];
        int value = cell->value + delta[j] + op;
        if (value > MAX_VALUE) return -ERANGE;
        if (value < 0 || (!op && value)) {
            if (!(ops[i].sem_flg & IPC_NOWAIT)) *wait = op ? &cell->decreasing : &cell->zero;
            return -EAGAIN;
        }
        delta[j] += op;
        if (ops[i].sem_flg & SEM_UNDO) { undo[j] -= op; adjusted[j] = 1; }
    }
    unsigned needed = 0;
    for (unsigned j = 0; j < s->info.sem_nsems; ++j) {
        if (!adjusted[j]) continue;
        unsigned i = 0;
        for (; i < semaphores->entries; ++i) {
            struct adjustment *e = semaphores->undo + i;
            if (e->id == s->id && e->pid == pid && e->number == (int)j) {
                undo[j] += e->value;
                break;
            }
        }
        if (undo[j] < -MAX_VALUE || undo[j] > MAX_VALUE) return -ERANGE;
        needed += i == semaphores->entries && undo[j];
    }
    if (semaphores->entries + needed > ADJUSTMENTS) return -ENOMEM;
    for (unsigned i = 0; i < n; ++i) {
        int j = ops[i].sem_num;
        s->cells[j].value += delta[j];
        delta[j] = 0;
        s->cells[j].pid = pid;
        if (!adjusted[j]) continue;
        adjusted[j] = 0;
        unsigned k = 0;
        for (; k < semaphores->entries; ++k) {
            struct adjustment *e = semaphores->undo + k;
            if (e->id == s->id && e->pid == pid && e->number == j) break;
        }
        if (undo[j]) {
            if (k == semaphores->entries) ++semaphores->entries;
            semaphores->undo[k] = (struct adjustment){s->id, pid, j, undo[j]};
        } else if (k < semaphores->entries) drop_adjustment(k);
    }
    s->info.sem_otime = seconds_now();
    sem_changed(s);
    return 0;
}

static __attribute__((noinline)) long semaphore_call(int nr, const unsigned long *args) {
    int id = args[0], pid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
    unsigned n = args[2];
    struct sembuf ops[OPS];
    int timed = nr == SYS_semtimedop && args[3];
    struct timespec start, limit;
    if (nr == SYS_semop || nr == SYS_semtimedop) {
        if (!n) return -EINVAL;
        if (n > OPS) return -E2BIG;
        if (!args[1]) return -EFAULT;
        for (unsigned i = 0; i < n; ++i) ops[i] = ((const struct sembuf *)args[1])[i];
        if (timed) {
            limit = *(const struct timespec *)args[3];
            if (limit.tv_sec < 0 || (unsigned long)limit.tv_nsec >= 1000000000) return -EINVAL;
            invoke(SYS_clock_gettime, CLOCK_MONOTONIC, (long)&start, 0, 0, 0);
        }
    }
    int *waiting = NULL;
    long wake = 0;
    struct sem_set *s = &semaphores->sets[((unsigned)id - 1) % SETS];
    for (;;) {
        long dir = invoke(SYS_openat, AT_FDCWD, (long)shm_dir, O_DIRECTORY | O_CLOEXEC, 0, 0);
        if (dir < 0) return dir;
        long rc = invoke(SYS_flock, dir, LOCK_EX, 0, 0, 0);
        unsigned previous = 0;
        int poll = 0;
        if (!rc && nr == SYS_semget) rc = create_set(id, args[1], args[2]);
        else if (!rc) {
            if (id <= 0 || s->id != id) rc = waiting ? -EIDRM : -EINVAL;
            else {
                if (waiting) --*waiting;
                waiting = NULL;
                if (wake) rc = wake;
                else {
                    poll = reap_adjustments(s, pid);
                    if (nr == SYS_semctl) rc = control_set(s, args[1], args[2], args[3], pid);
                    else rc = apply_ops(s, ops, n, pid, &waiting);
                    if (waiting) {
                        ++*waiting;
                        previous = s->change;
                    }
                }
            }
        }
        invoke(SYS_close, dir, 0, 0, 0, 0);
        if (!waiting || rc != -EAGAIN) return rc;
        struct timespec left;
        if (timed) {
            struct timespec now;
            invoke(SYS_clock_gettime, CLOCK_MONOTONIC, (long)&now, 0, 0, 0);
            left.tv_sec = limit.tv_sec - (now.tv_sec - start.tv_sec);
            left.tv_nsec = limit.tv_nsec - (now.tv_nsec - start.tv_nsec);
            if (left.tv_nsec < 0) { --left.tv_sec; left.tv_nsec += 1000000000; }
            if (left.tv_nsec >= 1000000000) { ++left.tv_sec; left.tv_nsec -= 1000000000; }
            if (left.tv_sec < 0) { wake = -EAGAIN; continue; }
        }
        if (poll && (!timed || left.tv_sec || left.tv_nsec > 50000000))
            left = (struct timespec){ .tv_nsec = 50000000 };
        wake = invoke(SYS_futex, (long)&s->change, FUTEX_WAIT, previous, timed || poll ? (long)&left : 0, 0);
        if (wake == -EAGAIN || wake == -ETIMEDOUT) wake = 0;
    }
}
