#!/usr/bin/env python3
"""核对固定FFmpeg ABI与有界MediaCodec传输补丁。"""
import argparse
import subprocess
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('source',type=Path);p.add_argument('--patch',type=Path,required=True);args=p.parse_args()
s=args.source
assert (s/'RELEASE').read_text().strip()=='9.0.2'
assert '#define LIBAVCODEC_VERSION_MAJOR  63' in (s/'libavcodec/version_major.h').read_text()
forward=subprocess.run(['git','-C',str(s),'apply','--check',str(args.patch.resolve())],capture_output=True)
reverse=subprocess.run(['git','-C',str(s),'apply','--reverse','--check',str(args.patch.resolve())],capture_output=True)
assert forward.returncode==0 or reverse.returncode==0,'补丁与源码不匹配'
if reverse.returncode==0:
 code=(s/'libavcodec/spatial_mediacodec.c').read_text()
 for fragment in ['AV_CODEC_CAP_HARDWARE','SPATIAL_CODEC_SOCKET','MAX_PACKET','MSG_NOSIGNAL','ff_decode_get_packet','CPU YUV copyback','AVERROR(EAGAIN)']:
  assert fragment in code,fragment
assert 'ff_decode_get_packet' in (s/'libavcodec/decode.c').read_text()
