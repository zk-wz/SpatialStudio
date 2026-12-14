/* Explicit V4L2 dispatch consumer with real dma-buf EGL import; no kernel device claim. */
#define _GNU_SOURCE
#include "../codec_device.h"
#include "../../gpu-probes/common.h"
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <wayland-egl.h>
#include <libavformat/avformat.h>
#include <libavcodec/bsf.h>
#include <libavutil/avutil.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/ioctl.h>
#include <time.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
struct ready_frame { unsigned index,sequence;int64_t pts; };
struct playback {
 struct sv4l2_device *d;int posix_fd;AVFormatContext *format;AVBSFContext *bsf;AVStream *stream;int video;
 unsigned width,height;int exported[4];unsigned char *input[4],*output[4];size_t sizes[2][4];
 pthread_mutex_t mutex;pthread_cond_t condition;
 struct ready_frame ready[4];unsigned head,count,release_mask;int stop,error;
 uint64_t delivered,submitted;int64_t duplicate,regress,last_pts;
};
static double now(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec+t.tv_nsec/1e9;}
static int device_ioctl(struct playback *p,unsigned long request,void *arg){return p->posix_fd>=0?ioctl(p->posix_fd,request,arg):sv4l2_ioctl(p->d,request,arg);}
static int device_poll(struct playback *p,int timeout){if(p->posix_fd<0)return sv4l2_poll(p->d,timeout);struct pollfd fd={.fd=p->posix_fd,.events=POLLIN|POLLOUT|POLLPRI};int r=poll(&fd,1,timeout);if(r<0)return -1;if(fd.revents&POLLERR){errno=EIO;return -1;}return fd.revents;}
static int buffer_call(struct playback *p,unsigned long op,unsigned type,unsigned index,unsigned bytes,int64_t pts,struct v4l2_buffer *result) {
 struct v4l2_plane plane={.bytesused=bytes};struct v4l2_buffer b={.type=type,.memory=V4L2_MEMORY_MMAP,.index=index,.length=1,.m.planes=&plane};b.timestamp.tv_sec=pts/1000000;b.timestamp.tv_usec=pts%1000000;
 int r=device_ioctl(p,op,&b);if(result){*result=b;result->m.planes=NULL;}return r;
}
static int queue_setup(struct playback *p,unsigned type,unsigned pixel) {
 struct v4l2_format f={.type=type};f.fmt.pix_mp.width=p->width;f.fmt.pix_mp.height=p->height;f.fmt.pix_mp.pixelformat=pixel;
 if(device_ioctl(p,VIDIOC_S_FMT,&f)<0)return -1;
 struct v4l2_requestbuffers r={.type=type,.memory=V4L2_MEMORY_MMAP,.count=4};return device_ioctl(p,VIDIOC_REQBUFS,&r);
}
static int next_packet(struct playback *p,AVPacket *packet) {
 for(;;){int r=av_bsf_receive_packet(p->bsf,packet);if(r==0)return 0;if(r!=AVERROR(EAGAIN))return r;
  AVPacket *input=av_packet_alloc();if(!input)return AVERROR(ENOMEM);
  do {av_packet_unref(input);r=av_read_frame(p->format,input);}while(r>=0&&input->stream_index!=p->video);
  if(r<0){av_packet_free(&input);av_bsf_send_packet(p->bsf,NULL);return av_bsf_receive_packet(p->bsf,packet);}
  r=av_bsf_send_packet(p->bsf,input);av_packet_free(&input);if(r<0)return r;
 }
}
static void *decode_thread(void *arg) {
 struct playback *p=arg;unsigned free_inputs=15;int eof=0;AVPacket *packet=av_packet_alloc();if(!packet){pthread_mutex_lock(&p->mutex);p->error=ENOMEM;pthread_cond_signal(&p->condition);pthread_mutex_unlock(&p->mutex);return NULL;}
 for(;;){pthread_mutex_lock(&p->mutex);int stop=p->stop;unsigned release=p->release_mask;p->release_mask=0;pthread_mutex_unlock(&p->mutex);if(stop)break;
  for(unsigned i=0;i<4;i++)if(release&(1u<<i))if(buffer_call(p,VIDIOC_QBUF,V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE,i,0,0,NULL)<0)goto failed;
  struct v4l2_buffer b;while(buffer_call(p,VIDIOC_DQBUF,V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,0,0,0,&b)==0)free_inputs|=1u<<b.index;
  if(errno!=EAGAIN)goto failed;
  for(unsigned i=0;i<4;i++)if(!eof&&(free_inputs&(1u<<i))){
   int r=next_packet(p,packet);if(r==AVERROR_EOF){eof=1;struct v4l2_decoder_cmd cmd={.cmd=V4L2_DEC_CMD_STOP};if(device_ioctl(p,VIDIOC_DECODER_CMD,&cmd)<0)goto failed;break;}
   if(r<0){errno=EIO;goto failed;}
   if(packet->size<=0||(size_t)packet->size>p->sizes[0][i]||packet->pts==AV_NOPTS_VALUE){errno=EINVAL;goto failed;}
   int64_t pts=av_rescale_q(packet->pts,p->stream->time_base,AV_TIME_BASE_Q);memcpy(p->input[i],packet->data,(size_t)packet->size);
   if(buffer_call(p,VIDIOC_QBUF,V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,i,(unsigned)packet->size,pts,NULL)<0)goto failed;
   free_inputs&=~(1u<<i);av_packet_unref(packet);pthread_mutex_lock(&p->mutex);p->submitted++;pthread_mutex_unlock(&p->mutex);
  }
  int ready=device_poll(p,1);if(ready<0)goto failed;
  while(buffer_call(p,VIDIOC_DQBUF,V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE,0,0,0,&b)==0){int64_t pts=(int64_t)b.timestamp.tv_sec*1000000+b.timestamp.tv_usec;
   if(pts<30000000){if(buffer_call(p,VIDIOC_QBUF,V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE,b.index,0,0,NULL)<0)goto failed;continue;}
   pthread_mutex_lock(&p->mutex);
   if(p->count>=4){pthread_mutex_unlock(&p->mutex);errno=EOVERFLOW;goto failed;}
   if(p->last_pts!=INT64_MIN){p->duplicate+=pts==p->last_pts;p->regress+=pts<p->last_pts;}p->last_pts=pts;
   p->ready[(p->head+p->count)%4]=(struct ready_frame){b.index,b.sequence,pts};p->count++;p->delivered++;pthread_cond_signal(&p->condition);pthread_mutex_unlock(&p->mutex);
  }
  if(errno!=EAGAIN)goto failed;
  if(ready&POLLHUP)break;
  struct timespec nap={.tv_nsec=1000000};nanosleep(&nap,NULL);
 }
 av_packet_free(&packet);return NULL;
failed:
 pthread_mutex_lock(&p->mutex);p->error=errno?errno:EIO;pthread_cond_signal(&p->condition);pthread_mutex_unlock(&p->mutex);av_packet_free(&packet);return NULL;
}
static GLuint shader(GLenum type,const char *text){GLuint s=glCreateShader(type);glShaderSource(s,1,&text,NULL);glCompileShader(s);GLint ok=0;glGetShaderiv(s,GL_COMPILE_STATUS,&ok);if(!ok){glDeleteShader(s);return 0;}return s;}
static int render(struct playback *p,int duration,const char *capture,int strict) {
 struct probe_wl window;if(probe_wl_init(&window,strict?"V4L2 decode consumer - dma-buf EGL":"V4L2 decode consumer - CPU upload diagnostic")<0)return -1;
 EGLDisplay display=eglGetDisplay((EGLNativeDisplayType)window.display);EGLint major,minor;if(!eglInitialize(display,&major,&minor)||!eglBindAPI(EGL_OPENGL_ES_API))return -1;
 EGLint attrs[]={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_NONE};EGLConfig config;EGLint count;
 if(!eglChooseConfig(display,attrs,&config,1,&count)||count!=1)return -1;
 struct wl_egl_window *native=wl_egl_window_create(window.surface,window.width,window.height);EGLSurface surface=eglCreateWindowSurface(display,config,(EGLNativeWindowType)native,NULL);
 EGLint context_attrs[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE};EGLContext context=eglCreateContext(display,config,EGL_NO_CONTEXT,context_attrs);
 if(surface==EGL_NO_SURFACE||context==EGL_NO_CONTEXT||!eglMakeCurrent(display,surface,surface,context))return -1;
 const char *renderer=(const char *)glGetString(GL_RENDERER);printf("VIDEO_GPU renderer=%s dmaBufImport=%d\n",renderer,strstr(eglQueryString(display,EGL_EXTENSIONS),"EGL_EXT_image_dma_buf_import")!=NULL);
 if(!renderer||!strstr(renderer,"zink")){errno=ENOTSUP;return -1;}eglSwapInterval(display,1);
 EGLImageKHR images[4]={EGL_NO_IMAGE_KHR,EGL_NO_IMAGE_KHR,EGL_NO_IMAGE_KHR,EGL_NO_IMAGE_KHR};
 PFNEGLCREATEIMAGEKHRPROC createImage=(PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR");
 PFNEGLCREATESYNCKHRPROC createSync=(PFNEGLCREATESYNCKHRPROC)eglGetProcAddress("eglCreateSyncKHR");
 PFNEGLCLIENTWAITSYNCKHRPROC waitSync=(PFNEGLCLIENTWAITSYNCKHRPROC)eglGetProcAddress("eglClientWaitSyncKHR");
 PFNEGLDESTROYSYNCKHRPROC destroySync=(PFNEGLDESTROYSYNCKHRPROC)eglGetProcAddress("eglDestroySyncKHR");
 PFNGLEGLIMAGETARGETTEXTURE2DOESPROC imageTexture=(PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES");
 if(strict){
  if(!strstr(eglQueryString(display,EGL_EXTENSIONS),"EGL_EXT_image_dma_buf_import")||!strstr((const char *)glGetString(GL_EXTENSIONS),"GL_OES_EGL_image_external")||!createImage||!imageTexture||!createSync||!waitSync||!destroySync){printf("VIDEO_CONTRACT status=UNSUPPORTED stage=EGL_IMPORT_EXTENSIONS cpuUpload=0\n");return -1;}
  for(unsigned i=0;i<4;i++){
   EGLint a[]={EGL_WIDTH,(EGLint)p->width,EGL_HEIGHT,(EGLint)p->height,EGL_LINUX_DRM_FOURCC_EXT,0x3231564e,EGL_DMA_BUF_PLANE0_FD_EXT,p->exported[i],EGL_DMA_BUF_PLANE0_OFFSET_EXT,0,EGL_DMA_BUF_PLANE0_PITCH_EXT,(EGLint)p->width,EGL_DMA_BUF_PLANE1_FD_EXT,p->exported[i],EGL_DMA_BUF_PLANE1_OFFSET_EXT,(EGLint)(p->width*p->height),EGL_DMA_BUF_PLANE1_PITCH_EXT,(EGLint)p->width,EGL_YUV_COLOR_SPACE_HINT_EXT,EGL_ITU_REC709_EXT,EGL_SAMPLE_RANGE_HINT_EXT,EGL_YUV_NARROW_RANGE_EXT,EGL_NONE};
   images[i]=createImage(display,EGL_NO_CONTEXT,EGL_LINUX_DMA_BUF_EXT,NULL,a);
   if(images[i]==EGL_NO_IMAGE_KHR){printf("VIDEO_CONTRACT status=UNSUPPORTED stage=EGL_LINUX_DMA_BUF_EXT eglError=0x%x cpuUpload=0\n",eglGetError());return -1;}
  }
  printf("VIDEO_CONTRACT status=IMAGES_CREATED exportedDmaBufs=4 cpuUpload=0\n");
 }
 GLuint vs=shader(GL_VERTEX_SHADER,"attribute vec2 p;varying vec2 t;void main(){gl_Position=vec4(p,0.,1.);t=vec2((p.x+1.)*.5,(1.-p.y)*.5);}");
 GLuint fs=shader(GL_FRAGMENT_SHADER,"precision mediump float;varying vec2 t;uniform sampler2D y;uniform sampler2D uv;void main(){float l=(texture2D(y,t).r-16./255.)*1.16438356;vec2 c=texture2D(uv,t).ra-vec2(128./255.);gl_FragColor=vec4(l+1.79274107*c.y,l-.21324861*c.x-.53290933*c.y,l+2.11240179*c.x,1.);}");
 if(strict){glDeleteShader(fs);fs=shader(GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying vec2 t;uniform samplerExternalOES y;void main(){gl_FragColor=texture2D(y,t);}");}
 if(!vs||!fs)return -1;GLuint program=glCreateProgram();glAttachShader(program,vs);glAttachShader(program,fs);glBindAttribLocation(program,0,"p");glLinkProgram(program);GLint ok;glGetProgramiv(program,GL_LINK_STATUS,&ok);if(!ok)return -1;
 glUseProgram(program);glUniform1i(glGetUniformLocation(program,"y"),0);glUniform1i(glGetUniformLocation(program,"uv"),1);GLuint textures[2];glGenTextures(2,textures);glPixelStorei(GL_UNPACK_ALIGNMENT,1);
 for(unsigned i=0;!strict&&i<2;i++){glActiveTexture(GL_TEXTURE0+i);glBindTexture(GL_TEXTURE_2D,textures[i]);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);glTexImage2D(GL_TEXTURE_2D,0,i?GL_LUMINANCE_ALPHA:GL_LUMINANCE,p->width/(i?2:1),p->height/(i?2:1),0,i?GL_LUMINANCE_ALPHA:GL_LUMINANCE,GL_UNSIGNED_BYTE,NULL);}
 GLfloat verts[]={-1,-1,1,-1,-1,1,1,1};glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,verts);glEnableVertexAttribArray(0);
 pthread_t thread;if(pthread_create(&thread,NULL,decode_thread,p)!=0)return -1;
 uint64_t frames=0;double start=0,budget=now(),first_swap=0;int64_t first_pts=0,last_pts=0;int failed=0;
 while(window.running&&!g_probe_term&&now()-budget<duration+30){struct ready_frame frame;
  pthread_mutex_lock(&p->mutex);if(!p->count&&!p->error){struct timespec until;clock_gettime(CLOCK_REALTIME,&until);until.tv_nsec+=50000000;if(until.tv_nsec>=1000000000){until.tv_sec++;until.tv_nsec-=1000000000;}pthread_cond_timedwait(&p->condition,&p->mutex,&until);}
  if(p->error){printf("VIDEO_ERROR decode_errno=%d\n",p->error);failed=1;pthread_mutex_unlock(&p->mutex);break;}
  if(!p->count){pthread_mutex_unlock(&p->mutex);continue;}frame=p->ready[p->head];p->head=(p->head+1)%4;p->count--;pthread_mutex_unlock(&p->mutex);
  if(!frames){start=now();first_pts=frame.pts;}last_pts=frame.pts;
  wl_egl_window_resize(native,window.width,window.height,0,0);glViewport(0,0,window.width,window.height);glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT);
  int w=window.width,h=(int)((int64_t)w*p->height/p->width);if(h>window.height){h=window.height;w=(int)((int64_t)h*p->width/p->height);}glViewport((window.width-w)/2,(window.height-h)/2,w,h);
  if(strict){glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_EXTERNAL_OES,textures[0]);glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);imageTexture(GL_TEXTURE_EXTERNAL_OES,images[frame.index]);}
  for(unsigned i=0;!strict&&i<2;i++){glActiveTexture(GL_TEXTURE0+i);glBindTexture(GL_TEXTURE_2D,textures[i]);glTexSubImage2D(GL_TEXTURE_2D,0,0,0,p->width/(i?2:1),p->height/(i?2:1),i?GL_LUMINANCE_ALPHA:GL_LUMINANCE,GL_UNSIGNED_BYTE,p->output[frame.index]+(i?(size_t)p->width*p->height:0));}
  glDrawArrays(GL_TRIANGLE_STRIP,0,4);
  EGLSyncKHR fence=EGL_NO_SYNC_KHR;
  if(strict){fence=createSync(display,EGL_SYNC_FENCE_KHR,NULL);if(fence==EGL_NO_SYNC_KHR){failed=1;break;}glFlush();}
  if(!frames&&capture){size_t bytes=(size_t)window.width*window.height*4;unsigned char *rgb=malloc(bytes);if(!rgb){failed=1;break;}glReadPixels(0,0,window.width,window.height,GL_RGBA,GL_UNSIGNED_BYTE,rgb);FILE *f=fopen(capture,"wb");if(!f){free(rgb);failed=1;break;}fprintf(f,"P6\n%d %d\n255\n",window.width,window.height);for(int row=window.height-1;row>=0;row--)for(int x=0;x<window.width;x++)fwrite(rgb+((size_t)row*window.width+x)*4,1,3,f);fclose(f);free(rgb);printf("VIDEO_CAPTURE ptsUs=%lld width=%d height=%d\n",(long long)frame.pts,window.width,window.height);}
  GLenum error=glGetError();if(error!=GL_NO_ERROR){printf("VIDEO_ERROR gl=%u\n",error);failed=1;break;}
  probe_arm_frame_cb(&window);if(!eglSwapBuffers(display,surface)){failed=1;break;}if(probe_wait_frame(&window)<0){failed=1;break;}
  if(strict){EGLint status=waitSync(display,fence,0,500000000);destroySync(display,fence);if(status!=EGL_CONDITION_SATISFIED_KHR){printf("VIDEO_ERROR fenceWait=%d\n",status);failed=1;break;}}frames++;if(frames==1)first_swap=now();
  pthread_mutex_lock(&p->mutex);p->release_mask|=1u<<frame.index;pthread_cond_signal(&p->condition);pthread_mutex_unlock(&p->mutex);
  if(frames%60==0)printf("VIDEO_PROGRESS swaps=%llu wall=%.6f ptsUs=%lld\n",(unsigned long long)frames,now()-start,(long long)frame.pts);
  if(now()-start>=duration)break;
 }
 pthread_mutex_lock(&p->mutex);p->stop=1;pthread_mutex_unlock(&p->mutex);pthread_join(thread,NULL);
 double wall=now()-first_swap;printf("VIDEO_RESULT submitted=%llu delivered=%llu gpuSwaps=%llu postFirstSwapWall=%.6f swapFps=%.6f videoSpan=%.6f duplicatePts=%lld regressingPts=%lld transport=cpu_copy_nv12 renderer=zink consumption=%s\n",(unsigned long long)p->submitted,(unsigned long long)p->delivered,(unsigned long long)frames,wall,frames>1?(frames-1)/wall:0.,(last_pts-first_pts)/1e6,(long long)p->duplicate,(long long)p->regress,strict?"v4l2-dmabuf-egl":"cpu-upload-diagnostic");
 PFNEGLDESTROYIMAGEKHRPROC destroyImage=(PFNEGLDESTROYIMAGEKHRPROC)eglGetProcAddress("eglDestroyImageKHR");for(unsigned i=0;i<4;i++)if(images[i]!=EGL_NO_IMAGE_KHR&&destroyImage)destroyImage(display,images[i]);glDeleteTextures(2,textures);glDeleteProgram(program);glDeleteShader(vs);glDeleteShader(fs);
 eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);eglDestroyContext(display,context);eglDestroySurface(display,surface);eglTerminate(display);wl_egl_window_destroy(native);probe_wl_teardown(&window);return failed||!frames||p->duplicate||p->regress?-1:0;
}
int main(int argc,char **argv) {
 setvbuf(stdout,NULL,_IOLBF,0);signal(SIGTERM,probe_term_handler);signal(SIGINT,probe_term_handler);
 if(argc<5||argc>6)return 2;int posix=!strcmp(argv[2],"posix-contract"),strict=posix||!strcmp(argv[2],"chromium-contract");if(!strict&&strcmp(argv[2],"cpu-upload-diagnostic"))return 2;int duration=atoi(argv[3]);if(duration<5||duration>60)return 2;
 printf("VIDEO_RUN id=%s mode=%s\n",argv[4],argv[2]);struct playback p={.posix_fd=-1,.last_pts=INT64_MIN};for(unsigned i=0;i<4;i++)p.exported[i]=-1;pthread_mutex_init(&p.mutex,NULL);pthread_cond_init(&p.condition,NULL);
 const char *uid=getenv("SPATIAL_CODEC_UID"),*socket=getenv("SPATIAL_CODEC_SOCKET");if(!uid||!socket)return 2;char *end;unsigned long u=strtoul(uid,&end,10);if(*end||u>UINT_MAX)return 2;
 if(avformat_open_input(&p.format,argv[1],NULL,NULL)<0||avformat_find_stream_info(p.format,NULL)<0)return 1;
 p.video=av_find_best_stream(p.format,AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);if(p.video<0)return 1;p.stream=p.format->streams[p.video];p.width=p.stream->codecpar->width;p.height=p.stream->codecpar->height;
 if(p.stream->codecpar->codec_id!=AV_CODEC_ID_H264)return 2;
 if(posix){p.posix_fd=open("/dev/video-spatialstudio-decoder",O_RDWR|O_NONBLOCK|O_CLOEXEC);if(p.posix_fd<0)goto failed;}else{p.d=sv4l2_create(socket,(unsigned)u,60);if(!p.d)return 1;}
 if(queue_setup(&p,V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,V4L2_PIX_FMT_H264)<0||queue_setup(&p,V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE,V4L2_PIX_FMT_NV12)<0)goto failed;
 for(int q=0;q<2;q++)for(unsigned i=0;i<4;i++){struct v4l2_plane plane;struct v4l2_buffer b={.type=q?V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE:V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,.memory=V4L2_MEMORY_MMAP,.index=i,.length=1,.m.planes=&plane};if(device_ioctl(&p,VIDIOC_QUERYBUF,&b)<0)goto failed;p.sizes[q][i]=plane.length;unsigned char *map=(posix?mmap(NULL,plane.length,PROT_READ|PROT_WRITE,MAP_SHARED,p.posix_fd,plane.m.mem_offset):sv4l2_mmap(p.d,plane.length,PROT_READ|PROT_WRITE,MAP_SHARED,plane.m.mem_offset));if(map==MAP_FAILED)goto failed;if(q)p.output[i]=map;else p.input[i]=map;if(q&&device_ioctl(&p,VIDIOC_QBUF,&b)<0)goto failed;}
 unsigned in=V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE,out=V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;if(device_ioctl(&p,VIDIOC_STREAMON,&in)<0||device_ioctl(&p,VIDIOC_STREAMON,&out)<0)goto failed;
 if(posix)printf("VIDEO_DEVICE format=NV12 memory=MMAP dispatch=libc-diagnostic kernelDevice=0\n");else printf("VIDEO_DEVICE codec=%s format=NV12 memory=MMAP dispatch=explicit-userspace kernelDevice=0\n",sv4l2_codec_name(p.d));
 for(unsigned i=0;i<4;i++){p.exported[i]=-1;struct v4l2_exportbuffer b={.type=out,.index=i,.plane=0,.flags=O_CLOEXEC};int r=device_ioctl(&p,VIDIOC_EXPBUF,&b);
  if(r<0&&strict){int error=errno;printf("VIDEO_CONTRACT status=UNSUPPORTED stage=VIDIOC_EXPBUF errno=%d cpuUpload=0\n",error);sv4l2_destroy(p.d);avformat_close_input(&p.format);return 3;}
  if(r==0)p.exported[i]=b.fd;
 }
 if(strict)printf("VIDEO_EXPORT actualDmaBufs=4 producer=DMA_HEAP_SYSTEM flags=CLOEXEC\n");
 if(av_bsf_alloc(av_bsf_get_by_name("h264_mp4toannexb"),&p.bsf)<0||avcodec_parameters_copy(p.bsf->par_in,p.stream->codecpar)<0)goto failed;p.bsf->time_base_in=p.stream->time_base;if(av_bsf_init(p.bsf)<0)goto failed;
 if(av_seek_frame(p.format,p.video,av_rescale_q(30,(AVRational){1,1},p.stream->time_base),AVSEEK_FLAG_BACKWARD)<0)goto failed;
 int r=render(&p,duration,argc==6?argv[5]:NULL,strict);if(r<0)printf("VIDEO_ERROR render_errno=%d\n",errno);for(unsigned i=0;i<4;i++)if(p.exported[i]>=0)close(p.exported[i]);for(unsigned i=0;i<4;i++){if(p.input[i])munmap(p.input[i],p.sizes[0][i]);if(p.output[i])munmap(p.output[i],p.sizes[1][i]);}if(p.posix_fd>=0)close(p.posix_fd);sv4l2_destroy(p.d);av_bsf_free(&p.bsf);avformat_close_input(&p.format);pthread_mutex_destroy(&p.mutex);pthread_cond_destroy(&p.condition);return r<0?1:0;
failed:printf("VIDEO_ERROR init_errno=%d\n",errno);if(p.posix_fd>=0)close(p.posix_fd);sv4l2_destroy(p.d);return 1;
}
