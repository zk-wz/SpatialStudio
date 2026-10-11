// Copyright 2026 SpatialStudio contributors.
// Use of this source code is governed by a BSD-style license.
#ifndef MEDIA_RENDERERS_SPATIAL_VIDEO_DECODER_H_
#define MEDIA_RENDERERS_SPATIAL_VIDEO_DECODER_H_
#include <atomic>
#include <memory>
#include "base/memory/weak_ptr.h"
#include "base/threading/sequence_bound.h"
#include "media/base/video_decoder.h"
namespace media {
// Host hardware decoder with CPU VideoFrames. Independent of gpu_factories,
// DRM, V4L2 and SharedImage. Unsupported configs retain normal decoder fallback.
class SpatialVideoDecoder final : public VideoDecoder {
 public:
  SpatialVideoDecoder();
  ~SpatialVideoDecoder() override;
  void Initialize(const VideoDecoderConfig&, bool, CdmContext*, InitCB,
                  const OutputCB&, const WaitingCB&) override;
  void Decode(scoped_refptr<DecoderBuffer>, DecodeCB) override;
  void Reset(base::OnceClosure) override;
  int GetMaxDecodeRequests() const override;
  bool NeedsBitstreamConversion() const override;
  bool IsPlatformDecoder() const override;
  bool CanReadWithoutStalling() const override;
  VideoDecoderType GetDecoderType() const override;
 private:
  struct Control { std::atomic<uint64_t> generation{0}; std::atomic<int> frames{0}; std::atomic<uint64_t> callbacks{0}, callback_us{0}; };
  class Core;
  void OnInitialized(uint64_t, InitCB, bool);
  void OnFrame(uint64_t, uint64_t, scoped_refptr<VideoFrame>);
  void OnDecoded(uint64_t, DecoderStatus);
  void OnFailure(uint64_t);
  std::shared_ptr<Control> control_;
  base::SequenceBound<Core> core_;
  OutputCB output_cb_;
  DecodeCB decode_cb_;
  bool initialized_ = false;
  base::WeakPtrFactory<SpatialVideoDecoder> weak_factory_{this};
};
}  // namespace media
#endif
