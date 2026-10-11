// Copyright 2026 SpatialStudio contributors.
// Use of this source code is governed by a BSD-style license.
#ifndef MEDIA_RENDERERS_SPATIAL_CODEC_CLIENT_H_
#define MEDIA_RENDERERS_SPATIAL_CODEC_CLIENT_H_
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <string>
#include <initializer_list>
#include <memory>
#include <mutex>
#include <vector>
namespace media::spatial {
// Host v2 only. No Chromium/GPU dependencies; one owner sequence per client.
struct Frame {
  int width = 0, height = 0, range = 0, standard = 0, transfer = 0;
  int64_t pts = 0;
  std::vector<uint8_t> pixels;
};
// A returned frame is reusable only after its last VideoFrame owner releases it.
// The pool owns at most eight allocations including frames held downstream.
class FramePool : public std::enable_shared_from_this<FramePool> {
 public:
  std::shared_ptr<Frame> Acquire();
  size_t allocated() const;
 private:
  mutable std::mutex mutex_;
  size_t allocated_ = 0;
  std::vector<std::unique_ptr<Frame>> available_;
};
struct ClientMetrics {
  uint64_t submit_calls = 0, receive_calls = 0, frames = 0, again = 0;
  uint64_t reads = 0, writes = 0, polls = 0, bytes = 0;
  uint64_t submit_us = 0, receive_us = 0, allocation_us = 0;
};
class Client {
 public:
  enum Result { kError = -1, kAccepted = 0, kAgain = 2, kFrame = 3, kEos = 4 };
  Client() = default;
  ~Client();
  Client(const Client&) = delete;
  Client& operator=(const Client&) = delete;
  bool Open(const std::string& socket_name, uint32_t uid, int kind,
            int width, int height);
  int Submit(const uint8_t* data, size_t size, int64_t pts);
  int Receive(Frame& frame);
  bool Flush();
  bool Renew();
  void Close();
  const ClientMetrics& metrics() const { return metrics_; }
  bool legacy_transport() const { return legacy_; }
  const std::string& codec_name() const { return codec_name_; }
 private:
  int SubmitPacket(const uint8_t* data, size_t size, int64_t pts);
  int ReceiveFrame(Frame& frame);
  bool Transfer(void* data, size_t size, bool send);
  bool Write32(uint32_t value);
  bool WriteWords(std::initializer_list<uint32_t> words);
  bool ReadWords(uint32_t* words, size_t count);
  bool Read32(uint32_t& value);
  int Command(uint32_t operation);
  std::chrono::steady_clock::time_point deadline_;
  int fd_ = -1;
  bool legacy_ = false;
  ClientMetrics metrics_;
  std::string codec_name_;
};
}  // namespace media::spatial
#endif
