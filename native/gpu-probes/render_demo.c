/* Home-sized interactive GPU fixture; UI geometry only, no pixel readback or CPU image upload. */
#define _POSIX_C_SOURCE 200809L
#include <time.h>
#include <math.h>
#include <errno.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <wayland-egl.h>
#include "common.h"

#define LOG_W 880.f
#define LOG_H 600.f
#define CARD_COUNT 48
#define CONTROLS 7
#define TARGETS (CARD_COUNT+CONTROLS)
#define GRID_Y 252.f
#define GRID_H 324.f
#define CARD_W 199.f
#define CARD_H 120.f
#define ROW_H 132.f
static struct probe_wl st;
static struct wl_seat *seat;
static struct wl_pointer *pointer;
static float mouse_x=-1,mouse_y=-1,hover[TARGETS],press[TARGETS];
static float scroll,scroll_target,selection[CARD_COUNT];
static int held=-1,paused,fast,text_dirty=1,category,selected=-1;
static double click_time=-100;
static double seconds(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec+t.tv_nsec/1e9;}
static int count(void){return category?16:CARD_COUNT;}
static int identity(int slot){return category?slot*3+category-1:slot;}
static float scroll_max(void){return fmaxf(0,((count()+3)/4)*ROW_H-12-GRID_H);}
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

