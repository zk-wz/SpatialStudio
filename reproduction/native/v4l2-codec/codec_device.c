#define _GNU_SOURCE
#include "codec_device.h"
#include "h264_dimensions.h"
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/dma-heap.h>
#include <linux/dma-buf.h>
#include <sys/ioctl.h>
#include <poll.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define SLOT_COUNT 8
#define INPUT_SLOTS 16
#define CAPTURE_MIN 4
#define PACKET_MAX (4u*1024u*1024u)
#define CAP_BASE (INPUT_SLOTS*PACKET_MAX)
#define FRAME_MAX (4096u*2160u*3u/2u)
#define MAGIC 0x53434431u
struct slot { unsigned state, bytes, sequence, flags; int64_t pts; };
struct queue { struct v4l2_pix_format_mplane format; struct slot slots[INPUT_SLOTS]; unsigned count, streaming; };
struct sv4l2_device {
    int fd, memfd, capture_memfd, error, eos, eos_sent, last_dequeued, frame_sequence;
    unsigned event_eos, event_source;
    int dynamic, format_known; unsigned char *pending_frame; int64_t pending_pts;
    unsigned input_sequence;
    int export_fd[SLOT_COUNT], export_error;
    unsigned char *export_map[SLOT_COUNT];
    unsigned uid, fps;
    char endpoint[sizeof(((struct sockaddr_un *)0)->sun_path)], codec[256];
    struct queue input, output;
    unsigned char *mapping, *capture_mapping, *packed;
    size_t map_size, cap_stride;
    int64_t last_io;
    void (*unlock)(void *),(*lock)(void *);void *lock_context;
};
static int reject(int err) { errno=err; return -1; }
static int64_t monotonic_ms(void) { struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return (int64_t)t.tv_sec*1000+t.tv_nsec/1000000; }
static uint32_t get32(const unsigned char *p) { uint32_t v;memcpy(&v,p,4);return ntohl(v); }
static void put32(unsigned char *p,uint32_t v) { v=htonl(v);memcpy(p,&v,4); }
static int64_t get64(const unsigned char *p) { return (int64_t)(((uint64_t)get32(p)<<32)|get32(p+4)); }
static void put64(unsigned char *p,int64_t v) { put32(p,(uint64_t)v>>32);put32(p+4,(uint32_t)v); }
static int transfer_raw(struct sv4l2_device *d,void *data,size_t size,int writing) {
    unsigned char *p=data;int64_t deadline=monotonic_ms()+2000;
    while(size) {
        int64_t left=deadline-monotonic_ms();if(left<=0)return reject(ETIMEDOUT);
        struct pollfd f={.fd=d->fd,.events=writing?POLLOUT:POLLIN};int r=poll(&f,1,(int)left);
        if(r<0&&errno==EINTR)continue;
        if(r<=0)return r==0?reject(ETIMEDOUT):-1;
        ssize_t n=writing?send(d->fd,p,size,MSG_NOSIGNAL):recv(d->fd,p,size,0);
        if(n<0&&(errno==EINTR||errno==EAGAIN))continue;
        if(n<=0)return n==0?reject(EPIPE):-1;
        p+=n;size-=(size_t)n;
    }
    return 0;
}
void sv4l2_io_yield(struct sv4l2_device *d,void (*unlock)(void *),void (*lock)(void *),void *context){d->unlock=unlock;d->lock=lock;d->lock_context=context;}
static int transfer(struct sv4l2_device *d,void *data,size_t size,int writing){
    if(d->unlock)d->unlock(d->lock_context);
    int result=transfer_raw(d,data,size,writing),saved=errno;
    if(d->lock)d->lock(d->lock_context);
    if(result==0)d->last_io=monotonic_ms();
    errno=saved;return result;
}
static int status(struct sv4l2_device *d) {
    unsigned char p[4];if(transfer(d,p,4,0)<0)return -1;
    int r=(int32_t)get32(p);return r<0?reject(EIO):r;
}
static void disconnect(struct sv4l2_device *d) { if(d->fd>=0)close(d->fd);d->fd=-1;d->codec[0]=0; }
static int connect_codec(struct sv4l2_device *d) {
    struct sockaddr_un address={.sun_family=AF_UNIX};size_t n=strlen(d->endpoint);
    memcpy(address.sun_path+1,d->endpoint,n);
    d->fd=socket(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC|SOCK_NONBLOCK,0);if(d->fd<0)return -1;
    if(connect(d->fd,(struct sockaddr *)&address,offsetof(struct sockaddr_un,sun_path)+1+n)<0)goto failed;
    struct ucred peer;socklen_t length=sizeof peer;
    if(getsockopt(d->fd,SOL_SOCKET,SO_PEERCRED,&peer,&length)<0)goto failed;
    if(length!=sizeof peer||peer.uid!=d->uid){errno=EACCES;goto failed;}
    unsigned char h[32]={0};put32(h,MAGIC);put32(h+4,2);put32(h+8,1);
    put32(h+12,d->input.format.width);put32(h+16,d->input.format.height);put32(h+20,8);put32(h+24,d->fps);
    if(transfer(d,h,sizeof h,1)<0||status(d)!=0||transfer(d,h,4,0)<0)goto failed;
    n=get32(h);if(!n||n>=sizeof d->codec){errno=EPROTO;goto failed;}
    if(transfer(d,d->codec,n,0)<0)goto failed;
    d->codec[n]=0;d->eos=d->eos_sent=d->frame_sequence=0;return 0;
failed: { int e=errno;disconnect(d);return reject(e); }
}
static struct queue *queue_for(struct sv4l2_device *d,unsigned type) {
    if(type==V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE)return &d->input;
    if(type==V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE)return &d->output;
    return NULL;
}
static size_t slot_size(struct sv4l2_device *d,struct queue *q) { return q==&d->input?PACKET_MAX:d->cap_stride; }
static size_t slot_offset(struct sv4l2_device *d,struct queue *q,unsigned index) { return (q==&d->input?0:CAP_BASE)+index*slot_size(d,q); }
static void release_memory(struct sv4l2_device *d,struct queue *q) {
    if(q==&d->input){if(d->mapping)munmap(d->mapping,CAP_BASE);d->mapping=NULL;if(d->memfd>=0)close(d->memfd);d->memfd=-1;return;}
    for(unsigned i=0;i<SLOT_COUNT;i++){if(d->export_map[i])munmap(d->export_map[i],d->cap_stride);d->export_map[i]=NULL;if(d->export_fd[i]>=0)close(d->export_fd[i]);d->export_fd[i]=-1;}
    if(d->capture_mapping)munmap(d->capture_mapping,d->map_size);
    d->capture_mapping=NULL;if(d->capture_memfd>=0)close(d->capture_memfd);d->capture_memfd=-1;free(d->packed);d->packed=NULL;
}
static int create_mapping(int *fd,unsigned char **map,size_t size) {
    *fd=memfd_create("spatial-v4l2-mmap",MFD_CLOEXEC|MFD_ALLOW_SEALING);if(*fd<0)return -1;
    if(ftruncate(*fd,(off_t)size)<0||fcntl(*fd,F_ADD_SEALS,F_SEAL_GROW|F_SEAL_SHRINK|F_SEAL_SEAL)<0)goto failed;
    *map=mmap(NULL,size,PROT_READ|PROT_WRITE,MAP_SHARED,*fd,0);if(*map==MAP_FAILED){*map=NULL;goto failed;}return 0;
failed: {int e=errno;close(*fd);*fd=-1;return reject(e);}
}
static int map_memory(struct sv4l2_device *d,struct queue *q) {
    if(q==&d->input){if(d->mapping)return 0;if(!q->count)return reject(EINVAL);return create_mapping(&d->memfd,&d->mapping,CAP_BASE);}
    if(d->capture_mapping)return 0;
    if(!q->count||!q->format.width)return reject(EINVAL);
    size_t n=(size_t)q->format.width*q->format.height*3/2;
    d->cap_stride=(n+4095)&~(size_t)4095;d->map_size=q->count*d->cap_stride;
    if(d->map_size>128u*1024u*1024u)return reject(ENOMEM);
    if(create_mapping(&d->capture_memfd,&d->capture_mapping,d->map_size)<0)return -1;
    int heap=open("/dev/dma_heap/system",O_RDONLY|O_CLOEXEC);d->export_error=heap<0?errno:0;
    if(heap>=0) {
        for(unsigned i=0;i<q->count;i++) {
            struct dma_heap_allocation_data a={.len=d->cap_stride,.fd_flags=O_RDWR|O_CLOEXEC};
            if(ioctl(heap,DMA_HEAP_IOCTL_ALLOC,&a)<0){d->export_error=errno;break;}
            d->export_fd[i]=(int)a.fd;d->export_map[i]=mmap(NULL,d->cap_stride,PROT_READ|PROT_WRITE,MAP_SHARED,d->export_fd[i],0);
            if(d->export_map[i]==MAP_FAILED){d->export_map[i]=NULL;d->export_error=errno;break;}
        }
        close(heap);
        if(d->export_error)for(unsigned i=0;i<SLOT_COUNT;i++){if(d->export_map[i])munmap(d->export_map[i],d->cap_stride);d->export_map[i]=NULL;if(d->export_fd[i]>=0)close(d->export_fd[i]);d->export_fd[i]=-1;}
    }
    d->packed=malloc(n);if(!d->packed){int e=errno;release_memory(d,q);return reject(e);}return 0;
}
struct sv4l2_device *sv4l2_create(const char *name,unsigned uid,unsigned fps) {
    if(!name||!*name||strlen(name)>sizeof(((struct sockaddr_un *)0)->sun_path)-2||!fps||fps>120){errno=EINVAL;return NULL;}
    struct sv4l2_device *d=calloc(1,sizeof *d);if(!d)return NULL;
    d->fd=d->memfd=d->capture_memfd=-1;for(unsigned i=0;i<SLOT_COUNT;i++)d->export_fd[i]=-1;d->uid=uid;d->fps=fps;strcpy(d->endpoint,name);return d;
}
void sv4l2_destroy(struct sv4l2_device *d) { if(!d)return;disconnect(d);release_memory(d,&d->input);release_memory(d,&d->output);free(d->pending_frame);free(d); }
int sv4l2_memory_fd(struct sv4l2_device *d) { return d&&d->memfd>=0?d->memfd:reject(EINVAL); }
void *sv4l2_mmap(struct sv4l2_device *d,size_t length,int prot,int flags,off_t offset) {
    if(!d||offset<0||!length||flags!=MAP_SHARED||(prot&~(PROT_READ|PROT_WRITE))){errno=EINVAL;return MAP_FAILED;}
    struct queue *q=offset<CAP_BASE?&d->input:&d->output;
    if(map_memory(d,q)<0)return MAP_FAILED;
    size_t relative=(size_t)offset-(q==&d->input?0:CAP_BASE),stride=slot_size(d,q);unsigned index=(unsigned)(relative/stride);
    if(relative%stride||index>=q->count||length>stride){errno=EINVAL;return MAP_FAILED;}
    if(q==&d->output&&d->export_fd[index]>=0)return mmap(NULL,length,prot,flags,d->export_fd[index],0);
    return mmap(NULL,length,prot,flags,q==&d->input?d->memfd:d->capture_memfd,q==&d->input?offset:offset-CAP_BASE);
}
const char *sv4l2_codec_name(struct sv4l2_device *d) { return d?d->codec:""; }
static int configure_format(struct sv4l2_device *d,struct v4l2_format *f,int save) {
    struct queue *q=queue_for(d,f->type);if(!q)return reject(EINVAL);
    struct v4l2_pix_format_mplane p=f->fmt.pix_mp;
    if(q==&d->output){if(!p.width)p.width=d->input.format.width;if(!p.height)p.height=d->input.format.height;if(!save){if(!p.width)p.width=64;if(!p.height)p.height=64;}}
    int unknown=q==&d->input&&!p.width&&!p.height;
    if(!unknown&&(p.width<64||p.width>4096||p.height<64||p.height>2160||(p.width&1)||(p.height&1)))return reject(EINVAL);
    if(p.pixelformat!=(q==&d->input?V4L2_PIX_FMT_H264:V4L2_PIX_FMT_NV12))return reject(EINVAL);
    if(save&&unknown&&d->output.count)return reject(EBUSY);
    if(save&&(q->count||(d->fd>=0&&!(q==&d->output&&d->dynamic&&d->format_known))))return reject(EBUSY);
    if(save&&d->input.format.width&&q==&d->output&&(p.width!=d->input.format.width||p.height!=d->input.format.height))return reject(EINVAL);
    if(save&&!unknown&&d->output.format.width&&q==&d->input&&(p.width!=d->output.format.width||p.height!=d->output.format.height))return reject(EINVAL);
    unsigned width=p.width,height=p.height;memset(&p,0,sizeof p);p.width=width;p.height=height;p.num_planes=1;p.field=V4L2_FIELD_NONE;
    p.pixelformat=q==&d->input?V4L2_PIX_FMT_H264:V4L2_PIX_FMT_NV12;p.colorspace=V4L2_COLORSPACE_REC709;p.ycbcr_enc=V4L2_YCBCR_ENC_709;p.quantization=V4L2_QUANTIZATION_LIM_RANGE;p.xfer_func=V4L2_XFER_FUNC_709;
    p.plane_fmt[0].sizeimage=q==&d->input?PACKET_MAX:p.width*p.height*3/2;p.plane_fmt[0].bytesperline=q==&d->input?0:p.width;
    f->fmt.pix_mp=p;if(save){q->format=p;if(q==&d->input){d->dynamic=unknown;d->format_known=0;if(d->event_source)d->event_source=1;free(d->pending_frame);d->pending_frame=NULL;if(unknown)memset(&d->output.format,0,sizeof d->output.format);}if(q==&d->input&&!unknown&&!d->output.count){struct v4l2_format c={.type=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE};c.fmt.pix_mp.width=p.width;c.fmt.pix_mp.height=p.height;c.fmt.pix_mp.pixelformat=V4L2_PIX_FMT_NV12;configure_format(d,&c,1);}}return 0;
}
int sv4l2_ioctl(struct sv4l2_device *d,unsigned long request,void *arg) {
    if(!d||!arg)return reject(EINVAL);
    if(d->error&&request!=VIDIOC_STREAMOFF)return reject(d->error);
    if(request==VIDIOC_QUERYCAP){struct v4l2_capability *c=arg;memset(c,0,sizeof *c);strcpy((char *)c->driver,"spatial-codec");strcpy((char *)c->card,"Host MediaCodec queue adapter");strcpy((char *)c->bus_info,"platform:spatialstudio");c->version=1;c->device_caps=V4L2_CAP_VIDEO_M2M_MPLANE|V4L2_CAP_STREAMING;c->capabilities=c->device_caps|V4L2_CAP_DEVICE_CAPS;return 0;}
    if(request==VIDIOC_ENUM_FMT){struct v4l2_fmtdesc *f=arg;struct queue *q=queue_for(d,f->type);if(!q||f->index)return reject(EINVAL);f->pixelformat=q==&d->input?V4L2_PIX_FMT_H264:V4L2_PIX_FMT_NV12;f->flags=q==&d->input?V4L2_FMT_FLAG_COMPRESSED:0;strcpy((char *)f->description,q==&d->input?"H264 Annex-B":"NV12 CPU copyback");return 0;}
    if(request==VIDIOC_S_FMT||request==VIDIOC_TRY_FMT)return configure_format(d,arg,request==VIDIOC_S_FMT);
    if(request==VIDIOC_G_FMT){struct v4l2_format *f=arg;struct queue *q=queue_for(d,f->type);if(!q||!q->format.pixelformat)return reject(EINVAL);f->fmt.pix_mp=q->format;return 0;}
    if(request==VIDIOC_REQBUFS){struct v4l2_requestbuffers *r=arg;struct queue *q=queue_for(d,r->type);if(!q||r->memory!=V4L2_MEMORY_MMAP)return reject(EINVAL);if(q->streaming)return reject(EBUSY);if(q->count&&r->count)return reject(EBUSY);if(r->count&&(!q->format.pixelformat||(q==&d->output&&!q->format.width)))return reject(EINVAL);if(!r->count)release_memory(d,q);unsigned max=q==&d->input?INPUT_SLOTS:SLOT_COUNT;q->count=r->count>max?max:r->count;r->count=q->count;r->capabilities=V4L2_BUF_CAP_SUPPORTS_MMAP|V4L2_BUF_CAP_SUPPORTS_ORPHANED_BUFS;memset(q->slots,0,sizeof q->slots);return 0;}
    if(request==VIDIOC_EXPBUF){struct v4l2_exportbuffer *e=arg;
        if(e->type!=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE||e->index>=d->output.count||e->plane||(e->flags&~(O_CLOEXEC|O_ACCMODE)))return reject(EINVAL);
        if(map_memory(d,&d->output)<0)return -1;
        if(d->export_fd[e->index]<0)return reject(d->export_error?d->export_error:EOPNOTSUPP);
        if((e->flags&O_ACCMODE)==O_WRONLY)return reject(EOPNOTSUPP);
        e->fd=fcntl(d->export_fd[e->index],e->flags&O_CLOEXEC?F_DUPFD_CLOEXEC:F_DUPFD,0);return e->fd<0?-1:0;
    }
    if(request==VIDIOC_QUERYBUF||request==VIDIOC_QBUF||request==VIDIOC_DQBUF){
        struct v4l2_buffer *b=arg;struct queue *q=queue_for(d,b->type);if(!q||b->memory!=V4L2_MEMORY_MMAP||!b->m.planes||b->length<1)return reject(EINVAL);
        if(map_memory(d,q)<0)return -1;
        if(request==VIDIOC_DQBUF){unsigned found=q->count;for(unsigned i=0;i<q->count;i++)if(q->slots[i].state==2&&(found==q->count||q->slots[i].sequence<q->slots[found].sequence))found=i;if(found==q->count)return reject(q==&d->output&&d->last_dequeued?EPIPE:EAGAIN);b->index=found;}
        if(b->index>=q->count)return reject(EINVAL);
        struct slot *s=&q->slots[b->index];
        if(request==VIDIOC_QBUF){if(s->state)return reject(EBUSY);unsigned n=b->m.planes[0].bytesused;if(q==&d->input){if(n>PACKET_MAX||b->m.planes[0].data_offset)return reject(EINVAL);if(d->eos_sent)return reject(EPIPE);int64_t seconds,total;if(b->timestamp.tv_usec<=-1000000||b->timestamp.tv_usec>=1000000||__builtin_mul_overflow((int64_t)b->timestamp.tv_sec,(int64_t)1000000,&seconds)||__builtin_add_overflow(seconds,(int64_t)b->timestamp.tv_usec,&total))return reject(EINVAL);s->bytes=n;s->flags=0;s->pts=total;s->sequence=d->input_sequence++;}else s->bytes=0;s->state=1;return 0;}
        memset(b->m.planes,0,sizeof *b->m.planes);b->length=1;b->m.planes[0].length=(unsigned)slot_size(d,q);b->m.planes[0].m.mem_offset=(unsigned)slot_offset(d,q,b->index);b->m.planes[0].bytesused=s->bytes;b->timestamp.tv_sec=s->pts/1000000;b->timestamp.tv_usec=s->pts%1000000;b->sequence=s->sequence;b->flags=s->flags|V4L2_BUF_FLAG_TIMESTAMP_COPY|(s->state==1?V4L2_BUF_FLAG_QUEUED:0)|(s->state==2?V4L2_BUF_FLAG_DONE:0);
        if(request==VIDIOC_DQBUF){if(s->flags&V4L2_BUF_FLAG_LAST)d->last_dequeued=1;s->state=0;}return 0;
    }
    if(request==VIDIOC_SUBSCRIBE_EVENT||request==VIDIOC_UNSUBSCRIBE_EVENT){struct v4l2_event_subscription *e=arg;
        if(e->id||(e->flags&~V4L2_EVENT_SUB_FL_SEND_INITIAL))return reject(EINVAL);
        unsigned *state=e->type==V4L2_EVENT_EOS?&d->event_eos:e->type==V4L2_EVENT_SOURCE_CHANGE?&d->event_source:NULL;
        if(!state)return reject(EINVAL);
        *state=request==VIDIOC_UNSUBSCRIBE_EVENT?0:(e->type==V4L2_EVENT_SOURCE_CHANGE&&d->format_known&&(e->flags&V4L2_EVENT_SUB_FL_SEND_INITIAL)?2:1);return 0;
    }
    if(request==VIDIOC_DQEVENT){struct v4l2_event *e=arg;if(d->event_source!=2&&d->event_eos!=2)return reject(EAGAIN);memset(e,0,sizeof *e);
        if(d->event_source==2){e->type=V4L2_EVENT_SOURCE_CHANGE;e->u.src_change.changes=V4L2_EVENT_SRC_CH_RESOLUTION;d->event_source=1;e->pending=d->event_eos==2;}
        else{e->type=V4L2_EVENT_EOS;d->event_eos=1;}clock_gettime(CLOCK_MONOTONIC,&e->timestamp);return 0;
    }
    if(request==VIDIOC_G_SELECTION){struct v4l2_selection *selection=arg;
        if((selection->type!=V4L2_BUF_TYPE_VIDEO_CAPTURE&&selection->type!=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE)||selection->flags||
           (selection->target!=V4L2_SEL_TGT_CROP&&selection->target!=V4L2_SEL_TGT_CROP_DEFAULT&&selection->target!=V4L2_SEL_TGT_CROP_BOUNDS))return reject(EINVAL);
        if(!d->output.format.width)return reject(EAGAIN);
        selection->r=(struct v4l2_rect){.width=d->output.format.width,.height=d->output.format.height};return 0;
    }
    if(request==VIDIOC_QUERYCTRL){
        struct v4l2_queryctrl *c=arg;unsigned id=c->id;
        if(id&V4L2_CTRL_FLAG_NEXT_CTRL){id&=~V4L2_CTRL_FLAG_NEXT_CTRL;if(id>=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE)return reject(EINVAL);id=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE;}
        if(id!=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE)return reject(EINVAL);
        memset(c,0,sizeof *c);c->id=id;c->type=V4L2_CTRL_TYPE_INTEGER;
        strcpy((char *)c->name,"Minimum Capture Buffers");c->minimum=c->maximum=c->default_value=CAPTURE_MIN;c->step=1;c->flags=V4L2_CTRL_FLAG_READ_ONLY;return 0;
    }
    if(request==VIDIOC_G_EXT_CTRLS||request==VIDIOC_S_EXT_CTRLS||request==VIDIOC_TRY_EXT_CTRLS){
        struct v4l2_ext_controls *c=arg;c->error_idx=c->count;
        if(c->reserved[0]||c->count>128)return reject(EINVAL);
        if(c->which==V4L2_CTRL_WHICH_REQUEST_VAL)return reject(EACCES);
        if(c->which!=V4L2_CTRL_WHICH_CUR_VAL&&c->which!=V4L2_CTRL_WHICH_DEF_VAL&&c->which!=V4L2_CTRL_CLASS_USER)return reject(EINVAL);
        if(c->count&&!c->controls)return reject(EFAULT);
        for(unsigned i=0;i<c->count;i++){
            struct v4l2_ext_control *v=&c->controls[i];
            if(v->id!=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE||v->size||v->reserved2[0]){c->error_idx=i;return reject(EINVAL);}
            if(request!=VIDIOC_G_EXT_CTRLS){c->error_idx=i;return reject(EACCES);}
        }
        for(unsigned i=0;i<c->count;i++)c->controls[i].value=CAPTURE_MIN;
        return 0;
    }
    if(request==VIDIOC_S_CTRL){struct v4l2_control *c=arg;return reject(c->id==V4L2_CID_MIN_BUFFERS_FOR_CAPTURE?EACCES:EINVAL);}
    if(request==VIDIOC_G_CTRL){struct v4l2_control *c=arg;if(c->id!=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE)return reject(EINVAL);c->value=CAPTURE_MIN;return 0;}
    if(request==VIDIOC_STREAMON||request==VIDIOC_STREAMOFF){struct queue *q=queue_for(d,*(unsigned *)arg);if(!q||!q->count)return reject(EINVAL);
        if(request==VIDIOC_STREAMOFF){
            if(q==&d->input&&d->fd>=0){unsigned char h[4];put32(h,3);if(transfer(d,h,4,1)<0||status(d)!=0){disconnect(d);d->input.streaming=d->output.streaming=0;return reject(EIO);}}
            if(q==&d->input){free(d->pending_frame);d->pending_frame=NULL;}
            q->streaming=0;memset(q->slots,0,sizeof q->slots);d->error=d->eos=d->eos_sent=d->last_dequeued=0;if(d->event_eos)d->event_eos=1;
            if(!d->input.streaming&&!d->output.streaming)disconnect(d);
            return 0;
        }
        if(q->streaming)return 0;
        if(map_memory(d,q)<0)return -1;
        q->streaming=1;if(d->input.streaming&&d->output.streaming&&d->fd<0&&connect_codec(d)<0){q->streaming=0;return -1;}return 0;
    }
    if(request==VIDIOC_TRY_DECODER_CMD||request==VIDIOC_DECODER_CMD){struct v4l2_decoder_cmd *c=arg;if((c->cmd!=V4L2_DEC_CMD_STOP&&c->cmd!=V4L2_DEC_CMD_START)||c->flags)return reject(EINVAL);if(request==VIDIOC_TRY_DECODER_CMD)return 0;if(d->fd<0)return reject(EPIPE);if(c->cmd==V4L2_DEC_CMD_STOP){if(!d->eos_sent)d->eos_sent=1;return 0;}if(!d->eos)return reject(EBUSY);unsigned char h[4];put32(h,3);if(transfer(d,h,4,1)<0||status(d)!=0)return reject(EIO);d->eos=d->eos_sent=d->last_dequeued=0;if(d->event_eos)d->event_eos=1;return 0;}
    return reject(ENOTTY);
}
static int copy_nv12(struct sv4l2_device *d,unsigned index,unsigned w,unsigned height,const unsigned char *source){
    unsigned char *target=d->export_map[index]?d->export_map[index]:d->capture_mapping+index*d->cap_stride;
    if(d->export_fd[index]>=0){struct dma_buf_sync sync={.flags=DMA_BUF_SYNC_START|DMA_BUF_SYNC_WRITE};if(ioctl(d->export_fd[index],DMA_BUF_IOCTL_SYNC,&sync)<0)return -1;}
    size_t y=(size_t)w*height;memcpy(target,source,y);
    for(size_t k=0;k<y/4;k++){target[y+2*k]=source[y+k];target[y+2*k+1]=source[y+y/4+k];}
    if(d->export_fd[index]>=0){struct dma_buf_sync sync={.flags=DMA_BUF_SYNC_END|DMA_BUF_SYNC_WRITE};if(ioctl(d->export_fd[index],DMA_BUF_IOCTL_SYNC,&sync)<0)return -1;}
    return 0;
}
static int pump(struct sv4l2_device *d) {
    unsigned char h[36];int r;
    if(d->dynamic&&!d->input.format.width){
        unsigned queued=0,w=0,height=0;
        for(unsigned i=0;i<d->input.count;i++)if(d->input.slots[i].state==1){queued++;r=spatial_h264_dimensions(d->mapping+slot_offset(d,&d->input,i),d->input.slots[i].bytes,&w,&height);if(r<0)return -1;if(r==1)break;}
        if(!w)return queued==d->input.count?reject(ENODATA):0;
        d->input.format.width=w;d->input.format.height=height;
    }
    if(d->fd<0&&connect_codec(d)<0)return -1;
    if(monotonic_ms()-d->last_io>=5000){put32(h,5);if(transfer(d,h,4,1)<0||status(d)!=0)return reject(EIO);}
    for(unsigned attempt=0;attempt<d->input.count;attempt++) {
        unsigned i=d->input.count;for(unsigned k=0;k<d->input.count;k++)if(d->input.slots[k].state==1&&(i==d->input.count||d->input.slots[k].sequence<d->input.slots[i].sequence))i=k;
        if(i==d->input.count)break;
        struct slot *s=&d->input.slots[i];
        if(d->dynamic&&s->bytes){unsigned w,height;r=spatial_h264_dimensions(d->mapping+slot_offset(d,&d->input,i),s->bytes,&w,&height);if(r<0)return -1;if(r==1&&(w!=d->input.format.width||height!=d->input.format.height))return reject(ENOTSUP);}
        put32(h,1);put32(h+4,s->bytes);put64(h+8,s->pts);
        if(transfer(d,h,16,1)<0||transfer(d,d->mapping+slot_offset(d,&d->input,i),s->bytes,1)<0)return -1;
        r=status(d);if(r<0)return -1;if(r!=0&&r!=2)return reject(EPROTO);if(r==2)break;s->state=2;if(!s->bytes)d->eos_sent=2;
    }
    if(d->eos_sent==1){int pending=0;for(unsigned i=0;i<d->input.count;i++)pending|=d->input.slots[i].state==1;if(!pending){put32(h,1);put32(h+4,0);put64(h+8,0);if(transfer(d,h,16,1)<0)return -1;r=status(d);if(r<0)return -1;if(r==0)d->eos_sent=2;else if(r!=2)return reject(EPROTO);}}
    if(d->dynamic&&!d->format_known){
        put32(h,2);put32(h+4,0);if(transfer(d,h,8,1)<0)return -1;r=status(d);if(r<0)return -1;if(r==2)return 0;if(r!=3)return reject(EPROTO);
        if(transfer(d,h,32,0)<0)return -1;
        unsigned w=get32(h),height=get32(h+4),n=get32(h+28);
        if(w!=d->input.format.width||height!=d->input.format.height||n!=w*height*3/2||n>FRAME_MAX)return reject(EPIPE);
        if(get32(h+16)!=2||(get32(h+20)!=1&&get32(h+20)!=0))return reject(ENOTSUP);
        d->pending_frame=malloc(n);if(!d->pending_frame)return -1;
        if(transfer(d,d->pending_frame,n,0)<0)return -1;
        d->pending_pts=get64(h+8);struct v4l2_format f={.type=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE};f.fmt.pix_mp.width=w;f.fmt.pix_mp.height=height;f.fmt.pix_mp.pixelformat=V4L2_PIX_FMT_NV12;
        if(configure_format(d,&f,0)<0)return -1;
        d->output.format=f.fmt.pix_mp;d->format_known=1;if(d->event_source)d->event_source=2;
        return 0; /* Publish a real frame before allowing capture setup. */
    }
    if(!d->output.streaming)return 0;
    for(unsigned i=0;!d->eos&&i<d->output.count;i++)if(d->output.slots[i].state==1){
        if(d->pending_frame){
            if(d->unlock)d->unlock(d->lock_context);
            int copied=copy_nv12(d,i,d->output.format.width,d->output.format.height,d->pending_frame),saved=errno;
            if(d->lock)d->lock(d->lock_context);
            if(copied<0)return reject(saved);
            free(d->pending_frame);d->pending_frame=NULL;struct slot *s=&d->output.slots[i];s->bytes=d->output.format.width*d->output.format.height*3/2;s->flags=0;s->pts=d->pending_pts;s->sequence=d->frame_sequence++;s->state=2;continue;
        }
put32(h,2);put32(h+4,0);if(transfer(d,h,8,1)<0)return -1;r=status(d);if(r<0)return -1;if(r==2)break;if(r==4){d->eos=1;if(d->event_eos)d->event_eos=2;struct slot *s=&d->output.slots[i];s->state=2;s->bytes=0;s->flags=V4L2_BUF_FLAG_LAST;s->pts=0;s->sequence=d->frame_sequence++;break;}if(r!=3)return reject(EPROTO);
        if(transfer(d,h,32,0)<0)return -1;
        unsigned w=get32(h),height=get32(h+4),n=get32(h+28);
        if(w!=d->output.format.width||height!=d->output.format.height||n!=w*height*3/2||n>FRAME_MAX)return reject(EPIPE);
        if(get32(h+16)!=2||(get32(h+20)!=1&&get32(h+20)!=0))return reject(ENOTSUP); /* fixed limited-range BT709 */
        if(transfer(d,d->packed,n,0)<0)return -1;
        if(d->unlock)d->unlock(d->lock_context);
        int copied=copy_nv12(d,i,w,height,d->packed),saved=errno;
        if(d->lock)d->lock(d->lock_context);
        if(copied<0)return reject(saved);
        d->output.format.quantization=get32(h+16)==1?V4L2_QUANTIZATION_FULL_RANGE:V4L2_QUANTIZATION_LIM_RANGE;
        if(get32(h+20)!=1&&get32(h+20)!=0)return reject(ENOTSUP); /* first format is BT709 only */
        if(!d->format_known){d->format_known=1;if(d->event_source)d->event_source=2;}
        struct slot *s=&d->output.slots[i];s->bytes=n;s->flags=0;s->pts=get64(h+8);s->sequence=d->frame_sequence++;s->state=2;
    }
    return 0;
}
void sv4l2_child_detach(struct sv4l2_device *d){if(!d)return;if(d->fd>=0)syscall(SYS_close,d->fd);d->fd=-1;if(d->memfd>=0)syscall(SYS_close,d->memfd);d->memfd=-1;if(d->capture_memfd>=0)syscall(SYS_close,d->capture_memfd);d->capture_memfd=-1;for(unsigned i=0;i<SLOT_COUNT;i++){if(d->export_fd[i]>=0)syscall(SYS_close,d->export_fd[i]);d->export_fd[i]=-1;}}
int sv4l2_ready(struct sv4l2_device *d) {
    if(!d)return reject(EINVAL);
    if(d->error)return POLLERR;
    int ready=0;
    for(unsigned i=0;i<d->input.count;i++)if(d->input.slots[i].state==2)ready|=POLLOUT|POLLWRNORM;
    for(unsigned i=0;i<d->output.count;i++)if(d->output.slots[i].state==2)ready|=POLLIN|POLLRDNORM;
    if(d->event_eos==2||d->event_source==2)ready|=POLLPRI;
    if(d->eos)ready|=POLLHUP;
    return ready;
}
int sv4l2_active(struct sv4l2_device *d){return d&&d->input.streaming&&(d->dynamic||(d->fd>=0&&d->output.streaming));}
int sv4l2_poll(struct sv4l2_device *d,int timeout_ms) {
    if(!d||timeout_ms<0||timeout_ms>2000)return reject(EINVAL);
    if(d->error)return reject(d->error);
    if(!sv4l2_active(d))return reject(EPIPE);
    int64_t until=monotonic_ms()+timeout_ms;
    do {
        if(pump(d)<0){d->error=errno?errno:EIO;disconnect(d);return reject(d->error);}
        int ready=sv4l2_ready(d);if(ready)return ready;
        if(monotonic_ms()>=until)return 0;
        struct timespec nap={.tv_nsec=1000000};nanosleep(&nap,NULL);
    }while(1);
}
