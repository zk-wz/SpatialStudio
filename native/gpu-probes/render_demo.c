/* Interactive GPU comparison fixture; no readback, software renderer or new Guest session. */
#define _POSIX_C_SOURCE 200809L
#include <time.h>
#include <math.h>
#include <errno.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <wayland-egl.h>
#include "common.h"

static struct probe_wl st;
static struct wl_seat *seat;
static struct wl_pointer *pointer;
static float mouse_x=-1,mouse_y=-1,hover[3],press[3];
static int held=-1,paused=0,fast=0,text_dirty=1;
static double click_time=-100;
static double seconds(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec+t.tv_nsec/1e9;}
/* Dispatch close/input/release events with a finite poll, including while paused. */
static int pump(void){
 while(wl_display_prepare_read(st.display)!=0){
  if(errno!=EAGAIN||wl_display_dispatch_pending(st.display)<0)return -1;
 }
 int flushed=wl_display_flush(st.display);
 if(flushed<0&&errno!=EAGAIN){wl_display_cancel_read(st.display);return -1;}
 struct pollfd fd={.fd=wl_display_get_fd(st.display),.events=POLLIN|(flushed<0?POLLOUT:0)};
 int ready=poll(&fd,1,200);
 if(ready>0&&(fd.revents&POLLIN)){if(wl_display_read_events(st.display)<0)return -1;}
 else wl_display_cancel_read(st.display);
 if(ready>0&&(fd.revents&(POLLERR|POLLHUP|POLLNVAL)))return -1;
 return wl_display_dispatch_pending(st.display);
}
static int hit(void){if(mouse_y<460||mouse_y>=532)return -1;for(int i=0;i<3;i++)if(mouse_x>=48+i*304&&mouse_x<304+i*304)return i;return -1;}
static void enter(void*d,struct wl_pointer*p,uint32_t serial,struct wl_surface*s,wl_fixed_t x,wl_fixed_t y){(void)d;(void)p;(void)serial;(void)s;mouse_x=wl_fixed_to_double(x)*960/st.width;mouse_y=wl_fixed_to_double(y)*640/st.height;}
static void leave(void*d,struct wl_pointer*p,uint32_t serial,struct wl_surface*s){(void)d;(void)p;(void)serial;(void)s;mouse_x=mouse_y=-1;held=-1;}
static void motion(void*d,struct wl_pointer*p,uint32_t time,wl_fixed_t x,wl_fixed_t y){(void)d;(void)p;(void)time;mouse_x=wl_fixed_to_double(x)*960/st.width;mouse_y=wl_fixed_to_double(y)*640/st.height;}
static void button(void*d,struct wl_pointer*p,uint32_t serial,uint32_t time,uint32_t key,uint32_t state){
 (void)d;(void)p;(void)serial;(void)time;if(key!=0x110)return;
 if(state==WL_POINTER_BUTTON_STATE_PRESSED){held=hit();return;}
 int action=hit();if(action>=0&&action==held){if(action==0)click_time=seconds();else if(action==1)paused=!paused;else fast=!fast;text_dirty=1;}held=-1;
}
static void axis(void*d,struct wl_pointer*p,uint32_t time,uint32_t axis,wl_fixed_t value){(void)d;(void)p;(void)time;(void)axis;(void)value;}
static const struct wl_pointer_listener input={.enter=enter,.leave=leave,.motion=motion,.button=button,.axis=axis};
static void capabilities(void*d,struct wl_seat*s,uint32_t caps){(void)d;if((caps&WL_SEAT_CAPABILITY_POINTER)&&!pointer){pointer=wl_seat_get_pointer(s);wl_pointer_add_listener(pointer,&input,NULL);}else if(!(caps&WL_SEAT_CAPABILITY_POINTER)&&pointer){wl_pointer_destroy(pointer);pointer=NULL;held=-1;mouse_x=mouse_y=-1;}}
static void seat_name(void*d,struct wl_seat*s,const char*n){(void)d;(void)s;(void)n;}
static const struct wl_seat_listener seat_events={.capabilities=capabilities,.name=seat_name};
static void global(void*d,struct wl_registry*r,uint32_t name,const char*type,uint32_t v){(void)d;(void)v;if(!strcmp(type,"wl_seat")&&!seat){seat=wl_registry_bind(r,name,&wl_seat_interface,1);wl_seat_add_listener(seat,&seat_events,NULL);}}
static void removed(void*d,struct wl_registry*r,uint32_t n){(void)d;(void)r;(void)n;}
static const struct wl_registry_listener registry_events={.global=global,.global_remove=removed};
static GLuint shader(GLenum kind,const char*src){GLuint s=glCreateShader(kind);glShaderSource(s,1,&src,NULL);glCompileShader(s);GLint ok;glGetShaderiv(s,GL_COMPILE_STATUS,&ok);if(!ok){char log[1024];glGetShaderInfoLog(s,sizeof log,NULL,log);fprintf(stderr,"render-demo shader: %s\n",log);exit(2);}return s;}
static GLuint program(const char*fragment){const char*vert="attribute vec2 position;void main(){gl_Position=vec4(position,0.,1.);}";GLuint p=glCreateProgram(),v=shader(GL_VERTEX_SHADER,vert),f=shader(GL_FRAGMENT_SHADER,fragment);glAttachShader(p,v);glAttachShader(p,f);glBindAttribLocation(p,0,"position");glLinkProgram(p);glDeleteShader(v);glDeleteShader(f);GLint ok;glGetProgramiv(p,GL_LINK_STATUS,&ok);if(!ok)exit(2);return p;}
static const char*scene=
"precision highp float;uniform vec2 size;uniform float time;uniform float pulse;uniform vec3 hover;uniform vec3 pressed;"
"float box(vec2 p,vec2 a,vec2 b){return step(a.x,p.x)*step(a.y,p.y)*step(p.x,b.x)*step(p.y,b.y);}"
"void main(){vec2 p=vec2(gl_FragCoord.x/size.x,1.-gl_FragCoord.y/size.y)*vec2(960.,640.);vec3 c=vec3(.953,.961,.973);"
"if(box(p,vec2(48.,144.),vec2(912.,400.))>.5){c=vec3(.063,.149,.227);float slot=floor((p.x-80.)/64.);float x=80.+slot*64.;if(slot>=0.&&slot<13.){if(abs(p.x-x)<.5)c=vec3(.157,.255,.329);float h=24.+72.*(.5+.5*sin(time*1.4+slot*.6));if(box(p,vec2(x,384.-h),vec2(x+24.,384.))>.5)c=mix(c,vec3(.212,.553,1.),.55);}float sweep=48.+mod(time,4.)/4.*864.;if(abs(p.x-sweep)<1.)c=vec3(.384,.875,.737);vec2 ball=vec2(480.+350.*sin(time*1.5707963),260.+64.*sin(time*3.1415926));c=mix(c,vec3(.384,.875,.737),1.-smoothstep(17.5,18.5,length(p-ball)));if(pulse>0.){float ring=1.-smoothstep(1.5,2.5,abs(length(p-vec2(480.,260.))-(24.+(1.-pulse)*120.)));c=mix(c,vec3(.212,.553,1.),ring*pulse);}}"
"for(int i=0;i<3;i++){float x=48.+float(i)*304.;float h=i==0?hover.x:(i==1?hover.y:hover.z);float d=i==0?pressed.x:(i==1?pressed.y:pressed.z);vec2 a=vec2(x,460.)+vec2(4.,2.)*d;vec2 b=vec2(x+256.,532.)-vec2(4.,2.)*d;if(box(p,a,b)>.5)c=mix(vec3(.13,.46,.96),vec3(.32,.63,1.),h*.55-d*.2);}gl_FragColor=vec4(c,1.);}";
/* Tiny fixed alphabet, uploaded as static GPU triangles, only rebuilt on label changes. */
static const unsigned char letters[26][5]={
{126,9,9,9,126},{127,73,73,73,54},{62,65,65,65,34},{127,65,65,34,28},{127,73,73,73,65},{127,9,9,9,1},{62,65,73,73,122},{127,8,8,8,127},{0,65,127,65,0},{32,64,65,63,1},{127,8,20,34,65},{127,64,64,64,64},{127,2,12,2,127},{127,4,8,16,127},{62,65,65,65,62},{127,9,9,9,6},{62,65,81,33,94},{127,9,25,41,70},{70,73,73,73,49},{1,1,127,1,1},{63,64,64,64,63},{31,32,64,32,31},{63,64,56,64,63},{99,20,8,20,99},{7,8,112,8,7},{97,81,73,69,67}};
static float text_vertices[24000];static int vertex_count,header_count;
static void label(const char*s,float x,float y,float scale){for(;*s;s++,x+=6*scale){const unsigned char *glyph=NULL;unsigned char digit[5];if(*s>='A'&&*s<='Z')glyph=letters[*s-'A'];else if(*s=='1'){unsigned char a[5]={0,66,127,64,0};memcpy(digit,a,5);glyph=digit;}else if(*s=='2'){unsigned char a[5]={98,81,73,73,70};memcpy(digit,a,5);glyph=digit;}if(!glyph)continue;for(int col=0;col<5;col++)for(int row=0;row<7;row++)if(glyph[col]&(1<<row)){float l=(x+col*scale)/480-1,r=(x+(col+1)*scale)/480-1,t=1-(y+row*scale)/320,b=1-(y+(row+1)*scale)/320;float v[12]={l,t,r,t,l,b,l,b,r,t,r,b};if(vertex_count+6<12000){memcpy(text_vertices+vertex_count*2,v,sizeof v);vertex_count+=6;}}}}
int main(void){
 signal(SIGTERM,probe_term_handler);signal(SIGINT,probe_term_handler);
 if(probe_wl_init(&st,"Linux GPU 渲染对照"))return 1;
 st.width=960;st.height=640;xdg_toplevel_set_app_id(st.toplevel,"com.zkwz.spatialstudio.renderdemo.linux");xdg_toplevel_set_min_size(st.toplevel,480,320);
 struct wl_registry *reg=wl_display_get_registry(st.display);wl_registry_add_listener(reg,&registry_events,NULL);wl_display_roundtrip(st.display);
 EGLDisplay dpy=EGL_NO_DISPLAY;
 PFNEGLGETPLATFORMDISPLAYEXTPROC platform=(PFNEGLGETPLATFORMDISPLAYEXTPROC)eglGetProcAddress("eglGetPlatformDisplayEXT");
 if(platform)dpy=platform(EGL_PLATFORM_WAYLAND_EXT,st.display,NULL);
 if(dpy==EGL_NO_DISPLAY)dpy=eglGetDisplay((EGLNativeDisplayType)st.display);
 EGLint major,minor,n;
 const EGLint attrs[]={EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};EGLConfig cfg;
 if(!eglInitialize(dpy,&major,&minor)||!eglBindAPI(EGL_OPENGL_ES_API)||!eglChooseConfig(dpy,attrs,&cfg,1,&n)||!n)return 2;
 struct wl_egl_window *win=wl_egl_window_create(st.surface,st.width,st.height);
 EGLSurface surface=eglCreateWindowSurface(dpy,cfg,(EGLNativeWindowType)win,NULL);const EGLint ctxattr[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE};EGLContext ctx=eglCreateContext(dpy,cfg,EGL_NO_CONTEXT,ctxattr);
 if(surface==EGL_NO_SURFACE||ctx==EGL_NO_CONTEXT||!eglMakeCurrent(dpy,surface,surface,ctx))return 2;
 const char*renderer=(const char*)glGetString(GL_RENDERER);if(!renderer||!strstr(renderer,"zink")||strstr(renderer,"llvmpipe")||strstr(renderer,"softpipe")||strstr(renderer,"lavapipe")){fprintf(stderr,"render-demo: hardware Zink renderer required\n");return 2;}
 GLuint scene_program=program(scene),font_program=program("precision mediump float;uniform vec3 ink;void main(){gl_FragColor=vec4(ink,1.);}");
 GLint size_u=glGetUniformLocation(scene_program,"size"),time_u=glGetUniformLocation(scene_program,"time"),pulse_u=glGetUniformLocation(scene_program,"pulse"),hover_u=glGetUniformLocation(scene_program,"hover"),press_u=glGetUniformLocation(scene_program,"pressed");
 GLuint text_buffer;glGenBuffers(1,&text_buffer);double last=seconds();float phase=0;const float triangle[]={-1,-1,3,-1,-1,3};int w=0,h=0;eglSwapInterval(dpy,0);
 while(st.running&&!g_probe_term){
  if(wl_display_dispatch_pending(st.display)<0)break;
  double now=seconds();float dt=fminf(.1f,(float)(now-last));last=now;if(!paused)phase=fmodf(phase+dt*(fast?2:1),400);
  int over=hit(),needs_frame=!paused||text_dirty||now-click_time<.65||w!=st.width||h!=st.height;
  for(int i=0;i<3;i++){if(fabsf((i==over?1.f:0.f)-hover[i])>.001f||fabsf((held==i?1.f:0.f)-press[i])>.001f)needs_frame=1;}
  if(!needs_frame){if(pump()<0)break;last=seconds();continue;}
  for(int i=0;i<3;i++){hover[i]+=(i==over?1-hover[i]:-hover[i])*(1-expf(-dt/.08f));press[i]+=(held==i?1-press[i]:-press[i])*(1-expf(-dt/.06f));}
  if(w!=st.width||h!=st.height){w=st.width;h=st.height;wl_egl_window_resize(win,w,h,0,0);xdg_surface_set_window_geometry(st.xdg_surface,0,0,w,h);}
  glViewport(0,0,w,h);glUseProgram(scene_program);glUniform2f(size_u,w,h);glUniform1f(time_u,phase);glUniform1f(pulse_u,fmaxf(0,1-(now-click_time)/.65));glUniform3fv(hover_u,1,hover);glUniform3fv(press_u,1,press);glBindBuffer(GL_ARRAY_BUFFER,0);glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,triangle);glEnableVertexAttribArray(0);glDrawArrays(GL_TRIANGLES,0,3);
  if(text_dirty){vertex_count=0;label("LINUX GPU",48,48,4);label("RENDER COMPARISON",48,96,2);header_count=vertex_count;label("PULSE",130,485,3);label(paused?"PLAY":"PAUSE",434,485,3);label(fast?"SPEED 2X":"SPEED 1X",710,485,3);glBindBuffer(GL_ARRAY_BUFFER,text_buffer);glBufferData(GL_ARRAY_BUFFER,vertex_count*2*sizeof(float),text_vertices,GL_STATIC_DRAW);text_dirty=0;}
  glUseProgram(font_program);glBindBuffer(GL_ARRAY_BUFFER,text_buffer);glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,0);glUniform3f(glGetUniformLocation(font_program,"ink"),.1,.2,.29);glDrawArrays(GL_TRIANGLES,0,header_count);glUniform3f(glGetUniformLocation(font_program,"ink"),1,1,1);glDrawArrays(GL_TRIANGLES,header_count,vertex_count-header_count);
  probe_arm_frame_cb(&st);if(!eglSwapBuffers(dpy,surface))break;while(st.frame_cb&&st.running&&!g_probe_term)if(pump()<0){st.running=0;break;}
 }
 /* Match existing probe bounded-close policy: do not wait for GPU/device idle. */
 if(pointer)wl_pointer_destroy(pointer);
 if(seat)wl_seat_destroy(seat);
 wl_registry_destroy(reg);return 0;
}
