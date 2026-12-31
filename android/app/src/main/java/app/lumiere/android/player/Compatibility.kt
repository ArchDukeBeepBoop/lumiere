package app.lumiere.android.player

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What this device can decode, asked before playing rather than found out as a black screen. Sound it can't decode is
 * converted on the Mac, the picture untouched. A picture it can't decode is said in words.
 */
object Compatibility {
    private val decoders by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }

    private fun audioMime(codec: String?) = when (codec?.lowercase()) {
        "eac3" -> "audio/eac3"; "ac3" -> "audio/ac3"; "truehd" -> "audio/true-hd"
        "dts" -> "audio/vnd.dts"; "dts-hd", "dtshd" -> "audio/vnd.dts.hd"
        else -> null
    }

    private fun videoMime(codec: String?) = when (codec?.lowercase()) {
        "hevc", "h265" -> "video/hevc"; "h264", "avc" -> "video/avc"; "av1" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"; "vp8" -> "video/x-vnd.on2.vp8"; "mpeg2video" -> "video/mpeg2"
        "mpeg4" -> "video/mp4v-es"; "vc1" -> "video/wvc1"
        else -> null
    }

    /** Every device decodes AAC, MP3, Opus, FLAC, Vorbis and plain sound. The cinema formats are the ones to ask about. */
    fun canDecodeAudio(codec: String?): Boolean {
        val mime = audioMime(codec) ?: return true
        return decoders.any { info -> info.supportedTypes.any { it.equals(mime, true) } }
    }

    /** Why the picture can't play here. Null when it can. */
    fun videoProblem(video: MediaStream?): String? {
        val mime = videoMime(video?.codec) ?: return null
        val name = video?.codec?.uppercase()
        val able = decoders.filter { info -> info.supportedTypes.any { it.equals(mime, true) } }
        if (able.isEmpty()) return "This device can't decode $name video. It plays on the Mac."
        val width = video?.width ?: return null
        val height = video.height ?: return null
        val deep = video.bitDepth == 10
        val fits = able.any { info ->
            val can = info.getCapabilitiesForType(info.supportedTypes.first { it.equals(mime, true) })
            can.videoCapabilities?.isSizeSupported(width, height) != false &&
                (!deep || mime != "video/hevc" || can.profileLevels.any { it.profile == CodecProfileLevel.HEVCProfileMain10 })
        }
        return if (fits) null else "This device can't decode $width × $height ${if (deep) "10-bit " else ""}$name video. It plays on the Mac."
    }

    /** The video formats this device has nothing to decode with. */
    val undecodable: List<String> by lazy { listOf("hevc", "h264", "av1", "vp9", "vp8", "mpeg2video", "mpeg4", "vc1").filter { videoProblem(MediaStream(0, "Video", null, null, it, false, false)) != null } }

    /** None of its sound can be decoded here, so the Mac has to convert it as it plays. */
    fun soundNeedsMac(item: Item, able: (String?) -> Boolean = ::canDecodeAudio): Boolean =
        item.streams.filter { it.type == "Audio" }.let { all -> all.isNotEmpty() && all.none { able(it.codec) } }

    /** Whether [audio] is to be converted. Of a [saved] copy only while the Mac answers: silent is better than not at all. */
    suspend fun converts(item: Item, audio: MediaStream, saved: Boolean, mac: Server, able: (String?) -> Boolean = ::canDecodeAudio): Boolean =
        if (!saved) !able(audio.codec) else soundNeedsMac(item, able) && withTimeoutOrNull(2_000) { tryTo { mac.publicInfo() }.isSuccess } == true

    /** The audio that will play: the show's own, Japanese in an [anime] library, else the file's default, else its first. */
    fun chooseAudio(item: Item, anime: Boolean, remembered: String?): MediaStream? {
        val audio = item.streams.filter { it.type == "Audio" }
        return audio.firstOrNull { remembered != null && it.language == remembered }
            ?: audio.firstOrNull { anime && it.language == "ja" }
            ?: audio.firstOrNull { it.isDefault } ?: audio.firstOrNull()
    }
}
