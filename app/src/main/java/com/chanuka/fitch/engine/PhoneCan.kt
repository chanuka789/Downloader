package com.chanuka.fitch.engine

/**
 * What this phone's Android can join into one file. Set when Fitch starts; the values are checked
 * against Android's source code and by the emulator tests.
 */
object PhoneCan {
    @Volatile var sdk: Int = 34
    /** AV1 video in an MP4 can be written from Android 14. */
    val av1Mp4 get() = sdk >= 34
    /** VP9 video inside an MP4 (how Facebook and Instagram send it) can be read from Android 12. */
    val vp9Mp4 get() = sdk >= 31

    fun joinInMp4(codec: String?): Boolean = when {
        codec == null -> true
        codec.startsWith("av01") -> av1Mp4
        codec.startsWith("vp9") || codec.startsWith("vp09") -> vp9Mp4
        else -> true
    }
}
