#define _GNU_SOURCE
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <linux/seccomp.h>
#include <linux/filter.h>
#include <stddef.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <sched.h>
#include <unistd.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
static pid_t guest=-1, wrapper=-1, ordinary=-1;
static void cleanup(void) {
 if(wrapper>0) kill(-wrapper,SIGKILL);
 if(ordinary>0) kill(-ordinary,SIGKILL);
 if(guest>0) kill(guest,SIGKILL);
 while(waitpid(-1,0,WNOHANG)>0) {}
}
static void require(int yes,const char *msg) {
 if(!yes) { fprintf(stderr,"FAIL %s errno=%d\n",msg,errno);cleanup();exit(1); }
}
static long long now(void) { struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1000LL+t.tv_nsec/1000000; }
static int reap(pid_t p) {
 int st=0;long long end=now()+6000;
 while(now()<end) { pid_t r=waitpid(p,&st,WNOHANG);if(r>0&&(p==-1||r==p))return st;require(r==0||errno==EINTR,"wait ownership");usleep(10000); }
 require(0,"bounded wait");return 0;
}
static void touch(const char *p) { int fd=open(p,O_WRONLY|O_CREAT|O_TRUNC,0600);require(fd>=0,"marker");close(fd); }
static void waitfile(const char*p) { long long end=now()+3000;while(access(p,F_OK)&&now()<end)usleep(10000);require(access(p,F_OK)==0,"ready marker"); }
static void deny_subreaper(void) {
 struct sock_filter instructions[]={
  BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,nr)),
  BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,__NR_prctl,0,3),
  BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,args[0])),
  BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,PR_SET_CHILD_SUBREAPER,0,1),
  BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ERRNO|EPERM),
  BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ALLOW)
 };
 struct sock_fprog program={6,instructions};
 require(prctl(PR_SET_NO_NEW_PRIVS,1,0,0,0)==0,"no_new_privs");
 require(prctl(PR_SET_SECCOMP,SECCOMP_MODE_FILTER,&program)==0,"seccomp");
}
static void read_type(FILE*f,const char*type,char *line) {
 char token[64];snprintf(token,sizeof(token),"\"type\":\"%s\"",type);
 do { require(fgets(line,4096,f)!=NULL,"protocol read"); } while(!strstr(line,token));
}
static int pid_from(char*line) { char *p=strstr(line,"\"pid\":");require(p!=NULL,"pid field");int pid=atoi(p+6);require(pid>0,"positive pid");return pid; }

static void next_reply(FILE *f, char *line, const char *type, const char *field) {
 char token[64];
 snprintf(token,sizeof(token),"\"type\":\"%s\"",type);
 require(fgets(line,4096,f)!=NULL && strstr(line,token) && strstr(line,field),"ordered control reply");
}

// The runtime asks about this exact thread's kernel count and only waits 100 ms.
static void query_filters(const char *path) {
 char text[256];unsigned count=0;int found=0;
 FILE *status=fopen("/proc/thread-self/status","r");
 require(status!=NULL,"thread status");
 while(fgets(text,sizeof(text),status)) {
  if(sscanf(text,"Seccomp_filters: %u",&count)==1) { found=1;break; }
 }
 fclose(status);require(found,"kernel filter count");
 int fd=socket(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0);
 require(fd>=0,"filter socket");
 struct sockaddr_un local={.sun_family=AF_UNIX}, remote={.sun_family=AF_UNIX};
 const char prefix[]="\0srt-fc:";
 unsigned tid=(unsigned)syscall(SYS_gettid);
 memcpy(local.sun_path,prefix,sizeof(prefix)-1);
 memcpy(local.sun_path+sizeof(prefix)-1,&tid,sizeof(tid));
 require(bind(fd,(void*)&local,offsetof(struct sockaddr_un,sun_path)+sizeof(prefix)-1+sizeof(tid))==0,"filter bind");
 strcpy(remote.sun_path,path);
 require(connect(fd,(void*)&remote,sizeof(remote))==0,"filter connect");
 struct pollfd reply={.fd=fd,.events=POLLIN};
 require(poll(&reply,1,100)==1,"thread filter deadline during TERM");
 unsigned actual;
 require(read(fd,&actual,sizeof(actual))==sizeof(actual)&&actual==count,"thread filter response");
 close(fd);
}

