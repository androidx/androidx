/*
 * Copyright 2025 The Android Open Source Project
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
package androidx.compose.remote.creation.compose.state

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.shaders.RemoteShader
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteTypeface

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed interface RemotePaint {

    public var blendMode: RemoteBlendMode

    public var style: RemotePaintingStyle

    public var strokeWidth: RemoteFloat

    public var strokeCap: RemoteStrokeCap

    public var strokeJoin: RemoteStrokeJoin

    public var color: RemoteColor

    public var textSize: RemoteFloat

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var isAntiAlias: Boolean

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var filterQuality: RemoteFilterQuality

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var shader: RemoteShader?

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var colorFilter: RemoteColorFilter?

    public var typeface: RemoteTypeface?

    public var fontFeatureSettings: String?

    public var fontVariationSettings: RemoteFontVariation.Settings?
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemotePaint(init: RemotePaint.() -> Unit = {}): RemotePaint =
    StandardRemotePaint().apply(init)

/** A default implementation of [RemotePaint] that stores properties as fields. */
internal class StandardRemotePaint() : RemotePaint {

    public override var isAntiAlias: Boolean = true
    public override var blendMode: RemoteBlendMode = RemoteBlendMode.SrcOver

    public override var style: RemotePaintingStyle = RemotePaintingStyle.Fill
    public override var strokeWidth: RemoteFloat = 0.0f.rf
    public override var strokeCap: RemoteStrokeCap = RemoteStrokeCap.Butt
    public override var strokeJoin: RemoteStrokeJoin = RemoteStrokeJoin.Miter

    public override var filterQuality: RemoteFilterQuality = RemoteFilterQuality.Low
    public override var shader: RemoteShader? = null
    public override var textSize: RemoteFloat = 12f.rf
    public override var typeface: RemoteTypeface? = RemoteTypeface.Default
    public override var color: RemoteColor = RemoteColor.Black
    public override var colorFilter: RemoteColorFilter? = null
    public override var fontFeatureSettings: String? = null
    public override var fontVariationSettings: RemoteFontVariation.Settings? = null

    /**
     * Creates a [StandardRemotePaint] by copying properties from another [RemotePaint].
     *
     * @param other The paint to copy properties from.
     */
    internal constructor(other: RemotePaint) : this() {
        this.isAntiAlias = other.isAntiAlias
        this.blendMode = other.blendMode
        this.style = other.style
        this.strokeWidth = other.strokeWidth
        this.strokeCap = other.strokeCap
        this.strokeJoin = other.strokeJoin
        this.filterQuality = other.filterQuality
        this.shader = other.shader
        this.colorFilter = other.colorFilter
        this.textSize = other.textSize
        this.typeface = other.typeface
        this.color = other.color
        this.fontFeatureSettings = other.fontFeatureSettings
        this.fontVariationSettings = other.fontVariationSettings
    }

    override fun toString(): String =
        "RemotePaint(isAntiAlias=$isAntiAlias, blendMode=$blendMode, style=$style, " +
            "strokeWidth=$strokeWidth, strokeCap=$strokeCap, strokeJoin=$strokeJoin, " +
            "filterQuality=$filterQuality, shader=$shader, " +
            "textSize=$textSize, typeface=$typeface, remoteColor=$color, " +
            "colorFilter=$colorFilter, fontFeatureSettings=$fontFeatureSettings, " +
            "fontVariationSettings=$fontVariationSettings)"
}
