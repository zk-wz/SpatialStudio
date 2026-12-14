/* Invoke installed Arch FFmpeg unchanged; no libavcodec or adapter API linkage. */
#define _POSIX_C_SOURCE 200809L
#include <stdio.h>
#include <unistd.h>
int main(int argc,char **argv){
 if(argc!=3)return 2;
 printf("STOCK_RUN id=%s consumer=installed-arch-ffmpeg\n",argv[2]);fflush(stdout);
 execl("/usr/bin/ffmpeg","ffmpeg","-nostdin","-hide_banner","-loglevel","info","-nostats","-c:v","h264_v4l2m2m","-ss","30","-i",argv[1],"-t","5","-an","-frames:v","300","-progress","pipe:1","-f","null","-",(char*)NULL);
 puts("STOCK_ERROR stage=exec");return 1;
}
