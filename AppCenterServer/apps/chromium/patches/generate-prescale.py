#!/usr/bin/env python3
"""Generate opt-in opaque texture scaling against fixed trace-patched source."""
from pathlib import Path
import argparse,difflib,json,hashlib
parser=argparse.ArgumentParser();parser.add_argument('--source',type=Path,required=True);args=parser.parse_args()
root=args.source;dest=Path(__file__).resolve().parent;name='components/viz/service/display/software_renderer.cc';f=root/name;old=f.read_text();assert hashlib.sha256(f.read_bytes()).hexdigest()=="94f27ecbf1d2d701434ecce011951861736997642be93892b78d78a5b4fbe345";new=old.replace('#include <array>','#include <array>\n#include <cmath>\n#include <cstdlib>\n#include <cstring>\n#include <climits>\n#include <mutex>\n#include "third_party/libyuv/include/libyuv/scale_argb.h"\n#include "third_party/skia/include/core/SkData.h"')
anchor='  SkSamplingOptions sampling(quad->nearest_neighbor ? SkFilterMode::kNearest\n                                                    : SkFilterMode::kLinear);'
assert new.count(anchor)==2
code='''  // Diagnostic opt-in: preserve the original path for all unsupported cases.
  // Integral, opaque BGRA texture subsets can be sampled once at their
  // physical display size, then copied by the raster canvas at pixel alignment.
  const char* prescale = std::getenv("SPATIAL_VIDEO_SOFTWARE_PRESCALE");
  const bool enabled = prescale && std::strcmp(prescale, "1") == 0;
  const auto matrix = current_canvas_->getTotalMatrix();
  const auto destination = matrix.mapRect(quad_rect);
  SkPixmap source;
  SkIRect subset;
  sk_uv_rect.roundOut(&subset);
  const bool exact_subset = SkRect::Make(subset) == sk_uv_rect &&
      subset.left() >= 0 && subset.top() >= 0 &&
      subset.right() <= image->width() && subset.bottom() <= image->height();
  if (enabled && !quad->nearest_neighbor && !y_flipped &&
      quad->shared_quad_state->are_contents_opaque &&
      current_paint_.getAlphaf() == 1.f && !current_paint_.getColorFilter() &&
      matrix.isScaleTranslate() && matrix.getScaleX() > 0 && matrix.getScaleY() > 0 &&
      exact_subset && subset.width() >= 64 && subset.height() >= 64 &&
      (!current_canvas_->imageInfo().colorSpace() ||
       SkColorSpace::Equals(image->colorSpace(), current_canvas_->imageInfo().colorSpace())) &&
      image->colorType() == kBGRA_8888_SkColorType && image->peekPixels(&source) &&
      source.rowBytes() <= INT_MAX && destination.width() >= 64 && destination.height() >= 64 &&
      destination.width() <= 4096 && destination.height() <= 2160 &&
      std::isfinite(destination.left()) && std::isfinite(destination.top()) &&
      std::abs(destination.left()) < 100000 && std::abs(destination.top()) < 100000) {
    const int x = static_cast<int>(std::round(destination.left()));
    const int y = static_cast<int>(std::round(destination.top()));
    const int w = static_cast<int>(std::round(destination.right())) - x;
    const int h = static_cast<int>(std::round(destination.bottom())) - y;
    if (w >= 64 && h >= 64 && w <= 4096 && h <= 2160) {
      TRACE_EVENT("viz", "SoftwareRenderer::PrescaleOpaqueTexture",
                  "width", w, "height", h);
      auto info = source.info().makeWH(w, h).makeAlphaType(kOpaque_SkAlphaType);
      const size_t row_bytes = info.minRowBytes();
      if (!prescale_pool_) prescale_pool_ = std::make_shared<SoftwarePrescalePool>();
      auto storage = prescale_pool_->Acquire();
      const size_t size = info.computeByteSize(row_bytes);
      if (storage && storage->size() != size) {
        SoftwarePrescalePool::Buffer fresh(size);
        fresh.swap(*storage);
      }
      const auto* source_pixels = static_cast<const uint8_t*>(source.addr()) +
          static_cast<size_t>(subset.top()) * source.rowBytes() + static_cast<size_t>(subset.left()) * 4;
      if (storage && row_bytes <= INT_MAX &&
          libyuv::ARGBScale(source_pixels, static_cast<int>(source.rowBytes()),
                            subset.width(), subset.height(), storage->data(),
                            static_cast<int>(row_bytes), w, h, libyuv::kFilterBilinear) == 0) {
        // Finish all writes before publishing the owned immutable image.
        auto lease = std::make_unique<std::shared_ptr<SoftwarePrescalePool::Buffer>>(std::move(storage));
        const auto& buffer = **lease;
        auto pixels = SkData::MakeWithProc(buffer.data(), buffer.size(),
            [](const void*, void* context) {
              delete static_cast<std::shared_ptr<SoftwarePrescalePool::Buffer>*>(context);
            }, lease.get());
        if (pixels) lease.release();
        auto snapshot = pixels ? SkImages::RasterFromData(info, std::move(pixels), row_bytes) : nullptr;
        if (snapshot) {
            SkAutoCanvasRestore restore(current_canvas_, true);
            current_canvas_->resetMatrix();
            current_canvas_->clipRect(destination, SkClipOp::kIntersect, current_paint_.isAntiAlias());
            current_canvas_->drawImage(snapshot, x, y, SkSamplingOptions(), &current_paint_);
            return;
        }
      }
    }
  }

'''
new=new.replace(anchor,code+anchor,1)
pool_code = '''// An image owns its lease until SkData releases the pixels, including caches.
// Never overwrite storage while any image still owns it; saturation falls back.
class SoftwarePrescalePool : public std::enable_shared_from_this<SoftwarePrescalePool> {
 public:
  using Buffer = std::vector<uint8_t>;
  std::shared_ptr<Buffer> Acquire() {
    std::unique_ptr<Buffer> buffer;
    {
      std::lock_guard guard(mutex_);
      if (!available_.empty()) {
        buffer = std::move(available_.back()); available_.pop_back();
      } else {
        if (allocated_ >= 8) return nullptr;
        buffer = std::make_unique<Buffer>(); ++allocated_;
      }
    }
    return std::shared_ptr<Buffer>(buffer.release(),
        [pool = shared_from_this()](Buffer* returned) {
          std::lock_guard guard(pool->mutex_);
          pool->available_.emplace_back(returned);
        });
  }
 private:
  std::mutex mutex_;
  size_t allocated_ = 0;
  std::vector<std::unique_ptr<Buffer>> available_;
};

'''
new=new.replace("namespace viz {\nnamespace {", "namespace viz {\n"+pool_code+"namespace {",1)
hname=name[:-2]+'h';hf=root/hname;hold=hf.read_text();assert hashlib.sha256(hf.read_bytes()).hexdigest()=="3a03fa063bb4c7eea1f0718dc997fbde67018f707884e25a49f970d2cbd33c4f";hnew=hold.replace("namespace viz {", "namespace viz {\nclass SoftwarePrescalePool;",1).replace("  SkPaint current_paint_;", "  SkPaint current_paint_;\n  std::shared_ptr<SoftwarePrescalePool> prescale_pool_;")
patch=''.join(difflib.unified_diff(old.splitlines(True),new.splitlines(True),fromfile='a/'+name,tofile='b/'+name))+''.join(difflib.unified_diff(hold.splitlines(True),hnew.splitlines(True),fromfile='a/'+hname,tofile='b/'+hname))
(dest/'0004-software-opaque-texture-prescale.patch').write_text(patch)
(dest/'prescale-lock.json').write_text(json.dumps({'version':'153.0.8010.36','requires':'0003-software-video-render-trace.patch','patchFile':'0004-software-opaque-texture-prescale.patch','patchSha256':hashlib.sha256(patch.encode()).hexdigest(),'sourceFiles':{name:hashlib.sha256(old.encode()).hexdigest(),hname:hashlib.sha256(hold.encode()).hexdigest()},'appliedSourceFiles':{name:hashlib.sha256(new.encode()).hexdigest(),hname:hashlib.sha256(hnew.encode()).hexdigest()},'default':'disabled; explicit opt-in only'},indent=2)+'\n')