// Synchronize with the actual signal rather than sleeping to guess when TERM was sent.
static int term_worker(const char *ready, const char *done, int with_descendant) {
 sigset_t mask;
 sigemptyset(&mask);sigaddset(&mask,SIGTERM);
 require(sigprocmask(SIG_BLOCK,&mask,NULL)==0,"block TERM");
 pid_t child=0;
 if(with_descendant) {
  child=fork();require(child>=0,"same-group descendant fork");
  if(!child) {
   FILE *pid=fopen(done,"w");require(pid!=NULL,"record descendant pid");
   fprintf(pid,"%d\n",getpid());require(fclose(pid)==0,"publish descendant pid");
  }
 }
 if(!child)touch(ready);
 int signal_number;
 require(sigwait(&mask,&signal_number)==0&&signal_number==SIGTERM,"wait for TERM");
 if(child)return 42;
 if(!with_descendant)touch(done);
 for(;;)pause();
}

static void wait_gone(pid_t pid) {
 long long end=now()+4000;
 while(kill(pid,0)==0 && now()<end)usleep(10000);
 require(kill(pid,0)==-1 && errno==ESRCH,"whole group terminated and reaped");
}

static void launch(FILE*f,const char*self,const char*ready,const char*done,int tree,int protected) {
 fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"launch-main\",\"argv\":[\"%s\",\"--worker\",\"%s\",\"%s\",\"%d\"],\"env\":{},\"protect_on_disconnect\":%s}\n",self,ready,done,tree,protected?"true":"false");
}
static int clone_writer(void *path) {usleep(1000000);touch(path);return 0;}
int main(int argc,char **argv) {
 if(argc==5&&!strcmp(argv[1],"--worker")) {
  if(atoi(argv[4])==6||atoi(argv[4])==7)return term_worker(argv[2],argv[3],atoi(argv[4])==7);
  if(atoi(argv[4])==5) {
   // A child of the protected wrapper which does not deliver SIGCHLD on exit.
   char *stack=malloc(65536);require(stack!=NULL,"clone stack");
   require(clone(clone_writer,stack+65536,CLONE_PARENT,argv[3])>0,"non-SIGCHLD clone");
   touch(argv[2]);return 0;
  }
  if(atoi(argv[4])&&atoi(argv[4])!=4) {
   pid_t p=fork();require(p>=0,"descendant fork");
   if(!p) { require(setsid()>0,"detached descendant");usleep(1000000);touch(argv[3]);return 0; }
   touch(argv[2]);
   if(atoi(argv[4])==2)return 42;
   if(atoi(argv[4])==3)raise(SIGTERM);
   return 0;
  }
  touch(argv[2]);usleep(atoi(argv[4])==4?2000000:1000000);touch(argv[3]);return 0;
 }
 require(argc==4,"args: guest-init self tmpdir");require(prctl(PR_SET_CHILD_SUBREAPER,1,0,0,0)==0,"test subreaper");
 for(int mode=0;mode<25;mode++) {
  char sockpath[108],ready[256],done[256],otherready[256],otherdone[256];
  snprintf(sockpath,sizeof(sockpath),"%s/control.sock",argv[3]);snprintf(ready,sizeof(ready),"%s/ready",argv[3]);snprintf(done,sizeof(done),"%s/done",argv[3]);snprintf(otherready,sizeof(otherready),"%s/other-ready",argv[3]);snprintf(otherdone,sizeof(otherdone),"%s/other-done",argv[3]);
  unlink(sockpath);unlink(ready);unlink(done);unlink(otherready);unlink(otherdone);
  guest=fork();require(guest>=0,"guest fork");if(!guest) { if(mode==10)deny_subreaper();execl(argv[1],argv[1],sockpath,NULL);_exit(127); }
  waitfile(sockpath);int fd=socket(AF_UNIX,SOCK_STREAM,0);require(fd>=0,"socket");struct sockaddr_un a={.sun_family=AF_UNIX};strcpy(a.sun_path,sockpath);require(connect(fd,(void*)&a,sizeof(a))==0,"connect");
  struct timeval tv={.tv_sec=6};setsockopt(fd,SOL_SOCKET,SO_RCVTIMEO,&tv,sizeof(tv));FILE*f=fdopen(fd,"r+");require(f!=NULL,"fdopen");setbuf(f,NULL);char line[4096];read_type(f,"hello",line);require(strstr(line,"\"v\":7")!=NULL,"v7 hello");fprintf(f,"{\"v\":7,\"type\":\"ack\"}\n");
  long long start=now();
  if(mode==23||mode==24) {
   char oversized[65537+64];
   memset(oversized,' ',65537);
   const char *rest=mode==23?"":"\n{\"v\":7,\"type\":\"shutdown\"}\n";
   strcpy(oversized+65537,rest);
   size_t bytes=65537+strlen(rest);
   require(fwrite(oversized,1,bytes,f)==bytes,"overlong frame write");
   next_reply(f,line,"err","\"code\":4009");
   require(fgets(line,sizeof(line),f)==NULL && feof(f),"overlong frame closes control");
   fclose(f);
  } else if(mode>=20) {
   launch(f,argv[2],ready,done,mode==21?7:6,0);
   next_reply(f,line,"started","\"id\":\"launch-main\"");
   wrapper=pid_from(line);waitfile(ready);
   pid_t descendant=-1;
   if(mode==21) {
    FILE *pid=fopen(done,"r");
    require(pid&&fscanf(pid,"%d",&descendant)==1&&descendant>0,"read descendant pid");
    fclose(pid);
    require(getpgid(descendant)==wrapper,"descendant belongs to launch group");
   }
   long long sent=now();
   if(mode==22)fprintf(f,"{\"v\":7,\"type\":\"shutdown\"}\n");
   else fprintf(f,"{\"v\":7,\"type\":\"kill\",\"id\":\"launch-main\"}\n");
   if(mode==21) {
    next_reply(f,line,"exit","\"id\":\"launch-main\"");
    require(pid_from(line)==wrapper&&strstr(line,"\"exit_code\":42")&&strstr(line,"\"tree_exited\":false"),"root status retained before descendant exit");
    require(kill(descendant,0)==0,"same-group descendant still in grace");
   } else waitfile(done);
   query_filters(sockpath);
   if(mode==22) {
    int gs=reap(guest);guest=-1;
    require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"shutdown completed");
    require(fgets(line,sizeof(line),f)==NULL&&feof(f),"shutdown sends no exit");
   } else {
    fprintf(f,"{\"v\":7,\"type\":\"kill\",\"id\":\"launch-main\"}\n");
    fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"short\",\"argv\":[\"/bin/true\"],\"protect_on_disconnect\":true}\n");
    next_reply(f,line,"started","\"id\":\"short\"");
    next_reply(f,line,"exit","\"id\":\"short\"");
    require(strstr(line,"\"exit_code\":0")&&strstr(line,"\"tree_exited\":true"),"independent protected tree completes during TERM");
    require(now()-sent<1800,"no blocked control loop during TERM");
    if(mode==20) {
     next_reply(f,line,"exit","\"id\":\"launch-main\"");
     require(pid_from(line)==wrapper&&strstr(line,"\"signal\":9"),"TERM-resistant root killed");
    } else wait_gone(descendant);
    fprintf(f,"{\"v\":7,\"type\":\"kill\",\"id\":\"launch-main\"}\n{\"v\":6,\"type\":\"shutdown\"}\n");
    next_reply(f,line,"err","\"code\":4011");
   }
   require(now()-sent>=1900,"grace was not shortened");
   wait_gone(wrapper);wrapper=-1;fclose(f);
  } else if(mode>=18) {
   launch(f,argv[2],ready,done,1,0);
   read_type(f,"exit",line);
   waitfile(ready);
   if(mode==18)fprintf(f,"{\"v\":7,\"type\":\"shutdown\"}\n");
   fclose(f);
   int gs=reap(guest);guest=-1;
   require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"session exited");
   require(waitpid(-1,NULL,WNOHANG)==-1&&errno==ECHILD,"no adopted child escaped");
   require(access(done,F_OK)!=0,"detached child stopped before write");
  } else if(mode==6||mode==10) {
   if(mode==6)fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"launch-main\",\"argv\":[\"/nonexistent-provision-command\"],\"protect_on_disconnect\":true}\n");
   else launch(f,argv[2],ready,done,0,1);
   read_type(f,"exit",line);require(strstr(line,"\"exit_code\":127")&&strstr(line,"\"tree_exited\":true"),"preparation failure terminal");require(access(ready,F_OK)!=0,"failure did not execute writer");fclose(f);
  } else if(mode==8||mode==9) {
   if(mode==8) {
    fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"l\",\"argv\":[\"%s\"],\"protect_on_disconnect\":\"true\"}\n",argv[2]);
    next_reply(f,line,"err","\"code\":4009");
    next_reply(f,line,"exit","\"id\":\"l\"");
    require(strstr(line,"\"pid\":0")&&strstr(line,"\"exit_code\":127")&&strstr(line,"\"tree_exited\":true"),"invalid launch settled without a fork");
    fprintf(f,"{\"v\":6,\"type\":\"launch\",\"id\":\"l\",\"argv\":null}\n{\"v\":\"7\",\"type\":\"shutdown\"}\n{\n");
    next_reply(f,line,"err","\"code\":4011");
    next_reply(f,line,"err","\"code\":4009");
    next_reply(f,line,"err","\"code\":4009");
    fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"paired\",\"argv\":[\"/bin/true\"],\"gid\":1000}\n");
    next_reply(f,line,"err","\"code\":4009");
    next_reply(f,line,"exit","\"id\":\"paired\"");
    require(strstr(line,"\"pid\":0")&&strstr(line,"\"exit_code\":127"),"unpaired identity terminal");
    fprintf(f,"{\"v\":6,\"type\":\"shutdown\"}\n");next_reply(f,line,"err","\"code\":4011");
   }
   else fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"partial");
   fclose(f);require(access(ready,F_OK)!=0,"invalid/partial frame did not launch");
  } else {
   if(mode==7||mode==16) {
    fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"ordinary\",\"argv\":[\"%s\",\"--worker\",\"%s\",\"%s\",\"%d\"]}\n",argv[2],otherready,otherdone,mode==16?4:0);
    read_type(f,"started",line);ordinary=pid_from(line);waitfile(otherready);
   }
   int tree=mode==17?5:mode==11?2:mode==12?3:(mode==2||mode==3||mode==4||mode==15||mode==16);
   launch(f,argv[2],ready,done,tree,mode!=0);
   if(mode==13||mode==14) {
    // The writer really started, but the supervisor has not consumed Started yet.
    waitfile(ready);
    if(mode==14)fprintf(f,"{\"v\":7,\"type\":\"shutdown\"");
    fclose(f);int gs=reap(guest);guest=-1;
    require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"unconsumed Started EOF drain");
    require(access(done,F_OK)==0,"writer completes despite unconsumed/partial reply");
    require(now()-start>=700,"unconsumed Started waits for writer");
    printf("PASS lifecycle case %d (%lld ms)\n",mode,now()-start);fflush(stdout);
    unlink(sockpath);unlink(ready);unlink(done);continue;
   }
   read_type(f,"started",line);wrapper=pid_from(line);waitfile(ready);
   if(mode==15||mode==16) {
    kill(wrapper,SIGKILL);read_type(f,"exit",line);
    require(strstr(line,"\"signal\":9")&&strstr(line,"\"tree_exited\":false"),"unconfirmed wrapper terminal");
    wrapper=-1;waitfile(done);
    if(mode==16) {
     require(kill(guest,0)==0&&kill(ordinary,0)==0,"live ordinary prevents early drain");
     require(access(otherdone,F_OK)!=0,"ordinary still running after orphan finishes");
    }
    // Keep the control connection open; no shutdown or forced cleanup is sent.
    int gs=reap(guest);guest=-1;
    require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"connected unknown tree drains naturally");
    if(mode==16) {require(access(otherdone,F_OK)==0,"ordinary command not killed by recovery");ordinary=-1;}
    while(fgets(line,4096,f))require(!(strstr(line,"\"id\":\"launch-main\"")&&strstr(line,"\"tree_exited\":true")),"unknown command never relabeled successful");
    fclose(f);printf("PASS lifecycle case %d (%lld ms)\n",mode,now()-start);fflush(stdout);
    unlink(sockpath);unlink(ready);unlink(done);unlink(otherready);unlink(otherdone);continue;
   }
   if(mode==0||mode==3||mode==11||mode==12||mode==17) {
    read_type(f,"exit",line);
    const char *expected=mode==11?"\"exit_code\":42":mode==12?"\"exit_code\":143":"\"exit_code\":0";
    require(strstr(line,expected)!=NULL,"root status retained after daemon exits");if(mode!=0)require(strstr(line,"\"tree_exited\":true")!=NULL,"confirmed subtree terminal");require(access(done,F_OK)==0,"exit after descendant completes");wrapper=-1;
    if(mode==3) {
     fprintf(f,"{\"v\":7,\"type\":\"launch\",\"id\":\"healthy-next\",\"argv\":[\"%s\",\"--worker\",\"%s\",\"%s\",\"0\"]}\n",argv[2],otherready,otherdone);
     read_type(f,"started",line);require(strstr(line,"\"id\":\"healthy-next\"")!=NULL,"healthy empty session accepts next command");
     read_type(f,"exit",line);require(strstr(line,"\"exit_code\":0")&&access(otherdone,F_OK)==0,"healthy session stays connected");
    }
    fclose(f);
   } else {
    if(mode==5) {
     fprintf(f,"{\"v\":7,\"type\":\"kill\",\"id\":\"launch-main\"}\n");read_type(f,"err",line);
     fprintf(f,"{\"v\":7,\"type\":\"shutdown\"}\n");read_type(f,"err",line);
    }
    if(mode==4) { kill(wrapper,SIGKILL);read_type(f,"exit",line);require(strstr(line,"\"signal\":9")&&strstr(line,"\"tree_exited\":false"),"killed wrapper unconfirmed"); }
    fclose(f);
    int gs=reap(guest);guest=-1;require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"drained guest exit");require(access(done,F_OK)==0,"EOF protected work completed");require(now()-start>=700,"guest waited for protected descendant");wrapper=-1;
    if(ordinary>0) { require(access(otherdone,F_OK)!=0,"ordinary not kept running");require(kill(ordinary,0)==-1&&errno==ESRCH,"ordinary reaped separately");ordinary=-1; }
   }
  }
  if(guest>0) { int gs=reap(guest);guest=-1;require(WIFEXITED(gs)&&WEXITSTATUS(gs)==0,"guest clean exit"); }
  while(waitpid(-1,0,WNOHANG)>0) {}
  printf("PASS lifecycle case %d (%lld ms)\n",mode,now()-start);fflush(stdout);
  unlink(sockpath);unlink(ready);unlink(done);unlink(otherready);unlink(otherdone);
 }
 puts("PASS 25 production guest-init lifecycle cases");return 0;
}
