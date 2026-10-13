/* Real kernel interception: namespace requests must not be voided or stripped. */
#define _GNU_SOURCE
#include <errno.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <sched.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <ucontext.h>
#include <unistd.h>
#ifndef SYS_clone3
#define SYS_clone3 435
#endif
static volatile sig_atomic_t hits, valid;
static long expected_syscall, expected_flags;
static unsigned expected_cookie;
static uint64_t clone_args[11];
static void handler(int signal, siginfo_t *info, void *context) {
 ucontext_t *u=context;
#if defined(__aarch64__)
 long argument=u->uc_mcontext.regs[0];
#elif defined(__x86_64__)
 long argument=u->uc_mcontext.gregs[REG_RDI];
#else
#error Native ARM64 and x86_64 only
#endif
 hits++;
 valid=signal==SIGSYS&&info->si_code==SYS_SECCOMP&&info->si_errno==(int)expected_cookie&&info->si_syscall==expected_syscall;
 if(expected_syscall==SYS_clone3) valid=valid&&(void*)argument==(void*)clone_args&&clone_args[0]==(uint64_t)expected_flags;
 else valid=valid&&argument==expected_flags;
#if defined(__aarch64__)
 u->uc_mcontext.regs[0]=-EPERM;
#else
 u->uc_mcontext.gregs[REG_RAX]=-EPERM;
#endif
}
static int filter(long number,unsigned cookie) {
 expected_cookie=cookie;
 struct sigaction action={0};action.sa_sigaction=handler;action.sa_flags=SA_SIGINFO;sigemptyset(&action.sa_mask);
 if(sigaction(SIGSYS,&action,NULL))return 10;
 struct sock_filter code[]={BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,nr)),BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,number,0,1),BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_TRAP|cookie),BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ALLOW)};
 struct sock_fprog program={sizeof(code)/sizeof(code[0]),code};
 return prctl(PR_SET_NO_NEW_PRIVS,1,0,0,0)||prctl(PR_SET_SECCOMP,SECCOMP_MODE_FILTER,&program)?11:0;
}
static int denied(void) {
 expected_syscall=SYS_unshare;expected_flags=CLONE_NEWUSER;
 int r=filter(SYS_unshare,0);if(r)return r;
 errno=0;long value=syscall(SYS_unshare,CLONE_NEWUSER);
 return value==-1&&errno==EPERM&&hits==1&&valid?0:20;
}
static int invalid_fd(void) {
 errno=0;long value=syscall(SYS_setns,-1,CLONE_NEWUSER);
 /* Android policy may reject before fd validation; either way this cannot succeed. */
 return value==-1&&errno!=0?0:21;
}
static int tagged(long number) {
 expected_syscall=number;expected_flags=CLONE_NEWUSER;
 if(number==SYS_clone)expected_flags|=SIGCHLD;
 clone_args[0]=expected_flags;clone_args[4]=SIGCHLD;
 int r=filter(number,89);if(r)return r;
 errno=0;long value;
 if(number==SYS_clone3)value=syscall(number,clone_args,sizeof(clone_args));
 else value=syscall(number,expected_flags,0,0,0,0);
 return value==-1&&errno==EPERM&&hits==1&&valid?0:22;
}
static int tagged_unshare(void){return tagged(SYS_unshare);}
static int tagged_clone(void){return tagged(SYS_clone);}
static int tagged_clone3(void){return tagged(SYS_clone3);}
static int run(const char *name,int (*test)(void)) {
 fflush(NULL);pid_t child=fork();if(child==0)_exit(test());int status=0;
 int ok=child>0&&waitpid(child,&status,0)==child&&WIFEXITED(status)&&WEXITSTATUS(status)==0;
 printf("%s: %s (waitStatus=%d)\n",name,ok?"PASS":"FAIL",status);return !ok;
}
int main(int argc,char **argv) {
 int failed=run("setns invalid fd never succeeds",invalid_fd);
 if(argc==2&&!strcmp(argv[1],"--without-filters")) {
  puts("FILTER_CASES_UNAVAILABLE: unmediated mode refuses filter installation");
  printf("PROOT_NAMESPACE_RESULTS_COMPLETE failed=%d\n",failed);return failed?1:0;
 }
 failed+=run("unshare original flags reach client filter",tagged_unshare);
 failed+=run("clone namespace flags reach client filter",tagged_clone);
 failed+=run("clone3 caller memory retains namespace flags",tagged_clone3);
 if(argc==2&&!strcmp(argv[1],"--zero-data-guest"))failed+=run("zero-data guest namespace trap remains rejected",denied);
 printf("PROOT_NAMESPACE_RESULTS_COMPLETE failed=%d\n",failed);return failed?1:0;
}
