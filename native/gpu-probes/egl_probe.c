/*
 * guest-egl-probe - EGL/GLES probe for the SpatialDesktop guest (G3-B gate).
 * The gate asserts GL_RENDERER contains "zink" (Zink -> Turnip).
 * Usage: guest-egl-probe [solid|anim] [r g b]   (defaults: solid 64 80 96)
 * stdout lines are the smoke/Gate evidence surface:
 *   egl-probe start dmabuf=present|absent
 *   egl-probe EGL_VENDOR=... EGL_VERSION=...
 *   egl-probe GL_VENDOR=... GL_RENDERER=... GL_VERSION=...
 *   egl-probe frame=60 avg_ms=16.7
 */
#define _POSIX_C_SOURCE 200809L
#include <time.h>
#include <unistd.h>

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>

#include <wayland-egl.h>

#include "common.h"


static int64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IOLBF, 0);
    signal(SIGTERM, probe_term_handler);
    signal(SIGINT, probe_term_handler);

    int anim = 0;
    float r = 64.0f / 255.0f, g = 80.0f / 255.0f, b = 96.0f / 255.0f;
    if (probe_parse_args(argc, argv, &anim, &r, &g, &b) != 0) return 2;

    struct probe_wl st;
    if (probe_wl_init(&st, "guest-egl-probe") != 0) return 1;
    printf("egl-probe start dmabuf=%s\n", st.has_dmabuf ? "present" : "absent");

    /* --- EGL display --- */
    EGLDisplay dpy = EGL_NO_DISPLAY;
    PFNEGLGETPLATFORMDISPLAYEXTPROC get_platform_display =
        (PFNEGLGETPLATFORMDISPLAYEXTPROC)
            eglGetProcAddress("eglGetPlatformDisplayEXT");
    if (get_platform_display) {
        dpy = get_platform_display(EGL_PLATFORM_WAYLAND_EXT, st.display, NULL);
    }
    if (dpy == EGL_NO_DISPLAY) {
        dpy = eglGetDisplay((EGLNativeDisplayType)st.display);
    }
    if (dpy == EGL_NO_DISPLAY) {
        fprintf(stderr, "egl-probe: eglGetDisplay failed\n");
        probe_wl_teardown(&st);
        return 1;
    }
    EGLint egl_major = 0, egl_minor = 0;
    if (!eglInitialize(dpy, &egl_major, &egl_minor)) {
        fprintf(stderr, "egl-probe: eglInitialize failed (0x%x)\n", eglGetError());
        probe_wl_teardown(&st);
        return 1;
    }
    printf("egl-probe EGL_VENDOR=%s EGL_VERSION=%d.%d\n",
           eglQueryString(dpy, EGL_VENDOR), egl_major, egl_minor);

    if (!eglBindAPI(EGL_OPENGL_ES_API)) {
        fprintf(stderr, "egl-probe: eglBindAPI failed (0x%x)\n", eglGetError());
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }

    /* --- config: RGBA8888 window, ES2 renderable --- */
    static const EGLint cfg_attrs[] = {
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_NONE,
    };
    EGLConfig cfg;
    EGLint cfg_count = 0;
    if (!eglChooseConfig(dpy, cfg_attrs, &cfg, 1, &cfg_count) || cfg_count == 0) {
        fprintf(stderr, "egl-probe: eglChooseConfig failed (0x%x)\n", eglGetError());
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }

    /* dri2_wl_create_window_surface expects a wl_egl_window (libwayland-egl),
     * never a raw wl_surface*: get_wayland_surface reads window->version/
     * window->surface from the wl_egl_window layout, and the fd-less Zink
     * Kopper path (Mesa patch 0002) surfaces through the same vtable. */
    struct wl_egl_window *egl_win =
        wl_egl_window_create(st.surface, st.width, st.height);
    if (!egl_win) {
        fprintf(stderr, "egl-probe: wl_egl_window_create failed\n");
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }
    EGLSurface surf = eglCreateWindowSurface(dpy, cfg,
                                             (EGLNativeWindowType)egl_win, NULL);
    if (surf == EGL_NO_SURFACE) {
        fprintf(stderr, "egl-probe: eglCreateWindowSurface failed (0x%x)\n",
                eglGetError());
        wl_egl_window_destroy(egl_win);
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }

    /* Context: try ES3, fall back to ES2. */
    EGLContext ctx = EGL_NO_CONTEXT;
    static const EGLint ctx3_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    static const EGLint ctx2_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
    ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx3_attrs);
    if (ctx == EGL_NO_CONTEXT) {
        ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx2_attrs);
    }
    if (ctx == EGL_NO_CONTEXT) {
        fprintf(stderr, "egl-probe: eglCreateContext failed (0x%x)\n", eglGetError());
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }
    if (!eglMakeCurrent(dpy, surf, surf, ctx)) {
        fprintf(stderr, "egl-probe: eglMakeCurrent failed (0x%x)\n", eglGetError());
        eglDestroyContext(dpy, ctx);
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        probe_wl_teardown(&st);
        return 1;
    }
    printf("egl-probe GL_VENDOR=%s GL_RENDERER=%s GL_VERSION=%s\n",
           (const char *)glGetString(GL_VENDOR),
           (const char *)glGetString(GL_RENDERER),
           (const char *)glGetString(GL_VERSION));
    eglSwapInterval(dpy, 1);

    /* --- frame loop --- */
    uint64_t frame = 0;
    int64_t acc_ms = 0;
    int64_t samples = 0;
    int result = 0;

    while (st.running && !g_probe_term) {
        int64_t t0 = now_ms();

        float cr = r, cg = g, cb = b;
        if (anim) {
            float hue = (float)(frame % 360) / 360.0f;
            probe_hsv_to_rgb(hue, 1.0f, 1.0f, &cr, &cg, &cb);
        }
        glClearColor(cr, cg, cb, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
        // the frame callback must be armed BEFORE the swap's commit so it
        // fires on this same frame (arming after would wait for a commit
        // that never comes: the device-verified 1fps deadlock)
        probe_arm_frame_cb(&st);
        if (!eglSwapBuffers(dpy, surf)) {
            fprintf(stderr, "egl-probe: eglSwapBuffers failed (0x%x)\n", eglGetError());
            result = 1;
            break;
        }
        int64_t dt = now_ms() - t0;
        acc_ms += dt;
        samples++;
        frame++;

        if (frame % 60 == 0) {
            printf("egl-probe frame=%llu avg_ms=%.1f\n",
                   (unsigned long long)frame, (double)acc_ms / (double)samples);
            acc_ms = 0;
            samples = 0;
        }

        if (probe_wait_frame(&st) < 0) {
            result = 1;
            break;
        }
    }

    printf("egl-probe exit frames=%llu\n", (unsigned long long)frame);

    eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(dpy, ctx);
    eglDestroySurface(dpy, surf);
    eglTerminate(dpy);
    wl_egl_window_destroy(egl_win);
    probe_wl_teardown(&st);
    return result;
}
