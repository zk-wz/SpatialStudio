/* Keep Linux unions, packed layouts and ioctl numbers in the target headers.
 * The opaque Rust device owns all queue, backing and transport state. */
#define _GNU_SOURCE
#include "codec_device.h"
#include <errno.h>
#include <fcntl.h>
#include <linux/dma-buf.h>
#include <linux/dma-heap.h>
#include <stdbool.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>

#define CAPTURE_MIN 4
#define PACKET_MAX (4u * 1024u * 1024u)

typedef struct sv4l2_device device;
struct dimensions { uint32_t width, height; };
struct packet { int64_t seconds, micros; uint32_t bytes, offset; };
struct buffer {
    int64_t pts;
    uint32_t index, offset, length, bytes, sequence;
    bool queued, done, last;
};
extern device *sv4l2_new(const char *, unsigned, unsigned, int (*)(int, size_t), int (*)(int, bool));
extern int sv4l2_error(device *);
extern int sv4l2_format(device *, bool capture, bool get, bool save, struct dimensions *);
extern int sv4l2_selection(device *, struct dimensions *);
extern int sv4l2_request(device *, bool capture, unsigned count);
extern int sv4l2_export(device *, unsigned index, int flags);
extern int sv4l2_enqueue(device *, bool capture, unsigned index, struct packet);
extern int sv4l2_buffer(device *, bool capture, bool dequeue, struct buffer *);
extern void sv4l2_subscribe(device *, bool source, bool subscribe, bool initial);
extern int sv4l2_next_event(device *, bool *pending);
extern int sv4l2_stream(device *, bool capture, bool on);
extern int sv4l2_decoder(device *, bool stop);

static int allocate_dma(int heap, size_t size) {
    struct dma_heap_allocation_data data = {.len = size, .fd_flags = O_RDWR | O_CLOEXEC};
    return ioctl(heap, DMA_HEAP_IOCTL_ALLOC, &data) < 0 ? -1 : (int)data.fd;
}

static int sync_dma(int fd, bool end) {
    struct dma_buf_sync sync = {.flags = DMA_BUF_SYNC_WRITE | (end ? DMA_BUF_SYNC_END : DMA_BUF_SYNC_START)};
    return ioctl(fd, DMA_BUF_IOCTL_SYNC, &sync);
}

device *sv4l2_create(const char *name, unsigned uid, unsigned fps) {
    return sv4l2_new(name, uid, fps, allocate_dma, sync_dma);
}

static int reject(int error) {
    errno = error;
    return -1;
}

static bool supported(unsigned type) {
    return type == V4L2_BUF_TYPE_VIDEO_OUTPUT_MPLANE || type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
}

static int format(device *d, unsigned long request, struct v4l2_format *f) {
    if (!supported(f->type)) return reject(EINVAL);
    bool capture = f->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
    unsigned pixel = capture ? V4L2_PIX_FMT_NV12 : V4L2_PIX_FMT_H264;
    struct v4l2_pix_format_mplane *p = &f->fmt.pix_mp;
    struct dimensions size = {0};
    if (request != VIDIOC_G_FMT) {
        if (p->pixelformat != pixel) return reject(EINVAL);
        size = (struct dimensions){p->width, p->height};
    }
    if (sv4l2_format(d, capture, request == VIDIOC_G_FMT, request == VIDIOC_S_FMT, &size) < 0) return -1;
    *p = (struct v4l2_pix_format_mplane){
        .width = size.width, .height = size.height, .num_planes = 1,
        .pixelformat = pixel, .field = V4L2_FIELD_NONE,
        .colorspace = V4L2_COLORSPACE_REC709, .ycbcr_enc = V4L2_YCBCR_ENC_709,
        .quantization = V4L2_QUANTIZATION_LIM_RANGE, .xfer_func = V4L2_XFER_FUNC_709,
        .plane_fmt[0].sizeimage = capture ? size.width * size.height * 3 / 2 : PACKET_MAX,
        .plane_fmt[0].bytesperline = capture ? size.width : 0,
    };
    return 0;
}

