#define main package_service_entry
#include "package-service.c"
#undef main
#include <assert.h>
static const char *valid="%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%DESC%\nNormal\n\n%FUTURE_KEY%\nvalue\n\n";
static char base[4096],desc[4096];static int cases;
static void write_desc(const char *body) {FILE*f=fopen(desc,"w");assert(f&&fputs(body,f)>=0&&!fclose(f));}
static void rpc(int expected) {
 int fds[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fds));
 handle_line(fds[0],"{\"v\":5,\"id\":\"integrity\",\"op\":\"list_installed\",\"offset\":0}");
 char reply_body[MAX_LINE];ssize_t n=recv(fds[1],reply_body,sizeof(reply_body)-1,MSG_DONTWAIT);assert(n>0);reply_body[n]=0;
 if(expected)assert(strstr(reply_body,"\"ok\":true"));else assert(strstr(reply_body,"\"errorCode\":7007"));
 close(fds[0]);close(fds[1]);assert(access(alpm_option_get_lockfile(handle),F_OK)!=0);cases++;
}
int main(int argc,char**argv){
 assert(argc==3);alpm_errno_t error;handle=alpm_initialize(argv[1],argv[2],&error);assert(handle);
 snprintf(base,sizeof(base),"%slocal/sample-1.0-1",argv[2]);snprintf(desc,sizeof(desc),"%s/desc",base);
 assert(!database_state_take(argv[2],&observed_database));
 /* Startup already corrupt; then restore and revalidate. */
 write_desc("");database_state_free(&observed_database);assert(!database_state_take(argv[2],&observed_database));rpc(0);
 write_desc(valid);rpc(1);assert(local_integrity_verified);
 const char*bad[]={"","%NAME%\nother\n\n%VERSION%\n1.0-1\n\n","%NAME%\nsample\n\n%VERSION%\n2.0-1\n\n","%DESC%\n", "%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%NAME%\nsample\n\n"};
 for(size_t i=0;i<sizeof(bad)/sizeof(bad[0]);i++){write_desc(bad[i]);rpc(0);write_desc(valid);rpc(1);}
 assert(!unlink(desc));rpc(0);write_desc(valid);rpc(1);
 assert(!unlink(desc)&&!mkdir(desc,0700));rpc(0);assert(!rmdir(desc));write_desc(valid);rpc(1);
 assert(!unlink(desc)&&!mkfifo(desc,0600));rpc(0);assert(!unlink(desc));write_desc(valid);rpc(1);
 char path[4096];snprintf(path,sizeof(path),"%slocal/invalid-entry",argv[2]);assert(!mkdir(path,0700));rpc(0);assert(!rmdir(path));rpc(1);
 char duplicate[4096];snprintf(duplicate,sizeof(duplicate),"%slocal/sample-2.0-1",argv[2]);assert(!mkdir(duplicate,0700));
 char original[4096];strcpy(original,desc);snprintf(desc,sizeof(desc),"%s/desc",duplicate);
 write_desc("%NAME%\nsample\n\n%VERSION%\n2.0-1\n\n");rpc(0);assert(!unlink(desc)&&!rmdir(duplicate));strcpy(desc,original);rpc(1);
 write_desc("%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n");rpc(1);
 /* A known terminal remains readable; metadata restoration must not remove it. */
 phase=PHASE_COMPLETED;strcpy(plan_tx,"known-terminal");write_desc("");rpc(0);assert(phase==PHASE_COMPLETED&&!strcmp(plan_tx,"known-terminal"));write_desc(valid);rpc(1);assert(phase==PHASE_COMPLETED);
 char target[4096];snprintf(target,sizeof(target),"%s/desc-target",base);
 FILE *f=fopen(target,"w");assert(f&&fputs(valid,f)>=0&&!fclose(f));
 assert(!unlink(desc)&&!symlink("desc-target",desc));rpc(0);assert(!unlink(desc)&&!unlink(target));write_desc(valid);rpc(1);
 phase=PHASE_AWAITING;strcpy(plan_tx,"stale-confirmation");write_desc("");rpc(0);
 assert(phase==PHASE_FAILED&&!strcmp(plan_tx,"stale-confirmation"));write_desc(valid);rpc(1);assert(phase==PHASE_FAILED);
 char swapped[4096];snprintf(swapped,sizeof(swapped),"%slocal/sample-2.0-1",argv[2]);
 assert(!rename(base,swapped));snprintf(desc,sizeof(desc),"%s/desc",swapped);
 write_desc("%NAME%\nsample\n\n%VERSION%\n2.0-1\n\n");
 assert(!alpm_trans_init(handle,0));assert(!local_database_integrity(handle));alpm_trans_release(handle);
 rpc(1); /* same count, but old cache version differs: only fresh handle may pass */
 write_desc(valid);assert(!rename(swapped,base));strcpy(desc,original);rpc(1);
 assert(!unlink(desc)&&!rmdir(base));rpc(1); /* legitimate empty local DB */
 char version_file[4096];snprintf(version_file,sizeof(version_file),"%slocal/ALPM_DB_VERSION",argv[2]);
 assert(!unlink(version_file));rpc(0);assert(access(version_file,F_OK)!=0);
 f=fopen(version_file,"w");assert(f&&fputs("9\n",f)>=0&&!fclose(f));rpc(1);
 /* Scan production writer files in the host DB under the real ALPM lock. */
 alpm_handle_t*host=alpm_initialize("/","/var/lib/pacman/",&error);assert(host&&!alpm_trans_init(host,0));assert(local_database_integrity(host));alpm_trans_release(host);alpm_release(host);
 database_state_free(&observed_database);alpm_release(handle);printf("local integrity: %d production RPC cases and host writer PASS\n",cases);return 0;
}
