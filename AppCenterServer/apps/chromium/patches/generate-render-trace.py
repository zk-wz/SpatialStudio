#!/usr/bin/env python3
"""Add bounded scalar trace metadata; no rendering behavior changes."""
import argparse,difflib,hashlib,json
from pathlib import Path
HERE=Path(__file__).resolve().parent
NAME='components/viz/service/display/software_renderer.cc'
SOURCE_HASH='4514fa1829c0fef81841221188a4c723c7a8f47688dc074ff1a77dad21a5ab7a'
p=argparse.ArgumentParser();p.add_argument('--source',type=Path,required=True);a=p.parse_args()
f=a.source/NAME;old=f.read_text();assert hashlib.sha256(f.read_bytes()).hexdigest()==SOURCE_HASH
anchor='  TRACE_EVENT0("viz", "SoftwareRenderer::DoDrawQuad");';assert old.count(anchor)==1
new=old.replace(anchor,'''  TRACE_EVENT("viz", "SoftwareRenderer::DoDrawQuad",
              "material", static_cast<int>(quad->material),
              "width", quad->rect.width(), "height", quad->rect.height());''')
anchor='  const SkImage* image = lock.sk_image();';assert new.count(anchor)==1
new=new.replace(anchor,anchor+'''
  TRACE_EVENT("viz", "SoftwareRenderer::DrawTextureQuad",
              "source_width", image->width(), "source_height", image->height(),
              "source_type", static_cast<int>(image->colorType()),
              "target_type", static_cast<int>(current_canvas_->imageInfo().colorType()),
              "opaque", image->isOpaque(),
              "same_color_space", SkColorSpace::Equals(image->colorSpace(), current_canvas_->imageInfo().colorSpace()),
              "source_srgb", image->colorSpace() && image->colorSpace()->isSRGB(),
              "target_srgb", current_canvas_->imageInfo().colorSpace() && current_canvas_->imageInfo().colorSpace()->isSRGB());''')
anchor='#include "third_party/skia/include/core/SkColorFilter.h"';new=new.replace(anchor,anchor+'\n#include "third_party/skia/include/core/SkColorSpace.h"')
patch=''.join(difflib.unified_diff(old.splitlines(True),new.splitlines(True),fromfile='a/'+NAME,tofile='b/'+NAME))
(HERE/'0003-software-video-render-trace.patch').write_text(patch)
(HERE/'render-trace-lock.json').write_text(json.dumps({'version':'153.0.8010.36','sourceUrl':'https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/'+NAME,'sourceFile':NAME,'sourceSha256':SOURCE_HASH,'patchFile':'0003-software-video-render-trace.patch','patchSha256':hashlib.sha256(patch.encode()).hexdigest(),'appliedSha256':hashlib.sha256(new.encode()).hexdigest()},indent=2)+'\n')