static int buffer(device *d, unsigned long request, struct v4l2_buffer *b) {
    if (!supported(b->type) || b->memory != V4L2_MEMORY_MMAP || !b->m.planes || !b->length) return reject(EINVAL);
    bool capture = b->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
    struct v4l2_plane *p = b->m.planes;
    if (request == VIDIOC_QBUF) {
        struct packet data = {0};
        if (!capture) data = (struct packet){b->timestamp.tv_sec, b->timestamp.tv_usec, p->bytesused, p->data_offset};
        return sv4l2_enqueue(d, capture, b->index, data);
    }
    struct buffer slot = {0};
    if (request == VIDIOC_QUERYBUF) slot.index = b->index;
    if (sv4l2_buffer(d, capture, request == VIDIOC_DQBUF, &slot) < 0) return -1;
    memset(p, 0, sizeof *p);
    p->length = slot.length;
    p->m.mem_offset = slot.offset;
    p->bytesused = slot.bytes;
    b->index = slot.index;
    b->length = 1;
    b->timestamp.tv_sec = slot.pts / 1000000;
    b->timestamp.tv_usec = slot.pts % 1000000;
    b->sequence = slot.sequence;
    b->flags = V4L2_BUF_FLAG_TIMESTAMP_COPY | (slot.queued ? V4L2_BUF_FLAG_QUEUED : 0) |
               (slot.done ? V4L2_BUF_FLAG_DONE : 0) | (slot.last ? V4L2_BUF_FLAG_LAST : 0);
    return 0;
}

static int controls(unsigned long request, struct v4l2_ext_controls *c) {
    c->error_idx = c->count;
    if (c->reserved[0] || c->count > 128) return reject(EINVAL);
    if (c->which == V4L2_CTRL_WHICH_REQUEST_VAL) return reject(EACCES);
    if (c->which != V4L2_CTRL_WHICH_CUR_VAL && c->which != V4L2_CTRL_WHICH_DEF_VAL &&
        c->which != V4L2_CTRL_CLASS_USER) return reject(EINVAL);
    if (c->count && !c->controls) return reject(EFAULT);
    for (unsigned i = 0; i < c->count; i++) {
        struct v4l2_ext_control *v = &c->controls[i];
        if (v->id != V4L2_CID_MIN_BUFFERS_FOR_CAPTURE || v->size || v->reserved2[0]) {
            c->error_idx = i;
            return reject(EINVAL);
        }
        if (request != VIDIOC_G_EXT_CTRLS) {
            c->error_idx = i;
            return reject(EACCES);
        }
    }
    for (unsigned i = 0; i < c->count; i++) c->controls[i].value = CAPTURE_MIN;
    return 0;
}

