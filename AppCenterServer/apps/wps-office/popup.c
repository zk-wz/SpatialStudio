// WPS 12.1.2.26885 embeds editors from other processes in a common frame.
// Resolve their actual X11 top level before the satellite assigns xdg roles.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <xcb/xcb.h>

static xcb_atom_t atom(xcb_connection_t *c, const char *name) {
    xcb_intern_atom_reply_t *r = xcb_intern_atom_reply(c, xcb_intern_atom(c, 0, strlen(name), name), NULL);
    xcb_atom_t id = r ? r->atom : XCB_NONE;
    free(r);
    return id;
}

static xcb_window_t owner(xcb_connection_t *c, xcb_window_t w, xcb_atom_t key) {
    xcb_get_property_reply_t *r = xcb_get_property_reply(c,
        xcb_get_property(c, 0, w, key, XCB_ATOM_WINDOW, 0, 1), NULL);
    xcb_window_t id = r && r->value_len ? *(xcb_window_t *)xcb_get_property_value(r) : XCB_NONE;
    free(r);
    return id;
}

static int skip_taskbar(xcb_connection_t *c, xcb_window_t w) {
    xcb_atom_t skip = atom(c, "_NET_WM_STATE_SKIP_TASKBAR");
    xcb_get_property_reply_t *r = xcb_get_property_reply(c,
        xcb_get_property(c, 0, w, atom(c, "_NET_WM_STATE"), XCB_ATOM_ATOM, 0, UINT32_MAX), NULL);
    if (!r) return 0;
    const xcb_atom_t *states = xcb_get_property_value(r);
    int found = 0;
    for (unsigned i = 0; i < r->value_len; ++i)
        if (states[i] == skip) found = 1;
    free(r);
    return found;
}

static xcb_window_t visible_frame(xcb_connection_t *c, xcb_window_t editor) {
    xcb_get_window_attributes_reply_t *a = xcb_get_window_attributes_reply(c,
        xcb_get_window_attributes(c, editor), NULL);
    int visible = a && a->map_state == XCB_MAP_STATE_VIEWABLE && !a->override_redirect;
    free(a);
    if (!visible) return XCB_NONE;
    while (editor) {
        xcb_query_tree_reply_t *r = xcb_query_tree_reply(c, xcb_query_tree(c, editor), NULL);
        if (!r) return XCB_NONE;
        xcb_window_t parent = r->parent, root = r->root;
        free(r);
        if (parent == root) return editor;
        editor = parent;
    }
    return XCB_NONE;
}

static void popup(xcb_connection_t *c, xcb_window_t w, xcb_window_t frame) {
    const uint32_t enabled = 1;
    xcb_change_window_attributes(c, w, XCB_CW_OVERRIDE_REDIRECT, &enabled);
    // The virtual desktop can be taller than the document. Resize the real
    // X window so the application lays out its scrollbar inside the frame.
    xcb_get_geometry_cookie_t parent = xcb_get_geometry(c, frame);
    xcb_get_geometry_cookie_t child = xcb_get_geometry(c, w);
    xcb_get_geometry_reply_t *p = xcb_get_geometry_reply(c, parent, NULL);
    xcb_get_geometry_reply_t *g = xcb_get_geometry_reply(c, child, NULL);
    if (p && g && (g->height > p->height || g->width > p->width)) {
        int top = g->y - p->y;
        uint32_t size[] = { g->width > p->width ? p->width : g->width,
            g->height > p->height ? p->height - (top > 0 && top < p->height / 2 ? top : 0) : g->height };
        xcb_configure_window(c, w, XCB_CONFIG_WINDOW_WIDTH | XCB_CONFIG_WINDOW_HEIGHT, size);
    }
    free(g);
    free(p);
}

static void assign_role(xcb_connection_t *c, xcb_window_t w) {
    // Only the namespaced Qt runtime in the suite supplies these APIs.
    void *(*find)(unsigned long long) = dlsym(RTLD_DEFAULT, "_ZN6kso_qt7QWidget4findEy");
    void *widget = find ? find(w) : NULL;
    if (!widget) return;
    void *(*handle)(void *) = dlsym(RTLD_DEFAULT, "_ZNK6kso_qt7QWidget12windowHandleEv");
    unsigned (*flags)(void *) = dlsym(RTLD_DEFAULT, "_ZNK6kso_qt7QWindow5flagsEv");
    int (*modality)(void *) = dlsym(RTLD_DEFAULT, "_ZNK6kso_qt7QWindow8modalityEv");
    void *(*active)(void) = dlsym(RTLD_DEFAULT, "_ZN6kso_qt12QApplication12activeWindowEv");
    unsigned long long (*id)(void *) = dlsym(RTLD_DEFAULT, "_ZNK6kso_qt7QWidget14effectiveWinIdEv");
    void *h = handle(widget);
    if (!h) return;
    enum { Window = 1, Dialog = 3, TypeMask = 0xff, Frameless = 0x800 };
    unsigned f = flags(h);
    // Qt::Popup and Qt::ToolTip already have the correct X11 role.
    // A plain frameless window alone is insufficient: the embedded
    // document and shell are also frameless.
    int floating = (f & (TypeMask | Frameless)) == (Window | Frameless) && !modality(h);
    if (!floating && (f & TypeMask) != Dialog) return;
    if (floating && !skip_taskbar(c, w)) return;
    void *active_widget = active();
    if (!active_widget || active_widget == widget) return;
    xcb_window_t editor = id(active_widget);
    xcb_atom_t group = atom(c, "WM_CLIENT_LEADER");
    xcb_window_t leader = owner(c, w, group);
    if (!editor || !leader || leader != owner(c, editor, group)) return;
    xcb_window_t frame = visible_frame(c, editor);
    if (!frame || frame == w) return;
    xcb_window_t transient = owner(c, w, XCB_ATOM_WM_TRANSIENT_FOR);
    // Respect explicit ownership outside this editor. Group transients
    // otherwise point at an unmapped leader, which has no xdg surface.
    if (transient && transient != leader && transient != editor) return;
    if (floating) {
        popup(c, w, frame);
    } else if (transient && transient != frame) {
        xcb_change_property(c, XCB_PROP_MODE_REPLACE, w, XCB_ATOM_WM_TRANSIENT_FOR,
                            XCB_ATOM_WINDOW, 32, 1, &frame);
    }
}

#ifndef WPS_DEFER_MODAL
xcb_void_cookie_t xcb_map_window(xcb_connection_t *c, xcb_window_t w) {
    __typeof__(&xcb_map_window) map = dlsym(RTLD_NEXT, "xcb_map_window");
    assign_role(c, w);
    return map(c, w);
}
#endif
