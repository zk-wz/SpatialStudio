#include "media/renderers/spatial_codec_client.h"
#include <cstdlib>
#include <iostream>
int main(int argc, char** argv) {
  if (argc != 4) return 90;
  media::spatial::Client client;
  if (!client.Open(argv[1], std::stoul(argv[2]), 1, 64, 64)) return 10;
  if (std::string(argv[3]) == "open") return 0;
  unsigned char packet[]{0, 0, 0, 1, 0x65};
  if (client.Submit(packet, sizeof(packet), -123) != 2 ||
      client.Submit(packet, sizeof(packet), -123) != 0) return 11;
  media::spatial::Frame f;
  int result = client.Receive(f);
  if (std::string(argv[3]) == "bad-frame") return result == -1 ? 0 : 12;
  const bool large = std::string(argv[3]) == "4k";
  if (result != 3 || f.width != (large ? 3840 : 64) || f.height != (large ? 2160 : 64) || f.pts != -123 ||
      f.pixels.size() != (large ? 12441600u : 6144u) || f.pixels.front() != 9 || f.pixels.back() != 9) return 13;
  if (client.Receive(f) != 2 || !client.Renew() || !client.Flush()) return 14;
  if (client.Submit(nullptr, 0, 0) != 0 || client.Receive(f) != 4) return 15;
  std::cout << client.codec_name() << "\n";
}
