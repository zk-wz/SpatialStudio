/* Opt-in libc ABI experiment. Not a kernel driver or a raw-syscall interceptor. */
#define _GNU_SOURCE
#include "codec_device.h"
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/epoll.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#define NODE "/dev/video-spatialstudio-decoder"
#define ENTRY_COUNT 128
#define DEVICE_COUNT 4
struct device {
    struct sv4l2_device *codec;
    pthread_mutex_t lock;
    pthread_cond_t idle;
    int busy;
    pthread_t worker;
    pid_t owner;
    unsigned references;
    int stop, identity_reported;
    unsigned diagnostics;
    uint64_t wait_ns,pump_ns,calls,pumps;
};
struct fd_entry { int fd; struct device *device; };
struct directory { DIR *dir; int emitted, virtual_only; struct dirent entry; struct dirent64 entry64; };
static struct fd_entry entries[ENTRY_COUNT];
static struct directory directories[16];
static pthread_mutex_t registry = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t initialized = PTHREAD_ONCE_INIT;
static int enabled;
static unsigned device_count;
static DIR *(*real_opendir)(const char *);
static struct dirent *(*real_readdir)(DIR *);
static struct dirent64 *(*real_readdir64)(DIR *);
static int (*real_closedir)(DIR *);
static pthread_mutex_t fork_gate=PTHREAD_MUTEX_INITIALIZER;
static struct device *fork_devices[DEVICE_COUNT];
static unsigned fork_count;
static void before_fork(void){
    pthread_mutex_lock(&fork_gate);pthread_mutex_lock(&registry);fork_count=0;
    for(unsigned i=0;i<ENTRY_COUNT;i++)if(entries[i].device&&entries[i].device->owner==getpid()){unsigned j;for(j=0;j<fork_count;j++)if(fork_devices[j]==entries[i].device)break;if(j==fork_count&&fork_count<DEVICE_COUNT)fork_devices[fork_count++]=entries[i].device;}
    pthread_mutex_unlock(&registry);
    for(unsigned i=0;i<fork_count;i++){pthread_mutex_lock(&fork_devices[i]->lock);while(fork_devices[i]->busy)pthread_cond_wait(&fork_devices[i]->idle,&fork_devices[i]->lock);}
    pthread_mutex_lock(&registry);
}
static void after_fork(void){pthread_mutex_unlock(&registry);for(unsigned i=0;i<fork_count;i++)pthread_mutex_unlock(&fork_devices[i]->lock);pthread_mutex_unlock(&fork_gate);}
static void child_after_fork(void){for(unsigned i=0;i<fork_count;i++)sv4l2_child_detach(fork_devices[i]->codec);device_count=0;after_fork();}
static uint64_t nanos(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return (uint64_t)t.tv_sec*1000000000+t.tv_nsec;}
static void lock_device(struct device *d){uint64_t start=nanos();pthread_mutex_lock(&d->lock);d->wait_ns+=nanos()-start;d->calls++;}
static void initialize(void) {
    const char *setting = getenv("SPATIAL_V4L2_DIAGNOSTIC");
    enabled = 0;
    real_opendir = dlsym(RTLD_NEXT, "opendir");
    real_readdir = dlsym(RTLD_NEXT, "readdir");
    real_readdir64 = dlsym(RTLD_NEXT, "readdir64");
    real_closedir = dlsym(RTLD_NEXT, "closedir");
    enabled=setting&&!strcmp(setting,"1")&&real_opendir&&real_readdir&&real_closedir;
    if(enabled)fprintf(stderr,"SPATIAL_V4L2_DIAGNOSTIC enabled=1 rawSyscalls=unsupported physicalNode=0\n");
    pthread_atfork(before_fork, after_fork, child_after_fork);
}
static int raw_poll(struct pollfd *fds, nfds_t count, int ms, const sigset_t *mask) {
    struct timespec t = {.tv_sec = ms / 1000, .tv_nsec = (ms % 1000) * 1000000L};
    return syscall(SYS_ppoll, fds, count, ms < 0 ? NULL : &t, mask, 8);
}
static struct device *acquire(int fd) {
    struct device *result = NULL;
    pthread_mutex_lock(&registry);
    for (unsigned i = 0; i < ENTRY_COUNT; i++) if (entries[i].device && entries[i].fd == fd) {
        result = entries[i].device; result->references++; break;
    }
    pthread_mutex_unlock(&registry);
    return result;
}
static void release(struct device *d) {
    pthread_mutex_lock(&registry);
    int destroy = !--d->references;
    pthread_mutex_unlock(&registry);
    if (!destroy || d->owner != getpid()) return;
    pthread_mutex_lock(&registry);device_count--;pthread_mutex_unlock(&registry);
    pthread_mutex_lock(&d->lock); d->stop = 1; pthread_mutex_unlock(&d->lock);
    pthread_join(d->worker, NULL);
    fprintf(stderr,"SPATIAL_V4L2_TIMING callerWaitMs=%.3f workerMs=%.3f calls=%llu pumps=%llu\n",d->wait_ns/1e6,d->pump_ns/1e6,(unsigned long long)d->calls,(unsigned long long)d->pumps);
    sv4l2_destroy(d->codec); pthread_mutex_destroy(&d->lock);pthread_cond_destroy(&d->idle);free(d);
}
static int valid_owner(struct device *d) {
    if (d->owner == getpid()) return 1;
    errno = EOPNOTSUPP; return 0; /* Forked processes must reopen, not use vanished workers. */
}
static void unlock_io(void *context){struct device *d=context;pthread_mutex_unlock(&d->lock);}
static void lock_io(void *context){struct device *d=context;pthread_mutex_lock(&d->lock);}
static int control_request(unsigned long request){return request==VIDIOC_STREAMON||request==VIDIOC_STREAMOFF||request==VIDIOC_REQBUFS||request==VIDIOC_S_FMT||request==VIDIOC_DECODER_CMD;}
static void report_identity(struct device *d){const char *name=sv4l2_codec_name(d->codec);if(!*name){d->identity_reported=0;return;}if(!d->identity_reported){fprintf(stderr,"SPATIAL_V4L2_CODEC name=%s dispatch=libc-diagnostic\n",name);d->identity_reported=1;}}
static void *worker(void *arg) {
    struct device *d = arg;
    for (;;) {
        pthread_mutex_lock(&d->lock);
        int stop = d->stop;
        if(!stop&&sv4l2_active(d->codec)){uint64_t start=nanos();d->busy=1;sv4l2_io_yield(d->codec,unlock_io,lock_io,d);(void)sv4l2_poll(d->codec,0);sv4l2_io_yield(d->codec,NULL,NULL,NULL);d->busy=0;pthread_cond_broadcast(&d->idle);d->pump_ns+=nanos()-start;d->pumps++;report_identity(d);}
        pthread_mutex_unlock(&d->lock);
        if (stop) return NULL;
        struct timespec nap = {.tv_nsec = 1000000}; nanosleep(&nap, NULL);
    }
}
static int add_fd(int fd, struct device *d) {
    pthread_mutex_lock(&registry);
    for (unsigned i = 0; i < ENTRY_COUNT; i++) if (!entries[i].device) {
        entries[i] = (struct fd_entry){fd, d}; d->references++;
        pthread_mutex_unlock(&registry); return 0;
    }
    pthread_mutex_unlock(&registry); errno = EMFILE; return -1;
}
static int open_node_internal(int flags) {
    const char *endpoint = getenv("SPATIAL_CODEC_SOCKET"), *uid = getenv("SPATIAL_CODEC_UID");
    char *end; errno = 0;
    unsigned long owner = uid ? strtoul(uid, &end, 10) : 0;
    if (!endpoint || !uid || !*uid || *end || errno || owner > UINT_MAX) { errno = EINVAL; return -1; }
    if ((flags & O_ACCMODE) != O_RDWR || !(flags & O_NONBLOCK) || (flags & ~(O_ACCMODE|O_NONBLOCK|O_CLOEXEC|O_LARGEFILE))) { errno = EOPNOTSUPP; return -1; }
    pthread_mutex_lock(&registry);if(device_count>=DEVICE_COUNT){pthread_mutex_unlock(&registry);errno=EBUSY;return -1;}device_count++;pthread_mutex_unlock(&registry);
    struct device *d = calloc(1, sizeof *d); if (!d){pthread_mutex_lock(&registry);device_count--;pthread_mutex_unlock(&registry);return -1;}
    d->codec = sv4l2_create(endpoint, (unsigned)owner, 60);
    if (!d->codec) { free(d);pthread_mutex_lock(&registry);device_count--;pthread_mutex_unlock(&registry);return -1; }
    d->owner = getpid();pthread_mutex_init(&d->lock,NULL);pthread_cond_init(&d->idle,NULL);
    int fd = syscall(SYS_eventfd2, 0, EFD_NONBLOCK | (flags & O_CLOEXEC ? EFD_CLOEXEC : 0));
    if (fd < 0) goto failed;
    int error = pthread_create(&d->worker, NULL, worker, d);
    if (error) { syscall(SYS_close, fd); errno = error; goto failed; }
    if (add_fd(fd, d) < 0) {
        int saved = errno; pthread_mutex_lock(&d->lock); d->stop = 1; pthread_mutex_unlock(&d->lock);
        pthread_join(d->worker, NULL); syscall(SYS_close, fd); errno = saved; goto failed;
    }
    return fd;
failed: {int saved = errno;pthread_mutex_lock(&registry);device_count--;pthread_mutex_unlock(&registry);sv4l2_destroy(d->codec); pthread_mutex_destroy(&d->lock);pthread_cond_destroy(&d->idle);free(d); errno = saved; return -1;}
}
static int open_dispatch(int directory, const char *path, int flags, mode_t mode) {
    pthread_once(&initialized, initialize);
    if(enabled&&path&&!strcmp(path,NODE)){pthread_mutex_lock(&fork_gate);int result=open_node_internal(flags),saved=errno;pthread_mutex_unlock(&fork_gate);errno=saved;return result;}
    return syscall(SYS_openat, directory, path, flags, mode);
}
#define OPEN_WRAPPER(name) \
int name(const char *path, int flags, ...) { \
    mode_t mode = 0; if ((flags & O_CREAT) || (flags & O_TMPFILE) == O_TMPFILE) {va_list a; va_start(a, flags); mode = va_arg(a, int); va_end(a);} \
    return open_dispatch(AT_FDCWD, path, flags, mode); \
}
OPEN_WRAPPER(open)
OPEN_WRAPPER(open64)
#define OPENAT_WRAPPER(name) \
int name(int fd, const char *path, int flags, ...) { \
    mode_t mode = 0; if ((flags & O_CREAT) || (flags & O_TMPFILE) == O_TMPFILE) {va_list a; va_start(a, flags); mode = va_arg(a, int); va_end(a);} \
    return open_dispatch(fd, path, flags, mode); \
}
OPENAT_WRAPPER(openat)
OPENAT_WRAPPER(openat64)
int __open_2(const char *p, int f) { if ((f&O_CREAT)||(f&O_TMPFILE)==O_TMPFILE) {errno=EINVAL;return -1;} return open_dispatch(AT_FDCWD,p,f,0); }
int __open64_2(const char *p, int f) { return __open_2(p,f); }
int spatial_ioctl_dispatch(int fd, unsigned long request, void *argument) {
    struct device *d = acquire(fd); if (!d) return syscall(SYS_ioctl, fd, request, argument);
    int result = -1;
    if (valid_owner(d)) {
        lock_device(d);if(control_request(request))while(d->busy)pthread_cond_wait(&d->idle,&d->lock);result=sv4l2_ioctl(d->codec,request,argument);
        if(result<0&&errno!=EAGAIN&&d->diagnostics++<16){int saved=errno;if((request==VIDIOC_TRY_FMT||request==VIDIOC_S_FMT)&&argument){struct v4l2_format *f=argument;fprintf(stderr,"SPATIAL_V4L2_FORMAT request=%lu type=%u width=%u height=%u pixel=%u errno=%d\n",request,f->type,f->fmt.pix_mp.width,f->fmt.pix_mp.height,f->fmt.pix_mp.pixelformat,saved);}else fprintf(stderr,"SPATIAL_V4L2_IOCTL request=%lu errno=%d\n",request,saved);errno=saved;}
        if (!result && request == VIDIOC_STREAMON) report_identity(d);
        pthread_mutex_unlock(&d->lock);
    }
    int saved = errno; release(d); errno = saved; return result;
}
/* Preserve the ABI third register without reading a missing variadic argument. */
__asm__(".globl ioctl\n.set ioctl, spatial_ioctl_dispatch");
void *mmap(void *address, size_t length, int protection, int flags, int fd, off_t offset) {
    struct device *d = acquire(fd); if (!d) return (void *)syscall(SYS_mmap, address, length, protection, flags, fd, offset);
    void *result = MAP_FAILED;
    if (valid_owner(d)) {
        if (address) errno = EOPNOTSUPP;
        else { lock_device(d); result = sv4l2_mmap(d->codec,length,protection,flags,offset); pthread_mutex_unlock(&d->lock); }
    }
    int saved = errno; release(d); errno = saved; return result;
}
void *mmap64(void *a, size_t n, int p, int f, int fd, off64_t offset) { return mmap(a,n,p,f,fd,(off_t)offset); }
int close(int fd){
    struct device *held=acquire(fd);if(!held)return syscall(SYS_close,fd);
    pthread_mutex_lock(&fork_gate);struct device *removed=NULL;
    pthread_mutex_lock(&registry);for(unsigned i=0;i<ENTRY_COUNT;i++)if(entries[i].device&&entries[i].fd==fd){removed=entries[i].device;entries[i].device=NULL;break;}pthread_mutex_unlock(&registry);
    int result=syscall(SYS_close,fd),saved=errno;if(removed)release(removed);release(held);pthread_mutex_unlock(&fork_gate);errno=saved;return result;
}
int dup(int fd) {
    pthread_mutex_lock(&fork_gate);struct device *d=acquire(fd);int result=-1;
    if(!d||valid_owner(d)){
        result=syscall(SYS_dup,fd);
        if(d&&result>=0&&add_fd(result,d)<0){int saved=errno;syscall(SYS_close,result);result=-1;errno=saved;}
    }
    int saved=errno;if(d)release(d);pthread_mutex_unlock(&fork_gate);errno=saved;return result;
}
int spatial_fcntl_dispatch(int fd, int command, unsigned long argument) {
    int alias=command==F_DUPFD||command==F_DUPFD_CLOEXEC;if(alias)pthread_mutex_lock(&fork_gate);
    struct device *d=acquire(fd);
    if(d&&!valid_owner(d)){release(d);if(alias)pthread_mutex_unlock(&fork_gate);return -1;}
    if(d&&command==F_SETFL&&(!(argument&O_NONBLOCK)||(argument&~(O_NONBLOCK|O_ACCMODE|O_LARGEFILE)))){release(d);errno=EOPNOTSUPP;return -1;}
    if(d&&command!=F_DUPFD&&command!=F_DUPFD_CLOEXEC&&command!=F_GETFD&&command!=F_SETFD&&command!=F_GETFL&&command!=F_SETFL){release(d);errno=EOPNOTSUPP;return -1;}
    int result=syscall(SYS_fcntl,fd,command,argument);
    if(d&&result>=0&&(command==F_DUPFD||command==F_DUPFD_CLOEXEC)&&add_fd(result,d)<0){int saved=errno;syscall(SYS_close,result);result=-1;errno=saved;}
    int saved=errno;if(d)release(d);if(alias)pthread_mutex_unlock(&fork_gate);errno=saved;return result;
}
__asm__(".globl fcntl\n.set fcntl, spatial_fcntl_dispatch\n.globl fcntl64\n.set fcntl64, spatial_fcntl_dispatch");
/* Serialize libc alias mutation with fork and close. The kernel performs the
 * actual atomic FD replacement; publish the matching registry only on success.
 * Existing calls pin the displaced object until their own transaction ends. */
