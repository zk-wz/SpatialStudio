/* Standard V4L2 stateful initialization; dimensions come from the real
 * SOURCE_CHANGE event/G_FMT, not MP4 metadata. FFmpeg only demuxes/filters. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/videodev2.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>
#include <libavformat/avformat.h>
#include <libavcodec/bsf.h>
struct storage { unsigned char *map; size_t size; };
static double now(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec+t.tv_nsec/1e9;}
static int buffer(int fd,unsigned long request,unsigned type,unsigned index,unsigned bytes,int64_t pts,struct v4l2_buffer *result,unsigned *used){
 struct v4l2_plane p={.bytesused=bytes};struct v4l2_buffer b={.type=type,.memory=V4L2_MEMORY_MMAP,.index=index,.length=1,.m.planes=&p};b.timestamp.tv_sec=pts/1000000;b.timestamp.tv_usec=pts%1000000;
 int r=ioctl(fd,request,&b);if(result){*result=b;result->m.planes=NULL;}if(used)*used=p.bytesused;return r;
}
static int allocate(int fd,unsigned type,unsigned count,struct storage *maps){
 struct v4l2_requestbuffers req={.type=type,.memory=V4L2_MEMORY_MMAP,.count=count};if(ioctl(fd,VIDIOC_REQBUFS,&req)<0||req.count<count)return -1;
 for(unsigned i=0;i<count;i++){struct v4l2_plane p;struct v4l2_buffer b={.type=type,.memory=V4L2_MEMORY_MMAP,.index=i,.length=1,.m.planes=&p};if(ioctl(fd,VIDIOC_QUERYBUF,&b)<0)return -1;
  maps[i].size=p.length;maps[i].map=mmap(NULL,p.length,PROT_READ|PROT_WRITE,MAP_SHARED,fd,p.m.mem_offset);if(maps[i].map==MAP_FAILED){maps[i].map=NULL;return -1;}
  if(type==V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE&&ioctl(fd,VIDIOC_QBUF,&b)<0)return -1;
 }
 return ioctl(fd,VIDIOC_STREAMON,&type);
}
static int controls(int fd){
 struct v4l2_queryctrl q={.id=V4L2_CID_MIN_BUFFERS_FOR_CAPTURE};
 struct v4l2_control simple={.id=q.id};
 struct v4l2_ext_control values[2]={{.id=q.id,.value=-11},{.id=q.id,.value=-12}};
 struct v4l2_ext_controls batch={.count=2,.controls=values};
 if(ioctl(fd,VIDIOC_QUERYCTRL,&q)<0||q.type!=V4L2_CTRL_TYPE_INTEGER||!(q.flags&V4L2_CTRL_FLAG_READ_ONLY)||ioctl(fd,VIDIOC_G_CTRL,&simple)<0||ioctl(fd,VIDIOC_G_EXT_CTRLS,&batch)<0||values[0].value!=simple.value||values[1].value!=simple.value)return -1;
 int minimum=simple.value;values[0].value=-11;values[1].id=V4L2_CID_BRIGHTNESS;
 if(ioctl(fd,VIDIOC_G_EXT_CTRLS,&batch)!=-1||errno!=EINVAL||batch.error_idx!=1||values[0].value!=-11)return -1;
 values[1].id=q.id;
 if(ioctl(fd,VIDIOC_S_EXT_CTRLS,&batch)!=-1||errno!=EACCES||batch.error_idx!=0)return -1;
 batch.which=V4L2_CTRL_WHICH_REQUEST_VAL;
 if(ioctl(fd,VIDIOC_G_EXT_CTRLS,&batch)!=-1||errno!=EACCES)return -1;
 printf("STATEFUL_CONTROLS minimumCapture=%d atomicRead=1 readonly=1 requestsRejected=1\n",minimum);return 0;
}
static int packet_next(AVFormatContext *format,AVBSFContext *bsf,int video,AVPacket *packet){
 for(;;){int r=av_bsf_receive_packet(bsf,packet);if(r==0||r!=AVERROR(EAGAIN))return r;
  AVPacket *input=av_packet_alloc();if(!input)return AVERROR(ENOMEM);
  do{av_packet_unref(input);r=av_read_frame(format,input);}while(r>=0&&input->stream_index!=video);
  if(r<0){av_packet_free(&input);av_bsf_send_packet(bsf,NULL);return av_bsf_receive_packet(bsf,packet);}
  r=av_bsf_send_packet(bsf,input);av_packet_free(&input);if(r<0)return r;
 }
}
int main(int argc,char **argv){
 setvbuf(stdout,NULL,_IOLBF,0);if(argc<4||argc>6)return 2;
 int restart=0,aliases=0;for(int i=4;i<argc;i++){if(!strcmp(argv[i],"--restart"))restart=1;else if(!strcmp(argv[i],"--aliases"))aliases=1;else return 2;}
 printf("STATEFUL_RUN id=%s\n",argv[2]);
 int fd=-1,result=1,video=-1,capture_ready=0,eof=0,last=0;unsigned frames=0,duplicates=0,regressions=0,events=0,stale_frames=0,free_input=65535;
 int64_t first_pts=0,last_pts=0;unsigned width=0,height=0;AVFormatContext *format=NULL;AVBSFContext *bsf=NULL;AVPacket *packet=av_packet_alloc();FILE *picture=NULL;
 struct storage input[16]={0},capture[6]={0};unsigned in=V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,out=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
 if(!packet||avformat_open_input(&format,argv[1],NULL,NULL)<0||avformat_find_stream_info(format,NULL)<0)goto done;
 video=av_find_best_stream(format,AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);if(video<0||format->streams[video]->codecpar->codec_id!=AV_CODEC_ID_H264)goto done;
 if(av_bsf_alloc(av_bsf_get_by_name("h264_mp4toannexb"),&bsf)<0||avcodec_parameters_copy(bsf->par_in,format->streams[video]->codecpar)<0)goto done;
 bsf->time_base_in=format->streams[video]->time_base;if(av_bsf_init(bsf)<0)goto done;
 if(av_seek_frame(format,video,av_rescale_q(30,(AVRational){1,1},format->streams[video]->time_base),AVSEEK_FLAG_BACKWARD)<0)goto done;
 fd=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);if(fd<0)goto done;
 struct v4l2_format f={.type=in};f.fmt.pix_mp.pixelformat=V4L2_PIX_FMT_H264;f.fmt.pix_mp.plane_fmt[0].sizeimage=4*1024*1024;
 if(ioctl(fd,VIDIOC_S_FMT,&f)<0||allocate(fd,in,16,input)<0)goto done;
 struct v4l2_event_subscription sub={.type=V4L2_EVENT_SOURCE_CHANGE};if(ioctl(fd,VIDIOC_SUBSCRIBE_EVENT,&sub)<0)goto done;
 unsigned completed=0;
 for(unsigned round=0;round<(restart?2u:1u);round++){
 int64_t begin=(round?40000000:30000000),end=begin+5000000;
 if(round){
  if(ioctl(fd,VIDIOC_STREAMOFF,&in)<0||ioctl(fd,VIDIOC_STREAMOFF,&out)<0)goto done;
  struct v4l2_buffer stale;
  if(buffer(fd,VIDIOC_DQBUF,in,0,0,0,&stale,NULL)!=-1||errno!=EAGAIN||buffer(fd,VIDIOC_DQBUF,out,0,0,0,&stale,NULL)!=-1||errno!=EAGAIN){errno=EPROTO;goto done;}
  av_packet_unref(packet);av_bsf_flush(bsf);
  if(av_seek_frame(format,video,av_rescale_q(begin,AV_TIME_BASE_Q,format->streams[video]->time_base),AVSEEK_FLAG_BACKWARD)<0)goto done;
  for(unsigned i=0;i<6;i++)if(buffer(fd,VIDIOC_QBUF,out,i,0,0,NULL,NULL)<0)goto done;
  if(ioctl(fd,VIDIOC_STREAMON,&out)<0||ioctl(fd,VIDIOC_STREAMON,&in)<0)goto done;
  eof=last=0;frames=duplicates=regressions=0;free_input=65535;first_pts=last_pts=0;
 }
 double start=now();
 while(!last&&now()-start<30){
  struct v4l2_buffer b;
  while(buffer(fd,VIDIOC_DQBUF,in,0,0,0,&b,NULL)==0){if(b.index>=16){errno=EPROTO;goto done;}free_input|=1u<<b.index;}
  if(errno!=EAGAIN)goto done;
  for(unsigned i=0;!eof&&i<16;i++)if(free_input&(1u<<i)){
   int r=packet_next(format,bsf,video,packet);
   if(r==AVERROR_EOF||(r==0&&packet->dts!=AV_NOPTS_VALUE&&av_rescale_q(packet->dts,format->streams[video]->time_base,AV_TIME_BASE_Q)>=end)){
    eof=1;av_packet_unref(packet);struct v4l2_decoder_cmd stop={.cmd=V4L2_DEC_CMD_STOP};if(ioctl(fd,VIDIOC_DECODER_CMD,&stop)<0)goto done;break;
   }
   if(r<0||packet->size<=0||(size_t)packet->size>input[i].size||packet->pts==AV_NOPTS_VALUE){errno=EINVAL;goto done;}
   int64_t pts=av_rescale_q(packet->pts,format->streams[video]->time_base,AV_TIME_BASE_Q);memcpy(input[i].map,packet->data,packet->size);
   if(buffer(fd,VIDIOC_QBUF,in,i,(unsigned)packet->size,pts,NULL,NULL)<0)goto done;free_input&=~(1u<<i);av_packet_unref(packet);
  }
  struct pollfd pollfd={.fd=fd,.events=POLLIN|POLLOUT|POLLPRI};if(poll(&pollfd,1,10)<0||pollfd.revents&POLLERR)goto done;
  if(pollfd.revents&POLLPRI){struct v4l2_event event;if(ioctl(fd,VIDIOC_DQEVENT,&event)<0)goto done;
   if(event.type!=V4L2_EVENT_SOURCE_CHANGE||event.u.src_change.changes!=V4L2_EVENT_SRC_CH_RESOLUTION||capture_ready){errno=EPROTO;goto done;}
   events++;f=(struct v4l2_format){.type=out};if(ioctl(fd,VIDIOC_G_FMT,&f)<0||f.fmt.pix_mp.pixelformat!=V4L2_PIX_FMT_NV12)goto done;
   width=f.fmt.pix_mp.width;height=f.fmt.pix_mp.height;
   if(controls(fd)<0)goto done;
   struct v4l2_selection crop={.type=V4L2_BUF_TYPE_VIDEO_CAPTURE,.target=V4L2_SEL_TGT_CROP};
   if(ioctl(fd,VIDIOC_G_SELECTION,&crop)<0||crop.r.left||crop.r.top||crop.r.width!=width||crop.r.height!=height){errno=EPROTO;goto done;}
   if(ioctl(fd,VIDIOC_S_FMT,&f)<0||allocate(fd,out,6,capture)<0)goto done;
 if(aliases){
  int plain=open("/dev/null",O_RDWR|O_CLOEXEC);if(plain<0)goto done;
  int copied=dup2(fd,plain),saved=errno;if(copied<0){close(plain);errno=saved;goto done;}
  if(close(fd)<0){close(plain);fd=-1;goto done;}fd=plain;
  int target=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);if(target<0)goto done;
  copied=dup3(fd,target,O_CLOEXEC);saved=errno;if(copied<0){close(target);errno=saved;goto done;}
  if(close(fd)<0){close(target);fd=-1;goto done;}fd=target;
  if(dup2(fd,fd)!=fd||!(fcntl(fd,F_GETFD)&FD_CLOEXEC))goto done;
  printf("STATEFUL_ALIASES dup2=1 dup3=1 displacedObjectReleased=1 cloexec=1 sourceClosed=1\n");
 }
   capture_ready=1;printf("STATEFUL_FORMAT width=%u height=%u sourceEvents=%u inputSlots=16 captureSlots=6\n",width,height,events);
  }
  if(capture_ready){unsigned used;
   while(buffer(fd,VIDIOC_DQBUF,out,0,0,0,&b,&used)==0){
    if(b.flags&V4L2_BUF_FLAG_LAST){if(used){errno=EPROTO;goto done;}last=1;break;}
    if(b.index>=6||used!=(size_t)width*height*3/2){errno=EPROTO;goto done;}
    int64_t pts=(int64_t)b.timestamp.tv_sec*1000000+b.timestamp.tv_usec;
    if(round&&pts<35000000){stale_frames++;errno=EPROTO;goto done;}
    if(pts>=begin&&pts<end){
     if(!frames){first_pts=pts;char target[4096];int n=snprintf(target,sizeof target,"%s%s",argv[3],round?".restart":"");if(n<0||(size_t)n>=sizeof target){errno=ENAMETOOLONG;goto done;}picture=fopen(target,"wb");if(!picture)goto done;fprintf(picture,"P5\n%u %u\n255\n",width,height);if(fwrite(capture[b.index].map,1,(size_t)width*height,picture)!=(size_t)width*height){errno=EIO;goto done;}fclose(picture);picture=NULL;}
     else{duplicates+=pts==last_pts;regressions+=pts<last_pts;}last_pts=pts;frames++;
    }
    if(buffer(fd,VIDIOC_QBUF,out,b.index,0,0,NULL,NULL)<0)goto done;
    if(restart&&!round&&frames==120){last=2;break;}
   }
   if(!last&&errno!=EAGAIN)goto done;
  }
  struct timespec pause={.tv_nsec=1000000};nanosleep(&pause,NULL);
 }
 printf("STATEFUL_%s frames=%u firstPtsUs=%lld lastPtsUs=%lld duplicates=%u regressions=%u drained=%d sourceEvents=%u wall=%.6f gpu=0\n",restart?"SEGMENT":"RESULT",frames,(long long)first_pts,(long long)last_pts,duplicates,regressions,last==1,events,now()-start);
 if(!last||frames!=(restart&&!round?120u:300u)||duplicates||regressions||events!=1){errno=EPROTO;goto done;}
 completed++;
 }
 result=0;
 if(restart)printf("STATEFUL_RESTART_RESULT segments=%u sameFd=1 retainedMappings=1 staleBuffers=0 staleFrames=%u sourceEvents=%u\n",completed,stale_frames,events);
done:
 if(result)printf("STATEFUL_ERROR errno=%d\n",errno);
 if(picture)fclose(picture);
 if(fd>=0){if(capture_ready)ioctl(fd,VIDIOC_STREAMOFF,&out);ioctl(fd,VIDIOC_STREAMOFF,&in);close(fd);}
 for(unsigned i=0;i<16;i++)if(input[i].map)munmap(input[i].map,input[i].size);
 for(unsigned i=0;i<6;i++)if(capture[i].map)munmap(capture[i].map,capture[i].size);
 av_packet_free(&packet);av_bsf_free(&bsf);avformat_close_input(&format);return result;
}
