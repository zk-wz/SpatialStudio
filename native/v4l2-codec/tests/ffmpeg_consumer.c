/* Unmodified libavcodec's standard h264_v4l2m2m backend; no adapter API calls. */
#define _POSIX_C_SOURCE 200809L
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/pixdesc.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <stdint.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>
struct sample { int64_t first,last; unsigned frames,duplicates,regressions; FILE *capture; unsigned hold; };
static double now(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec+t.tv_nsec/1e9;}
static int receive(AVCodecContext *c,AVFrame *f,struct sample *s){
 int r;
 while((r=avcodec_receive_frame(c,f))==0){
  int64_t pts=av_rescale_q(f->pts,c->pkt_timebase,AV_TIME_BASE_Q);
  if(f->format!=AV_PIX_FMT_NV12||f->width!=3840||f->height!=2160||f->pts==AV_NOPTS_VALUE)return AVERROR(EINVAL);
  if(pts>=30000000&&pts<35000000){
   if(s->frames){s->duplicates+=pts==s->last;s->regressions+=pts<s->last;}else{s->first=pts;if(s->capture){fprintf(s->capture,"P5\n%d %d\n255\n",f->width,f->height);for(int y=0;y<f->height;y++)if(fwrite(f->data[0]+(size_t)y*f->linesize[0],1,f->width,s->capture)!=(size_t)f->width)return AVERROR(EIO);}}
   if(!s->frames&&s->hold){pid_t child=fork();if(child<0)return AVERROR(errno);if(!child)_exit(0);int status;if(waitpid(child,&status,0)!=child||status)return AVERROR(EIO);printf("STANDARD_FORK childClosed=1 parentContinues=1\n");uint64_t before=0,after=0;for(int y=0;y<f->height;y++)for(int x=0;x<f->width;x++)before=before*31+f->data[0][(size_t)y*f->linesize[0]+x];struct timespec hold={.tv_sec=s->hold};nanosleep(&hold,NULL);for(int y=0;y<f->height;y++)for(int x=0;x<f->width;x++)after=after*31+f->data[0][(size_t)y*f->linesize[0]+x];printf("STANDARD_HOLD seconds=%u stable=%d\n",s->hold,before==after);if(before!=after)return AVERROR(EIO);}
   s->last=pts;s->frames++;
  }
  av_frame_unref(f);
 }
 return r;
}
int main(int argc,char **argv){
 setvbuf(stdout,NULL,_IOLBF,0);if(argc<3||argc>5)return 2;
 printf("STANDARD_RUN id=%s decoder=h264_v4l2m2m ffmpeg=%s\n",argv[2],av_version_info());
 AVFormatContext *fmt=NULL;AVCodecContext *codec=NULL;AVPacket *packet=av_packet_alloc();AVFrame *frame=av_frame_alloc();struct sample s={0};int result=1,r,video;
 if(argc==5){if(strcmp(argv[4],"--hold"))return 2;s.hold=16;}
 if(argc>=4){s.capture=fopen(argv[3],"wb");if(!s.capture)goto done;}
 if(!packet||!frame||avformat_open_input(&fmt,argv[1],NULL,NULL)<0||avformat_find_stream_info(fmt,NULL)<0)goto done;
 video=av_find_best_stream(fmt,AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);if(video<0)goto done;
 const AVCodec *decoder=avcodec_find_decoder_by_name("h264_v4l2m2m");if(!decoder)goto done;
 codec=avcodec_alloc_context3(decoder);if(!codec||avcodec_parameters_to_context(codec,fmt->streams[video]->codecpar)<0)goto done;
 codec->pkt_timebase=fmt->streams[video]->time_base;
 if((r=avcodec_open2(codec,decoder,NULL))<0){printf("STANDARD_ERROR stage=open code=%d\n",r);goto done;}
 if(av_seek_frame(fmt,video,av_rescale_q(30,(AVRational){1,1},fmt->streams[video]->time_base),AVSEEK_FLAG_BACKWARD)<0)goto done;
 double start=now();int eof=0;
 while(now()-start<30){
  r=av_read_frame(fmt,packet);if(r<0)break;
  if(packet->stream_index!=video){av_packet_unref(packet);continue;}
  if(packet->dts!=AV_NOPTS_VALUE&&av_rescale_q(packet->dts,fmt->streams[video]->time_base,AV_TIME_BASE_Q)>=35000000){av_packet_unref(packet);break;}
  for(;;){r=avcodec_send_packet(codec,packet);if(r!=AVERROR(EAGAIN))break;r=receive(codec,frame,&s);if(r!=AVERROR(EAGAIN))goto error;if(now()-start>=30){r=AVERROR(ETIMEDOUT);goto error;}}
  av_packet_unref(packet);if(r<0)goto error;r=receive(codec,frame,&s);if(r!=AVERROR(EAGAIN))goto error;
 }
 if(now()-start>=30){r=AVERROR(ETIMEDOUT);goto error;}
 if((r=avcodec_send_packet(codec,NULL))<0)goto error;
 while(now()-start<30){r=receive(codec,frame,&s);if(r==AVERROR_EOF){eof=1;break;}if(r!=AVERROR(EAGAIN))goto error;struct timespec t={.tv_nsec=1000000};nanosleep(&t,NULL);}
 printf("STANDARD_RESULT frames=%u firstPtsUs=%lld lastPtsUs=%lld duplicates=%u regressions=%u drained=%d wall=%.6f format=NV12 gpu=0\n",s.frames,(long long)s.first,(long long)s.last,s.duplicates,s.regressions,eof,now()-start);
 result=!eof||s.frames!=300||s.duplicates||s.regressions;goto done;
error:printf("STANDARD_ERROR stage=decode code=%d\n",r);
done:
 av_frame_free(&frame);av_packet_free(&packet);avcodec_free_context(&codec);avformat_close_input(&fmt);if(s.capture)fclose(s.capture);return result;
}
