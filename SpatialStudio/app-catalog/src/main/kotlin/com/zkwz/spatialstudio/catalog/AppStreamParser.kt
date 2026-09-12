package com.zkwz.spatialstudio.catalog

import com.ctc.wstx.stax.WstxInputFactory
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/**
 * Bounded StAX parser for gzip AppStream catalog XML. DTD and external entities
 * are disabled. Limits abort the parse and return an empty result plus error.
 */
object AppStreamParser {
    const val MAX_COMPONENTS = 50_000
    const val MAX_DESCRIPTION_BYTES = 64 * 1024
    const val MAX_DEPTH = 32
    const val MAX_DECODED_BYTES = 256L * 1024 * 1024

    private const val XML_NS = "http://www.w3.org/XML/1998/namespace"
    private const val TYPE_DESKTOP = "desktop-application"
    private val DESCRIPTION_TAGS = setOf("p", "ul", "ol", "li", "em", "code")
    private val SKIP_SUBTREE_TAGS = setOf("script", "style")

    fun parseDirectory(
        dir: File,
        maxComponents: Int = MAX_COMPONENTS,
        maxDescriptionBytes: Int = MAX_DESCRIPTION_BYTES,
        maxDepth: Int = MAX_DEPTH,
        maxDecodedBytes: Long = MAX_DECODED_BYTES,
    ): AppStreamParseResult {
        if (!dir.isDirectory) {
            return AppStreamParseResult(emptyList(), "catalog unavailable")
        }
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".xml.gz") }
            ?.sortedBy { it.name }
            .orEmpty()
        if (files.isEmpty()) {
            return AppStreamParseResult(emptyList(), "catalog unavailable")
        }
        val out = ArrayList<StoreComponent>()
        val seen = HashSet<String>()
        var remaining = maxDecodedBytes
        for (file in files) {
            val parsed = parseGzipFile(
                file,
                maxComponents = maxComponents,
                maxDescriptionBytes = maxDescriptionBytes,
                maxDepth = maxDepth,
                maxDecodedBytes = remaining,
            )
            if (parsed.error != null) {
                return AppStreamParseResult(emptyList(), parsed.error)
            }
            remaining -= parsed.decodedBytes
            if (remaining < 0L) {
                return AppStreamParseResult(emptyList(), "decoded size limit exceeded")
            }
            for (component in parsed.components) {
                val key = identity(component)
                if (seen.add(key)) out += component
                if (out.size > maxComponents) {
                    return AppStreamParseResult(emptyList(), "component limit exceeded")
                }
            }
        }
        return AppStreamParseResult(out)
    }

    fun parseGzipFile(
        file: File,
        maxComponents: Int = MAX_COMPONENTS,
        maxDescriptionBytes: Int = MAX_DESCRIPTION_BYTES,
        maxDepth: Int = MAX_DEPTH,
        maxDecodedBytes: Long = MAX_DECODED_BYTES,
    ): AppStreamParseResult {
        if (!file.isFile) {
            return AppStreamParseResult(emptyList(), "catalog unavailable")
        }
        return try {
            file.inputStream().use { raw ->
                GZIPInputStream(raw).use { gzip ->
                    CountingInputStream(gzip, maxDecodedBytes).use { counted ->
                        val reader = xmlFactory().createXMLStreamReader(counted)
                        try {
                            parseDocument(reader, maxComponents, maxDescriptionBytes, maxDepth)
                                .copy(decodedBytes = counted.count)
                        } finally {
                            reader.close()
                        }
                    }
                }
            }
        } catch (e: LimitExceededException) {
            AppStreamParseResult(emptyList(), e.message)
        } catch (e: XMLStreamException) {
            val cause = e.cause
            if (cause is LimitExceededException) {
                AppStreamParseResult(emptyList(), cause.message)
            } else {
                AppStreamParseResult(emptyList(), e.message ?: "xml parse failed")
            }
        } catch (e: IOException) {
            AppStreamParseResult(emptyList(), e.message ?: "gzip parse failed")
        } catch (e: Throwable) {
            AppStreamParseResult(emptyList(), e.message ?: e.javaClass.simpleName)
        }
    }

    private fun parseDocument(
        reader: XMLStreamReader,
        maxComponents: Int,
        maxDescriptionBytes: Int,
        maxDepth: Int,
    ): AppStreamParseResult {
        val out = ArrayList<StoreComponent>()
        val seen = HashSet<String>()
        var origin = ""
        var metadataVersion = ""
        var depth = 0
        var componentCount = 0
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth++
                    if (depth > maxDepth) throw LimitExceededException("nesting depth exceeded")
                    when (reader.localName) {
                        "components" -> {
                            origin = attr(reader, "origin").orEmpty()
                            metadataVersion = attr(reader, "version").orEmpty()
                        }
                        "component" -> {
                            componentCount++
                            if (componentCount > maxComponents) {
                                throw LimitExceededException("component limit exceeded")
                            }
                            val parsed = parseComponent(
                                reader,
                                origin,
                                metadataVersion,
                                depth,
                                maxDepth,
                                maxDescriptionBytes,
                            )
                            depth--
                            if (parsed != null) {
                                val key = identity(parsed)
                                if (seen.add(key)) out += parsed
                            }
                        }
                    }
                }
                XMLStreamConstants.END_ELEMENT -> depth--
            }
        }
        return AppStreamParseResult(out)
    }

    private fun parseComponent(
        reader: XMLStreamReader,
        origin: String,
        metadataVersion: String,
        startDepth: Int,
        maxDepth: Int,
        maxDescriptionBytes: Int,
    ): StoreComponent? {
        val type = attr(reader, "type").orEmpty()
        val merge = attr(reader, "merge")
        if (merge != null || type != TYPE_DESKTOP) {
            skipSubtree(reader, startDepth, maxDepth)
            return null
        }
        var depth = startDepth
        var componentId = ""
        val names = LinkedHashMap<String, String>()
        val summaries = LinkedHashMap<String, String>()
        val descriptions = LinkedHashMap<String, StringBuilder>()
        val categories = ArrayList<String>()
        val keywordsByLang = LinkedHashMap<String, MutableList<String>>()
        val iconRefs = ArrayList<IconRef>()
        val packageNames = LinkedHashSet<String>()
        val launchableDesktopIds = LinkedHashSet<String>()
        var homepage: String? = null
        var license: String? = null
        var inCategories = false
        var currentKeywordLang: String? = null
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth++
                    if (depth > maxDepth) throw LimitExceededException("nesting depth exceeded")
                    val name = reader.localName
                    val lang = xmlLang(reader)
                    when {
                        name == "id" && depth == startDepth + 1 -> {
                            componentId = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                        }
                        name == "name" && depth == startDepth + 1 -> {
                            putIfAbsent(names, lang, readSimpleText(reader, depth, maxDepth).trim())
                            depth--
                        }
                        name == "summary" && depth == startDepth + 1 -> {
                            putIfAbsent(summaries, lang, readSimpleText(reader, depth, maxDepth).trim())
                            depth--
                        }
                        name == "description" && depth == startDepth + 1 -> {
                            readDescription(reader, depth, maxDepth, maxDescriptionBytes, descriptions)
                            depth--
                        }
                        name == "pkgname" && depth == startDepth + 1 -> {
                            val pkg = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (pkg.isNotEmpty()) packageNames += pkg
                        }
                        name == "launchable" && depth == startDepth + 1 -> {
                            val launchType = attr(reader, "type")
                            val value = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (launchType == "desktop-id" && value.isNotEmpty()) {
                                launchableDesktopIds += value
                            }
                        }
                        name == "icon" && depth == startDepth + 1 -> {
                            val kind = iconKind(attr(reader, "type"))
                            val width = attr(reader, "width")?.toIntOrNull() ?: 0
                            val height = attr(reader, "height")?.toIntOrNull() ?: 0
                            val fileName = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (kind != null && fileName.isNotEmpty()) {
                                iconRefs += IconRef(
                                    kind = kind,
                                    origin = if (kind == IconKind.CACHED) origin else "",
                                    fileName = fileName,
                                    width = width,
                                    height = height,
                                )
                            }
                        }
                        name == "url" && depth == startDepth + 1 -> {
                            val urlType = attr(reader, "type")
                            val value = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (urlType == "homepage" && homepage == null && value.isNotEmpty()) {
                                homepage = value
                            }
                        }
                        name == "project_license" && depth == startDepth + 1 -> {
                            val value = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (value.isNotEmpty()) license = value
                        }
                        name == "categories" && depth == startDepth + 1 -> inCategories = true
                        name == "category" && inCategories -> {
                            val value = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (value.isNotEmpty()) categories += value
                        }
                        name == "keywords" && depth == startDepth + 1 -> currentKeywordLang = lang
                        name == "keyword" && currentKeywordLang != null -> {
                            val value = readSimpleText(reader, depth, maxDepth).trim()
                            depth--
                            if (value.isNotEmpty()) {
                                keywordsByLang.getOrPut(currentKeywordLang!!) { ArrayList() } += value
                            }
                        }
                        SKIP_SUBTREE_TAGS.contains(name) -> {
                            skipSubtree(reader, depth, maxDepth)
                            depth--
                        }
                    }
                }
                XMLStreamConstants.END_ELEMENT -> {
                    when (reader.localName) {
                        "categories" -> inCategories = false
                        "keywords" -> currentKeywordLang = null
                        "component" -> {
                            if (componentId.isEmpty()) return null
                            return StoreComponent(
                                componentId = componentId,
                                origin = origin,
                                metadataVersion = metadataVersion,
                                type = type,
                                names = LocalizedText(names),
                                summaries = LocalizedText(summaries),
                                descriptionHtml = LocalizedText(
                                    descriptions.mapValues { it.value.toString() },
                                ),
                                categories = categories,
                                keywordsByLang = keywordsByLang,
                                iconRefs = iconRefs,
                                packageNames = packageNames,
                                launchableDesktopIds = launchableDesktopIds,
                                homepage = homepage,
                                license = license,
                            )
                        }
                    }
                    depth--
                }
            }
        }
        return null
    }

    private fun readDescription(
        reader: XMLStreamReader,
        startDepth: Int,
        maxDepth: Int,
        maxDescriptionBytes: Int,
        out: MutableMap<String, StringBuilder>,
    ) {
        var depth = startDepth
        val descLang = xmlLang(reader)
        val allowedStack = ArrayList<Boolean>()
        val langStack = ArrayList<String>()
        val byteCounts = HashMap<String, Int>()
        fun currentLang(): String = langStack.lastOrNull() ?: descLang
        fun canEmit(): Boolean = allowedStack.isEmpty() || allowedStack.last()
        fun builder(lang: String): StringBuilder = out.getOrPut(lang) { StringBuilder() }
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth++
                    if (depth > maxDepth) throw LimitExceededException("nesting depth exceeded")
                    val tag = reader.localName.lowercase(Locale.ROOT)
                    val lang = xmlLang(reader).ifEmpty { currentLang() }
                    when {
                        tag in SKIP_SUBTREE_TAGS -> {
                            skipSubtree(reader, depth, maxDepth)
                            depth--
                        }
                        tag in DESCRIPTION_TAGS -> {
                            allowedStack += true
                            langStack += lang
                            appendDesc(builder(lang), lang, "<$tag>", maxDescriptionBytes, byteCounts)
                        }
                        else -> {
                            allowedStack += false
                            langStack += currentLang()
                        }
                    }
                }
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                    if (canEmit() && !reader.isWhiteSpace) {
                        val lang = currentLang()
                        appendDesc(
                            builder(lang),
                            lang,
                            escape(collapseWs(reader.text)),
                            maxDescriptionBytes,
                            byteCounts,
                        )
                    }
                }
                XMLStreamConstants.END_ELEMENT -> {
                    val tag = reader.localName.lowercase(Locale.ROOT)
                    if (tag == "description") {
                        return
                    }
                    if (tag in DESCRIPTION_TAGS && canEmit()) {
                        val lang = currentLang()
                        appendDesc(builder(lang), lang, "</$tag>", maxDescriptionBytes, byteCounts)
                    }
                    if (allowedStack.isNotEmpty()) allowedStack.removeAt(allowedStack.lastIndex)
                    if (langStack.isNotEmpty()) langStack.removeAt(langStack.lastIndex)
                    depth--
                }
            }
        }
    }

    private fun readSimpleText(reader: XMLStreamReader, startDepth: Int, maxDepth: Int): String {
        val sb = StringBuilder()
        var depth = startDepth
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth++
                    if (depth > maxDepth) throw LimitExceededException("nesting depth exceeded")
                }
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> sb.append(reader.text)
                XMLStreamConstants.END_ELEMENT -> {
                    depth--
                    if (depth < startDepth) return sb.toString()
                }
            }
        }
        return sb.toString()
    }

    private fun skipSubtree(reader: XMLStreamReader, startDepth: Int, maxDepth: Int) {
        var depth = startDepth
        while (reader.hasNext() && depth >= startDepth) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    depth++
                    if (depth > maxDepth) throw LimitExceededException("nesting depth exceeded")
                }
                XMLStreamConstants.END_ELEMENT -> depth--
            }
        }
    }

    private fun xmlFactory(): XMLInputFactory {
        val factory = WstxInputFactory()
        fun set(key: String, value: Any) {
            try {
                factory.setProperty(key, value)
            } catch (_: IllegalArgumentException) {
            }
        }
        set(XMLInputFactory.SUPPORT_DTD, false)
        set(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        set(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false)
        return factory
    }

    private fun xmlLang(reader: XMLStreamReader): String {
        val ns = reader.getAttributeValue(XML_NS, "lang")
        if (ns != null) return ns
        for (i in 0 until reader.attributeCount) {
            if (reader.getAttributeLocalName(i) == "lang" &&
                (reader.getAttributePrefix(i) == "xml" || reader.getAttributeNamespace(i) == XML_NS)
            ) {
                return reader.getAttributeValue(i)
            }
        }
        return ""
    }

    private fun attr(reader: XMLStreamReader, name: String): String? {
        for (i in 0 until reader.attributeCount) {
            if (reader.getAttributeLocalName(i) == name) {
                return reader.getAttributeValue(i)
            }
        }
        return null
    }

    private fun iconKind(type: String?): IconKind? = when (type?.lowercase(Locale.ROOT)) {
        "cached", null, "" -> IconKind.CACHED
        "stock" -> IconKind.STOCK
        "local" -> IconKind.LOCAL
        else -> null
    }

    private fun putIfAbsent(map: MutableMap<String, String>, lang: String, value: String) {
        if (value.isEmpty()) return
        map.putIfAbsent(lang, value)
    }

    private fun appendDesc(
        out: StringBuilder,
        lang: String,
        chunk: String,
        maxDescriptionBytes: Int,
        byteCounts: MutableMap<String, Int>,
    ) {
        val n = chunk.toByteArray(Charsets.UTF_8).size
        val next = (byteCounts[lang] ?: 0) + n
        if (next > maxDescriptionBytes) throw LimitExceededException("description limit exceeded")
        byteCounts[lang] = next
        out.append(chunk)
    }

    private fun collapseWs(text: String): String = text.replace(Regex("\\s+"), " ")

    private fun escape(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(c)
            }
        }
    }

    internal fun identity(component: StoreComponent): String =
        component.componentId + '\u0000' + component.packageNames.sorted().joinToString("\u0000")
}

internal class LimitExceededException(message: String) : RuntimeException(message)

internal class CountingInputStream(
    inner: InputStream,
    private val limit: Long,
) : FilterInputStream(inner) {
    var count: Long = 0L
        private set

    override fun read(): Int {
        val n = super.read()
        if (n >= 0) add(1)
        return n
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) add(n.toLong())
        return n
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0) add(skipped)
        return skipped
    }

    private fun add(n: Long) {
        count += n
        if (count > limit) throw LimitExceededException("decoded size limit exceeded")
    }
}
