#include "h264_dimensions.h"
#include <errno.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
struct bits { const unsigned char *p; size_t size, bit; int error; };
static uint32_t read_bits(struct bits *b, unsigned n) {
    if(n>32 || b->bit>b->size*8 || n>b->size*8-b->bit){b->error=1;return 0;}
    uint32_t value=0;
    for(unsigned i=0;i<n;i++,b->bit++)value=(value<<1)|((b->p[b->bit/8]>>(7-b->bit%8))&1);
    return value;
}
static uint32_t ue(struct bits *b) {
    unsigned zeros=0;
    while(!b->error && !read_bits(b,1)){if(++zeros>30){b->error=1;return 0;}}
    if(b->error)return 0;
    return ((1u<<zeros)-1)+read_bits(b,zeros);
}
static int64_t se(struct bits *b){uint32_t n=ue(b);return n&1 ? (int64_t)(n/2)+1 : -(int64_t)(n/2);}
static void scaling(struct bits *b,unsigned count){
    int last=8,next=8;
    for(unsigned i=0;i<count&&!b->error;i++){
        if(next){int64_t delta=se(b);if(delta < -128 || delta > 127){b->error=1;return;}next=(last+(int)delta+256)%256;}
        last=next?next:last;
    }
}
static int sps(const unsigned char *nal,size_t length,unsigned *width,unsigned *height){
    if(length<4 || length>65536){errno=EINVAL;return -1;}
    unsigned char *rbsp=malloc(length);if(!rbsp)return -1;
    size_t n=0;unsigned zeros=0;
    for(size_t i=0;i<length;i++){
        if(zeros>=2&&nal[i]==3){if(i+1>=length||nal[i+1]>3){free(rbsp);errno=EINVAL;return -1;}zeros=0;continue;}
        rbsp[n++]=nal[i];zeros=nal[i]==0?zeros+1:0;
    }
    struct bits b={.p=rbsp,.size=n};unsigned profile=read_bits(&b,8);
    read_bits(&b,8);read_bits(&b,8);if(ue(&b)>31)b.error=1;
    switch(profile){
    case 100:case 110:case 122:case 244:case 44:case 83:case 86:case 118:case 128:case 138:case 139:case 134:case 135:{
        unsigned chroma=ue(&b);if(chroma==3)read_bits(&b,1);
        unsigned luma=ue(&b),chroma_depth=ue(&b);read_bits(&b,1);
        if(chroma!=1||luma||chroma_depth){free(rbsp);errno=ENOTSUP;return -1;}
        if(read_bits(&b,1))for(unsigned i=0;i<8&&!b.error;i++)if(read_bits(&b,1))scaling(&b,i<6?16:64);
        break;
    }
    case 66:case 77:case 88:break;
    default:free(rbsp);errno=ENOTSUP;return -1;
    }
    if(ue(&b)>12)b.error=1;
    unsigned order=ue(&b);
    if(order==0){if(ue(&b)>12)b.error=1;}
    else if(order==1){read_bits(&b,1);se(&b);se(&b);unsigned count=ue(&b);if(count>255)b.error=1;for(unsigned i=0;i<count&&!b.error;i++)se(&b);}
    else if(order!=2)b.error=1;
    if(ue(&b)>16)b.error=1;
    read_bits(&b,1);
    uint64_t w=((uint64_t)ue(&b)+1)*16,h=((uint64_t)ue(&b)+1)*16;
    unsigned frame=read_bits(&b,1);if(!frame){free(rbsp);errno=ENOTSUP;return -1;}
    read_bits(&b,1);uint64_t left=0,right=0,top=0,bottom=0;
    if(read_bits(&b,1)){left=ue(&b);right=ue(&b);top=ue(&b);bottom=ue(&b);}
    /* Host packs the actual visible Image crop into tight I420, so the
     * Guest capture surface has no remaining padding/crop offset. */
    uint64_t x=(left+right)*2,y=(top+bottom)*2;
    int valid=!b.error&&w>x&&h>y&&w-x>=64&&w-x<=4096&&h-y>=64&&h-y<=2160;
    if(valid){*width=(unsigned)(w-x);*height=(unsigned)(h-y);}
    free(rbsp);if(!valid){errno=EINVAL;return -1;}return 1;
}
int spatial_h264_dimensions(const unsigned char *data,size_t size,unsigned *width,unsigned *height){
    if(!data||!width||!height||size>4u*1024u*1024u){errno=EINVAL;return -1;}
    for(size_t i=0;i+3<size;){
        if(data[i]||data[i+1]||data[i+2]!=1){i++;continue;}
        size_t start=i+3,end=start+1;
        for(;end+2<size;end++)if(!data[end]&&!data[end+1]&&data[end+2]==1)break;
        if(end+2>=size)end=size;
        if((data[start]&31)==7){if(data[start]&128){errno=EINVAL;return -1;}return sps(data+start+1,end-start-1,width,height);}
        i=end;
    }
    return 0;
}
