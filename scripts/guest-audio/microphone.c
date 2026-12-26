/* One virtual source for the session. The foreground Android owner connects
 * only while authorized. The return channel requests capture on graph demand. */
#define _GNU_SOURCE
#include <pipewire/pipewire.h>
#include <spa/param/audio/format-utils.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#define ENDPOINT "/run/spatialdesktop/microphone.sock"

struct microphone {
    struct pw_loop *loop;
    struct pw_stream *stream;
    struct spa_source *peer;
    int fd;
    bool primed;
};

static void disconnect_host(void *data, int fd, uint32_t mask)
{
    struct microphone *mic = data;
    if (mic->stream)
        pw_stream_destroy(mic->stream);
    mic->stream = NULL;
    pw_loop_destroy_source(mic->loop, mic->peer);
    mic->peer = NULL;
}

static void state_changed(void *data, enum pw_stream_state old,
                          enum pw_stream_state state, const char *error)
{
    struct microphone *mic = data;
    const uint8_t active = state == PW_STREAM_STATE_STREAMING;
    if (active) {
        mic->primed = false;
        /* Discard the tail from a previous recording before requesting new samples. */
        uint8_t tail[4096];
        while (read(mic->fd, tail, sizeof(tail)) > 0) {}
    }
    if (active || old == PW_STREAM_STATE_STREAMING) {
        if (send(mic->fd, &active, 1, MSG_NOSIGNAL | MSG_DONTWAIT) != 1)
            shutdown(mic->fd, SHUT_RDWR);
    }
    if (state == PW_STREAM_STATE_ERROR)
        shutdown(mic->fd, SHUT_RDWR);
}

/* Leave one 20 ms capture batch in the socket across the first graph read.
 * The graph quantum need not divide the hardware period. Peek only at startup. */
static bool prime_capture(int fd, uint32_t bytes)
{
    enum { batch = 960 * sizeof(int16_t) };
    uint8_t peek[4 * batch];
    size_t needed = SPA_MIN(bytes + batch, sizeof(peek));
    return recv(fd, peek, needed, MSG_PEEK) == (ssize_t)needed;
}

static void process(void *data)
{
    struct microphone *mic = data;
    struct pw_buffer *buffer = pw_stream_dequeue_buffer(mic->stream);
    if (!buffer) return;
    struct spa_data *d = &buffer->buffer->datas[0];
    uint32_t frames = SPA_MIN(buffer->requested ?: 480, d->maxsize / 2);
    uint32_t bytes = frames * 2;
    if (d->data) {
        if (!mic->primed)
            mic->primed = prime_capture(mic->fd, bytes);
        ssize_t n = mic->primed ? read(mic->fd, d->data, bytes) : 0;
        uint32_t filled = n > 0 ? n : 0;
        memset((uint8_t *)d->data + filled, 0, bytes - filled);
    }
    d->chunk->offset = 0;
    d->chunk->stride = 2;
    d->chunk->size = d->data ? bytes : 0;
    buffer->size = d->chunk->size / 2;
    pw_stream_queue_buffer(mic->stream, buffer);
}

static void connected(void *data, int server, uint32_t mask)
{
    static const struct pw_stream_events events = {
        PW_VERSION_STREAM_EVENTS, .state_changed = state_changed, .process = process,
    };
    struct microphone *mic = data;
    int fd = accept4(server, NULL, NULL, SOCK_CLOEXEC | SOCK_NONBLOCK);
    if (fd < 0) return;
    if (mic->peer)
        disconnect_host(mic, mic->fd, 0);
    mic->fd = fd;
    mic->peer = pw_loop_add_io(mic->loop, fd, SPA_IO_HUP | SPA_IO_ERR, true, disconnect_host, mic);
    if (!mic->peer) { close(fd); return; }
    mic->stream = pw_stream_new_simple(mic->loop, "SpatialStudio Microphone",
        pw_properties_new(PW_KEY_MEDIA_CLASS, "Audio/Source",
                          PW_KEY_NODE_NAME, "spatial.microphone",
                          PW_KEY_NODE_DESCRIPTION, "SpatialStudio Microphone",
                          PW_KEY_NODE_PAUSE_ON_IDLE, "true",
                          PW_KEY_PRIORITY_SESSION, "2000", NULL), &events, mic);
    uint8_t storage[512];
    struct spa_pod_builder b = SPA_POD_BUILDER_INIT(storage, sizeof(storage));
    const struct spa_pod *format = spa_format_audio_raw_build(&b, SPA_PARAM_EnumFormat,
        &SPA_AUDIO_INFO_RAW_INIT(.format = SPA_AUDIO_FORMAT_S16_LE, .rate = 48000,
                                 .channels = 1, .position = { SPA_AUDIO_CHANNEL_MONO }));
    if (!mic->stream || pw_stream_connect(mic->stream, PW_DIRECTION_OUTPUT, PW_ID_ANY,
            PW_STREAM_FLAG_MAP_BUFFERS, &format, 1) < 0)
        disconnect_host(mic, fd, 0);
}

int main(int argc, char **argv)
{
    pw_init(&argc, &argv);
    struct pw_main_loop *main_loop = pw_main_loop_new(NULL);
    if (!main_loop) return 1;
    struct microphone mic = { .loop = pw_main_loop_get_loop(main_loop) };
    struct sockaddr_un addr = { .sun_family = AF_UNIX, .sun_path = ENDPOINT ".new" };
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    unlink(addr.sun_path);
    if (fd < 0 || bind(fd, (struct sockaddr *)&addr, sizeof(addr)) < 0 ||
        listen(fd, 1) < 0 || !pw_loop_add_io(mic.loop, fd, SPA_IO_IN, true, connected, &mic) ||
        rename(addr.sun_path, ENDPOINT) < 0)
        return 1;
    return pw_main_loop_run(main_loop) < 0;
}