int sv4l2_ioctl(device *d, unsigned long request, void *arg) {
    if (!d || !arg) return reject(EINVAL);
    int error = sv4l2_error(d);
    if (error && request != VIDIOC_STREAMOFF) return reject(error);
    switch (request) {
    case VIDIOC_QUERYCAP: {
        struct v4l2_capability *c = arg;
        memset(c, 0, sizeof *c);
        strcpy((char *)c->driver, "spatial-codec");
        strcpy((char *)c->card, "Host MediaCodec queue adapter");
        strcpy((char *)c->bus_info, "platform:spatialstudio");
        c->version = 1;
        c->device_caps = V4L2_CAP_VIDEO_M2M_MPLANE | V4L2_CAP_STREAMING;
        c->capabilities = c->device_caps | V4L2_CAP_DEVICE_CAPS;
        return 0;
    }
    case VIDIOC_ENUM_FMT: {
        struct v4l2_fmtdesc *f = arg;
        if (!supported(f->type) || f->index) return reject(EINVAL);
        bool capture = f->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE;
        f->pixelformat = capture ? V4L2_PIX_FMT_NV12 : V4L2_PIX_FMT_H264;
        f->flags = capture ? 0 : V4L2_FMT_FLAG_COMPRESSED;
        strcpy((char *)f->description, capture ? "NV12 CPU copyback" : "H264 Annex-B");
        return 0;
    }
    case VIDIOC_S_FMT: case VIDIOC_TRY_FMT: case VIDIOC_G_FMT:
        return format(d, request, arg);
    case VIDIOC_REQBUFS: {
        struct v4l2_requestbuffers *r = arg;
        if (!supported(r->type) || r->memory != V4L2_MEMORY_MMAP) return reject(EINVAL);
        int count = sv4l2_request(d, r->type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, r->count);
        if (count < 0) return -1;
        r->count = count;
        r->capabilities = V4L2_BUF_CAP_SUPPORTS_MMAP | V4L2_BUF_CAP_SUPPORTS_ORPHANED_BUFS;
        return 0;
    }
    case VIDIOC_EXPBUF: {
        struct v4l2_exportbuffer *e = arg;
        if (e->type != V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE || e->plane) return reject(EINVAL);
        int fd = sv4l2_export(d, e->index, e->flags);
        if (fd < 0) return -1;
        e->fd = fd;
        return 0;
    }
    case VIDIOC_QUERYBUF: case VIDIOC_QBUF: case VIDIOC_DQBUF:
        return buffer(d, request, arg);
    case VIDIOC_SUBSCRIBE_EVENT: case VIDIOC_UNSUBSCRIBE_EVENT: {
        struct v4l2_event_subscription *e = arg;
        if (e->id || (e->flags & ~V4L2_EVENT_SUB_FL_SEND_INITIAL)) return reject(EINVAL);
        if (e->type != V4L2_EVENT_EOS && e->type != V4L2_EVENT_SOURCE_CHANGE) return reject(EINVAL);
        sv4l2_subscribe(d, e->type == V4L2_EVENT_SOURCE_CHANGE, request == VIDIOC_SUBSCRIBE_EVENT,
                        e->flags & V4L2_EVENT_SUB_FL_SEND_INITIAL);
        return 0;
    }
    case VIDIOC_DQEVENT: {
        struct v4l2_event *e = arg;
        bool pending = false;
        int source = sv4l2_next_event(d, &pending);
        if (source < 0) return -1;
        memset(e, 0, sizeof *e);
        e->type = source ? V4L2_EVENT_SOURCE_CHANGE : V4L2_EVENT_EOS;
        if (source) e->u.src_change.changes = V4L2_EVENT_SRC_CH_RESOLUTION;
        e->pending = pending;
        clock_gettime(CLOCK_MONOTONIC, &e->timestamp);
        return 0;
    }
    case VIDIOC_G_SELECTION: {
        struct v4l2_selection *s = arg;
        if ((s->type != V4L2_BUF_TYPE_VIDEO_CAPTURE && s->type != V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE) || s->flags ||
            (s->target != V4L2_SEL_TGT_CROP && s->target != V4L2_SEL_TGT_CROP_DEFAULT &&
             s->target != V4L2_SEL_TGT_CROP_BOUNDS)) return reject(EINVAL);
        struct dimensions size = {0};
        if (sv4l2_selection(d, &size) < 0) return -1;
        s->r = (struct v4l2_rect){.width = size.width, .height = size.height};
        return 0;
    }
    case VIDIOC_QUERYCTRL: {
        struct v4l2_queryctrl *c = arg;
        unsigned id = c->id;
        if (id & V4L2_CTRL_FLAG_NEXT_CTRL) {
            if ((id & ~V4L2_CTRL_FLAG_NEXT_CTRL) >= V4L2_CID_MIN_BUFFERS_FOR_CAPTURE) return reject(EINVAL);
            id = V4L2_CID_MIN_BUFFERS_FOR_CAPTURE;
        }
        if (id != V4L2_CID_MIN_BUFFERS_FOR_CAPTURE) return reject(EINVAL);
        memset(c, 0, sizeof *c);
        c->id = id;
        c->type = V4L2_CTRL_TYPE_INTEGER;
        strcpy((char *)c->name, "Minimum Capture Buffers");
        c->minimum = c->maximum = c->default_value = CAPTURE_MIN;
        c->step = 1;
        c->flags = V4L2_CTRL_FLAG_READ_ONLY;
        return 0;
    }
    case VIDIOC_G_EXT_CTRLS: case VIDIOC_TRY_EXT_CTRLS: case VIDIOC_S_EXT_CTRLS:
        return controls(request, arg);
    case VIDIOC_S_CTRL: case VIDIOC_G_CTRL: {
        struct v4l2_control *c = arg;
        if (c->id != V4L2_CID_MIN_BUFFERS_FOR_CAPTURE) return reject(EINVAL);
        if (request == VIDIOC_S_CTRL) return reject(EACCES);
        c->value = CAPTURE_MIN;
        return 0;
    }
    case VIDIOC_STREAMON: case VIDIOC_STREAMOFF: {
        unsigned type = *(unsigned *)arg;
        if (!supported(type)) return reject(EINVAL);
        return sv4l2_stream(d, type == V4L2_BUF_TYPE_VIDEO_CAPTURE_MPLANE, request == VIDIOC_STREAMON);
    }
    case VIDIOC_TRY_DECODER_CMD: case VIDIOC_DECODER_CMD: {
        struct v4l2_decoder_cmd *c = arg;
        if ((c->cmd != V4L2_DEC_CMD_STOP && c->cmd != V4L2_DEC_CMD_START) || c->flags) return reject(EINVAL);
        return request == VIDIOC_TRY_DECODER_CMD ? 0 : sv4l2_decoder(d, c->cmd == V4L2_DEC_CMD_STOP);
    }
    default:
        return reject(ENOTTY);
    }
}
