#include <jni.h>
#include <stdint.h>
#include <string.h>
#if defined(__aarch64__)
#include <arm_neon.h>
#endif

JNIEXPORT jboolean JNICALL Java_com_zkwz_spatialstudio_codec_CodecPixels_pack(
    JNIEnv *env, jobject self, jobject y, jobject u, jobject v,
    jintArray rows, jintArray pixels, jintArray starts, jintArray limits,
    jint width, jint height, jbyteArray output) {
    (void)self;
    if(width<64 || width>4096 || height<64 || height>2160 || (width&1) || (height&1) ||
        (*env)->GetArrayLength(env,output)!=width*height*3/2) return JNI_FALSE;
    jint row[3],pixel[3],start[3],limit[3];
    jintArray arrays[4]={rows,pixels,starts,limits};
    jint *values[4]={row,pixel,start,limit};
    for(int a=0;a<4;++a) {
        if((*env)->GetArrayLength(env,arrays[a])!=3) return JNI_FALSE;
        (*env)->GetIntArrayRegion(env,arrays[a],0,3,values[a]);
    }
    jobject objects[3]={y,u,v}; const uint8_t *source[3];
    for(int i=0;i<3;++i) {
        source[i]=(*env)->GetDirectBufferAddress(env,objects[i]);
        jlong capacity=(*env)->GetDirectBufferCapacity(env,objects[i]);
        int w=i?width/2:width, h=i?height/2:height;
        if(!source[i] || row[i]<=0 || pixel[i]<=0 || start[i]<0 || limit[i]<0 || capacity<limit[i]) return JNI_FALSE;
        uint64_t end=(uint64_t)start[i]+(uint64_t)(h-1)*row[i]+(uint64_t)(w-1)*pixel[i]+1;
        if(end>(uint64_t)limit[i]) return JNI_FALSE;
    }
    // No JNI, blocking calls or retained pointers while the output is pinned.
    uint8_t *destination=(*env)->GetPrimitiveArrayCritical(env,output,NULL);
    if(!destination) return JNI_FALSE;
    uint8_t *out=destination;
    for(int i=0;i<3;++i) {
        int w=i?width/2:width, h=i?height/2:height;
        if(pixel[i]==1 && row[i]==w) {
            size_t bytes=(size_t)w*h;
            memcpy(out,source[i]+start[i],bytes);
            out+=bytes;
            continue;
        }
        for(int line=0;line<h;++line) {
            const uint8_t *in=source[i]+start[i]+(size_t)line*row[i];
            if(pixel[i]==1) memcpy(out,in,w);
            else {
                int x=0;
#if defined(__aarch64__)
                if(pixel[i]==2) for(;x+16<w;x+=16) {
                    uint8x16x2_t pair=vld2q_u8(in+2*x);
                    vst1q_u8(out+x,pair.val[0]);
                }
#endif
                for(;x<w;++x) out[x]=in[(size_t)x*pixel[i]];
            }
            out+=w;
        }
    }
    (*env)->ReleasePrimitiveArrayCritical(env,output,destination,0);
    return JNI_TRUE;
}
