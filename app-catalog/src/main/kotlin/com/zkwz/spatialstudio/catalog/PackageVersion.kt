package com.zkwz.spatialstudio.catalog

/** Arch package ordering for update hints only. Release matters only if both sides supply it. */
internal fun comparePackageVersions(left: String, right: String): Int {
    val epoch = compareDigits(left.substringBefore(':', "0"), right.substringBefore(':', "0"))
    if (epoch != 0) return epoch
    val a = left.substringAfter(':')
    val b = right.substringAfter(':')
    val upstream = compareSegments(a.substringBeforeLast('-'), b.substringBeforeLast('-'))
    if (upstream != 0 || '-' !in a || '-' !in b) return upstream
    return compareSegments(a.substringAfterLast('-'), b.substringAfterLast('-'))
}

private fun compareDigits(a: String, b: String): Int {
    val x = a.trimStart('0')
    val y = b.trimStart('0')
    return x.length.compareTo(y.length).takeIf { it != 0 } ?: x.compareTo(y)
}

private val segment = Regex("[0-9]+|[a-zA-Z]+")

private fun compareSegments(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val x = segment.find(a, i)
        val y = segment.find(b, j)
        if (x == null || y == null) {
            i = x?.range?.first ?: a.length
            j = y?.range?.first ?: b.length
            break
        }
        val separators = (x.range.first - i).compareTo(y.range.first - j)
        if (separators != 0) return separators
        val numeric = x.value.first().isDigit()
        val otherNumeric = y.value.first().isDigit()
        val order = when {
            numeric != otherNumeric -> numeric.compareTo(otherNumeric)
            numeric -> compareDigits(x.value, y.value)
            else -> x.value.compareTo(y.value)
        }
        if (order != 0) return order
        i = x.range.last + 1
        j = y.range.last + 1
    }
    // An attached alphabetic suffix is a prerelease (1.0rc < 1.0 < 1.0.1).
    return when {
        i == a.length && j == b.length -> 0
        i == a.length -> if (b[j].isLetter()) 1 else -1
        else -> if (a[i].isLetter()) -1 else 1
    }
}