static int replace_fd(int oldfd,int newfd,int flags,int three) {
    if(three&&(oldfd==newfd||(flags&~O_CLOEXEC))){errno=EINVAL;return -1;}
    if(oldfd<0||newfd<0){errno=EBADF;return -1;}
    pthread_mutex_lock(&fork_gate);pthread_mutex_lock(&registry);
    struct device *source=NULL,*displaced=NULL;unsigned target=ENTRY_COUNT,spare=ENTRY_COUNT;
    for(unsigned i=0;i<ENTRY_COUNT;i++){
        if(entries[i].device){if(entries[i].fd==oldfd)source=entries[i].device;if(entries[i].fd==newfd)target=i;}
        else if(spare==ENTRY_COUNT)spare=i;
    }
    int result=-1,saved=0;
    if(source&&!valid_owner(source))saved=errno;
    else if(!three&&oldfd==newfd){result=syscall(SYS_fcntl,oldfd,F_GETFD)<0?-1:oldfd;saved=errno;}
    else if(source&&target==ENTRY_COUNT&&spare==ENTRY_COUNT){saved=EMFILE;}
    else {
#ifdef SYS_dup2
        result=three?syscall(SYS_dup3,oldfd,newfd,flags):syscall(SYS_dup2,oldfd,newfd);
#else
        result=syscall(SYS_dup3,oldfd,newfd,flags);
#endif
        saved=errno;
        if(result>=0){
            if(target!=ENTRY_COUNT){displaced=entries[target].device;entries[target].device=NULL;}
            if(source){if(target==ENTRY_COUNT)target=spare;entries[target]=(struct fd_entry){newfd,source};source->references++;}
        }
    }
    pthread_mutex_unlock(&registry);
    if(displaced)release(displaced);
    pthread_mutex_unlock(&fork_gate);errno=saved;return result;
}
int dup2(int oldfd,int newfd){return replace_fd(oldfd,newfd,0,0);}
int dup3(int oldfd,int newfd,int flags){return replace_fd(oldfd,newfd,flags,1);}
int epoll_ctl(int epfd,int operation,int fd,struct epoll_event *event){struct device *d=acquire(fd);if(d){release(d);errno=EOPNOTSUPP;return -1;}return syscall(SYS_epoll_ctl,epfd,operation,fd,event);}
int close_range(unsigned first,unsigned last,int flags){
#ifdef SYS_close_range
    if(first>last){errno=EINVAL;return -1;}
    if(flags){pthread_mutex_lock(&registry);int virtual=0;for(unsigned i=0;i<ENTRY_COUNT;i++)if(entries[i].device&&(unsigned)entries[i].fd>=first&&(unsigned)entries[i].fd<=last)virtual=1;pthread_mutex_unlock(&registry);if(virtual&&flags!=4){errno=EOPNOTSUPP;return -1;}return syscall(SYS_close_range,first,last,flags);}
    for(;;){int found=-1;pthread_mutex_lock(&registry);for(unsigned i=0;i<ENTRY_COUNT;i++)if(entries[i].device&&(unsigned)entries[i].fd>=first&&(unsigned)entries[i].fd<=last){found=entries[i].fd;break;}pthread_mutex_unlock(&registry);if(found<0)break;close(found);}
    return syscall(SYS_close_range,first,last,flags);
#else
    (void)first;(void)last;(void)flags;errno=ENOSYS;return -1;
#endif
}
static int64_t millis(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return (int64_t)t.tv_sec*1000+t.tv_nsec/1000000;}
static int dispatch_poll(struct pollfd *fds,nfds_t count,int timeout,const sigset_t *mask) {
    if(count>4096){errno=EINVAL;return -1;}
    int virtual=0;
    for(nfds_t i=0;i<count;i++){struct device *d=acquire(fds[i].fd);if(d){virtual=1;release(d);}}
    if(!virtual)return raw_poll(fds,count,timeout,mask);
    struct pollfd *ordinary=calloc(count?count:1,sizeof *ordinary);if(!ordinary)return -1;
    int64_t deadline=timeout<0?INT64_MAX:millis()+timeout;
    for(;;){int ready=0;
        for(nfds_t i=0;i<count;i++){
            ordinary[i]=fds[i];fds[i].revents=0;struct device *d=acquire(fds[i].fd);
            if(!d)continue;
            ordinary[i].fd=-1;
            if(!valid_owner(d))fds[i].revents=POLLERR;
            else{lock_device(d);int events=sv4l2_ready(d->codec);pthread_mutex_unlock(&d->lock);fds[i].revents=events&(fds[i].events|POLLERR|POLLHUP);}
            release(d);if(fds[i].revents)ready++;
        }
        int64_t left=deadline-millis();int wait=ready||!timeout||left<=0?0:(left<5?(int)left:5);
        int r=raw_poll(ordinary,count,wait,mask);if(r<0){int saved=errno;free(ordinary);errno=saved;return -1;}
        for(nfds_t i=0;i<count;i++)if(ordinary[i].revents){fds[i].revents=ordinary[i].revents;ready++;}
        if(ready||!timeout||millis()>=deadline){free(ordinary);return ready;}
    }
}
int poll(struct pollfd *fds,nfds_t n,int ms){return dispatch_poll(fds,n,ms,NULL);}
int ppoll(struct pollfd *fds,nfds_t n,const struct timespec *t,const sigset_t *mask){
    if(t&&(t->tv_sec<0||t->tv_nsec<0||t->tv_nsec>=1000000000)){errno=EINVAL;return -1;}
    int64_t ms=t?(t->tv_sec>INT_MAX/1000?INT_MAX:(int64_t)t->tv_sec*1000+(t->tv_nsec+999999)/1000000):-1;
    return dispatch_poll(fds,n,ms>INT_MAX?INT_MAX:(int)ms,mask);
}
DIR *opendir(const char *path){
    pthread_once(&initialized,initialize);if(!real_opendir){errno=ENOSYS;return NULL;}DIR *d=real_opendir(path);int virtual_only=0;
    if(enabled&&!strcmp(path,"/dev")&&!d&&errno==EACCES){d=real_opendir("/");virtual_only=1;if(d)fprintf(stderr,"SPATIAL_V4L2_DISCOVERY hostDirectoryReadable=0 view=virtual-provider-only\n");}
    if(enabled&&d&&!strcmp(path,"/dev")){pthread_mutex_lock(&registry);int found=0;for(unsigned i=0;i<16;i++)if(!directories[i].dir){directories[i]=(struct directory){.dir=d,.virtual_only=virtual_only};found=1;break;}pthread_mutex_unlock(&registry);if(!found){real_closedir(d);errno=EMFILE;return NULL;}}return d;
}
struct dirent *readdir(DIR *dir){
    pthread_once(&initialized,initialize);pthread_mutex_lock(&registry);
    for(unsigned i=0;i<16;i++)if(directories[i].dir==dir){struct directory *d=&directories[i];if(!d->emitted){d->emitted=1;d->entry.d_reclen=sizeof d->entry;strcpy(d->entry.d_name,"video-spatialstudio-decoder");pthread_mutex_unlock(&registry);return &d->entry;}if(d->virtual_only){pthread_mutex_unlock(&registry);return NULL;}}
    pthread_mutex_unlock(&registry);if(!real_readdir){errno=ENOSYS;return NULL;}return real_readdir(dir);
}
struct dirent64 *readdir64(DIR *dir){
    pthread_once(&initialized,initialize);pthread_mutex_lock(&registry);
    for(unsigned i=0;i<16;i++)if(directories[i].dir==dir){struct directory *d=&directories[i];if(!d->emitted){d->emitted=1;d->entry64.d_reclen=sizeof d->entry64;strcpy(d->entry64.d_name,"video-spatialstudio-decoder");pthread_mutex_unlock(&registry);return &d->entry64;}if(d->virtual_only){pthread_mutex_unlock(&registry);return NULL;}}
    pthread_mutex_unlock(&registry);if(!real_readdir64){errno=ENOSYS;return NULL;}return real_readdir64(dir);
}
int closedir(DIR *dir){
    pthread_once(&initialized,initialize);pthread_mutex_lock(&registry);for(unsigned i=0;i<16;i++)if(directories[i].dir==dir)directories[i].dir=NULL;pthread_mutex_unlock(&registry);
    if(!real_closedir){errno=ENOSYS;return -1;}return real_closedir(dir);
}