static int hit(void){
    if(mouse_y>=24 && mouse_y<60)for(int i=0;i<3;i++)
        if(mouse_x>=520+i*112 && mouse_x<624+i*112)return i;
    if(mouse_y>=208 && mouse_y<240)for(int i=0;i<4;i++)
        if(mouse_x>=24+i*112 && mouse_x<128+i*112)return 3+i;
    if(mouse_x<24 || mouse_x>=856 || mouse_y<GRID_Y || mouse_y>=GRID_Y+GRID_H)return -1;
    float x=mouse_x-24,y=mouse_y-GRID_Y+scroll;
    int col=(int)(x/211),row=(int)(y/ROW_H),slot=row*4+col;
    return col<4 && slot<count() && x-col*211<CARD_W && y-row*ROW_H<CARD_H?CONTROLS+identity(slot):-1;
}
static void position(wl_fixed_t x,wl_fixed_t y){mouse_x=wl_fixed_to_double(x)*LOG_W/st.width;mouse_y=wl_fixed_to_double(y)*LOG_H/st.height;}
static void enter(void*d,struct wl_pointer*p,uint32_t serial,struct wl_surface*s,wl_fixed_t x,wl_fixed_t y){(void)d;(void)p;(void)serial;(void)s;position(x,y);}
static void leave(void*d,struct wl_pointer*p,uint32_t serial,struct wl_surface*s){(void)d;(void)p;(void)serial;(void)s;mouse_x=mouse_y=-1;held=-1;}
static void motion(void*d,struct wl_pointer*p,uint32_t time,wl_fixed_t x,wl_fixed_t y){(void)d;(void)p;(void)time;position(x,y);}
static void button(void*d,struct wl_pointer*p,uint32_t serial,uint32_t time,uint32_t key,uint32_t state){
    (void)d;(void)p;(void)serial;(void)time;
    if(key!=0x110)return;
    if(state==WL_POINTER_BUTTON_STATE_PRESSED){held=hit();return;}
    int action=hit();
    if(action>=0 && action==held){
        if(action==0)click_time=seconds();
        else if(action==1){paused=!paused;text_dirty=1;}
        else if(action==2){fast=!fast;text_dirty=1;}
        else if(action<CONTROLS){category=action-3;scroll=scroll_target=0;text_dirty=1;}
        else {selected=action-CONTROLS;click_time=seconds();}
    }
    held=-1;
}
static void axis(void*d,struct wl_pointer*p,uint32_t time,uint32_t kind,wl_fixed_t value){
    (void)d;(void)p;(void)time;
    if(kind==WL_POINTER_AXIS_VERTICAL_SCROLL && mouse_x>=24 && mouse_x<856 && mouse_y>=GRID_Y && mouse_y<GRID_Y+GRID_H)
        scroll_target=fminf(scroll_max(),fmaxf(0,scroll_target+wl_fixed_to_double(value)*LOG_H/st.height));
}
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
"precision highp float;uniform vec2 size;uniform float time,pulse,scroll,rows,category;uniform vec3 hover,pressed;uniform vec4 filterHover,filterPressed;"
"float box(vec2 p,vec2 a,vec2 b){return step(a.x,p.x)*step(a.y,p.y)*step(p.x,b.x)*step(p.y,b.y);}"
"void main(){vec2 p=vec2(gl_FragCoord.x/size.x,1.-gl_FragCoord.y/size.y)*vec2(880.,600.);vec3 c=vec3(.953,.961,.973);"
"if(box(p,vec2(24.,84.),vec2(856.,192.))>.5){c=vec3(.063,.149,.227);float slot=floor((p.x-48.)/62.);float x=48.+slot*62.;if(slot>=0.&&slot<13.&&p.y>=96.&&p.y<180.){if(abs(p.x-x)<.5)c=vec3(.157,.255,.329);float h=8.+32.*(.5+.5*sin(time*1.4+slot*.6));if(box(p,vec2(x,178.-h),vec2(x+24.,178.))>.5)c=mix(c,vec3(.212,.553,1.),.55);}float sweep=24.+mod(time,4.)/4.*832.;if(abs(p.x-sweep)<1.&&p.y>=96.&&p.y<180.)c=vec3(.384,.875,.737);vec2 ball=vec2(440.+350.*sin(time*1.5707963),138.+22.*sin(time*3.1415926));c=mix(c,vec3(.384,.875,.737),1.-smoothstep(8.5,9.5,length(p-ball)));if(pulse>0.){float ring=1.-smoothstep(1.,2.,abs(length(p-vec2(440.,138.))-(10.+(1.-pulse)*42.)));c=mix(c,vec3(.212,.553,1.),ring*pulse);}}"
"for(int i=0;i<3;i++){float x=520.+float(i)*112.;float h=i==0?hover.x:(i==1?hover.y:hover.z);float d=i==0?pressed.x:(i==1?pressed.y:pressed.z);if(box(p,vec2(x,24.),vec2(x+104.,60.))>.5)c=mix(vec3(.212,.553,1.),vec3(.43,.7,1.),h*.55-d*.2);}"
"for(int i=0;i<4;i++){float x=24.+float(i)*112.;if(box(p,vec2(x,208.),vec2(x+104.,240.))>.5){vec3 fill=abs(category-float(i))<.5?vec3(.384,.875,.737):vec3(1.);float h=i==0?filterHover.x:(i==1?filterHover.y:(i==2?filterHover.z:filterHover.w));float d=i==0?filterPressed.x:(i==1?filterPressed.y:(i==2?filterPressed.z:filterPressed.w));c=mix(fill,vec3(.82,.91,1.),h*.5)*(1.-.08*d);}}"
"float content=rows*132.-12.;float thumb=324.*min(1.,324./content);float y=252.+scroll/max(1.,content-324.)*(324.-thumb);if(box(p,vec2(864.,y),vec2(867.,y+thumb))>.5)c=vec3(.55,.65,.73);gl_FragColor=vec4(c,1.);}";
static const char*card_vertex=
"attribute vec2 position,local;attribute vec4 state;attribute float identity;varying vec2 p;varying vec4 s;varying float id;void main(){p=local;s=state;id=identity;gl_Position=vec4(position.x/440.-1.,1.-position.y/300.,0.,1.);}";
static const char*card_fragment=
"precision highp float;varying vec2 p;varying vec4 s;varying float id;uniform float time;"
"float rounded(vec2 p,vec2 halfSize,float radius){vec2 q=abs(p)-halfSize+radius;return length(max(q,0.))+min(max(q.x,q.y),0.)-radius;}"
"void main(){float edge=rounded(p-vec2(99.5,60.),vec2(99.5,60.),12.);if(edge>0.)discard;vec3 accent=mod(id,3.)<.5?vec3(.212,.553,1.):(mod(id,3.)<1.5?vec3(.384,.875,.737):vec3(1.,.725,.408));vec3 c=mix(vec3(1.),vec3(.8,.94,.92),s.z*.65);c=mix(c,vec3(.85,.91,1.),s.x*.6);c*=1.-.08*s.y;"
"vec2 icon=(p-vec2(30.,30.))/(1.+s.x*.08);if(rounded(icon,vec2(18.),8.)<0.){c=accent;vec2 tiles=abs(mod(icon+vec2(10.),vec2(12.))-vec2(4.));if(abs(icon.x)<11.&&abs(icon.y)<11.&&tiles.x<4.&&tiles.y<4.)c=vec3(1.);if(s.w>0.&&abs(length(icon)-(7.2+(1.-s.w)*10.8))<1.)c=mix(c,vec3(1.),s.w);}"
"float amount=.15+.75*(.5+.5*sin(time*1.4+id*.6));if(rounded(p-vec2(99.5,76.),vec2(87.5,3.6),3.6)<0.)c=mix(c,accent,.12);float width=175.*amount;if(rounded(p-vec2(12.+width*.5,76.),vec2(width*.5,9.),4.)<0.)c=accent;gl_FragColor=vec4(c,1.);}";
static GLuint card_program(void){
    GLuint p=glCreateProgram(),v=shader(GL_VERTEX_SHADER,card_vertex),f=shader(GL_FRAGMENT_SHADER,card_fragment);
    glAttachShader(p,v);glAttachShader(p,f);
    glBindAttribLocation(p,0,"position");glBindAttribLocation(p,1,"local");glBindAttribLocation(p,2,"state");glBindAttribLocation(p,3,"identity");
    glLinkProgram(p);glDeleteShader(v);glDeleteShader(f);GLint ok;glGetProgramiv(p,GL_LINK_STATUS,&ok);if(!ok)exit(2);return p;
}
/* Static font triangles; only labels/categories rebuild, scrolling is a GPU translation. */
static const unsigned char letters[26][5]={
{126,9,9,9,126},{127,73,73,73,54},{62,65,65,65,34},{127,65,65,34,28},{127,73,73,73,65},{127,9,9,9,1},{62,65,73,73,122},{127,8,8,8,127},{0,65,127,65,0},{32,64,65,63,1},{127,8,20,34,65},{127,64,64,64,64},{127,2,12,2,127},{127,4,8,16,127},{62,65,65,65,62},{127,9,9,9,6},{62,65,81,33,94},{127,9,25,41,70},{70,73,73,73,49},{1,1,127,1,1},{63,64,64,64,63},{31,32,64,32,31},{63,64,56,64,63},{99,20,8,20,99},{7,8,112,8,7},{97,81,73,69,67}};

