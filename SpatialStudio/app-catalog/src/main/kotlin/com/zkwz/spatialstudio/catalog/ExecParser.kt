package com.zkwz.spatialstudio.catalog

import com.zkwz.spatialstudio.runtime.api.ErrorCode

/**
 * Desktop Entry 1.5 Exec tokenizer. Turns a single Exec string into argv.
 * Never invokes a shell. Rejects pipes, redirects, unquoted metacharacters,
 * `sh -c`, and overlong input.
 */
object ExecParser {
    const val MAX_EXEC_CHARS = 4096
    const val MAX_ARGC = 64

    private val UNQUOTED_META = Regex("""[|&;<>$`\n\r]""")

    fun parse(exec: String): Result<List<String>> {
        if (exec.length > MAX_EXEC_CHARS) {
            return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "exec too long"))
        }
        val trimmed = exec.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "empty exec"))
        }
        val tokens = tokenize(trimmed) ?: return Result.failure(
            CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "unbalanced quotes or metacharacters"),
        )
        return arguments(tokens)
    }

    /** OTA already carries token boundaries. Reuse desktop execution semantics without shell parsing. */
    fun arguments(tokens: List<String>): Result<List<String>> {
        if (tokens.isEmpty() || tokens.size > MAX_ARGC) {
            return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "argc"))
        }
        val expanded = tokens.mapNotNull { expandFieldCodes(it) }
        if (expanded.isEmpty()) {
            return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "empty after field codes"))
        }
        val program = expanded[0]
        if (program.contains('/') && (program.contains("..") || program.startsWith("/data"))) {
            return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "path traversal"))
        }
        val base = program.substringAfterLast('/')
        if (base == "sh" || base == "bash" || base == "dash") {
            if (expanded.drop(1).any { it == "-c" || it == "-lc" }) {
                return Result.failure(CatalogException(ErrorCode.CATALOG_EXEC_REJECTED, "sh -c forbidden"))
            }
        }
        return Result.success(expanded)
    }

    /** Wrap a Terminal=true argv as `foot -- cmd args`. */
    fun wrapTerminal(argv: List<String>): List<String> =
        listOf("/usr/bin/foot", "--") + argv

    private fun expandFieldCodes(token: String): String? {
        if (token == "%%") return "%"
        if (token.length == 2 && token[0] == '%') {
            return when (token[1]) {
                'f', 'F', 'u', 'U', 'd', 'D', 'n', 'N', 'v', 'm' -> null
                'i', 'c', 'k' -> null
                '%' -> "%"
                else -> token
            }
        }
        return token.replace("%%", "%")
    }

    private fun tokenize(s: String): List<String>? {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        var i = 0
        var quote: Char? = null
        while (i < s.length) {
            val c = s[i]
            when {
                quote == '"' -> {
                    if (c == '"') quote = null
                    else if (c == '\\' && i + 1 < s.length) {
                        buf.append(s[i + 1]); i++
                    } else buf.append(c)
                }
                quote == '\'' -> {
                    if (c == '\'') quote = null else buf.append(c)
                }
                c == '"' || c == '\'' -> quote = c
                c.isWhitespace() -> {
                    if (buf.isNotEmpty()) {
                        out.add(buf.toString())
                        buf.setLength(0)
                    }
                }
                else -> {
                    if (UNQUOTED_META.containsMatchIn(c.toString())) return null
                    buf.append(c)
                }
            }
            i++
        }
        if (quote != null) return null
        if (buf.isNotEmpty()) out.add(buf.toString())
        return out
    }
}

class CatalogException(val errorCode: ErrorCode, message: String) : Exception(message)
