/* Exercise thread/process retirement and guest ptrace exit notifications. */
#define _GNU_SOURCE
#include <sys/ptrace.h>
#include <sys/wait.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <errno.h>
static int checks, failed;
static void check(int ok, const char *label) { checks++; if (!ok) { failed++; fprintf(stderr, "FAIL %s\n", label); } }
static void *worker(void *p) { for (int i=0;i<100;i++) (void)getpid(); return p; }
static int reap(pid_t p, int *s) { pid_t r; do { r=waitpid(p,s,0); } while(r<0 && errno==EINTR); return r==p; }
int main(int argc, char **argv) {
 if(argc==2) return 17;
 for(int wave=0;wave<4;wave++) {
  pthread_t t[8]; int started=0;
  for(int i=0;i<8;i++) { if(pthread_create(&t[i],NULL,worker,(void *)1)) break; started++; }
  check(started==8,"thread creation");
  for(int i=0;i<started;i++) {void *value=NULL;check(pthread_join(t[i],&value)==0 && value==(void *)1,"thread retirement");}
 }
 for(int i=0;i<8;i++) { int s=0;pid_t p=fork();if(p==0)_exit(17);check(p>0 && reap(p,&s) && WIFEXITED(s) && WEXITSTATUS(s)==17,"fork exit"); }
 { int s=0;pid_t p=fork();if(p==0){raise(SIGKILL);_exit(1);}check(p>0 && reap(p,&s) && WIFSIGNALED(s) && WTERMSIG(s)==SIGKILL,"signal retirement"); }
 { int s=0;pid_t p=fork();if(p==0){execl(argv[0],argv[0],"child",NULL);_exit(127);}check(p>0 && reap(p,&s) && WIFEXITED(s) && WEXITSTATUS(s)==17,"exec retirement"); }
 { int s=0;pid_t p=fork();if(p==0){if(ptrace(PTRACE_TRACEME,0,0,0))_exit(77);raise(SIGSTOP);_exit(23);}
  int stopped=p>0 && reap(p,&s) && WIFSTOPPED(s);check(stopped,"guest ptrace stop");
  if(stopped){check(ptrace(PTRACE_CONT,p,0,0)==0,"guest ptrace continue");check(reap(p,&s) && WIFEXITED(s) && WEXITSTATUS(s)==23,"guest ptrace zombie retirement");}
 }
 { int s=0;check(waitpid(-1,&s,WNOHANG)==-1 && errno==ECHILD,"all children retired"); }
 printf("PROOT_TRACEE_LIFECYCLE_COMPLETE checks=%d failed=%d\n",checks,failed);return failed?1:0;
}
