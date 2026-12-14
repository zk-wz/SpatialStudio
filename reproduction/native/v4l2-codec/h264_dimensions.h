#ifndef SPATIAL_H264_DIMENSIONS_H
#define SPATIAL_H264_DIMENSIONS_H
#include <stddef.h>
/* Annex-B SPS only: 8-bit 4:2:0 progressive. 1=dimensions, 0=no SPS,
 * -1=malformed/unsupported. No frame decode or fixed fixture assumptions. */
int spatial_h264_dimensions(const unsigned char *, size_t, unsigned *, unsigned *);
#endif
