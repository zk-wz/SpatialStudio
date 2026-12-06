/* One read-only registry round trip. Do not open the FIFO or create a stream. */
#include <pipewire/pipewire.h>

struct probe {
    struct pw_main_loop *loop;
    int seq;
    uint32_t sink;
};

static void global(void *data, uint32_t id, uint32_t permissions, const char *type,
                   uint32_t version, const struct spa_dict *props)
{
    struct probe *p = data;
    if (spa_streq(type, PW_TYPE_INTERFACE_Node) && props &&
        spa_streq(spa_dict_lookup(props, PW_KEY_NODE_NAME), "spatial") &&
        spa_streq(spa_dict_lookup(props, PW_KEY_MEDIA_CLASS), "Audio/Sink"))
        p->sink = id;
}

static void removed(void *data, uint32_t id)
{
    struct probe *p = data;
    if (id == p->sink)
        p->sink = PW_ID_ANY;
}

static void done(void *data, uint32_t id, int seq)
{
    struct probe *p = data;
    if (id == PW_ID_CORE && seq == p->seq)
        pw_main_loop_quit(p->loop);
}

static void error(void *data, uint32_t id, int seq, int res, const char *message)
{
    struct probe *p = data;
    p->sink = PW_ID_ANY;
    pw_main_loop_quit(p->loop);
}

int main(int argc, char **argv)
{
    static const struct pw_core_events core_events = {
        .version = PW_VERSION_CORE_EVENTS, .done = done, .error = error,
    };
    static const struct pw_registry_events registry_events = {
        .version = PW_VERSION_REGISTRY_EVENTS, .global = global, .global_remove = removed,
    };
    struct spa_hook core_listener, registry_listener;
    struct probe p = { .sink = PW_ID_ANY };
    pw_init(&argc, &argv);
    p.loop = pw_main_loop_new(NULL);
    if (!p.loop) return 1;
    struct pw_context *context = pw_context_new(pw_main_loop_get_loop(p.loop), NULL, 0);
    if (!context) return 1;
    struct pw_core *core = pw_context_connect(context, NULL, 0);
    if (!core) return 1;
    pw_core_add_listener(core, &core_listener, &core_events, &p);
    struct pw_registry *registry = pw_core_get_registry(core, PW_VERSION_REGISTRY, 0);
    if (!registry) return 1;
    pw_registry_add_listener(registry, &registry_listener, &registry_events, &p);
    p.seq = pw_core_sync(core, PW_ID_CORE, 0);
    return p.seq < 0 || pw_main_loop_run(p.loop) < 0 || p.sink == PW_ID_ANY;
}
