//! FD-only Host isolation supplies all bytes; this parser never opens a path.
use std::io::Cursor;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::OnceLock;

mod png_exif;
mod xinclude;

pub const MAX_INPUT: usize = 32 * 1024 * 1024;
pub const MAX_OUTPUT: usize = 64 * 1024 * 1024;
pub const MAX_DIMENSION: u32 = 8192;
const ARTWORK_EDGE: u32 = 192;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Error {
    InputLimit,
    InvalidImage,
    Unsupported,
    ExternalResource,
    MissingFont,
    OutputLimit,
}

pub struct Frame {
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

fn byte_length(width: u32, height: u32) -> Result<usize, Error> {
    if width == 0 || height == 0 || width > MAX_DIMENSION || height > MAX_DIMENSION {
        return Err(Error::OutputLimit);
    }
    let length = (width as usize)
        .checked_mul(height as usize)
        .and_then(|value| value.checked_mul(4))
        .filter(|value| *value <= MAX_OUTPUT)
        .ok_or(Error::OutputLimit)?;
    Ok(length)
}

/// kind=1 PNG, kind=2 UTF-8 SVG. Explicit dimensions scale the output.
pub fn decode(
    bytes: &[u8],
    kind: u32,
    scale: Option<(u32, u32)>,
    fonts: &[&[u8]],
) -> Result<Frame, Error> {
    if bytes.is_empty() || bytes.len() > MAX_INPUT {
        return Err(Error::InputLimit);
    }
    match kind {
        1 => {
            let frame = png_frame(bytes)?;
            match scale {
                Some((width, height)) => scale_frame(frame, width, height),
                None => Ok(frame),
            }
        }
        2 => svg_frame(bytes, scale, fonts),
        _ => Err(Error::Unsupported),
    }
}

/// Both codecs supply budget-checked dimensions in display orientation.
pub fn artwork_size(width: u32, height: u32) -> (u32, u32) {
    let edge = width.max(height);
    if edge <= ARTWORK_EDGE {
        return (width, height);
    }
    let fit = |side: u32| ((side * ARTWORK_EDGE + edge / 2) / edge).max(1);
    (fit(width), fit(height))
}

pub fn decode_png_artwork(bytes: &[u8]) -> Result<Frame, Error> {
    let frame = decode(bytes, 1, None, &[])?;
    let (width, height) = artwork_size(frame.width, frame.height);
    scale_frame(frame, width, height)
}

fn png_error(error: png::DecodingError) -> Error {
    match error {
        png::DecodingError::LimitsExceeded => Error::OutputLimit,
        _ => Error::InvalidImage,
    }
}

type PngReader<'a> = png::Reader<Cursor<&'a [u8]>>;

fn png_reader(bytes: &[u8]) -> Result<(PngReader<'_>, usize, usize), Error> {
    let mut options = png::DecodeOptions::default();
    options.set_skip_ancillary_crc_failures(false);
    let mut decoder = png::Decoder::new_with_options(Cursor::new(bytes), options);
    decoder.set_limits(png::Limits { bytes: MAX_OUTPUT });
    decoder.set_transformations(png::Transformations::EXPAND | png::Transformations::STRIP_16);
    let reader = decoder.read_info().map_err(png_error)?;
    let rgba_size = byte_length(reader.info().width, reader.info().height)?;
    if reader.info().bit_depth == png::BitDepth::Sixteen {
        return Err(Error::Unsupported);
    }
    // Wire v1 carries sRGB RGBA8. Exif orientation is applied below; unknown
    // color transforms remain rejected rather than relabelled as sRGB.
    let info = reader.info();
    if info.icc_profile.is_some()
        || info.coding_independent_code_points.is_some()
        || (info.srgb.is_none()
            && (info.source_chromaticities.is_some()
                || info
                    .source_gamma
                    .is_some_and(|gamma| (gamma.into_value() - 0.45455).abs() > 0.00001)))
    {
        return Err(Error::Unsupported);
    }
    // Animated PNG needs the complete frame/disposal contract, not a silent first-frame fallback.
    if reader.info().animation_control.is_some() {
        return Err(Error::Unsupported);
    }
    let size = reader.output_buffer_size().ok_or(Error::OutputLimit)?;
    if size > MAX_OUTPUT {
        return Err(Error::OutputLimit);
    }
    Ok((reader, size, rgba_size))
}

fn validate_embedded_png(bytes: &[u8]) -> Result<(), Error> {
    // usvg accepts only encoded PNG. Validate the complete stream (including
    // trailing CRCs and Exif) without allocating and expanding a discarded frame.
    let (mut reader, _, _) = png_reader(bytes)?;
    while reader.next_row().map_err(png_error)?.is_some() {}
    reader.finish().map_err(png_error)?;
    if reader.info().exif_metadata.is_some() {
        return Err(Error::Unsupported);
    }
    Ok(())
}

fn png_frame(bytes: &[u8]) -> Result<Frame, Error> {
    let (mut reader, size, rgba_size) = png_reader(bytes)?;
    // Expand narrower pixels backwards in this allocation. Already-RGBA PNGs
    // can use next_frame's bytes directly instead of copying a second frame.
    let mut rgba = Vec::with_capacity(rgba_size.max(size));
    rgba.resize(size, 0);
    let info = reader.next_frame(&mut rgba).map_err(png_error)?;
    let length = byte_length(info.width, info.height)?;
    let samples = match info.color_type {
        png::ColorType::Grayscale => 1,
        png::ColorType::GrayscaleAlpha => 2,
        png::ColorType::Rgb => 3,
        png::ColorType::Rgba => 4,
        _ => return Err(Error::Unsupported),
    };
    if info.buffer_size() / samples * 4 != length {
        return Err(Error::InvalidImage);
    }
    rgba.resize(length, 0);
    if samples != 4 {
        for i in (0..length / 4).rev() {
            let src = i * samples;
            let r = rgba[src];
            let pixel = match samples {
                1 => [r, r, r, 255],
                2 => [r, r, r, rgba[src + 1]],
                _ => [r, rgba[src + 1], rgba[src + 2], 255],
            };
            rgba[i * 4..i * 4 + 4].copy_from_slice(&pixel);
        }
    }
    // eXIf may follow IDAT. Finish parsing and CRC validation before inspecting it.
    reader.finish().map_err(png_error)?;
    let orientation = match reader.info().exif_metadata.as_deref() {
        Some(exif) => png_exif::orientation(exif)?,
        None => 1,
    };
    png_exif::orient(
        Frame {
            width: info.width,
            height: info.height,
            rgba,
        },
        orientation,
    )
}

fn scale_frame(frame: Frame, width: u32, height: u32) -> Result<Frame, Error> {
    byte_length(width, height)?;
    if (width, height) == (frame.width, frame.height) {
        return Ok(frame);
    }
    let mut pixels = frame.rgba;
    premultiply(&mut pixels);
    let source = resvg::tiny_skia::Pixmap::from_vec(
        pixels,
        resvg::tiny_skia::IntSize::from_wh(frame.width, frame.height).ok_or(Error::OutputLimit)?,
    )
    .ok_or(Error::InvalidImage)?;
    let mut destination = resvg::tiny_skia::Pixmap::new(width, height).ok_or(Error::OutputLimit)?;
    destination.draw_pixmap(
        0,
        0,
        source.as_ref(),
        &resvg::tiny_skia::PixmapPaint {
            quality: resvg::tiny_skia::FilterQuality::Bilinear,
            ..Default::default()
        },
        resvg::tiny_skia::Transform::from_scale(
            width as f32 / frame.width as f32,
            height as f32 / frame.height as f32,
        ),
        None,
    );
    let mut rgba = destination.take();
    unpremultiply(&mut rgba);
    Ok(Frame {
        width,
        height,
        rgba,
    })
}

fn premultiply(rgba: &mut [u8]) {
    for pixel in rgba.chunks_exact_mut(4) {
        let alpha = u16::from(pixel[3]);
        for channel in &mut pixel[..3] {
            // Exact round(c * a / 255) in 16-bit lanes; the largest sum is 65407.
            let biased = u16::from(*channel) * alpha + 128;
            *channel = ((biased + (biased >> 8)) >> 8) as u8;
        }
    }
}

/// Convert premultiplied renderer / platform pixels to the straight RGBA8 wire format.
pub fn unpremultiply(rgba: &mut [u8]) {
    for pixel in rgba.chunks_exact_mut(4) {
        let alpha = pixel[3] as u32;
        if alpha != 0 && alpha != 255 {
            for channel in &mut pixel[..3] {
                *channel = ((*channel as u32 * 255 + alpha / 2) / alpha).min(255) as u8;
            }
        }
    }
}

fn svg_tree(doc: &roxmltree::Document<'_>, fonts: &[&[u8]]) -> Result<resvg::usvg::Tree, Error> {
    let has_text = doc
        .descendants()
        .any(|node| node.has_tag_name(("http://www.w3.org/2000/svg", "text")));
    let external = AtomicBool::new(false);
    let unsupported_data = AtomicBool::new(false);
    let budget = OnceLock::new();
    let options = resvg::usvg::Options {
        font_family: "sans-serif".to_owned(),
        ..Default::default()
    };
    let mut db = resvg::usvg::fontdb::Database::new();
    for font in fonts {
        if font.len() > MAX_INPUT {
            return Err(Error::InputLimit);
        }
        if has_text {
            db.load_font_data(font.to_vec());
        }
    }
    if has_text && db.faces().next().is_none() {
        return Err(Error::MissingFont);
    }
    let resolvers = resvg::usvg::Resolvers {
        font: &resvg::usvg::FontdbResolver::new(move || db),
        image_href: resvg::usvg::ImageHrefResolver {
            // The default resolver opens local paths. Reject the complete decode instead.
            resolve_string: Box::new(|_, _, _| {
                external.store(true, Ordering::Relaxed);
                None
            }),
            resolve_data: Box::new(|mime, data, _, _| {
                // Only the PNG decoder has the sandbox's size and buffer limits.
                if mime != "image/png" && mime != "text/plain" {
                    unsupported_data.store(true, Ordering::Relaxed);
                    return None;
                }
                if let Err(error) = validate_embedded_png(&data) {
                    // A resource limit must never turn into a cached content rejection,
                    // even if another image in the same document is unsupported.
                    if matches!(error, Error::OutputLimit | Error::InputLimit) {
                        let _ = budget.set(error);
                    } else {
                        unsupported_data.store(true, Ordering::Relaxed);
                    }
                    return None;
                }
                Some(resvg::usvg::ImageKind::PNG(data))
            }),
        },
    };
    let tree = resvg::usvg::Tree::from_xmltree(doc, &options, &resolvers);
    if let Some(error) = budget.get() {
        return Err(*error);
    }
    if external.load(Ordering::Relaxed) {
        return Err(Error::ExternalResource);
    }
    if unsupported_data.load(Ordering::Relaxed) {
        return Err(Error::Unsupported);
    }
    tree.map_err(|_| Error::InvalidImage)
}

fn svg_frame(bytes: &[u8], scale: Option<(u32, u32)>, fonts: &[&[u8]]) -> Result<Frame, Error> {
    let text = std::str::from_utf8(bytes).map_err(|_| Error::InvalidImage)?;
    let tree = xinclude::with_document(text, |doc| svg_tree(doc, fonts))?;
    let natural = tree.size().to_int_size();
    let (width, height) = scale.unwrap_or((natural.width(), natural.height()));
    byte_length(width, height)?;
    let mut pixmap = resvg::tiny_skia::Pixmap::new(width, height).ok_or(Error::OutputLimit)?;
    resvg::render(
        &tree,
        resvg::tiny_skia::Transform::from_scale(
            width as f32 / tree.size().width(),
            height as f32 / tree.size().height(),
        ),
        &mut pixmap.as_mut(),
    );
    let mut rgba = pixmap.take();
    // tiny-skia returns premultiplied channels; the wire contract is straight RGBA8.
    unpremultiply(&mut rgba);
    Ok(Frame {
        width,
        height,
        rgba,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rgba_conversions_match_integer_rounding_for_every_channel_and_alpha() {
        for alpha in 0..=u8::MAX {
            let a = u32::from(alpha);
            for value in 0..=u8::MAX {
                let src = [value, 255 - value, value / 2, alpha];
                let mut pixel = src;
                premultiply(&mut pixel);
                let mut straight = src;
                unpremultiply(&mut straight);
                for i in 0..3 {
                    let c = u32::from(src[i]);
                    assert_eq!(pixel[i], ((c * a + 127) / 255) as u8);
                    let expected = if a == 0 {
                        src[i]
                    } else {
                        ((c * 255 + a / 2) / a).min(255) as u8
                    };
                    assert_eq!(straight[i], expected);
                }
                assert_eq!(pixel[3], alpha);
                assert_eq!(straight[3], alpha);
            }
        }
    }

    #[test]
    fn png_decodes_real_rgba_and_rejects_truncation() {
        let mut bytes = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut bytes, 2, 1);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            encoder
                .write_header()
                .unwrap()
                .write_image_data(&[255, 0, 0, 255, 0, 128, 255, 64])
                .unwrap();
        }
        let frame = decode(&bytes, 1, None, &[]).unwrap();
        assert_eq!((frame.width, frame.height), (2, 1));
        assert_eq!(frame.rgba, [255, 0, 0, 255, 0, 128, 255, 64]);
        assert!(decode(&bytes[..25], 1, None, &[]).is_err());
    }

    #[test]
    fn artwork_rounds_the_short_side_without_enlarging_or_collapsing() {
        assert_eq!(artwork_size(17, 13), (17, 13));
        assert_eq!(artwork_size(192, 192), (192, 192));
        assert_eq!(artwork_size(640, 359), (192, 108));
        assert_eq!(artwork_size(201, 384), (101, 192));
        assert_eq!(artwork_size(8192, 1), (192, 1));
        assert_eq!(artwork_size(1, 8192), (1, 192));
    }

    #[test]
    fn artwork_orients_before_scaling_and_filters_premultiplied_colors() {
        let mut info = png::Info::with_size(384, 2);
        info.color_type = png::ColorType::Rgba;
        info.bit_depth = png::BitDepth::Eight;
        info.exif_metadata = Some(png_exif::tests::exif(6, true).into());
        let mut bytes = Vec::new();
        let row = [255, 0, 0, 255, 0, 255, 0, 0].repeat(192);
        let mut writer = png::Encoder::with_info(&mut bytes, info)
            .unwrap()
            .write_header()
            .unwrap();
        writer.write_image_data(&row.repeat(2)).unwrap();
        writer.finish().unwrap();
        let frame = decode_png_artwork(&bytes).unwrap();
        assert_eq!((frame.width, frame.height), (1, 192));
        for pixel in frame.rgba.chunks_exact(4) {
            assert_eq!(&pixel[..3], &[255, 0, 0]);
            assert!((127..=128).contains(&pixel[3]));
        }
        let original = decode(&bytes, 1, None, &[]).unwrap();
        assert_eq!((original.width, original.height), (2, 384));
    }

    #[test]
    fn png_exif_before_and_after_idat_rotates_then_scales() {
        use std::borrow::Cow;
        for after_idat in [false, true] {
            for little in [false, true] {
                let exif = png_exif::tests::exif(6, little);
                let mut bytes = Vec::new();
                let mut info = png::Info::with_size(2, 1);
                info.color_type = png::ColorType::Rgba;
                info.bit_depth = png::BitDepth::Eight;
                if !after_idat {
                    info.exif_metadata = Some(Cow::Borrowed(&exif));
                }
                {
                    let mut writer = png::Encoder::with_info(&mut bytes, info)
                        .unwrap()
                        .write_header()
                        .unwrap();
                    writer
                        .write_image_data(&[255, 0, 0, 255, 0, 255, 0, 128])
                        .unwrap();
                    if after_idat {
                        writer.write_chunk(png::chunk::eXIf, &exif).unwrap();
                    }
                    writer.finish().unwrap();
                }
                let frame = decode(&bytes, 1, None, &[]).unwrap();
                assert_eq!((frame.width, frame.height), (1, 2));
                assert_eq!(frame.rgba, [255, 0, 0, 255, 0, 255, 0, 128]);
                let frame = decode(&bytes, 1, Some((3, 6)), &[]).unwrap();
                assert_eq!((frame.width, frame.height, frame.rgba.len()), (3, 6, 72));
                assert!(matches!(
                    validate_embedded_png(&bytes),
                    Err(Error::Unsupported)
                ));
            }
        }
    }

    #[test]
    fn png_exif_bad_crc_and_invalid_orientation_are_rejected() {
        use std::borrow::Cow;
        let exif = png_exif::tests::exif(9, true);
        let mut bytes = Vec::new();
        let mut info = png::Info::with_size(1, 1);
        info.color_type = png::ColorType::Rgba;
        info.bit_depth = png::BitDepth::Eight;
        info.exif_metadata = Some(Cow::Borrowed(&exif));
        {
            let mut writer = png::Encoder::with_info(&mut bytes, info)
                .unwrap()
                .write_header()
                .unwrap();
            writer.write_image_data(&[1, 2, 3, 255]).unwrap();
            writer.finish().unwrap();
        }
        assert!(matches!(
            decode(&bytes, 1, None, &[]),
            Err(Error::InvalidImage)
        ));
        let at = bytes.windows(4).position(|p| p == b"eXIf").unwrap();
        bytes[at + 4 + 18] = 1; // Valid orientation but deliberately stale chunk CRC.
        assert!(decode(&bytes, 1, None, &[]).is_err());
    }

    #[test]
    fn png_scaling_preserves_color_and_transparency() {
        let mut bytes = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut bytes, 1, 1);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            let mut writer = encoder.write_header().unwrap();
            writer.write_image_data(&[255, 0, 0, 128]).unwrap();
        }
        let frame = decode(&bytes, 1, Some((4, 3)), &[]).unwrap();
        assert_eq!((frame.width, frame.height, frame.rgba.len()), (4, 3, 48));
        assert!(frame.rgba.chunks_exact(4).all(|p| p == [255, 0, 0, 128]));
        assert!(matches!(
            decode(&bytes, 1, Some((8192, 8192)), &[]),
            Err(Error::OutputLimit)
        ));
    }

    #[test]
    fn svg_scaling_preserves_straight_alpha() {
        let svg = br#"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><rect width="2" height="2" fill="red" opacity="0.5"/></svg>"#;
        let frame = decode(svg, 2, Some((4, 4)), &[]).unwrap();
        assert_eq!((frame.width, frame.height, frame.rgba.len()), (4, 4, 64));
        assert!(frame.rgba.chunks_exact(4).all(|p| p == [255, 0, 0, 128]));
    }

    #[test]
    fn svg_resources_entities_and_missing_fonts_fail_closed() {
        for reference in [
            "file:///private/input",
            "https://example.invalid/image.png",
            "relative.png",
        ] {
            let svg = format!(
                r#"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><image href="{reference}" width="2" height="2"/></svg>"#
            );
            assert!(matches!(
                decode(svg.as_bytes(), 2, None, &[]),
                Err(Error::ExternalResource)
            ));
        }
        let entity = br#"<!DOCTYPE svg [<!ENTITY e SYSTEM "file:///private/input">]><svg xmlns="http://www.w3.org/2000/svg" width="2" height="2">&e;</svg>"#;
        assert!(matches!(
            decode(entity, 2, None, &[]),
            Err(Error::InvalidImage)
        ));
        let text = br#"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><text>abc</text></svg>"#;
        assert!(matches!(
            decode(text, 2, None, &[]),
            Err(Error::MissingFont)
        ));
    }

    #[test]
    fn embedded_png_limit_is_not_cacheable_as_unsupported() {
        use base64::Engine;
        let mut bytes = Vec::new();
        let mut writer = png::Encoder::new(&mut bytes, MAX_DIMENSION + 1, 1)
            .write_header()
            .unwrap();
        writer
            .write_image_data(&vec![0; MAX_DIMENSION as usize + 1])
            .unwrap();
        writer.finish().unwrap();
        let data = base64::engine::general_purpose::STANDARD.encode(bytes);
        let embedded = |mime: &str| {
            let svg = format!(
                r#"<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"><image href="data:{mime};base64,{data}" width="1" height="1"/></svg>"#
            );
            decode(svg.as_bytes(), 2, None, &[])
        };
        assert!(matches!(embedded("image/png"), Err(Error::OutputLimit)));
        assert!(matches!(embedded("image/jpeg"), Err(Error::Unsupported)));
    }

    #[test]
    fn svg_xinclude_preserves_palette_viewport_definitions_and_opacity() {
        use base64::Engine;
        // The outer stylesheet must act on the included XML, not on a separately
        // rasterized image. Inline style loses to !important; local IDs survive.
        let inner = r##"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1" viewBox="0 0 2 1"><defs><path id="shape" d="M0 0h1v1H0z"/></defs><use href="#shape" style="fill:blue"/><rect class="success" x="1" width="1" height="1"/></svg>"##;
        let data = base64::engine::general_purpose::STANDARD.encode(inner);
        let svg = format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" xmlns:include="http://www.w3.org/2001/XInclude" width="2" height="1"><style>rect,use {{fill:red !important}} .success {{fill:lime !important}}</style><g opacity="0.5"><include:include href="data:text/xml;base64,{data}"/></g></svg>"##
        );
        let frame = decode(svg.as_bytes(), 2, Some((4, 2)), &[]).unwrap();
        assert_eq!((frame.width, frame.height), (4, 2));
        assert_eq!(
            frame.rgba,
            [255, 0, 0, 128, 255, 0, 0, 128, 0, 255, 0, 128, 0, 255, 0, 128].repeat(2)
        );
    }

    #[test]
    fn svg_important_keeps_specificity_source_order_and_inline_precedence() {
        let svg = br##"<svg xmlns="http://www.w3.org/2000/svg" width="3" height="1"><style>.a {fill:red !important} .a {fill:lime !important} #b {fill:blue !important} rect {fill:red !important}</style><rect class="a" width="1" height="1"/><rect id="b" x="1" width="1" height="1"/><rect class="a" x="2" width="1" height="1" style="fill:blue !important"/></svg>"##;
        let frame = decode(svg, 2, None, &[]).unwrap();
        assert_eq!(frame.rgba, [0, 255, 0, 255, 0, 0, 255, 255, 0, 0, 255, 255]);
    }

    #[test]
    fn output_limits_reject_bombs_before_rendering() {
        let svg = br#"<svg xmlns="http://www.w3.org/2000/svg" width="8192" height="8192"/>"#;
        assert!(matches!(decode(svg, 2, None, &[]), Err(Error::OutputLimit)));
        assert!(matches!(
            decode(svg, 2, Some((0, 1)), &[]),
            Err(Error::OutputLimit)
        ));
        assert!(matches!(
            decode(&[0], 99, None, &[]),
            Err(Error::Unsupported)
        ));
    }
}
