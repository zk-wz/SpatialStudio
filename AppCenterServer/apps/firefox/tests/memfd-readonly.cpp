/* SPDX-License-Identifier: MPL-2.0 */
// Build against the patched Firefox header; no browser or GUI is created.
#include "MemfdReadOnly.h"
#include <linux/falloc.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <unistd.h>

using mozilla::ipc::shared_memory::detail::SealMemfdReadOnly;
static void check(bool ok, const char* name) {
  if (!ok) { fprintf(stderr, "FAIL %s errno=%d\n", name, errno); exit(1); }
}
static int make(unsigned flags) {
  int fd = syscall(SYS_memfd_create, "firefox-seal-test", flags);
  check(fd >= 0, "real memfd");
  check(ftruncate(fd, 4096) == 0, "size allocation");
  return fd;
}
static void denied_writes(int fd) {
  errno = 0;
  check(pwrite(fd, "x", 1, 0) == -1 && errno == EPERM, "pwrite rejected");
  check(ftruncate(fd, 2048) == -1 && errno == EPERM, "shrink rejected");
  check(ftruncate(fd, 8192) == -1 && errno == EPERM, "grow rejected");
  check(fallocate(fd, FALLOC_FL_PUNCH_HOLE | FALLOC_FL_KEEP_SIZE, 0, 4096)
            == -1 && errno == EPERM, "hole punch rejected");
  void* p = mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
  check(p == MAP_FAILED && errno == EPERM, "new shared writable map rejected");
  p = mmap(nullptr, 4096, PROT_READ, MAP_SHARED, fd, 0);
  check(p != MAP_FAILED, "read-only map permitted");
  check(mprotect(p, 4096, PROT_READ | PROT_WRITE) == -1 && errno == EACCES,
        "read-only map cannot gain write permission");
  check(static_cast<char*>(p)[0] == 'a', "trusted producer data received");
  munmap(p, 4096);
  p = mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_PRIVATE, fd, 0);
  check(p != MAP_FAILED, "private copy permitted");
  static_cast<char*>(p)[0] = 'z';
  char value = 0;
  check(pread(fd, &value, 1, 0) == 1 && value == 'a', "private copy cannot alter shared data");
  munmap(p, 4096);
}
static void roundtrip(unsigned flags) {
  // Receiver starts before the trusted producer's mapping exists.
  int sockets[2];
  check(socketpair(AF_UNIX, SOCK_SEQPACKET, 0, sockets) == 0, "socketpair");
  pid_t child = fork();
  check(child >= 0, "fork receiver");
  if (child == 0) {
    close(sockets[0]);
    char byte = 0, control[CMSG_SPACE(sizeof(int))] = {};
    iovec data{&byte, 1}; msghdr msg{};
    msg.msg_iov = &data; msg.msg_iovlen = 1;
    msg.msg_control = control; msg.msg_controllen = sizeof(control);
    check(recvmsg(sockets[1], &msg, 0) == 1, "SCM_RIGHTS receive");
    cmsghdr* c = CMSG_FIRSTHDR(&msg);
    check(c && c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS,
          "actual received descriptor");
    int fd; memcpy(&fd, CMSG_DATA(c), sizeof(fd));
    denied_writes(fd);
    int dupfd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
    check(dupfd >= 0, "receiver dup"); denied_writes(dupfd);
    close(dupfd); close(fd); close(sockets[1]); _exit(0);
  }
  close(sockets[1]);
  int fd = make(flags);
  void* p = mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
  check(p != MAP_FAILED, "trusted mutable map");
  int rofd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
  check(rofd >= 0 && SealMemfdReadOnly(fd), "mandatory write seals");
  const int required = F_SEAL_SHRINK | F_SEAL_GROW | F_SEAL_FUTURE_WRITE | F_SEAL_SEAL;
  check((fcntl(rofd, F_GET_SEALS) & required) == required, "verified seals on duplicate");
  // Existing producer maps must still implement FreezeWithMutableMapping.
  static_cast<char*>(p)[0] = 'a';
  char byte = 0, control[CMSG_SPACE(sizeof(int))] = {};
  iovec data{&byte, 1}; msghdr msg{};
  msg.msg_iov = &data; msg.msg_iovlen = 1;
  msg.msg_control = control; msg.msg_controllen = sizeof(control);
  cmsghdr* c = CMSG_FIRSTHDR(&msg);
  c->cmsg_level = SOL_SOCKET; c->cmsg_type = SCM_RIGHTS;
  c->cmsg_len = CMSG_LEN(sizeof(int)); memcpy(CMSG_DATA(c), &rofd, sizeof(rofd));
  check(sendmsg(sockets[0], &msg, 0) == 1, "SCM_RIGHTS publish after freeze");
  int status = 0;
  check(waitpid(child, &status, 0) == child && WIFEXITED(status) && WEXITSTATUS(status) == 0,
        "receiver security checks");
  munmap(p, 4096); close(rofd); close(fd); close(sockets[0]);
}
static void denied_fcntl(int operation) {
  pid_t child = fork(); check(child >= 0, "fork fault injection");
  if (child == 0) {
    int fd = make(3);
    sock_filter insns[] = {
      BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(seccomp_data, nr)),
      BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_fcntl, 0, 3),
      BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(seccomp_data, args[1])),
      BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, static_cast<unsigned>(operation), 0, 1),
      BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ERRNO | EPERM),
      BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    sock_fprog prog{static_cast<unsigned short>(sizeof(insns)/sizeof(insns[0])), insns};
    check(prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) == 0, "no new privs");
    check(prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &prog) == 0, "fault filter");
    check(!SealMemfdReadOnly(fd), "seal denial fails closed");
    _exit(0);
  }
  int status = 0;
  check(waitpid(child, &status, 0) == child && WIFEXITED(status) && WEXITSTATUS(status) == 0,
        "fault injection checks");
}
int main() {
  roundtrip(3); // CLOEXEC | ALLOW_SEALING
  roundtrip(11); // CLOEXEC | ALLOW_SEALING | NOEXEC_SEAL
  int fd = make(1); check(!SealMemfdReadOnly(fd), "unsealable memfd fails closed"); close(fd);
  denied_fcntl(F_ADD_SEALS); denied_fcntl(F_GET_SEALS);
  puts("PASS firefox memfd read-only cross-process and fail-closed contract");
}
