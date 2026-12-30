#define _GNU_SOURCE
#include "../codec_device.h"
#ifdef NDEBUG
#error Contract tests require active assertions
#endif
#include <assert.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <sys/mman.h>
#include <unistd.h>
static void setup(struct sv4l2_device *d,unsigned type,unsigned pixel) {
 struct v4l2_format f={.type=type};f.fmt.pix_mp.width=64;f.fmt.pix_mp.height=64;f.fmt.pix_mp.pixelformat=pixel;
 assert(sv4l2_ioctl(d,VIDIOC_S_FMT,&f)==0);
 struct v4l2_requestbuffers r={.type=type,.memory=V4L2_MEMORY_MMAP,.count=2};assert(sv4l2_ioctl(d,VIDIOC_REQBUFS,&r)==0);
}
static void missing_sps(const char *name, unsigned uid) {
    struct sv4l2_device *d = sv4l2_create(name, uid, 60);
    assert(d);
    unsigned type = V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE;
    struct v4l2_format f = {.type = type, .fmt.pix_mp.pixelformat = V4L2_PIX_FMT_H264};
    assert(sv4l2_ioctl(d, VIDIOC_S_FMT, &f) == 0);
    struct v4l2_event_subscription sub = {.type = V4L2_EVENT_SOURCE_CHANGE};
    assert(sv4l2_ioctl(d, VIDIOC_SUBSCRIBE_EVENT, &sub) == 0);
    struct v4l2_requestbuffers r = {.type = type, .memory = V4L2_MEMORY_MMAP, .count = 2};
    assert(sv4l2_ioctl(d, VIDIOC_REQBUFS, &r) == 0);
    assert(sv4l2_ioctl(d, VIDIOC_STREAMON, &type) == 0);
    struct v4l2_plane p = {.bytesused = 4};
    struct v4l2_buffer b = {.type = type, .memory = r.memory, .length = 1, .m.planes = &p};
    b.timestamp.tv_sec = INT64_MAX / 1000000;
    b.timestamp.tv_usec = INT64_MAX % 1000000 + 1;
    assert(sv4l2_ioctl(d, VIDIOC_QBUF, &b) == -1 && errno == EINVAL);
    b.timestamp.tv_usec--;
    assert(sv4l2_ioctl(d, VIDIOC_QBUF, &b) == 0);
    assert(sv4l2_poll(d, 0) == 0);
    struct v4l2_event event;
    assert(sv4l2_ioctl(d, VIDIOC_DQEVENT, &event) == -1 && errno == EAGAIN);
    b.index = 1;
    assert(sv4l2_ioctl(d, VIDIOC_QBUF, &b) == 0);
    assert(sv4l2_poll(d, 0) == -1 && errno == ENODATA);
    assert(sv4l2_ioctl(d, VIDIOC_DQEVENT, &event) == -1 && errno == ENODATA);
    assert(sv4l2_ioctl(d, VIDIOC_STREAMOFF, &type) == 0);
    assert(sv4l2_ioctl(d, VIDIOC_DQBUF, &b) == -1 && errno == EAGAIN);
    sv4l2_destroy(d);
}
int main(int argc,char **argv) {
 assert(argc==3);struct sv4l2_device *d=sv4l2_create(argv[1],(unsigned)strtoul(argv[2],NULL,10),60);assert(d);
 missing_sps(argv[1], (unsigned)strtoul(argv[2], NULL, 10));
 struct v4l2_capability caps;assert(sv4l2_ioctl(d,VIDIOC_QUERYCAP,&caps)==0);assert(caps.device_caps&V4L2_CAP_VIDEO_M2M_MPLANE);
 struct v4l2_queryctrl control={.id=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE};
 assert(sv4l2_ioctl(d,VIDIOC_QUERYCTRL,&control)==0&&control.minimum==4&&control.maximum==4&&(control.flags&V4L2_CTRL_FLAG_READ_ONLY));
 control.id=V4L2_CTRL_FLAG_NEXT_CTRL;assert(sv4l2_ioctl(d,VIDIOC_QUERYCTRL,&control)==0&&control.id==V4L2_CID_MIN_BUFFERS_FOR_CAPTURE);
 control.id|=V4L2_CTRL_FLAG_NEXT_CTRL;assert(sv4l2_ioctl(d,VIDIOC_QUERYCTRL,&control)==-1&&errno==EINVAL);
 struct v4l2_ext_control values[2]={{.id=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE,.value=-1},{.id=V4L2_CID_BRIGHTNESS,.value=-2}};
 struct v4l2_ext_controls batch={.count=2,.controls=values};
 assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==-1&&errno==EINVAL&&batch.error_idx==1&&values[0].value==-1);
 values[1].id=values[0].id;assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==0&&values[0].value==4&&values[1].value==4);
 assert(sv4l2_ioctl(d,VIDIOC_S_EXT_CTRLS,&batch)==-1&&errno==EACCES&&batch.error_idx==0);
 batch.which=V4L2_CTRL_WHICH_DEF_VAL;assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==0&&values[0].value==4);
 batch.which=V4L2_CTRL_WHICH_REQUEST_VAL;assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==-1&&errno==EACCES);
 batch.which=0;batch.count=129;assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==-1&&errno==EINVAL);
 batch.count=1;batch.controls=NULL;assert(sv4l2_ioctl(d,VIDIOC_G_EXT_CTRLS,&batch)==-1&&errno==EFAULT);
 unsigned in=V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,out=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
 struct v4l2_exportbuffer exp={.type=out,.flags=O_CLOEXEC|O_RDWR};assert(sv4l2_ioctl(d,VIDIOC_EXPBUF,&exp)==-1&&(errno==EOPNOTSUPP||errno==EINVAL));
 struct v4l2_requestbuffers r={.type=in,.memory=V4L2_MEMORY_DMABUF,.count=2};assert(sv4l2_ioctl(d,VIDIOC_REQBUFS,&r)==-1&&errno==EINVAL);
 setup(d,in,V4L2_PIX_FMT_H264);setup(d,out,V4L2_PIX_FMT_NV12);
 unsigned char *maps[2][2];
 for(int q=0;q<2;q++)for(int i=0;i<2;i++){
  struct v4l2_plane plane;struct v4l2_buffer b={.type=q?out:in,.memory=V4L2_MEMORY_MMAP,.index=i,.length=1,.m.planes=&plane};
  assert(sv4l2_ioctl(d,VIDIOC_QUERYBUF,&b)==0);maps[q][i]=sv4l2_mmap(d,plane.length,PROT_READ|PROT_WRITE,MAP_SHARED,plane.m.mem_offset);assert(maps[q][i]!=MAP_FAILED);
  if(q){assert(sv4l2_ioctl(d,VIDIOC_QBUF,&b)==0);assert(sv4l2_ioctl(d,VIDIOC_QBUF,&b)==-1&&errno==EBUSY);}
 }
 assert(sv4l2_ioctl(d,VIDIOC_STREAMON,&in)==0);assert(sv4l2_ioctl(d,VIDIOC_STREAMON,&out)==0);
 /* Deliberately enqueue input indices 1 then 0; packets must remain in that order. */
 for(int i=1;i>=0;i--){memset(maps[0][i],i+11,4);struct v4l2_plane p={.bytesused=4};struct v4l2_buffer b={.type=in,.memory=V4L2_MEMORY_MMAP,.index=i,.length=1,.m.planes=&p,.timestamp.tv_usec=(1-i)*16667};assert(sv4l2_ioctl(d,VIDIOC_QBUF,&b)==0);}
 assert(sv4l2_poll(d,100)>=0);
 for(int n=0;n<2;n++){struct v4l2_plane p;struct v4l2_buffer b={.type=out,.memory=V4L2_MEMORY_MMAP,.length=1,.m.planes=&p};assert(sv4l2_ioctl(d,VIDIOC_DQBUF,&b)==0);assert(b.sequence==(unsigned)n&&p.bytesused==64*64*3/2);assert(maps[1][b.index][0]==(unsigned char)(n+21));assert(maps[1][b.index][4096]==51&&maps[1][b.index][4097]==61);assert(b.timestamp.tv_usec==n*16667);}
 struct v4l2_plane p;struct v4l2_buffer b={.type=out,.memory=V4L2_MEMORY_MMAP,.length=1,.m.planes=&p};assert(sv4l2_ioctl(d,VIDIOC_DQBUF,&b)==-1&&errno==EAGAIN);
 assert(sv4l2_ioctl(d,VIDIOC_STREAMOFF,&out)==0);assert(sv4l2_poll(d,1)==-1&&errno==EPIPE);
 for(int q=0;q<2;q++)for(int i=0;i<2;i++)munmap(maps[q][i],q?8192:4*1024*1024);
 sv4l2_destroy(d);puts("PASS: queue order, NV12 packing, PTS, ownership, unsupported dma-buf, streamoff");return 0;
}
