/* Real memfd and seals: the object name must not select a fake failure. */
#define _GNU_SOURCE
#include <sys/syscall.h>
#include <linux/memfd.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <stdio.h>
int main(void) {
 const char *names[]={"spatial-audit","JITCode:spatial-audit","opcache_lock","lib/apk/exec/spatial-audit"};
 int failed=0;
 for(int i=0;i<4;i++) {
  int fd=syscall(SYS_memfd_create,names[i],MFD_CLOEXEC|MFD_ALLOW_SEALING);
  int ok=fd>=0;
  if(ok) {
   ok=ftruncate(fd,4096)==0&&fcntl(fd,F_ADD_SEALS,F_SEAL_WRITE|F_SEAL_SHRINK|F_SEAL_GROW)==0;
   int seals=fcntl(fd,F_GET_SEALS);
   ok=ok&&(seals&(F_SEAL_WRITE|F_SEAL_SHRINK|F_SEAL_GROW))==(F_SEAL_WRITE|F_SEAL_SHRINK|F_SEAL_GROW);
   errno=0;ssize_t n=pwrite(fd,"x",1,0);ok=ok&&n==-1&&errno==EPERM;
   close(fd);
  }
  printf("memfd case=%d real seals reject write: %s\n",i,ok?"PASS":"FAIL");failed+=!ok;
 }
 printf("PROOT_MEMFD_RESULTS_COMPLETE failed=%d\n",failed);return failed?1:0;
}