static const unsigned char digits[10][5]={{62,81,73,69,62},{0,66,127,64,0},{98,81,73,73,70},{34,65,73,73,54},{24,20,18,127,16},{39,69,69,69,57},{62,73,73,73,50},{1,113,9,5,3},{54,73,73,73,54},{38,73,73,73,62}};
#define TEXT_MAX 200000
static float text_vertices[TEXT_MAX*2];static int vertex_count,header_count,controls_count,card_text_start[CARD_COUNT+1];
static void label(const char*text,float x,float y,float scale){
    for(;*text;text++,x+=6*scale){
        const unsigned char*glyph=*text>='A'&&*text<='Z'?letters[*text-'A']:(*text>='0'&&*text<='9'?digits[*text-'0']:NULL);
        if(!glyph)continue;
        for(int col=0;col<5;col++)for(int row=0;row<7;row++)if(glyph[col]&(1<<row)){
            float l=(x+col*scale)/440-1,r=(x+(col+1)*scale)/440-1,t=1-(y+row*scale)/300,b=1-(y+(row+1)*scale)/300;
            float v[12]={l,t,r,t,l,b,l,b,r,t,r,b};
            if(vertex_count+6>TEXT_MAX){fprintf(stderr,"render-demo: font geometry capacity\n");exit(2);}
            memcpy(text_vertices+vertex_count*2,v,sizeof v);vertex_count+=6;
        }
    }
}
static void labels(void){
    vertex_count=0;label("LINUX GPU",24,20,3);label("APPLICATION MOTION AND HOVER",24,54,1.3f);
    const char*filters[]={"ALL","WORK","MEDIA","TOOLS"};for(int i=0;i<4;i++)label(filters[i],40+i*112,218,1.5f);
    char title[40];snprintf(title,sizeof title,"%d APPLICATION PANES",count());label(title,548,218,1.5f);header_count=vertex_count;
    label("PULSE",538,36,1.5f);label(paused?"PLAY":"PAUSE",650,36,1.5f);label(fast?"SPEED 2X":"SPEED 1X",752,36,1.5f);controls_count=vertex_count;
    for(int slot=0;slot<count();slot++){
        card_text_start[slot]=vertex_count;
        int id=identity(slot);float x=24+(slot%4)*211,y=GRID_Y+(slot/4)*ROW_H;
        snprintf(title,sizeof title,"APP %02d",id+1);label(title,x+60,y+16,2);
        label(filters[id%3+1],x+60,y+38,1.3f);label("ANIMATED PREVIEW",x+12,y+99,1);label("OPEN",x+157,y+99,1.3f);
    }
    card_text_start[count()]=vertex_count;
}
/* One bounded geometry upload/draw for visible panes; no per-pixel 48-card loop or state texture. */
static float card_vertices[CARD_COUNT*6*9];
static int cards(float pulse){
    static const float corners[6][2]={{0,0},{1,0},{0,1},{0,1},{1,0},{1,1}};
    int vertices=0;
    for(int slot=0;slot<count();slot++){
        float x=24+(slot%4)*211,y=GRID_Y+(slot/4)*ROW_H-scroll;
        if(y+CARD_H<=GRID_Y || y>=GRID_Y+GRID_H)continue;
        int id=identity(slot),target=CONTROLS+id;
        for(int c=0;c<6;c++){
            float px=corners[c][0]*CARD_W,py=corners[c][1]*CARD_H;
            float v[9]={x+px,y+py,px,py,hover[target],press[target],selection[id],selected==id?pulse:0,id};
            memcpy(card_vertices+vertices*9,v,sizeof v);vertices++;
        }
    }
    return vertices;
}
int main(void){
    signal(SIGTERM,probe_term_handler);signal(SIGINT,probe_term_handler);
    if(probe_wl_init(&st,"Linux GPU 渲染对照"))return 1;
    st.width=1760;st.height=1200;xdg_toplevel_set_app_id(st.toplevel,"com.zkwz.spatialstudio.renderdemo.linux");xdg_toplevel_set_min_size(st.toplevel,960,720);
    struct wl_registry*reg=wl_display_get_registry(st.display);wl_registry_add_listener(reg,&registry_events,NULL);wl_display_roundtrip(st.display);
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

    GLuint scene_program=program(scene),pane_program=card_program();
    GLuint font_program=glCreateProgram(),fv=shader(GL_VERTEX_SHADER,"attribute vec2 position;uniform float scroll;void main(){gl_Position=vec4(position+vec2(0.,scroll/300.),0.,1.);}"),ff=shader(GL_FRAGMENT_SHADER,"precision mediump float;uniform vec3 ink;void main(){gl_FragColor=vec4(ink,1.);}");
    glAttachShader(font_program,fv);glAttachShader(font_program,ff);glBindAttribLocation(font_program,0,"position");glLinkProgram(font_program);glDeleteShader(fv);glDeleteShader(ff);
    GLint font_ok;glGetProgramiv(font_program,GL_LINK_STATUS,&font_ok);if(!font_ok)return 2;
    GLint size_u=glGetUniformLocation(scene_program,"size"),time_u=glGetUniformLocation(scene_program,"time"),pulse_u=glGetUniformLocation(scene_program,"pulse"),hover_u=glGetUniformLocation(scene_program,"hover"),press_u=glGetUniformLocation(scene_program,"pressed");
    GLint filter_hover=glGetUniformLocation(scene_program,"filterHover"),filter_pressed=glGetUniformLocation(scene_program,"filterPressed");
    GLint scroll_u=glGetUniformLocation(scene_program,"scroll"),rows_u=glGetUniformLocation(scene_program,"rows"),category_u=glGetUniformLocation(scene_program,"category");
    GLint pane_time=glGetUniformLocation(pane_program,"time"),font_scroll=glGetUniformLocation(font_program,"scroll"),font_ink=glGetUniformLocation(font_program,"ink");
    GLuint text_buffer,card_buffer;glGenBuffers(1,&text_buffer);glGenBuffers(1,&card_buffer);
    double last=seconds();float phase=0;const float triangle[]={-1,-1,3,-1,-1,3};int w=0,h=0;eglSwapInterval(dpy,0);
    while(st.running&&!g_probe_term){
        if(wl_display_dispatch_pending(st.display)<0)break;
        double now=seconds();float dt=fminf(.1f,(float)(now-last));last=now;
        if(!paused)phase=fmodf(phase+dt*(fast?2:1),400);
        int needs_frame=!paused||text_dirty||now-click_time<.65||w!=st.width||h!=st.height||fabsf(scroll_target-scroll)>.01f;
        scroll+=(scroll_target-scroll)*(1-expf(-dt/.075f));
        int over=hit();
        for(int i=0;i<TARGETS;i++){
            if(fabsf((i==over?1.f:0.f)-hover[i])>.001f||fabsf((held==i?1.f:0.f)-press[i])>.001f)needs_frame=1;
            hover[i]+=(i==over?1-hover[i]:-hover[i])*(1-expf(-dt/.08f));press[i]+=(held==i?1-press[i]:-press[i])*(1-expf(-dt/.06f));
        }
        for(int i=0;i<CARD_COUNT;i++){float target=selected==i?1.f:0.f;if(fabsf(selection[i]-target)>.001f)needs_frame=1;selection[i]+=(target-selection[i])*(1-expf(-dt/.09f));}
        if(!needs_frame){if(pump()<0)break;continue;}
        if(w!=st.width||h!=st.height){w=st.width;h=st.height;wl_egl_window_resize(win,w,h,0,0);xdg_surface_set_window_geometry(st.xdg_surface,0,0,w,h);}
        float pulse=fmaxf(0,1-(now-click_time)/.65);
        glViewport(0,0,w,h);glUseProgram(scene_program);glUniform2f(size_u,w,h);glUniform1f(time_u,phase);glUniform1f(pulse_u,pulse);glUniform3fv(hover_u,1,hover);glUniform3fv(press_u,1,press);glUniform4fv(filter_hover,1,hover+3);glUniform4fv(filter_pressed,1,press+3);
        glUniform1f(scroll_u,scroll);glUniform1f(rows_u,(count()+3)/4);glUniform1f(category_u,category);
        glBindBuffer(GL_ARRAY_BUFFER,0);glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,triangle);glEnableVertexAttribArray(0);glDrawArrays(GL_TRIANGLES,0,3);
        glEnable(GL_SCISSOR_TEST);glScissor((int)lroundf(24*w/LOG_W),(int)lroundf(24*h/LOG_H),(int)lroundf(832*w/LOG_W),(int)lroundf(GRID_H*h/LOG_H));
        int vertices=cards(pulse);glUseProgram(pane_program);glUniform1f(pane_time,phase);glBindBuffer(GL_ARRAY_BUFFER,card_buffer);glBufferData(GL_ARRAY_BUFFER,vertices*9*sizeof(float),card_vertices,GL_STREAM_DRAW);
        glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,9*sizeof(float),(void*)0);glVertexAttribPointer(1,2,GL_FLOAT,GL_FALSE,9*sizeof(float),(void*)(2*sizeof(float)));glVertexAttribPointer(2,4,GL_FLOAT,GL_FALSE,9*sizeof(float),(void*)(4*sizeof(float)));glVertexAttribPointer(3,1,GL_FLOAT,GL_FALSE,9*sizeof(float),(void*)(8*sizeof(float)));
        glEnableVertexAttribArray(1);glEnableVertexAttribArray(2);glEnableVertexAttribArray(3);glDrawArrays(GL_TRIANGLES,0,vertices);glDisableVertexAttribArray(1);glDisableVertexAttribArray(2);glDisableVertexAttribArray(3);glDisable(GL_SCISSOR_TEST);
        if(text_dirty){labels();glBindBuffer(GL_ARRAY_BUFFER,text_buffer);glBufferData(GL_ARRAY_BUFFER,vertex_count*2*sizeof(float),text_vertices,GL_STATIC_DRAW);text_dirty=0;}
        glUseProgram(font_program);glBindBuffer(GL_ARRAY_BUFFER,text_buffer);glVertexAttribPointer(0,2,GL_FLOAT,GL_FALSE,0,0);glUniform1f(font_scroll,0);glUniform3f(font_ink,.1,.2,.29);glDrawArrays(GL_TRIANGLES,0,header_count);glUniform3f(font_ink,1,1,1);glDrawArrays(GL_TRIANGLES,header_count,controls_count-header_count);
        glEnable(GL_SCISSOR_TEST);glScissor((int)lroundf(24*w/LOG_W),(int)lroundf(24*h/LOG_H),(int)lroundf(832*w/LOG_W),(int)lroundf(GRID_H*h/LOG_H));glUniform1f(font_scroll,scroll);glUniform3f(font_ink,.1,.2,.29);int first=(int)(scroll/ROW_H)*4,last_slot=(int)((scroll+GRID_H)/ROW_H+1)*4;if(last_slot>count())last_slot=count();glDrawArrays(GL_TRIANGLES,card_text_start[first],card_text_start[last_slot]-card_text_start[first]);glDisable(GL_SCISSOR_TEST);
        probe_arm_frame_cb(&st);if(!eglSwapBuffers(dpy,surface))break;
        while(st.frame_cb&&st.running&&!g_probe_term)if(pump()<0){st.running=0;break;}
    }
    /* Match existing probe bounded-close policy: do not wait for GPU/device idle. */
    if(pointer)wl_pointer_destroy(pointer);
    if(seat)wl_seat_destroy(seat);
    wl_registry_destroy(reg);return 0;
}
