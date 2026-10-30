package com.zkwz.spatialstudio.files

import java.util.Locale

/** Recognized suffixes only: hidden filenames and unknown types never become invented badges. */
object CommonFileTypes {
    private val extensions = """
        txt text md markdown mdx rst rtf rtfd pdf ps eps xps oxps tex latex bib csv tsv
        doc docx docm dot dotx dotm xls xlsx xlsm xlsb xlt xltx ppt pptx pptm pps ppsx pot potx
        odt ott ods ots odp otp odg odf wps wpt et dps pages numbers keynote
        epub mobi azw azw3 fb2 djvu djv cbr cbz ris enw
        jpg jpeg jpe png apng gif webp bmp dib tif tiff svg svgz ico icns cur ani avif heif heic
        jxl jp2 j2k jpf jpx psd psb xcf kra ora ai raw dng nef arw cr2 cr3 raf orf rw2 pef srw
        hdr exr dds tga pcx pnm ppm pgm pbm pam xpm xbm jxr ase aseprite
        mp3 flac wav wave aac m4a m4b ogg oga opus wma aif aiff ape alac amr ac3 dts mid midi kar dsf dff
        mp4 mkv mov avi webm m4v mpg mpeg m2v m2ts mts ts vob flv wmv ogv f4v 3gp 3g2 rm rmvb asf h264 h265 hevc av1
        srt ass ssa vtt sub idx sup lrc m3u m3u8 pls xspf cue nfo
        zip zipx 7z rar tar gz gzip bz bz2 xz zst zstd lz lz4 lzma lzo br tgz tbz tbz2 txz tzst cab arj cpio ar sit sitx
        apk apks xapk aab dex odex oat art jar war ear aar jmod jimage class
        exe dll msi msix appx appxbundle msp com scr bat cmd ps1 sh bash zsh fish csh ksh nu
        deb rpm pkg pacnew pacsave appimage dmg iso img toast whl egg gem vsix crx xpi snap flatpak flatpakref
        c h cc hh cpp hpp cxx hxx inl inc m mm cs csx fs fsx vb java kt kts kotlin scala sc groovy gradle
        py pyw pyc pyo pyi pyx pxd ipynb rb rake gemspec pl pm r rmd jl lua luau go mod sum rs rlib rmeta
        js jsx ts tsx mjs cjs mts cts vue svelte astro html htm xhtml css scss sass less styl
        php phtml swift dart ex exs erl hrl hs lhs ml mli clj cljs cljc edn el lisp cl scm rkt nim zig nix
        asm s v sv vhd vhdl qml ui qrc sql graphql gql proto capnp fbs thrift hlsl glsl vert frag geom comp metal wgsl
        json json5 jsonc jsonl ndjson yaml yml toml xml xsl xslt xsd dtd plist ini cfg conf config properties prefs env
        lock log out err bak backup old tmp temp cache pid patch diff rej orig manifest map cmake mk make pro pri iml sln csproj vcxproj
        desktop service socket timer target mount desktop-entry rc reg inf url webloc lnk
        o obj a lib so dylib pdb debug dSYM wasm bin dat pak pck res resources resource assets asset bundle
        ttf otf ttc otc woff woff2 eot bdf pcf sfd fon
        blend blend1 fbx glb gltf usd usda usdc usdz stl ply 3mf dae abc step stp iges igs dxf dwg skp 3ds max ma mb c4d
        ktx ktx2 basis tex sdf urdf sdfx unity unitypackage prefab uasset umap godot tres tscn rpa rpy vpk wad sav save
        db sqlite sqlite3 db3 mdb accdb dbf parquet arrow feather orc h5 hdf hdf5 nc mat npy npz npz pt pth ckpt onnx tflite pb pkl pickle safetensors
        pem crt cer der key p12 pfx p7b p7c pub asc sig gpg pgp kdbx ovpn ovf ova vmdk qcow qcow2 vdi vhd vhdx vbox vmx
        torrent ics ical vcf gpx kml kmz geojson topojson shp shx prj osm pbf
    """.trimIndent().split(Regex("\\s+")).map { it.lowercase(Locale.ROOT) }.toSet()
    private val compounds = setOf("tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz4", "tar.lz", "tar.lzma", "d.ts", "d.mts", "d.cts")

    fun label(name: String): String? {
        val normalized = name.lowercase(Locale.ROOT)
        compounds.firstOrNull { normalized.length > it.length + 1 && normalized.endsWith(".$it") }?.let { return it.uppercase(Locale.ROOT) }
        val dot = normalized.lastIndexOf('.')
        if (dot <= 0 || dot == normalized.lastIndex) return null
        val suffix = normalized.substring(dot + 1)
        return suffix.takeIf { it in extensions }?.uppercase(Locale.ROOT)
    }
}
