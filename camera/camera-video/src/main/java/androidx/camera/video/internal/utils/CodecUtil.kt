/*
 * Copyright 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.camera.video.internal.utils

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.DoNotInline
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.camera.core.Logger
import androidx.camera.video.internal.compat.quirk.DeviceQuirks
import androidx.camera.video.internal.compat.quirk.VideoEncoderMimeTypeUnsupportedQuirk
import androidx.camera.video.internal.encoder.EncoderConfig
import androidx.camera.video.internal.encoder.InvalidConfigException
import java.io.IOException

/** A codec utility class to deal with codec operations. */
public object CodecUtil {

    private const val TAG = "CodecUtil"

    private var allEncoderInfosCache: List<MediaCodecInfo>? = null
    private val allEncoderInfos: List<MediaCodecInfo>
        get() =
            allEncoderInfosCache
                ?: MediaCodecList(MediaCodecList.REGULAR_CODECS)
                    .codecInfos
                    .filter { it.isEncoder }
                    .also { allEncoderInfosCache = it }

    // All encoders in MediaCodecList.ALL_CODECS order, which is the framework's own codec order and
    // the order in which MediaCodec.createEncoderByType tries encoders. REGULAR_CODECS isn't used
    // here since it drops codecs that require non-default features, which the framework doesn't.
    // Aliases are skipped since the framework only tries the codecs themselves.
    // The cache is volatile since the lookup runs on different threads, e.g. the main thread when
    // binding and the Recorder thread when creating the encoder. Concurrent first calls may compute
    // the list twice, which is harmless.
    @Volatile private var frameworkOrderEncoderInfosCache: List<MediaCodecInfo>? = null
    private val frameworkOrderEncoderInfos: List<MediaCodecInfo>
        get() =
            frameworkOrderEncoderInfosCache
                ?: MediaCodecList(MediaCodecList.ALL_CODECS)
                    .codecInfos
                    .filter {
                        it.isEncoder &&
                            (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                                !Api29Impl.isAlias(it))
                    }
                    .also { frameworkOrderEncoderInfosCache = it }

    private var allEncoderMimeTypesCache: List<String>? = null
    private val allEncoderMimeTypes: List<String>
        get() =
            allEncoderMimeTypesCache
                ?: allEncoderInfos
                    .flatMap { info -> info.supportedTypes?.map { it.lowercase() } ?: emptyList() }
                    .distinct()
                    .also { allEncoderMimeTypesCache = it }

    private var allVideoEncoderMimeTypesCache: List<String>? = null
    private val allVideoEncoderMimeTypes: List<String>
        get() =
            allVideoEncoderMimeTypesCache
                ?: allEncoderMimeTypes
                    .filter { it.startsWith("video/") }
                    .also { allVideoEncoderMimeTypesCache = it }

    private var allAudioEncoderMimeTypesCache: List<String>? = null
    private val allAudioEncoderMimeTypes: List<String>
        get() =
            allAudioEncoderMimeTypesCache
                ?: allEncoderMimeTypes
                    .filter { it.startsWith("audio/") }
                    .also { allAudioEncoderMimeTypesCache = it }

    /**
     * Creates the encoder for the encoder config.
     *
     * This creates the encoder that [findCodecAndGetCodecInfo] reports, so that the encoder
     * settings resolved from its capabilities apply to the encoder that is actually used. If that
     * encoder can't be allocated, e.g. because of resource limits, the next encoder that supports
     * the MIME type is tried, like [MediaCodec.createEncoderByType] does.
     *
     * @throws InvalidConfigException if no encoder supports the MIME type or none can be created.
     */
    @Throws(InvalidConfigException::class)
    @JvmStatic
    public fun createCodec(encoderConfig: EncoderConfig): MediaCodec =
        createEncoder(encoderConfig.mimeType)

