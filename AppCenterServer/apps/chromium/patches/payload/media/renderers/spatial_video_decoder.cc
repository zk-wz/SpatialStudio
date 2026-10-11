// Copyright 2026 SpatialStudio contributors.
// Use of this source code is governed by a BSD-style license.
#include "media/renderers/spatial_video_decoder.h"
#include <chrono>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include "base/trace_event/trace_event.h"
#include <limits>
#include <thread>
#include "base/functional/bind.h"
#include "base/task/bind_post_task.h"
#include "base/task/sequenced_task_runner.h"
#include "base/task/thread_pool.h"
#include "base/time/time.h"
#include "media/base/decoder_buffer.h"
#include "media/base/video_decoder_config.h"
#include "media/base/video_frame.h"
#include "media/renderers/spatial_codec_client.h"
#include "ui/gfx/color_space.h"
namespace media {
namespace {
constexpr int kFrameBudget = 8;
uint64_t Micros() {
  return std::chrono::duration_cast<std::chrono::microseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count();
}
bool Endpoint(std::string& name, uint32_t& uid) {
  const char* socket = std::getenv("SPATIAL_CODEC_SOCKET");
  const char* user = std::getenv("SPATIAL_CODEC_UID");
  if (!socket || !user || !*user) return false;
  uint64_t value = 0;
  for (const char* c = user; *c; ++c) {
    if (*c < '0' || *c > '9') return false;
    value = value * 10 + (*c - '0');
    if (value > std::numeric_limits<uint32_t>::max()) return false;
  }
  name = socket; uid = value;
  return !name.empty() && name.size() < 108;
}
gfx::ColorSpace Color(const spatial::Frame& f, const gfx::ColorSpace& fallback) {
  using C = gfx::ColorSpace;
  auto range = f.range == 1 ? C::RangeID::FULL : C::RangeID::LIMITED;
  auto primary = C::PrimaryID::BT709;
  auto matrix = C::MatrixID::BT709;
  auto transfer = C::TransferID::BT709;
  if (f.standard == 2) {
    primary = C::PrimaryID::BT470BG; matrix = C::MatrixID::BT470BG;
    transfer = C::TransferID::SMPTE170M;
  } else if (f.standard == 4) {
    primary = C::PrimaryID::SMPTE170M; matrix = C::MatrixID::SMPTE170M;
    transfer = C::TransferID::SMPTE170M;
  } else if (f.standard == 6) {
    primary = C::PrimaryID::BT2020; matrix = C::MatrixID::BT2020_NCL;
  } else if (f.standard == 0 && fallback.IsValid()) {
    return C(fallback.GetPrimaryID(), fallback.GetTransferID(), fallback.GetMatrixID(),
        f.range == 0 ? fallback.GetRangeID() : range);
  }
  return C(primary, transfer, matrix, range);
}
}
class SpatialVideoDecoder::Core {
 public:
  explicit Core(std::shared_ptr<Control> control) : control_(std::move(control)) {}
  void Initialize(uint64_t gen, int kind, VideoDecoderConfig config,
      base::OnceCallback<void(bool)> done,
      base::RepeatingCallback<void(uint64_t, uint64_t, scoped_refptr<VideoFrame>)> output,
      base::RepeatingCallback<void(uint64_t)> failure) {
    TRACE_EVENT("media", "SpatialVideoDecoder::Initialize");
    weak_factory_.InvalidateWeakPtrs(); client_.Close();
    const char* diagnostics = std::getenv("SPATIAL_CODEC_DIAGNOSTICS");
    diagnostics_ = diagnostics && std::strcmp(diagnostics, "1") == 0;
    const char* legacy_pool = std::getenv("SPATIAL_CODEC_FRAME_POOL_LEGACY");
    reuse_frames_ = !(legacy_pool && std::strcmp(legacy_pool, "1") == 0);
    held_us_ = wrap_us_ = 0; control_->callbacks = 0; control_->callback_us = 0;
    started_us_ = last_report_us_ = Micros();
    generation_ = gen; config_ = std::move(config); output_ = std::move(output);
    failure_ = std::move(failure); failed_ = false; ended_ = false;
    std::string socket; uint32_t uid = 0;
    bool ok = Endpoint(socket, uid) && Live() && client_.Open(socket, uid, kind,
        config_.visible_rect().width(), config_.visible_rect().height());
    if (!ok) { client_.Close(); failed_ = true; }
    last_renew_ = std::chrono::steady_clock::now();
    std::move(done).Run(ok);
    if (ok) Schedule();
  }
  void Stop() { weak_factory_.InvalidateWeakPtrs(); client_.Close(); failed_ = true; }
  void Decode(uint64_t gen, scoped_refptr<DecoderBuffer> buffer,
              base::OnceCallback<void(DecoderStatus)> done) {
    TRACE_EVENT("media", "SpatialVideoDecoder::Decode");
    if (gen != generation_ || !Live()) { std::move(done).Run(DecoderStatus::Codes::kAborted); return; }
    if (failed_ || ended_ || (!buffer->end_of_stream() &&
        (buffer->size() == 0 || buffer->size() > 4 * 1024 * 1024))) {
      std::move(done).Run(DecoderStatus::Codes::kPlatformDecodeFailure); return;
    }
    auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(30);
    bool accepted = false;
    auto previous = std::chrono::steady_clock::now();
    while (Live() && !failed_) {
      auto now = std::chrono::steady_clock::now();
      bool held = control_->frames.load() >= kFrameBudget;
      // Downstream retention is legal (e.g. paused video); it is not a codec
      // timeout. Keep the lease alive, preserve bounded memory, and let Reset
      // or destruction cancel this wait through Control::generation.
      if (held) {
        deadline += now - previous;
        held_us_ += std::chrono::duration_cast<std::chrono::microseconds>(now - previous).count();
      }
      previous = now;
      if (!Renew() || now >= deadline) break;
      if (held) {
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
        continue;
      }
      if (!accepted) {
        int status = client_.Submit(buffer->end_of_stream() ? nullptr : base::span<const uint8_t>(*buffer).data(),
            buffer->end_of_stream() ? 0 : buffer->size(),
            buffer->end_of_stream() ? 0 : buffer->timestamp().InMicroseconds());
        if (status == spatial::Client::kError) { Fail(); break; }
        accepted = status == spatial::Client::kAccepted;
      }
      // Draining output while input is busy prevents the MediaCodec two-queue deadlock.
      int state = Drain();
      if (failed_) break;
      if (accepted && (!buffer->end_of_stream() || state == spatial::Client::kEos)) {
        ended_ = buffer->end_of_stream();
        std::move(done).Run(DecoderStatus::Codes::kOk); return;
      }
      std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
    if (!Live()) { std::move(done).Run(DecoderStatus::Codes::kAborted); return; }
    Fail(); std::move(done).Run(DecoderStatus::Codes::kPlatformDecodeFailure);
  }
  void Reset(uint64_t gen, base::OnceClosure done) {
    weak_factory_.InvalidateWeakPtrs(); generation_ = gen; ended_ = false;
    if (!failed_ && !client_.Flush()) Fail();
    std::move(done).Run();
    if (!failed_) Schedule();
  }
 private:
  bool Live() const { return control_->generation.load() == generation_; }
  void Fail() {
    if (failed_) return;
    failed_ = true; client_.Close(); failure_.Run(generation_);
  }
  bool Renew() {
    auto now = std::chrono::steady_clock::now();
    if (now - last_renew_ < std::chrono::seconds(5)) return true;
    if (!client_.Renew()) { Fail(); return false; }
    last_renew_ = now; return true;
  }
  int Drain() {
    TRACE_EVENT("media", "SpatialVideoDecoder::Drain");
    Report();
    // The frame budget includes downstream-held frames, not only IPC messages.
    while (Live() && control_->frames.load() < kFrameBudget) {
      auto storage = reuse_frames_ ? frame_pool_->Acquire() : std::make_shared<spatial::Frame>();
      if (!storage) return spatial::Client::kAgain;
      int status;
      { TRACE_EVENT("media", "SpatialCodec::Receive"); status = client_.Receive(*storage); }
      if (status == spatial::Client::kError) { Fail(); return status; }
      if (status != spatial::Client::kFrame) return status;
      if (storage->width != config_.visible_rect().width() ||
          storage->height != config_.visible_rect().height()) {
        // Format changes require a new config, never reuse a stale plane layout.
        Fail(); return spatial::Client::kError;
      }
      const auto wrap_started = Micros();
      const gfx::Size size(storage->width, storage->height);
      const size_t y = static_cast<size_t>(storage->width) * storage->height;
      base::span<const uint8_t> bytes(storage->pixels);
      auto frame = VideoFrame::WrapExternalYuvData(PIXEL_FORMAT_I420, size,
          gfx::Rect(size), config_.natural_size(), storage->width,
          storage->width / 2, storage->width / 2,
          bytes.first(y), bytes.subspan(y, y / 4), bytes.subspan(y + y / 4, y / 4),
          base::Microseconds(storage->pts));
      if (!frame) { Fail(); return spatial::Client::kError; }
      frame->set_color_space(Color(*storage, config_.color_space_info().ToGfxColorSpace()));
      ++control_->frames;
      frame->AddDestructionObserver(base::BindOnce(
          [](std::shared_ptr<spatial::Frame> pixels, std::shared_ptr<Control> control) {
            --control->frames;
          }, storage, control_));
      wrap_us_ += Micros() - wrap_started;
      output_.Run(generation_, Micros(), std::move(frame));
    }
    return spatial::Client::kAgain;
  }
  void Report() {
    const auto now = Micros();
    if (!diagnostics_ || now - last_report_us_ < 2000000) return;
    last_report_us_ = now;
    const auto& m = client_.metrics();
    // Aggregate only: no packets, paths, URLs, titles or frame pixels.
    std::fprintf(stderr, "SPATIAL_CODEC_METRICS {\"elapsed_us\":%llu,\"legacy\":%d,\"pool\":%d,\"submit\":%llu,\"receive\":%llu,\"frames\":%llu,\"again\":%llu,\"reads\":%llu,\"writes\":%llu,\"polls\":%llu,\"bytes\":%llu,\"submit_us\":%llu,\"receive_us\":%llu,\"allocation_us\":%llu,\"wrap_us\":%llu,\"held_us\":%llu,\"held_frames\":%d,\"callbacks\":%llu,\"callback_us\":%llu}\n",
        static_cast<unsigned long long>(now - started_us_), client_.legacy_transport(), reuse_frames_,
        static_cast<unsigned long long>(m.submit_calls), static_cast<unsigned long long>(m.receive_calls),
        static_cast<unsigned long long>(m.frames), static_cast<unsigned long long>(m.again),
        static_cast<unsigned long long>(m.reads), static_cast<unsigned long long>(m.writes),
        static_cast<unsigned long long>(m.polls), static_cast<unsigned long long>(m.bytes),
        static_cast<unsigned long long>(m.submit_us), static_cast<unsigned long long>(m.receive_us),
        static_cast<unsigned long long>(m.allocation_us), static_cast<unsigned long long>(wrap_us_),
        static_cast<unsigned long long>(held_us_), control_->frames.load(),
        static_cast<unsigned long long>(control_->callbacks.load()),
        static_cast<unsigned long long>(control_->callback_us.load()));
  }
  void Pump() {
    if (!Live() || failed_) return;
    if (Renew() && !ended_) Drain();
    if (!failed_) Schedule();
  }
  void Schedule() {
    base::SequencedTaskRunner::GetCurrentDefault()->PostDelayedTask(FROM_HERE,
        base::BindOnce(&Core::Pump, weak_factory_.GetWeakPtr()), base::Milliseconds(5));
  }
  std::shared_ptr<Control> control_;
  uint64_t generation_ = 0;
  VideoDecoderConfig config_;
  spatial::Client client_;
  bool failed_ = true, ended_ = false;
  bool diagnostics_ = false, reuse_frames_ = true;
  std::shared_ptr<spatial::FramePool> frame_pool_ = std::make_shared<spatial::FramePool>();
  uint64_t started_us_ = 0, last_report_us_ = 0, held_us_ = 0, wrap_us_ = 0;
  std::chrono::steady_clock::time_point last_renew_;
  base::RepeatingCallback<void(uint64_t, uint64_t, scoped_refptr<VideoFrame>)> output_;
  base::RepeatingCallback<void(uint64_t)> failure_;
  base::WeakPtrFactory<Core> weak_factory_{this};
};
SpatialVideoDecoder::SpatialVideoDecoder()
    : control_(std::make_shared<Control>()),
      core_(base::ThreadPool::CreateSequencedTaskRunner({base::MayBlock(),
          base::TaskPriority::USER_VISIBLE, base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN}), control_) {}
SpatialVideoDecoder::~SpatialVideoDecoder() {
  ++control_->generation;
  weak_factory_.InvalidateWeakPtrs();
  if (decode_cb_) std::move(decode_cb_).Run(DecoderStatus::Codes::kAborted);
}
void SpatialVideoDecoder::Initialize(const VideoDecoderConfig& config, bool low_delay,
    CdmContext*, InitCB done, const OutputCB& output, const WaitingCB&) {
  // The v2 Host uses a synchronous codec and does not promise low-delay ordering.
  uint64_t gen = ++control_->generation;
  initialized_ = false;
  const auto profile = config.profile();
  bool avc = config.codec() == VideoCodec::kH264 &&
      (profile == H264PROFILE_BASELINE || profile == H264PROFILE_MAIN || profile == H264PROFILE_HIGH);
  bool hevc = config.codec() == VideoCodec::kHEVC && profile == HEVCPROFILE_MAIN;
  if (!config.IsValidConfig() || config.is_encrypted() || low_delay || (!avc && !hevc) ||
      config.color_space_info().ToGfxColorSpace().IsHDR()) {
    core_.AsyncCall(&Core::Stop);
    output_cb_.Reset();
    std::move(done).Run(DecoderStatus::Codes::kUnsupportedConfig); return;
  }
  output_cb_ = output;
  auto runner = base::SequencedTaskRunner::GetCurrentDefault();
  core_.AsyncCall(&Core::Initialize).WithArgs(gen, avc ? 1 : 2, config,
      base::BindPostTask(runner, base::BindOnce(&SpatialVideoDecoder::OnInitialized,
          weak_factory_.GetWeakPtr(), gen, std::move(done))),
      base::BindPostTask(runner, base::BindRepeating(&SpatialVideoDecoder::OnFrame,
          weak_factory_.GetWeakPtr())),
      base::BindPostTask(runner, base::BindRepeating(&SpatialVideoDecoder::OnFailure,
          weak_factory_.GetWeakPtr())));
}
void SpatialVideoDecoder::OnInitialized(uint64_t gen, InitCB done, bool ok) {
  if (gen != control_->generation.load()) { std::move(done).Run(DecoderStatus::Codes::kAborted); return; }
  initialized_ = ok;
  std::move(done).Run(ok ? DecoderStatus::Codes::kOk : DecoderStatus::Codes::kFailedToCreateDecoder);
}
void SpatialVideoDecoder::Decode(scoped_refptr<DecoderBuffer> buffer, DecodeCB done) {
  auto runner = base::SequencedTaskRunner::GetCurrentDefault();
  if (!initialized_ || decode_cb_ || !buffer || (!buffer->end_of_stream() && buffer->is_encrypted())) {
    runner->PostTask(FROM_HERE, base::BindOnce(std::move(done), DecoderStatus(DecoderStatus::Codes::kNotInitialized)));
    return;
  }
  decode_cb_ = std::move(done);
  uint64_t gen = control_->generation.load();
  core_.AsyncCall(&Core::Decode).WithArgs(gen, std::move(buffer),
      base::BindPostTask(runner, base::BindOnce(&SpatialVideoDecoder::OnDecoded,
          weak_factory_.GetWeakPtr(), gen)));
}
void SpatialVideoDecoder::OnDecoded(uint64_t gen, DecoderStatus status) {
  if (gen != control_->generation.load() || !decode_cb_) return;
  if (!status.is_ok()) initialized_ = false;
  std::move(decode_cb_).Run(std::move(status));
}
void SpatialVideoDecoder::OnFailure(uint64_t gen) {
  if (gen != control_->generation.load()) return;
  initialized_ = false;
  if (decode_cb_) std::move(decode_cb_).Run(DecoderStatus::Codes::kPlatformDecodeFailure);
}
void SpatialVideoDecoder::OnFrame(uint64_t gen, uint64_t posted_us, scoped_refptr<VideoFrame> frame) {
  TRACE_EVENT("media", "SpatialVideoDecoder::OnFrame");
  if (gen == control_->generation.load() && initialized_) {
    ++control_->callbacks; control_->callback_us += Micros() - posted_us;
    output_cb_.Run(std::move(frame));
  }
}
void SpatialVideoDecoder::Reset(base::OnceClosure done) {
  uint64_t gen = ++control_->generation;
  if (decode_cb_) std::move(decode_cb_).Run(DecoderStatus::Codes::kAborted);
  core_.AsyncCall(&Core::Reset).WithArgs(gen,
      base::BindPostTask(base::SequencedTaskRunner::GetCurrentDefault(), std::move(done)));
}
int SpatialVideoDecoder::GetMaxDecodeRequests() const { return 1; }
bool SpatialVideoDecoder::NeedsBitstreamConversion() const { return true; }
bool SpatialVideoDecoder::IsPlatformDecoder() const { return true; }
bool SpatialVideoDecoder::CanReadWithoutStalling() const { return control_->frames.load() < kFrameBudget; }
VideoDecoderType SpatialVideoDecoder::GetDecoderType() const { return VideoDecoderType::kMediaCodec; }
}  // namespace media
