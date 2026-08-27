#!/usr/bin/env python3
"""Generate the initial small, editable test-case sources with stdlib only."""

from __future__ import annotations

import binascii
import struct
import zlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo


REPO_ROOT = Path(__file__).resolve().parents[1]
OUTPUT = REPO_ROOT / "test-cases-source"
ZIP_TIME = (2026, 1, 1, 0, 0, 0)


def write_text(relative: str, content: str) -> None:
    target = OUTPUT / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8", newline="\n")


def zip_entry(archive: ZipFile, name: str, content: str, compression: int) -> None:
    info = ZipInfo(name, ZIP_TIME)
    info.compress_type = compression
    info.external_attr = 0o100644 << 16
    archive.writestr(info, content.encode("utf-8"))


def write_odf(relative: str, mime: str, body: str) -> None:
    target = OUTPUT / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    manifest = f'''<?xml version="1.0" encoding="UTF-8"?>
<manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0" manifest:version="1.3">
  <manifest:file-entry manifest:full-path="/" manifest:media-type="{mime}" manifest:version="1.3"/>
  <manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>
</manifest:manifest>
'''
    content = f'''<?xml version="1.0" encoding="UTF-8"?>
<office:document-content
 xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
 xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
 xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
 xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
 xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0"
 xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"
 office:version="1.3">
 <office:body>{body}</office:body>
</office:document-content>
'''
    with ZipFile(target, "w") as archive:
        zip_entry(archive, "mimetype", mime, ZIP_STORED)
        zip_entry(archive, "META-INF/manifest.xml", manifest, ZIP_DEFLATED)
        zip_entry(archive, "content.xml", content, ZIP_DEFLATED)


def pdf_object(number: int, content: bytes) -> bytes:
    return f"{number} 0 obj\n".encode() + content + b"\nendobj\n"


def write_pdf(relative: str) -> None:
    stream = b"BT /F1 24 Tf 72 760 Td (SpatialStudio PDF fixture) Tj 0 -40 Td /F1 14 Tf (Page 1 - text and layout smoke) Tj ET"
    objects = [
        pdf_object(1, b"<< /Type /Catalog /Pages 2 0 R >>"),
        pdf_object(2, b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>"),
        pdf_object(3, b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>"),
        pdf_object(4, b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"),
        pdf_object(5, f"<< /Length {len(stream)} >>\nstream\n".encode() + stream + b"\nendstream"),
    ]
    data = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for item in objects:
        offsets.append(len(data))
        data.extend(item)
    xref = len(data)
    data.extend(f"xref\n0 {len(objects) + 1}\n".encode())
    data.extend(b"0000000000 65535 f \n")
    for offset in offsets[1:]:
        data.extend(f"{offset:010d} 00000 n \n".encode())
    data.extend(
        f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    )
    target = OUTPUT / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)


def png_chunk(kind: bytes, content: bytes) -> bytes:
    return struct.pack(">I", len(content)) + kind + content + struct.pack(">I", binascii.crc32(kind + content) & 0xFFFFFFFF)


def write_png(relative: str, width: int = 320, height: int = 180) -> None:
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for x in range(width):
            checker = ((x // 32) + (y // 30)) % 2
            rows.extend(((x * 255) // (width - 1), (y * 255) // (height - 1), 220 if checker else 45))
    png = bytearray(b"\x89PNG\r\n\x1a\n")
    png.extend(png_chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)))
    png.extend(png_chunk(b"IDAT", zlib.compress(bytes(rows), 9)))
    png.extend(png_chunk(b"IEND", b""))
    target = OUTPUT / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(png)


def main() -> None:
    write_text(
        "text/utf8-sample.txt",
        "SpatialStudio UTF-8 文本测试\n第二行包含中文、English、数字 12345。\n用于打开、选择、复制和保存测试。\n",
    )
    write_odf(
        "documents/writer-sample.odt",
        "application/vnd.oasis.opendocument.text",
        "<office:text><text:h text:outline-level=\"1\">SpatialStudio Writer 样本</text:h><text:p>用于中文编辑、保存和重新打开测试。</text:p></office:text>",
    )
    write_odf(
        "spreadsheets/calc-sample.ods",
        "application/vnd.oasis.opendocument.spreadsheet",
        "<office:spreadsheet><table:table table:name=\"Metrics\"><table:table-row><table:table-cell office:value-type=\"string\"><text:p>项目</text:p></table:table-cell><table:table-cell office:value-type=\"string\"><text:p>数值</text:p></table:table-cell></table:table-row><table:table-row><table:table-cell office:value-type=\"string\"><text:p>窗口数</text:p></table:table-cell><table:table-cell office:value-type=\"float\" office:value=\"3\"><text:p>3</text:p></table:table-cell></table:table-row></table:table></office:spreadsheet>",
    )
    write_odf(
        "presentations/impress-sample.odp",
        "application/vnd.oasis.opendocument.presentation",
        "<office:presentation><draw:page draw:name=\"page1\"><draw:frame presentation:class=\"title\" svg:x=\"2cm\" svg:y=\"2cm\" svg:width=\"20cm\" svg:height=\"3cm\"><draw:text-box><text:p>SpatialStudio Impress 样本</text:p></draw:text-box></draw:frame><draw:frame presentation:class=\"outline\" svg:x=\"2cm\" svg:y=\"6cm\" svg:width=\"20cm\" svg:height=\"8cm\"><draw:text-box><text:p>用于演示文稿打开、编辑和保存测试</text:p></draw:text-box></draw:frame></draw:page></office:presentation>",
    )
    write_pdf("pdf/layout-sample.pdf")
    write_png("images/checker-gradient.png")
    print(f"Generated small test-case sources: {OUTPUT.relative_to(REPO_ROOT)}")


if __name__ == "__main__":
    main()
