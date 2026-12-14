#ifndef SPATIAL_V4L2_CODEC_DEVICE_H
#define SPATIAL_V4L2_CODEC_DEVICE_H
#include <linux/videodev2.h>
#include <stdint.h>
#include <stddef.h>
#include <sys/types.h>
struct sv4l2_device;
/* Explicit userspace dispatch, NOT a kernel /dev/video FD or ioctl hook. */
struct sv4l2_device *sv4l2_create(const char *socket_name, unsigned host_uid, unsigned fps);
void sv4l2_destroy(struct sv4l2_device *);
int sv4l2_ioctl(struct sv4l2_device *, unsigned long request, void *arg);
/* Real memfd, used only for MMAP. Never export this as a dma-buf. */
int sv4l2_memory_fd(struct sv4l2_device *);
/* Same offset contract as QUERYBUF; maps actual dma-heap backing when available. */
void *sv4l2_mmap(struct sv4l2_device *, size_t length, int prot, int flags, off_t offset);
/* Pumps the genuine codec. Returns POLLIN/POLLOUT, 0 on timeout, -1 on error. */
int sv4l2_poll(struct sv4l2_device *, int timeout_ms);
int sv4l2_ready(struct sv4l2_device *);
int sv4l2_active(struct sv4l2_device *);
/* Atfork child only: raw-close inherited transport/backing FDs, no allocator/locks. */
void sv4l2_child_detach(struct sv4l2_device *);
/* Worker-only yield: caller pins formats/storage/transport for the whole pump. */
void sv4l2_io_yield(struct sv4l2_device *,void (*unlock)(void *),void (*lock)(void *),void *);
const char *sv4l2_codec_name(struct sv4l2_device *);
#endif
