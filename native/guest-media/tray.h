/* StatusNotifier host on the existing guest session bus. Only the bus owner and
 * object path identify an item; neither a title nor a PID is an action target. */
#include <signal.h>
#include <sys/syscall.h>

#define WATCHER "org.kde.StatusNotifierWatcher"
#define WATCH_PATH "/StatusNotifierWatcher"
#define SNI "org.kde.StatusNotifierItem"
#define FDO_SNI "org.freedesktop.StatusNotifierItem"
#define MENU "com.canonical.dbusmenu"

static const char watcher_xml[] =
    "<node><interface name='" WATCHER "'>"
    "<method name='RegisterStatusNotifierItem'><arg type='s' direction='in'/></method>"
    "<method name='RegisterStatusNotifierHost'><arg type='s' direction='in'/></method>"
    "<property name='RegisteredStatusNotifierItems' type='as' access='read'/>"
    "<property name='IsStatusNotifierHostRegistered' type='b' access='read'/>"
    "<property name='ProtocolVersion' type='i' access='read'/>"
    "<signal name='StatusNotifierItemRegistered'><arg type='s'/></signal>"
    "<signal name='StatusNotifierItemUnregistered'><arg type='s'/></signal>"
    "<signal name='StatusNotifierHostRegistered'/></interface></node>";

enum { TRAY_SHOW = 1, TRAY_QUIT = 2 };
typedef struct {
    char *owner, *path, *name, *address, *menu;
    const char *iface;
    guint32 token, pid;
    guint refresh;
    gboolean published, menu_only;
    gint show, quit, process_fd;
} TrayItem;
static GHashTable *items;

static void tray_signal(const char *signal, TrayItem *item) {
    g_dbus_connection_emit_signal(bus, NULL, WATCH_PATH, WATCHER, signal,
        item ? g_variant_new("(s)", item->address) : NULL, NULL);
}
static GByteArray *tray_event(TrayItem *item, guint8 kind) {
    GByteArray *b = g_byte_array_new(); g_byte_array_append(b, &kind, 1); u32(b, item->token); return b;
}
static void unpublish(TrayItem *item) {
    if (!item->published) return;
    item->published = FALSE;
    send_event(tray_event(item, REMOVE));
    tray_signal("StatusNotifierItemUnregistered", item);
}
static void free_item(gpointer data) {
    TrayItem *item = data;
    if (item->refresh) g_source_remove(item->refresh);
    if (item->process_fd >= 0) close(item->process_fd);
    g_free(item->owner); g_free(item->name); g_free(item->path); g_free(item->address); g_free(item->menu); g_free(item);
}
/* ProcessID correlates windows only. For clients without a Quit action, only
 * a kernel handle supplied by the bus for this unique connection is usable. */
static gboolean tray_credentials(TrayItem *item) {
    g_autoptr(GUnixFDList) fds = NULL;
    g_autoptr(GVariant) reply = g_dbus_connection_call_with_unix_fd_list_sync(bus, DBUS, DBUS_PATH, DBUS,
        "GetConnectionCredentials", g_variant_new("(s)", item->owner), G_VARIANT_TYPE("(a{sv})"),
        G_DBUS_CALL_FLAGS_NO_AUTO_START, 2000, NULL, &fds, NULL, NULL);
    if (!reply) return FALSE;
    g_autoptr(GVariant) props = g_variant_get_child_value(reply, 0);
    if (!g_variant_lookup(props, "ProcessID", "u", &item->pid) || item->pid <= 1 || item->pid == (guint32)getpid()) return FALSE;
    gint index;
    item->process_fd = fds && g_variant_lookup(props, "ProcessFD", "h", &index) ? g_unix_fd_list_get(fds, index, NULL) : -1;
    return TRUE;
}
static gboolean can_quit(const TrayItem *item) {
    return item->quit > 0 || (item->quit == -1 && item->process_fd >= 0);
}
static gboolean menu_action(const char *label, const char *word, const char *title) {
    const size_t n = strlen(word);
    return !g_ascii_strncasecmp(label, word, n) && (!label[n] ||
        (*title && label[n] == ' ' && !g_ascii_strcasecmp(label + n + 1, title)));
}
/* DBusMenu has no standard Quit method. Offer only an enabled, visible, unambiguous
 * command. Never treat a window Close, a separator or a menu position as Exit. */
