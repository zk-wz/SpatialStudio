#define _GNU_SOURCE
#ifdef NDEBUG
#error Assertions required
#endif
#include <linux/videodev2.h>
#include <assert.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <unistd.h>
static void format(int fd,unsigned type,unsigned pixel){struct v4l2_format f={.type=type};f.fmt.pix_mp.width=f.fmt.pix_mp.height=64;f.fmt.pix_mp.pixelformat=pixel;assert(ioctl(fd,VIDIOC_S_FMT,&f)==0);}
static void allocate(int fd,unsigned type,unsigned count){struct v4l2_requestbuffers r={.type=type,.memory=V4L2_MEMORY_MMAP,.count=count};assert(ioctl(fd,VIDIOC_REQBUFS,&r)==0);assert(r.count==count);}
static unsigned char *map(int fd,unsigned type,unsigned index,size_t *size){struct v4l2_plane p;struct v4l2_buffer b={.type=type,.index=index,.length=1,.memory=V4L2_MEMORY_MMAP,.m.planes=&p};assert(ioctl(fd,VIDIOC_QUERYBUF,&b)==0);*size=p.length;unsigned char *a=mmap(NULL,*size,PROT_READ|PROT_WRITE,MAP_SHARED,fd,p.m.mem_offset);assert(a!=MAP_FAILED);return a;}
static struct v4l2_buffer buffer(int fd,unsigned long op,unsigned type,unsigned index,unsigned used,long pts){struct v4l2_plane p={.bytesused=used};struct v4l2_buffer b={.type=type,.index=index,.length=1,.memory=V4L2_MEMORY_MMAP,.m.planes=&p,.timestamp.tv_usec=pts};assert(ioctl(fd,op,&b)==0);b.bytesused=p.bytesused;b.m.planes=NULL;return b;}
int main(int argc,char **argv){
 assert(argc==3);setenv("SPATIAL_CODEC_SOCKET",argv[1],1);setenv("SPATIAL_CODEC_UID",argv[2],1);
 int fd=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);assert(fd>=0);
 struct v4l2_capability c;assert(ioctl(fd,VIDIOC_QUERYCAP,&c)==0);assert(!strcmp((char*)c.driver,"spatial-codec"));
 assert(syscall(SYS_ioctl,fd,VIDIOC_QUERYCAP,&c)==-1&&errno==ENOTTY);
 int alias=fcntl(fd,F_DUPFD_CLOEXEC,0);assert(alias>=0);assert(close(fd)==0);fd=alias;
 /* Replacement must preserve the source object, release the old target, and
  * leave the target intact on a failed kernel operation. */
 int target=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);assert(target>=0);
 int ordinary=open("/dev/null",O_RDWR|O_CLOEXEC);assert(ordinary>=0);
 assert(dup2(fd,ordinary)==ordinary&&!(fcntl(ordinary,F_GETFD)&FD_CLOEXEC));
 assert(dup3(ordinary,target,O_CLOEXEC)==target&&(fcntl(target,F_GETFD)&FD_CLOEXEC));
 assert(close(ordinary)==0&&close(fd)==0);fd=target;
 assert(dup2(fd,fd)==fd&&(fcntl(fd,F_GETFD)&FD_CLOEXEC));
 assert(dup3(fd,fd,0)==-1&&errno==EINVAL);
 assert(dup2(-1,fd)==-1&&errno==EBADF&&ioctl(fd,VIDIOC_QUERYCAP,&c)==0);
 ordinary=open("/dev/null",O_RDWR|O_CLOEXEC);assert(ordinary>=0);
 assert(dup3(fd,ordinary,O_NONBLOCK)==-1&&errno==EINVAL&&ioctl(fd,VIDIOC_QUERYCAP,&c)==0);
 target=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);assert(target>=0);
 assert(dup2(ordinary,target)==target&&syscall(SYS_ioctl,target,VIDIOC_QUERYCAP,&c)==-1&&errno==ENOTTY);
 assert(close(target)==0);
 int aliases[128];unsigned alias_count=0;
 while(alias_count<128){int next=dup(fd);if(next<0){assert(errno==EMFILE);break;}aliases[alias_count++]=next;}
 assert(alias_count==127);
 assert(dup2(fd,ordinary)==-1&&errno==EMFILE); /* Existing ordinary target stays valid. */
 assert(fcntl(ordinary,F_GETFD)>=0);
 assert(dup2(fd,aliases[0])==aliases[0]&&ioctl(aliases[0],VIDIOC_QUERYCAP,&c)==0);
 for(unsigned i=0;i<alias_count;i++)assert(close(aliases[i])==0);
 assert(close(ordinary)==0);
 unsigned in=V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,out=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
 format(fd,in,V4L2_PIX_FMT_H264);allocate(fd,in,2);
 size_t size[2][2];unsigned char *mem[2][2];for(unsigned i=0;i<2;i++)mem[0][i]=map(fd,in,i,&size[0][i]);
 /* OUTPUT maps must work before CAPTURE REQBUFS, as required by FFmpeg. */
 format(fd,out,V4L2_PIX_FMT_NV12);allocate(fd,out,2);for(unsigned i=0;i<2;i++){mem[1][i]=map(fd,out,i,&size[1][i]);buffer(fd,VIDIOC_QBUF,out,i,0,0);}
 assert(ioctl(fd,VIDIOC_STREAMON,&in)==0);assert(ioctl(fd,VIDIOC_STREAMON,&out)==0);
 for(int i=1;i>=0;i--){memset(mem[0][i],i+11,4);buffer(fd,VIDIOC_QBUF,in,i,4,-i*16667);}
 sleep(6); /* All capture slots held: worker must keep the genuine connection alive. */
 int pipes[2];assert(pipe(pipes)==0);assert(write(pipes[1],"x",1)==1);
 for(unsigned n=0;n<2;n++){struct pollfd p[2]={{fd,POLLIN,0},{pipes[0],POLLIN,0}};for(unsigned k=0;k<100;k++){assert(poll(p,2,50)>0);assert(p[1].revents&POLLIN);if(p[0].revents&POLLIN)break;usleep(1000);}assert(p[0].revents&POLLIN);struct v4l2_buffer b=buffer(fd,VIDIOC_DQBUF,out,0,0,0);assert(b.sequence==n&&b.timestamp.tv_usec==((long)n-1)*16667&&b.bytesused==6144);assert(mem[1][b.index][0]==21+n&&mem[1][b.index][4096]==51&&mem[1][b.index][4097]==61);buffer(fd,VIDIOC_QBUF,out,b.index,0,0);}
 struct v4l2_decoder_cmd stop={.cmd=V4L2_DEC_CMD_STOP};assert(ioctl(fd,VIDIOC_DECODER_CMD,&stop)==0);
 struct pollfd p={fd,POLLIN,0};assert(poll(&p,1,2000)>0);struct v4l2_buffer last=buffer(fd,VIDIOC_DQBUF,out,0,0,0);assert(last.flags&V4L2_BUF_FLAG_LAST);assert(last.bytesused==0);
 pid_t child=fork();assert(child>=0);if(!child){assert(ioctl(fd,VIDIOC_QUERYCAP,&c)==-1&&errno==EOPNOTSUPP);assert(dup2(fd,fd)==-1&&errno==EOPNOTSUPP);int fresh=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);assert(fresh>=0&&ioctl(fresh,VIDIOC_QUERYCAP,&c)==0);pid_t grandchild=fork();assert(grandchild>=0);if(!grandchild){assert(ioctl(fresh,VIDIOC_QUERYCAP,&c)==-1&&errno==EOPNOTSUPP);close(fresh);close(fd);_exit(0);}int exit_status;assert(waitpid(grandchild,&exit_status,0)==grandchild&&exit_status==0);close(fresh);close(fd);_exit(0);}int status;assert(waitpid(child,&status,0)==child&&status==0);
 assert(ioctl(fd,VIDIOC_STREAMOFF,&out)==0);assert(ioctl(fd,VIDIOC_STREAMOFF,&in)==0);
 for(unsigned i=0;i<2;i++){munmap(mem[0][i],size[0][i]);munmap(mem[1][i],size[1][i]);}
 allocate(fd,out,0);allocate(fd,in,0);format(fd,in,V4L2_PIX_FMT_H264);allocate(fd,in,2);
 unsigned char *fresh=map(fd,in,0,&size[0][0]);assert(fresh[0]==0);munmap(fresh,size[0][0]);allocate(fd,in,0);
 close(pipes[0]);close(pipes[1]);close(fd);puts("PASS: POSIX queues, independent allocation, dup/dup2/dup3 replacement and limits, mixed poll, EOS/LAST, fork rejection, release/reallocation");return 0;
}
