/* Local integration fixture. Uses a real, test-private session bus; no media or GUI needed. */
#include <gio/gio.h>
#include <stdio.h>
#include <string.h>
#define ROOT "org.mpris.MediaPlayer2"
#define PLAYER ROOT ".Player"
#define PATH "/org/mpris/MediaPlayer2"
#define PROPS "org.freedesktop.DBus.Properties"
#define PROPERTY(n,t,a) "<property name='" n "' type='" t "' access='" a "'/>"
static const char xml[] = "<node><interface name='" ROOT "'>" PROPERTY("Identity","s","read") "</interface><interface name='" PLAYER "'>"
    PROPERTY("PlaybackStatus","s","read") PROPERTY("Rate","d","read") PROPERTY("Position","x","read") PROPERTY("Metadata","a{sv}","read")
    PROPERTY("CanControl","b","read") PROPERTY("CanPlay","b","read") PROPERTY("CanPause","b","read") PROPERTY("CanGoNext","b","read") PROPERTY("CanGoPrevious","b","read") PROPERTY("CanSeek","b","read")
    PROPERTY("LoopStatus","s","read") PROPERTY("Shuffle","b","readwrite")
    "<method name='Next'/><method name='PlayPause'/><method name='SetPosition'><arg type='o' direction='in'/><arg type='x' direction='in'/></method><signal name='Seeked'><arg type='x'/></signal></interface></node>";
static const char *art;
static gboolean stall;
static int track = 1;
static gboolean playing = TRUE, shuffled = FALSE;
static GVariant *property(GDBusConnection *c, const char *sender, const char *path, const char *iface, const char *name, GError **err, gpointer data) {
    (void)c;(void)sender;(void)path;(void)iface;(void)err;(void)data;
    if (!strcmp(name,"Identity")) return g_variant_new_string("Real bus fixture");
    if (!strcmp(name,"PlaybackStatus")) return g_variant_new_string(playing ? "Playing" : "Paused");
    if (!strcmp(name,"Rate")) return g_variant_new_double(1.25);
    if (!strcmp(name,"Position")) return g_variant_new_int64(1000);
    if (!strcmp(name,"Metadata")) {
        GVariantBuilder b; g_variant_builder_init(&b, G_VARIANT_TYPE_VARDICT);
        g_variant_builder_add(&b,"{sv}","mpris:trackid",g_variant_new_object_path(track == 1 ? "/first" : "/second"));
        g_variant_builder_add(&b,"{sv}","mpris:length",g_variant_new_int64(60000000));
        g_variant_builder_add(&b,"{sv}","xesam:title",g_variant_new_string(track == 1 ? "第一首" : "第二首"));
        g_variant_builder_add(&b,"{sv}","xesam:artist",g_variant_new_strv((const char *[]){"A","B"},2));
        g_variant_builder_add(&b,"{sv}","mpris:artUrl",g_variant_new_string(art));
        return g_variant_builder_end(&b);
    }
    if (!strcmp(name,"LoopStatus")) return g_variant_new_string("None");
    if (!strcmp(name,"Shuffle")) return g_variant_new_boolean(shuffled);
    return g_variant_new_boolean(strcmp(name,"CanGoPrevious") != 0);
}
static void invalidate(GDBusConnection *c, const char *property_name) {
    GVariantBuilder b; g_variant_builder_init(&b,G_VARIANT_TYPE_VARDICT);
    const char *keys[] = {property_name, NULL};
    g_dbus_connection_emit_signal(c,NULL,PATH,PROPS,"PropertiesChanged",g_variant_new("(sa{sv}^as)",PLAYER,&b,keys),NULL);
}
static gboolean set_property(GDBusConnection *c,const char *s,const char *p,const char *i,const char *n,GVariant *v,GError **e,gpointer d) {
    (void)s;(void)p;(void)i;(void)e;(void)d;
    if (strcmp(n,"Shuffle")) return FALSE;
    shuffled = g_variant_get_boolean(v); invalidate(c,n); return TRUE;
}
static void method(GDBusConnection *c,const char *s,const char *p,const char *i,const char *name,GVariant *args,GDBusMethodInvocation *req,gpointer d) {
    (void)s;(void)p;(void)i;(void)d;
    if (stall && !strcmp(name, "Next")) {
        puts("blocked"); fflush(stdout);
        (void)getchar();
    }
    g_dbus_method_invocation_return_value(req,NULL);
    if (!strcmp(name,"SetPosition")) {
        const char *path; gint64 pos; g_variant_get(args,"(&ox)",&path,&pos);
        if (!strcmp(path,track == 1 ? "/first" : "/second")) g_dbus_connection_emit_signal(c,NULL,PATH,PLAYER,"Seeked",g_variant_new("(x)",pos),NULL);
    } else if (!strcmp(name,"Next")) { track = 2; invalidate(c,"Metadata"); }
    else if (!strcmp(name,"PlayPause")) { playing = !playing; invalidate(c,"PlaybackStatus"); }
}
int main(int argc,char **argv) {
    stall = argc == 3 && !strcmp(argv[2], "--stall");
    if (!stall && argc != 2) return 2;
    art = argv[1];
    GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION,NULL,NULL);
    GDBusNodeInfo *info = g_dbus_node_info_new_for_xml(xml,NULL);
    const GDBusInterfaceVTable table = {.get_property = property,.set_property = set_property,.method_call = method};
    for (size_t i = 0; info->interfaces[i]; ++i) if (!g_dbus_connection_register_object(bus,PATH,info->interfaces[i],&table,NULL,NULL,NULL)) return 3;
    const char *service = stall ? ROOT ".Slow" : ROOT ".Fixture";
    GVariant *name = g_dbus_connection_call_sync(bus,"org.freedesktop.DBus","/org/freedesktop/DBus","org.freedesktop.DBus","RequestName",g_variant_new("(su)",service,4u),G_VARIANT_TYPE("(u)"),0,2000,NULL,NULL);
    if (!name) return 4;
    g_variant_unref(name); puts("ready"); fflush(stdout);
    g_main_loop_run(g_main_loop_new(NULL,FALSE)); return 0;
}
