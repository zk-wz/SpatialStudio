package com.zkwz.spatialstudio.rootfs

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.LocalDate

/** Canonical YYMMDD[-N] version, shared by patch identity and environment state. */
class EnvironmentVersion private constructor(
    val value: String,
    private val date: LocalDate,
    private val sequence: BigInteger,
) : Comparable<EnvironmentVersion> {
    override fun compareTo(other: EnvironmentVersion): Int =
        date.compareTo(other.date).takeIf { it != 0 } ?: sequence.compareTo(other.sequence)

    override fun toString(): String = value
    override fun equals(other: Any?): Boolean = other is EnvironmentVersion && value == other.value
    override fun hashCode(): Int = value.hashCode()

    fun versionFileBytes(): ByteArray = "$CHINESE_NOTICE\n$ENGLISH_NOTICE\n$value\n".toByteArray(Charsets.UTF_8)

    companion object {
        const val CHINESE_NOTICE = "请不要删除或修改本文件，否则将影响系统升级"
        const val ENGLISH_NOTICE = "Please do not delete or modify this file, otherwise system upgrades will be affected."
        private val format = Regex("[0-9]{6}(?:-[1-9][0-9]*)?")

        fun parse(value: String): EnvironmentVersion {
            require(value.matches(format)) { "Invalid environment version" }
            val day = value.substringBefore('-')
            val date = LocalDate.of(2000 + day.take(2).toInt(), day.substring(2, 4).toInt(), day.takeLast(2).toInt())
            return EnvironmentVersion(value, date, value.substringAfter('-', "0").toBigInteger())
        }

        /** Format validation only; callers additionally verify file type, supported version and Host state. */
        fun parseVersionFile(bytes: ByteArray): EnvironmentVersion? {
            if (bytes.size > 512) return null
            return try {
                val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                val lines = text.split('\n')
                if (lines.size != 4 || lines[0] != CHINESE_NOTICE || lines[1] != ENGLISH_NOTICE || lines[3].isNotEmpty()) null
                else parse(lines[2])
            } catch (_: Exception) { null }
        }
    }
}
