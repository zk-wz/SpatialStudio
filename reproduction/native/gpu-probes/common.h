/*
 * common.h - shared Wayland boilerplate for the GPU probe clients.
 * Header-only (static) by design: each probe is a single translation unit.
 *
 * Probes are diagnostic binaries: they deliberately use the simplest
 * correct patterns (boring sync submit, frame-callback pacing) so that a
 * failure can only point at the GPU/WSI stack, not at probe cleverness.
 */
#ifndef GPU_PROBE_COMMON_H
#define GPU_PROBE_COMMON_H

#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <poll.h>
#include <string.h>

#include <wayland-client.h>
#include "xdg-shell-client-protocol.h"

static volatile sig_atomic_t g_probe_term = 0;
/* close-matrix mode: ignore xdg_toplevel.close (stubborn clients); set by
 * the probe before probe_wl_init */
static int g_probe_ignore_close = 0;

static void probe_term_handler(int sig) {
    (void)sig;
    g_probe_term = 1;
}

struct probe_wl {
    struct wl_display *display;
    struct wl_registry *registry;
    struct wl_compositor *compositor;
    struct xdg_wm_base *wm_base;
    int has_dmabuf;
    struct wl_surface *surface;
    struct xdg_surface *xdg_surface;
    struct xdg_toplevel *toplevel;
    struct wl_callback *frame_cb;
    int width;
    int height;
    int configured;
    int running;
};

static void probe_registry_global(void *data, struct wl_registry *reg,
                                  uint32_t name, const char *interface,
                                  uint32_t version) {
    struct probe_wl *st = data;
    if (strcmp(interface, "wl_compositor") == 0) {
        st->compositor = wl_registry_bind(reg, name, &wl_compositor_interface, 4);
    } else if (strcmp(interface, "xdg_wm_base") == 0) {
        /* listener added once in probe_wl_init (a second add here was
         * redundant and produced the "proxy already has listener" warning) */
        st->wm_base = wl_registry_bind(reg, name, &xdg_wm_base_interface, 1);
    } else if (strcmp(interface, "zwp_linux_dmabuf_v1") == 0) {
        st->has_dmabuf = 1;
    }
    (void)version;
}

static void probe_registry_global_remove(void *data, struct wl_registry *reg,
                                         uint32_t name) {
    (void)data;
    (void)reg;
    (void)name;
}

static const struct wl_registry_listener probe_registry_listener = {
    .global = probe_registry_global,
    .global_remove = probe_registry_global_remove,
};

static void probe_wm_ping(void *data, struct xdg_wm_base *wm, uint32_t serial) {
    (void)data;
    xdg_wm_base_pong(wm, serial);
}

static const struct xdg_wm_base_listener probe_wm_listener = {
    .ping = probe_wm_ping,
};

static void probe_surface_configure(void *data, struct xdg_surface *s,
                                    uint32_t serial) {
    (void)data;
    xdg_surface_ack_configure(s, serial);
}

static const struct xdg_surface_listener probe_surface_listener = {
    .configure = probe_surface_configure,
};

static void probe_toplevel_configure(void *data, struct xdg_toplevel *tl,
                                     int32_t w, int32_t h,
                                     struct wl_array *states) {
    struct probe_wl *st = data;
    (void)tl;
    (void)states;
    if (w > 0 && h > 0) {
        st->width = w;
        st->height = h;
    }
    st->configured = 1;
}

static void probe_toplevel_close(void *data, struct xdg_toplevel *tl) {
    struct probe_wl *st = data;
    (void)tl;
    if (g_probe_ignore_close) {
        fprintf(stderr, "probe close-ignored\n");
    } else {
        st->running = 0;
    }
}


static const struct xdg_toplevel_listener probe_toplevel_listener = {
    .configure = probe_toplevel_configure,
    .close = probe_toplevel_close,
};

static void probe_frame_done(void *data, struct wl_callback *cb, uint32_t t) {
    struct probe_wl *st = data;
    (void)t;
    wl_callback_destroy(cb);
    st->frame_cb = NULL;
}

static const struct wl_callback_listener probe_frame_listener = {
    .done = probe_frame_done,
};

/* Connect, bind globals, create surface/toplevel, wait for first configure. */
static int probe_wl_init(struct probe_wl *st, const char *title) {
    memset(st, 0, sizeof(*st));
    st->width = 1920;
    st->height = 1080;
    st->display = wl_display_connect(getenv("WAYLAND_DISPLAY"));
    if (!st->display) {
        fprintf(stderr, "wl_display_connect failed\n");
        return -1;
    }
    st->registry = wl_display_get_registry(st->display);
    wl_registry_add_listener(st->registry, &probe_registry_listener, st);
    wl_display_roundtrip(st->display);
    if (!st->compositor || !st->wm_base) {
        fprintf(stderr, "missing wl_compositor/xdg_wm_base globals\n");
        return -1;
    }
    xdg_wm_base_add_listener(st->wm_base, &probe_wm_listener, NULL);
    st->surface = wl_compositor_create_surface(st->compositor);
    st->xdg_surface = xdg_wm_base_get_xdg_surface(st->wm_base, st->surface);
    xdg_surface_add_listener(st->xdg_surface, &probe_surface_listener, NULL);
    st->toplevel = xdg_surface_get_toplevel(st->xdg_surface);
    xdg_toplevel_add_listener(st->toplevel, &probe_toplevel_listener, st);
    xdg_toplevel_set_title(st->toplevel, title);
    xdg_toplevel_set_app_id(st->toplevel, "spatialdesktop.gpuprobe");
    wl_surface_commit(st->surface);
    while (!st->configured) {
        if (wl_display_dispatch(st->display) < 0) {
            fprintf(stderr, "display dispatch failed during configure\n");
            return -1;
        }
    }
    st->running = 1;
    return 0;
}