    /**
     * Returns the [MediaCodecInfo] of the encoder that [createCodec] creates for [mimeType],
     * without creating it.
     *
     * The encoder is the first one in [MediaCodecList] order that supports [mimeType]. This is the
     * same encoder that [MediaCodec.createEncoderByType] creates, since `MediaCodec::CreateByType`
     * tries the encoders from `MediaCodecList::findMatchingCodecs` in the same order. Unlike the
     * framework, this ignores the `debug.stagefright.swcodec` debug property.
     *
     * @throws InvalidConfigException if no encoder supports [mimeType].
     */
    @Throws(InvalidConfigException::class)
    @JvmStatic
    public fun findCodecAndGetCodecInfo(mimeType: String): MediaCodecInfo =
        findEncoderCandidates(mimeType).firstOrNull()
            ?: throw InvalidConfigException("No encoder supports $mimeType.")

    /**
     * Creates an encoder for [mimeType] by trying the candidates from [findEncoderCandidates] in
     * order, which is what `MediaCodec::CreateByType` does with its candidates.
     */
    @VisibleForTesting
    @Throws(InvalidConfigException::class)
    internal fun createEncoder(mimeType: String): MediaCodec {
        val candidates = findEncoderCandidates(mimeType)
        if (candidates.isEmpty()) {
            throw InvalidConfigException("No encoder supports $mimeType.")
        }
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val codec = MediaCodec.createByCodecName(candidate.name)
                if (candidate !== candidates.first()) {
                    Logger.w(
                        TAG,
                        "Created encoder ${candidate.name} for $mimeType since " +
                            "${candidates.first().name} couldn't be created. Encoder settings " +
                            "may have been resolved from the capabilities of " +
                            "${candidates.first().name}.",
                    )
                }
                return codec
            } catch (e: IOException) {
                lastError = e
            } catch (e: IllegalArgumentException) {
                lastError = e
            } catch (e: IllegalStateException) {
                // E.g. MediaCodec.CodecException when the codec fails to initialize.
                lastError = e
            }
            Logger.d(TAG, "Unable to create encoder ${candidate.name} for $mimeType.", lastError)
        }
        throw InvalidConfigException(lastError)
    }

    /** Returns the encoders that support [mimeType], in [MediaCodecList] order. */
    private fun findEncoderCandidates(mimeType: String): List<MediaCodecInfo> =
        frameworkOrderEncoderInfos.filter { info ->
            info.supportedTypes?.any { it.equals(mimeType, ignoreCase = true) } == true
        }

    /**
     * Returns the video encoder MIME types available on the device.
     *
     * MIME types that are reported by [MediaCodecList] but are known to be unusable for camera
     * recording on the device are excluded. See [VideoEncoderMimeTypeUnsupportedQuirk].
     */
    @JvmStatic
    public fun getVideoEncoderMimeTypes(): List<String> {
        val quirk =
            DeviceQuirks.get(VideoEncoderMimeTypeUnsupportedQuirk::class.java)
                ?: return allVideoEncoderMimeTypes
        val unsupportedMimeTypes = quirk.getUnsupportedMimeTypes()
        return allVideoEncoderMimeTypes.filterNot { it in unsupportedMimeTypes }
    }

    /**
     * Returns the video encoder MIME types that have at least one hardware-accelerated encoder.
     *
     * This is the subset of [getVideoEncoderMimeTypes] whose MIME types are supported by an encoder
     * for which [isHardwareAccelerated] returns `true`. MIME types only supported by software
     * encoders (e.g. `c2.android.*`) are excluded, since software encoders may not sustain
     * real-time camera recording on all devices.
     */
    @JvmStatic
    public fun getHardwareVideoEncoderMimeTypes(): List<String> =
        getVideoEncoderMimeTypes().filter { mimeType ->
            allEncoderInfos.any { info ->
                info.supportedTypes?.any { it.equals(mimeType, ignoreCase = true) } == true &&
                    isHardwareAccelerated(info, mimeType)
            }
        }

    @JvmStatic public fun getAudioEncoderMimeTypes(): List<String> = allAudioEncoderMimeTypes

    /** Resets the cached codec information. */
    @VisibleForTesting
    public fun reset() {
        allEncoderInfosCache = null
        allEncoderMimeTypesCache = null
        allVideoEncoderMimeTypesCache = null
        allAudioEncoderMimeTypesCache = null
        frameworkOrderEncoderInfosCache = null
    }

    /**
     * Checks if a [MediaCodecInfo] is backed by the Codec 2.0 (`CCodec`) framework.
     *
     * Because the public [MediaCodecInfo] API does not expose the codec owner, this matches the
     * canonical-name `"c2."` prefix fallback used by Android's `MediaCodec::GetCodecBase()`. On API
     * 29+, [MediaCodecInfo.getCanonicalName] resolves codec aliases (e.g. an `"OMX.*"` alias backed
     * by a `"c2.*"` component).
     */
    @JvmStatic
    public fun isCodec2(codecInfo: MediaCodecInfo): Boolean {
        val codecName =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Api29Impl.getCanonicalName(codecInfo)
            } else {
                codecInfo.name
            }
        return codecName.startsWith("c2.", ignoreCase = true)
    }

    /**
     * Checks if a [MediaCodecInfo] is hardware-accelerated.
     *
     * On Android 10+ (API 29+), this checks [MediaCodecInfo.isHardwareAccelerated]. Below API 29,
     * this falls back to a heuristic that estimates whether the codec is software-only, adapted
     * from Media3's `androidx/media3/transformer/EncoderUtil.java`.
     *
     * @param codecInfo The codec to check.
     * @param mimeType The MIME type of the stream.
     * @return `true` if the codec is hardware-accelerated, `false` otherwise.
     */
    @JvmStatic
    public fun isHardwareAccelerated(codecInfo: MediaCodecInfo, mimeType: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return Api29Impl.isHardwareAccelerated(codecInfo)
        }
        // codecInfo.isHardwareAccelerated() == !codecInfo.isSoftwareOnly() is not necessarily true.
        // However, we assume this to be true as an approximation.
        return !isSoftwareOnly(codecInfo, mimeType)
    }

    private fun isSoftwareOnly(codecInfo: MediaCodecInfo, mimeType: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return Api29Impl.isSoftwareOnly(codecInfo)
        }

        if (mimeType.startsWith("audio/", ignoreCase = true)) {
            // Assume audio decoders are software only.
            return true
        }
        val codecName = codecInfo.name.lowercase()
        if (codecName.startsWith("arc.")) {
            // App Runtime for Chrome (ARC) codecs
            return false
        }

        // Estimate whether a codec is software-only, to emulate isSoftwareOnly on API < 29.
        return codecName.startsWith("omx.google.") ||
            codecName.startsWith("omx.ffmpeg.") ||
            (codecName.startsWith("omx.sec.") && codecName.contains(".sw.")) ||
            codecName == "omx.qcom.video.decoder.hevcswvdec" ||
            codecName.startsWith("c2.android.") ||
            codecName.startsWith("c2.google.") ||
            (!codecName.startsWith("omx.") && !codecName.startsWith("c2."))
    }

    @RequiresApi(29)
    private object Api29Impl {
        @DoNotInline
        fun getCanonicalName(codecInfo: MediaCodecInfo): String = codecInfo.canonicalName

        @DoNotInline
        fun isHardwareAccelerated(codecInfo: MediaCodecInfo): Boolean =
            codecInfo.isHardwareAccelerated

        @DoNotInline
        fun isSoftwareOnly(codecInfo: MediaCodecInfo): Boolean = codecInfo.isSoftwareOnly

        @DoNotInline fun isAlias(codecInfo: MediaCodecInfo): Boolean = codecInfo.isAlias
    }
}
