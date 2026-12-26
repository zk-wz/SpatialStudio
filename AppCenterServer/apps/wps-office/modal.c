// WPS package revision 3. Keep the legacy APK and revision 2 map hook unchanged.
#define WPS_DEFER_MODAL
#include "popup.c"

// QWidget maps and hides native windows on the GUI thread. Keep only XIDs,
// never a QWidget pointer, across calls into the Qt event loop.
struct pending_map {
    xcb_connection_t *connection;
    xcb_window_t window, blocker;
    struct pending_map *next;
};
static _Thread_local struct pending_map *pending;

static xcb_window_t modal_blocker(xcb_window_t w) {
    void *(*active)(void) = dlsym(RTLD_DEFAULT, "_ZN6kso_qt12QApplication17activeModalWidgetEv");
    void *modal = active ? active() : NULL;
    if (!modal) return XCB_NONE;
    void *(*find)(unsigned long long) = dlsym(RTLD_DEFAULT, "_ZN6kso_qt7QWidget4findEy");
    void *widget = find(w);
    if (!widget || widget == modal) return XCB_NONE;
    // Ask Qt about the actual target. Children of the modal and legitimate
    // nested dialogs must be able to open while a modal loop is running.
    int (*blocked)(void *) = dlsym(RTLD_DEFAULT, "_ZN6kso_qt19QApplicationPrivate16isBlockedByModalEPNS_7QWidgetE");
    unsigned long long (*id)(void *) = dlsym(RTLD_DEFAULT, "_ZNK6kso_qt7QWidget14effectiveWinIdEv");
    return blocked(widget) ? id(modal) : XCB_NONE;
}

static xcb_void_cookie_t map_or_wait(xcb_connection_t *c, xcb_window_t w, xcb_window_t closing) {
    xcb_window_t blocker = modal_blocker(w);
    if (blocker && blocker != w && blocker != closing) {
        struct pending_map *item = malloc(sizeof(*item));
        *item = (struct pending_map){ c, w, blocker, pending };
        pending = item;
        // Preserve XCB sequence ordering without mapping or stealing focus.
        return xcb_no_operation(c);
    }
    __typeof__(&xcb_map_window) map = dlsym(RTLD_NEXT, "xcb_map_window");
    return map(c, w);
}

xcb_void_cookie_t xcb_map_window(xcb_connection_t *c, xcb_window_t w) {
    for (struct pending_map *p = pending; p; p = p->next)
        if (p->connection == c && p->window == w) return xcb_no_operation(c);
    assign_role(c, w);
    return map_or_wait(c, w, XCB_NONE);
}

static void withdrawn(xcb_connection_t *c, xcb_window_t w) {
    struct pending_map **link = &pending;
    while (*link) {
        struct pending_map *p = *link;
        if (p->connection != c || (p->window != w && p->blocker != w)) {
            link = &p->next;
            continue;
        }
        *link = p->next;
        // A hide/destroy of a waiting window cancels its outstanding map.
        if (p->window != w) map_or_wait(c, p->window, w);
        free(p);
    }
}

xcb_void_cookie_t xcb_unmap_window(xcb_connection_t *c, xcb_window_t w) {
    __typeof__(&xcb_unmap_window) unmap = dlsym(RTLD_NEXT, "xcb_unmap_window");
    xcb_void_cookie_t cookie = unmap(c, w);
    withdrawn(c, w);
    return cookie;
}

xcb_void_cookie_t xcb_destroy_window(xcb_connection_t *c, xcb_window_t w) {
    __typeof__(&xcb_destroy_window) destroy = dlsym(RTLD_NEXT, "xcb_destroy_window");
    xcb_void_cookie_t cookie = destroy(c, w);
    withdrawn(c, w);
    return cookie;
}
