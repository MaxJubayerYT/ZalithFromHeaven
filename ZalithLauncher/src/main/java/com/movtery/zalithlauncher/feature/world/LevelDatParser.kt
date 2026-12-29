package com.movtery.zalithlauncher.feature.world

import java.io.BufferedInputStream
import java.io.DataInput
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.GZIPInputStream

/** Subset of fields parsed from a world's gzipped `level.dat` NBT. */
data class WorldInfo(
    val levelName: String?,
    val gameType: Int?,
    val lastPlayed: Long?,
    val dataVersion: Int?
)

/**
 * Minimal read-only NBT parser for `level.dat`: drills into the root
 * compound's `Data` compound and extracts LevelName / GameType /
 * LastPlayed / DataVersion, skipping everything else. Returns null for
 * missing/corrupt files instead of throwing.
 */
object LevelDatParser {

    fun parse(levelDat: File): WorldInfo? {
        if (!levelDat.exists() || !levelDat.isFile) return null
        return runCatching {
            GZIPInputStream(BufferedInputStream(FileInputStream(levelDat))).use { gz ->
                DataInputStream(gz).use { input -> parseRoot(input) }
            }
        }.getOrNull()
    }

    private fun parseRoot(input: DataInput): WorldInfo? {
        val rootType = input.readUnsignedByte()
        if (rootType != TAG_COMPOUND) return null
        input.readUTF() // root compound name (empty for level.dat)
        var info = WorldInfo(null, null, null, null)
        while (true) {
            val tagType = input.readUnsignedByte()
            if (tagType == TAG_END) break
            val name = input.readUTF()
            if (tagType == TAG_COMPOUND && name == "Data") {
                info = parseDataCompound(input)
            } else {
                skipValue(input, tagType)
            }
        }
        return info
    }

    private fun parseDataCompound(input: DataInput): WorldInfo {
        var levelName: String? = null
        var gameType: Int? = null
        var lastPlayed: Long? = null
        var dataVersion: Int? = null
        while (true) {
            val tagType = input.readUnsignedByte()
            if (tagType == TAG_END) break
            val name = input.readUTF()
            when {
                name == "LevelName" && tagType == TAG_STRING -> levelName = input.readUTF()
                name == "GameType" && tagType == TAG_INT -> gameType = input.readInt()
                name == "LastPlayed" && tagType == TAG_LONG -> lastPlayed = input.readLong()
                name == "DataVersion" && tagType == TAG_INT -> dataVersion = input.readInt()
                else -> skipValue(input, tagType)
            }
        }
        return WorldInfo(levelName, gameType, lastPlayed, dataVersion)
    }

    private fun skipValue(input: DataInput, tagType: Int) {
        when (tagType) {
            TAG_BYTE -> skipBytes(input, 1)
            TAG_SHORT -> skipBytes(input, 2)
            TAG_INT -> skipBytes(input, 4)
            TAG_LONG -> skipBytes(input, 8)
            TAG_FLOAT -> skipBytes(input, 4)
            TAG_DOUBLE -> skipBytes(input, 8)
            TAG_BYTE_ARRAY -> {
                val length = input.readInt()
                if (length > 0) skipBytes(input, length.toLong())
            }
            TAG_STRING -> input.readUTF()
            TAG_LIST -> {
                val elementType = input.readUnsignedByte()
                val length = input.readInt()
                repeat(length) { skipValue(input, elementType) }
            }
            TAG_COMPOUND -> {
                while (true) {
                    val innerType = input.readUnsignedByte()
                    if (innerType == TAG_END) break
                    input.readUTF()
                    skipValue(input, innerType)
                }
            }
            TAG_INT_ARRAY -> {
                val length = input.readInt()
                if (length > 0) skipBytes(input, length.toLong() * 4)
            }
            TAG_LONG_ARRAY -> {
                val length = input.readInt()
                if (length > 0) skipBytes(input, length.toLong() * 8)
            }
            else -> throw IllegalStateException("Unknown NBT tag type: $tagType")
        }
    }

    private fun skipBytes(input: DataInput, count: Long) {
        // Discard in chunks; never buffer the payload (level.dat can be large).
        val chunk = ByteArray(8192)
        var remaining = count
        while (remaining > 0) {
            val toRead = minOf(chunk.size.toLong(), remaining).toInt()
            val read = if (input is DataInputStream) {
                input.read(chunk, 0, toRead)
            } else {
                // DataInput has no bulk read; fall back to byte-at-a-time.
                for (i in 0 until toRead) chunk[i] = input.readByte()
                toRead
            }
            if (read < 0) throw java.io.EOFException("Unexpected end of NBT stream")
            remaining -= read
        }
    }

    private const val TAG_END = 0
    private const val TAG_BYTE = 1
    private const val TAG_SHORT = 2
    private const val TAG_INT = 3
    private const val TAG_LONG = 4
    private const val TAG_FLOAT = 5
    private const val TAG_DOUBLE = 6
    private const val TAG_BYTE_ARRAY = 7
    private const val TAG_STRING = 8
    private const val TAG_LIST = 9
    private const val TAG_COMPOUND = 10
    private const val TAG_INT_ARRAY = 11
    private const val TAG_LONG_ARRAY = 12
}
