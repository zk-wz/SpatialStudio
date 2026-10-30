package com.zkwz.spatialstudio.files

import org.junit.Assert.*
import org.junit.Test

class CommonFileTypesTest {
    @Test fun commonDocumentMediaCodeArchiveAndSpatialTypesUseTheirActualSuffix() {
        for (suffix in listOf("pdf","docx","xlsx","txt","md","avif","heic","png","mp4","mkv","flac","srt","rs","kt","tsx","jsonl","yaml","zip","zst","apk","glb","usdz","blend","step","onnx","sqlite3","woff2"))
            assertEquals(suffix.uppercase(),CommonFileTypes.label("example.$suffix"))
        assertEquals("JPEG",CommonFileTypes.label("Photo.JpEg"))
        assertEquals("TAR.GZ",CommonFileTypes.label("archive.tar.gz"))
        assertEquals("D.TS",CommonFileTypes.label("types.d.ts"))
    }
    @Test fun hiddenNamesMissingSuffixesAndUnknownSuffixesStayBlank() {
        for (name in listOf(".viminfo",".bash_history",".bashrc","README","Makefile","name.","sample.unrecognized","notes.txt~",""))
            assertNull(name,CommonFileTypes.label(name))
    }
    @Test fun longerRecognizedSuffixesAreNeverTruncatedToFourLetters() {
        assertEquals("PROPERTIES",CommonFileTypes.label("app.properties"))
        assertEquals("SAFETENSORS",CommonFileTypes.label("model.safetensors"))
        assertEquals("JSON",CommonFileTypes.label(".config.json"))
    }
}
