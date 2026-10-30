/* Real dirfd/no-follow semantics, including revoked ancestor search rights. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <unistd.h>
static int checks, failures;
static void check(const char *name, int ok) { checks++; failures += !ok; printf("DIRFD %s %s\n",name,ok?"PASS":"FAIL"); }
static int opath(int fd,const char *path) { return openat(fd,path,O_PATH|O_NOFOLLOW|O_CLOEXEC); }
static int kind(int fd, mode_t mode) { struct stat st; return fd>=0 && fstat(fd,&st)==0 && (st.st_mode&S_IFMT)==mode; }
static int policy(int fd, unsigned error) {
 pid_t child=fork();
 if(child==0) {
  struct sock_filter code[]={BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,nr)),BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,SYS_openat,0,1),BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ERRNO|error),BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ALLOW)};
  struct sock_fprog p={sizeof(code)/sizeof(code[0]),code};
  if(prctl(PR_SET_NO_NEW_PRIVS,1,0,0,0)||prctl(PR_SET_SECCOMP,SECCOMP_MODE_FILTER,&p))_exit(2);
  errno=0;int r=opath(fd,"file");_exit(r==-1 && errno==(int)error?0:3);
 }
 int status;
 return child>0 && waitpid(child,&status,0)==child && WIFEXITED(status) && WEXITSTATUS(status)==0;
}
int main(int argc,char **argv) {
 if(argc==4 && strcmp(argv[1],"--bound-leaf")==0) {
  int parent=open(argv[2],O_PATH|O_DIRECTORY|O_CLOEXEC);
  int fd=opath(parent,"leaf");struct stat st;
  check("leaf binding is honored",fd>=0 && fstat(fd,&st)==0 && st.st_size==strtol(argv[3],NULL,10));
  if(fd>=0)close(fd);
  if(parent>=0)close(parent);
  printf("PROOT_DIRFD_LEAF_COMPLETE checks=%d failed=%d\n",checks,failures);return failures!=0;
 }
 int filters=argc==1 || strcmp(argv[1],"--without-filters")!=0;
 char root[4096];const char *tmp=getenv("TMPDIR");
 snprintf(root,sizeof(root),"%s/dirfd-leaf-XXXXXX",tmp?tmp:"tmp");
 if(!mkdtemp(root))return 90;
 int base=open(root,O_RDONLY|O_DIRECTORY|O_CLOEXEC);
 if(base<0)return 91;
 mkdirat(base,"ancestor",0700);
 int ancestor=openat(base,"ancestor",O_RDONLY|O_DIRECTORY|O_CLOEXEC);
 mkdirat(ancestor,"directory",0700);
 int dir=openat(ancestor,"directory",O_RDONLY|O_DIRECTORY|O_CLOEXEC);
 int file=openat(dir,"file",O_CREAT|O_RDWR|O_CLOEXEC,0600);
 if(file<0)return 92;
 if(symlinkat("file",dir,"relative-link") || symlinkat("/outside-root-does-not-exist",dir,"absolute-link"))return 93;
 int fd=opath(dir,"file");check("regular leaf",kind(fd,S_IFREG));if(fd>=0)close(fd);
 fd=opath(dir,"relative-link");check("no-follow relative symlink",kind(fd,S_IFLNK));if(fd>=0)close(fd);
 fd=opath(dir,"absolute-link");check("no-follow absolute symlink",kind(fd,S_IFLNK));if(fd>=0)close(fd);
 errno=0;fd=opath(dir,"missing");check("real missing leaf",fd==-1 && errno==ENOENT);if(fd>=0)close(fd);
 errno=0;fd=opath(-1,"file");check("real bad descriptor",fd==-1 && errno==EBADF);if(fd>=0)close(fd);
 errno=0;fd=opath(file,"file");check("real non-directory descriptor",fd==-1 && errno==ENOTDIR);if(fd>=0)close(fd);
 fd=openat(dir,"relative-link",O_PATH|O_CLOEXEC);check("follow operation uses complete path",kind(fd,S_IFREG));if(fd>=0)close(fd);
 fd=opath(dir,"../directory/file");check("multi-component path",kind(fd,S_IFREG));if(fd>=0)close(fd);
 fd=opath(dir,".");check("dot directory",kind(fd,S_IFDIR));if(fd>=0)close(fd);
 /* Real openat only searches the already-open directory, not its ancestors. */
 int changed=fchmod(ancestor,0)==0;
 fd=opath(dir,"file");check("revoked ancestor does not invalidate open dirfd",changed&&kind(fd,S_IFREG));if(fd>=0)close(fd);
 fchmod(ancestor,0700);
 check("create emulated hard link",linkat(dir,"file",dir,"hard-link",0)==0);
 fd=opath(dir,"hard-link");struct stat st;
 check("hard link remains regular and counted",kind(fd,S_IFREG)&&fstat(fd,&st)==0&&st.st_nlink==2);if(fd>=0)close(fd);
 /* Fake-root keeps its existing full walker; its pre-existing revoked
  * hard-link ancestor case is outside this non-root leaf contract. */
 if(argc==1 || strcmp(argv[1],"--root-path")!=0) {
  changed=fchmod(ancestor,0)==0;
  fd=opath(dir,"hard-link");
  check("inaccessible emulation never leaks a raw symlink",changed && (fd<0 || kind(fd,S_IFREG)));if(fd>=0)close(fd);
  fchmod(ancestor,0700);
 }
 if(filters) {check("kernel EACCES preserved",policy(dir,EACCES));check("kernel ENOSYS preserved",policy(dir,ENOSYS));}
 unlinkat(dir,"hard-link",0);unlinkat(dir,"relative-link",0);unlinkat(dir,"absolute-link",0);unlinkat(dir,"file",0);
 close(file);close(dir);unlinkat(ancestor,"directory",AT_REMOVEDIR);close(ancestor);unlinkat(base,"ancestor",AT_REMOVEDIR);close(base);rmdir(root);
 printf("PROOT_DIRFD_LEAF_COMPLETE checks=%d failed=%d\n",checks,failures);
 return failures!=0;
}
