package com.andrerinas.openheadunit.utils

/** Tells an MP3 file by what is in it rather than by its name. */
object Mp3File {

    /** How many frames in a row, each where the one before it ends, make it audio and not a chance match. */
    private const val FRAMES = 20

    // Layer III bitrates in kbit/s by index, for MPEG-1 and for MPEG-2 and 2.5. Index 0 ("free") and 15 are not used.
    private val BITRATES_1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val BITRATES_2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    private val RATES_1 = intArrayOf(44100, 48000, 32000)
    private val RATES_2 = intArrayOf(22050, 24000, 16000)
    private val RATES_25 = intArrayOf(11025, 12000, 8000)

    /** Whether [data] holds MPEG layer III audio from its start, or from the end of its ID3 tag. */
    fun isMp3(data: ByteArray): Boolean {
        var at = tagLength(data)
        var rate = 0
        repeat(FRAMES) {
            if (at < 0 || at + 4 > data.size) return false
            val first = data[at].toInt() and 0xFF
            val second = data[at + 1].toInt() and 0xFF
            val third = data[at + 2].toInt() and 0xFF
            // Eleven set bits, then the version (01 is reserved) and the layer (01 is layer III).
            if (first != 0xFF || second and 0xE0 != 0xE0) return false
            val version = (second shr 3) and 3
            if (version == 1 || (second shr 1) and 3 != 1) return false
            val bitrateIndex = third shr 4
            val rateIndex = (third shr 2) and 3
            if (bitrateIndex !in 1..14 || rateIndex == 3) return false
            val frameRate = when (version) {
                3 -> RATES_1
                2 -> RATES_2
                else -> RATES_25
            }[rateIndex]
            if (rate != 0 && frameRate != rate) return false
            rate = frameRate
            val bitrate = (if (version == 3) BITRATES_1 else BITRATES_2)[bitrateIndex]
            val bytesPerSample = if (version == 3) 144 else 72
            at += bytesPerSample * bitrate * 1000 / frameRate + ((third shr 1) and 1)
        }
        return at <= data.size
    }

    /** The length of the ID3v2 tag at the start, 0 without one. Its size is written seven bits to a byte. */
    private fun tagLength(data: ByteArray): Int {
        if (data.size < 10 || data[0] != 'I'.code.toByte() || data[1] != 'D'.code.toByte() || data[2] != '3'.code.toByte()) {
            return 0
        }
        var size = 0
        for (i in 6..9) size = (size shl 7) or (data[i].toInt() and 0x7F)
        return 10 + size
    }
}