/* Arm a frame callback after each present. */
static void probe_arm_frame_cb(struct probe_wl *st) {
    if (!st->frame_cb) {
        st->frame_cb = wl_surface_frame(st->surface);
        wl_callback_add_listener(st->frame_cb, &probe_frame_listener, st);
    }
}

/* Block until the pending frame callback fires (or close/term). */
static int probe_wait_frame(struct probe_wl *st) {
    while (st->frame_cb != NULL && st->running && !g_probe_term) {
        if (wl_display_dispatch(st->display) < 0) {
            fprintf(stderr, "display dispatch failed\n");
            return -1;
        }
    }
    return 0;
}

/* Non-blocking Wayland dispatch: process queued + pending events so
 * xdg_toplevel.close / wm_base.ping / SIGTERM flags are observed promptly.
 * The vk probe paces on Mesa's internal WSI callbacks and would otherwise
 * never see the close event (device fact: window closed but the probe kept
 * rendering ~20 fps forever, blocking the next single-flight probe launch).
 * Single-threaded: called between acquire/present, never inside Mesa's
 * WSI dispatch. */
static void probe_dispatch_events(struct probe_wl *st) {
    while (wl_display_prepare_read(st->display) > 0) {
        wl_display_dispatch_pending(st->display);
    }
    wl_display_flush(st->display);
    struct pollfd pfd = {
        .fd = wl_display_get_fd(st->display),
        .events = POLLIN,
    };
    if (poll(&pfd, 1, 0) > 0) {
        wl_display_read_events(st->display);
    } else {
        wl_display_cancel_read(st->display);
    }
    wl_display_dispatch_pending(st->display);
}

static void probe_wl_teardown(struct probe_wl *st) {
    if (st->frame_cb) {
        wl_callback_destroy(st->frame_cb);
        st->frame_cb = NULL;
    }
    if (st->toplevel) xdg_toplevel_destroy(st->toplevel);
    if (st->xdg_surface) xdg_surface_destroy(st->xdg_surface);
    if (st->surface) wl_surface_destroy(st->surface);
    if (st->wm_base) xdg_wm_base_destroy(st->wm_base);
    if (st->compositor) wl_compositor_destroy(st->compositor);
    if (st->registry) wl_registry_destroy(st->registry);
    if (st->display) wl_display_disconnect(st->display);
    memset(st, 0, sizeof(*st));
}

/* h in [0,1), s/v in [0,1] -> r/g/b in [0,1]. */
static void probe_hsv_to_rgb(float h, float s, float v,
                             float *r, float *g, float *b) {
    if (s <= 0.0f) {
        *r = *g = *b = v;
        return;
    }
    float hh = h * 6.0f;
    int i = (int)hh;
    float f = hh - (float)i;
    float p = v * (1.0f - s);
    float q = v * (1.0f - s * f);
    float t = v * (1.0f - s * (1.0f - f));
    switch (i % 6) {
    case 0: *r = v; *g = t; *b = p; break;
    case 1: *r = q; *g = v; *b = p; break;
    case 2: *r = p; *g = v; *b = t; break;
    case 3: *r = p; *g = q; *b = v; break;
    case 4: *r = t; *g = p; *b = v; break;
    default: *r = v; *g = p; *b = q; break;
    }
}

/* Parse argv as: [mode=solid|anim] [r] [g] [b]; returns 0 on success. */
static int probe_parse_args(int argc, char **argv, int *anim,
                            float *r, float *g, float *b) {
    *anim = 0;
    if (argc > 1 && strcmp(argv[1], "anim") == 0) {
        *anim = 1;
    } else if (argc > 1 && strcmp(argv[1], "solid") != 0) {
        fprintf(stderr, "usage: %s [solid|anim] [r g b]\n", argv[0]);
        return -1;
    }
    if (argc >= 5) {
        *r = (float)strtol(argv[2], NULL, 0) / 255.0f;
        *g = (float)strtol(argv[3], NULL, 0) / 255.0f;
        *b = (float)strtol(argv[4], NULL, 0) / 255.0f;
        if (*r < 0 || *r > 1 || *g < 0 || *g > 1 || *b < 0 || *b > 1) {
            fprintf(stderr, "color components must be 0..255\n");
            return -1;
        }
    }
    return 0;
}

#endif /* GPU_PROBE_COMMON_H */