static void read_menu(TrayItem *item, const char *title) {
    item->show = item->quit = -1;
    if (!item->menu || !*item->menu || g_str_equal(item->menu, "/")) return;
    const char *fields[] = { "label", "enabled", "visible", "icon-name", "children-display", NULL };
    g_autoptr(GVariant) layout = call(item->owner, item->menu, MENU, "GetLayout",
        g_variant_new("(ii^as)", 0, 1, fields), "(u(ia{sv}av))");
    if (!layout) { item->quit = -2; return; }
    g_autoptr(GVariant) root = g_variant_get_child_value(layout, 1);
    g_autoptr(GVariant) children = g_variant_get_child_value(root, 2);
    GVariantIter iter; g_variant_iter_init(&iter, children);
    GVariant *child;
    while (g_variant_iter_next(&iter, "v", &child)) {
        g_autoptr(GVariant) row = child;
        if (!g_variant_is_of_type(row, G_VARIANT_TYPE("(ia{sv}av)"))) continue;
        gint id; g_variant_get_child(row, 0, "i", &id);
        g_autoptr(GVariant) props = g_variant_get_child_value(row, 1);
        gboolean enabled = TRUE, visible = TRUE;
        g_variant_lookup(props, "enabled", "b", &enabled); g_variant_lookup(props, "visible", "b", &visible);
        if (id <= 0 || *str_value(props, "children-display", "&s")) continue;
        const char *label = str_value(props, "label", "&s");
        if (*label == '_') ++label;
        if (g_str_equal(str_value(props, "icon-name", "&s"), "application-exit") ||
            menu_action(label, "Quit", title) || menu_action(label, "Exit", title) || menu_action(label, "退出", title))
            item->quit = enabled && visible && item->quit == -1 ? id : -2;
        else if (enabled && visible && (menu_action(label, "Show", title) || menu_action(label, "Open", title) ||
                 menu_action(label, "显示", title) || menu_action(label, "打开", title)))
            item->show = item->show == -1 ? id : -2;
    }
}
static gboolean refresh_item(gpointer data) {
    TrayItem *item = data; item->refresh = 0;
    g_autoptr(GVariant) reply = call(item->owner, item->path, PROPS, "GetAll", g_variant_new("(s)", item->iface), "(a{sv})");
    g_autoptr(GVariant) props = reply ? g_variant_get_child_value(reply, 0) : NULL;
    if (!props || !g_variant_n_children(props)) { unpublish(item); return G_SOURCE_REMOVE; }
    const char *id = str_value(props, "Id", "&s"), *title = str_value(props, "Title", "&s");
    if (!*title) title = id;
    if (!*title) { unpublish(item); return G_SOURCE_REMOVE; }
    g_free(item->menu); item->menu = g_strdup(str_value(props, "Menu", "&o"));
    item->menu_only = flag(props, "ItemIsMenu");
    read_menu(item, title);
    guint8 flags = (item->show > 0 || !item->menu_only ? TRAY_SHOW : 0) | (can_quit(item) ? TRAY_QUIT : 0);
    if (!flags) { unpublish(item); return G_SOURCE_REMOVE; }
    if (!item->published) {
        item->token = ++next_token; item->published = TRUE;
        tray_signal("StatusNotifierItemRegistered", item);
    }
    GByteArray *b = tray_event(item, UPDATE);
    u32(b, item->pid); g_byte_array_append(b, &flags, 1); text(b, title); text(b, id); send_event(b);
    return G_SOURCE_REMOVE;
}
static void queue_refresh(TrayItem *item) {
    if (!item->refresh) item->refresh = g_idle_add(refresh_item, item);
}
static void register_item(const char *sender, const char *service) {
    const gboolean by_path = service[0] == '/';
    const char *path = by_path ? service : "/StatusNotifierItem";
    const char *name = by_path ? sender : service;
    if (!name || !g_dbus_is_name(name) || !g_variant_is_object_path(path)) return;
    g_autofree char *owner = current_owner(name);
    if (!owner || (sender && !g_str_equal(sender, owner))) return;
    g_autofree char *address = g_strconcat(owner, path, NULL);
    TrayItem *item = g_hash_table_lookup(items, address);
    if (!item) {
        item = g_new0(TrayItem, 1);
        item->process_fd = -1;
        item->owner = g_steal_pointer(&owner);
        if (!tray_credentials(item)) { free_item(item); return; }
        item->path = g_strdup(path); item->name = g_strdup(name);
        item->address = g_steal_pointer(&address);
        item->iface = g_str_has_prefix(name, FDO_SNI) ? FDO_SNI : SNI;
        g_hash_table_insert(items, item->address, item);
    }
    queue_refresh(item);
}
static void watcher_method(GDBusConnection *c, const char *sender, const char *path, const char *iface,
                           const char *method, GVariant *args, GDBusMethodInvocation *request, gpointer data) {
    (void)c; (void)path; (void)iface; (void)data;
    if (g_str_equal(method, "RegisterStatusNotifierItem")) {
        const char *service; g_variant_get(args, "(&s)", &service);
        register_item(sender, service);
    }
    /* Reply before asking the registering application for properties: it may be waiting synchronously. */
    g_dbus_method_invocation_return_value(request, NULL);
}
static GVariant *watcher_property(GDBusConnection *c, const char *sender, const char *path, const char *iface,
                                  const char *name, GError **error, gpointer data) {
    (void)c; (void)sender; (void)path; (void)iface; (void)error; (void)data;
    if (g_str_equal(name, "ProtocolVersion")) return g_variant_new_int32(0);
    if (g_str_equal(name, "IsStatusNotifierHostRegistered")) return g_variant_new_boolean(TRUE);
    GVariantBuilder list; g_variant_builder_init(&list, G_VARIANT_TYPE_STRING_ARRAY);
    GHashTableIter iter; gpointer value; g_hash_table_iter_init(&iter, items);
    while (g_hash_table_iter_next(&iter, NULL, &value)) {
        TrayItem *item = value;
        if (item->published) g_variant_builder_add(&list, "s", item->address);
    }
    return g_variant_builder_end(&list);
}
static gboolean tray_service(const char *name) {
    return g_str_has_prefix(name, SNI "-") || g_str_has_prefix(name, FDO_SNI "-");
}
static void tray_changed(GDBusConnection *c, const char *sender, const char *path, const char *iface,
                         const char *member, GVariant *args, gpointer data) {
    (void)c; (void)data;
    const char *name = NULL, *old = NULL, *next = NULL;
    if (g_str_equal(iface, DBUS)) {
        g_variant_get(args, "(&s&s&s)", &name, &old, &next);
        if (tray_service(name) && *next) register_item(NULL, name);
        if (!*old) return;
    } else if (!g_str_equal(member, "NewTitle") && !g_str_equal(member, "NewStatus") &&
               !g_str_equal(member, "LayoutUpdated") && !g_str_equal(member, "ItemsPropertiesUpdated") &&
               !g_str_equal(member, "PropertiesChanged")) return;
    GHashTableIter it; gpointer value; g_hash_table_iter_init(&it, items);
    while (g_hash_table_iter_next(&it, NULL, &value)) {
        TrayItem *item = value;
        if (name) {
            if (g_str_equal(old, item->owner) && (g_str_equal(name, item->owner) || g_str_equal(name, item->name))) {
                unpublish(item); g_hash_table_iter_remove(&it);
            }
        } else if (g_str_equal(sender, item->owner) && (g_str_equal(path, item->path) || !g_strcmp0(path, item->menu))) {
            queue_refresh(item);
        }
    }
}
static gboolean tray_command(int fd, GIOCondition condition, gpointer data) {
    (void)data;
    guint8 action; guint32 token;
    if ((condition & (G_IO_ERR | G_IO_HUP)) || !exact_io(fd, &action, 1, FALSE) || !exact_io(fd, &token, 4, FALSE)) {
        g_main_loop_quit(loop); return G_SOURCE_REMOVE;
    }
    GHashTableIter it; gpointer value; g_hash_table_iter_init(&it, items);
    while (g_hash_table_iter_next(&it, NULL, &value)) {
        TrayItem *item = value;
        if (!item->published || item->token != GUINT32_FROM_BE(token)) continue;
        if (action != TRAY_SHOW && action != TRAY_QUIT) break;
        const gboolean menu_exit = item->quit > 0;
        g_autofree char *owner = current_owner(item->name);
        if (g_strcmp0(owner, item->owner)) break;
        /* A menu may have changed since the card was drawn. Re-resolve the action, not an old numeric ID. */
        if (item->refresh) g_source_remove(item->refresh);
        refresh_item(item);
        if (!item->published) break;
        gint id = action == TRAY_QUIT ? item->quit : item->show;
        if (id > 0) {
            g_dbus_connection_call(bus, item->owner, item->menu, MENU, "Event",
                g_variant_new("(isvu)", id, "clicked", g_variant_new_int32(0), 0u), NULL,
                G_DBUS_CALL_FLAGS_NO_AUTO_START, 2000, NULL, NULL, NULL);
        } else if (action == TRAY_QUIT && !menu_exit && can_quit(item)) {
            /* Never escalate a refused or vanished menu command. Do not use kill(pid). */
            syscall(SYS_pidfd_send_signal, item->process_fd, SIGTERM, NULL, 0);
        } else if (action == TRAY_SHOW && !item->menu_only) {
            g_dbus_connection_call(bus, item->owner, item->path, item->iface, "Activate", g_variant_new("(ii)", 0, 0),
                NULL, G_DBUS_CALL_FLAGS_NO_AUTO_START, 2000, NULL, NULL, NULL);
        }
        break;
    }
    return G_SOURCE_CONTINUE;
}
static int run_tray(void) {
    static const GDBusInterfaceVTable watcher = { .method_call = watcher_method, .get_property = watcher_property };
    g_autoptr(GDBusNodeInfo) node = g_dbus_node_info_new_for_xml(watcher_xml, NULL);
    if (!node || !g_dbus_connection_register_object(bus, WATCH_PATH, node->interfaces[0], &watcher, NULL, NULL, NULL)) return 7;
    items = g_hash_table_new_full(g_str_hash, g_str_equal, NULL, free_item);
    g_dbus_connection_signal_subscribe(bus, DBUS, DBUS, "NameOwnerChanged", DBUS_PATH, NULL, G_DBUS_SIGNAL_FLAGS_NONE, tray_changed, NULL, NULL);
    const char *interfaces[] = { SNI, FDO_SNI, MENU };
    for (guint i = 0; i < G_N_ELEMENTS(interfaces); ++i)
        g_dbus_connection_signal_subscribe(bus, NULL, interfaces[i], NULL, NULL, NULL, G_DBUS_SIGNAL_FLAGS_NONE, tray_changed, NULL, NULL);
    g_dbus_connection_signal_subscribe(bus, NULL, PROPS, "PropertiesChanged", NULL, SNI, G_DBUS_SIGNAL_FLAGS_NONE, tray_changed, NULL, NULL);
    g_autoptr(GVariant) lease = call(DBUS, DBUS_PATH, DBUS, "RequestName", g_variant_new("(su)", WATCHER, 4u), "(u)");
    guint32 result; if (!lease) return 7;
    g_variant_get(lease, "(u)", &result);
    if (result == 1) tray_signal("StatusNotifierHostRegistered", NULL);
    g_autoptr(GVariant) names = call(DBUS, DBUS_PATH, DBUS, "ListNames", NULL, "(as)");
    if (!names) return 7;
    g_auto(GStrv) list = NULL; g_variant_get(names, "(^as)", &list);
    for (char **name = list; *name; ++name) if (tray_service(*name)) register_item(NULL, *name);
    g_unix_fd_add(peer, G_IO_IN | G_IO_HUP | G_IO_ERR, tray_command, NULL);
    g_main_loop_run(loop); g_hash_table_unref(items); return 0;
}
