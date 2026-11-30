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

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.DrawTextOnCircle
import androidx.compose.remote.creation.RemotePath
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePathFillType
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.creationState
import androidx.compose.remote.creation.compose.state.rf

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@DslMarker public annotation class RemoteDrawScopeMarker

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteDrawScopeMarker
public sealed interface RemoteDrawTransform {
    public val size: RemoteSize

    public val center: RemoteOffset
        get() = RemoteOffset(size.width / 2f, size.height / 2f)

    public fun translate(left: RemoteFloat = 0f.rf, top: RemoteFloat = 0f.rf)

    public fun rotate(degrees: RemoteFloat, pivot: RemoteOffset = center)

    public fun scale(scale: RemoteFloat, pivot: RemoteOffset = center) {
        scale(scale, scale, pivot)
    }

    public fun scale(
        scaleX: RemoteFloat,
        scaleY: RemoteFloat,
        pivot: RemoteOffset = center,
    )

    public fun clipRect(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        right: RemoteFloat = size.width,
        bottom: RemoteFloat = size.height,
    )
}

internal class RemoteCanvasDrawTransform(internal val scope: RemoteDrawScope) :
    RemoteDrawTransform {
    override val size: RemoteSize
        get() = scope.size

    override fun translate(left: RemoteFloat, top: RemoteFloat) {
        scope.remoteCanvas.translate(left, top)
    }

    override fun rotate(degrees: RemoteFloat, pivot: RemoteOffset) {
        if (pivot.x.constantValueOrNull == 0f && pivot.y.constantValueOrNull == 0f) {
            scope.remoteCanvas.rotate(degrees)
        } else {
            scope.remoteCanvas.rotate(degrees, pivot)
        }
    }

    override fun scale(scaleX: RemoteFloat, scaleY: RemoteFloat, pivot: RemoteOffset) {
        if (pivot.x.constantValueOrNull == 0f && pivot.y.constantValueOrNull == 0f) {
            scope.remoteCanvas.scale(scaleX, scaleY)
        } else {
            scope.remoteCanvas.scale(scaleX, scaleY, pivot)
        }
    }

    override fun clipRect(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
    ) {
        scope.remoteCanvas.clipRect(left, top, right, bottom)
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteDrawScopeMarker
public open class RemoteDrawScope
internal constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val remoteCanvas: RemoteCanvas
) : InternalRemoteStateScope by remoteCanvas.creationState {
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val remoteComposeCreationState: RemoteComposeCreationState
        get() = remoteCanvas.creationState

    public open val width: RemoteFloat
        get() = remoteCanvas.remote.component.width

    public open val height: RemoteFloat
        get() = remoteCanvas.remote.component.height

    public val center: RemoteOffset
        get() = RemoteOffset(width / 2f, height / 2f)

    public val size: RemoteSize
        get() = RemoteSize(width, height)

    public fun usePaint(paint: RemotePaint, block: () -> Unit) {
        remoteCanvas.usePaint(paint)
        block()
    }

    public fun drawRect(
        paint: RemotePaint?,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = this@RemoteDrawScope.size,
    ) {
        remoteCanvas.drawRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            paint,
        )
    }

    public fun drawRoundRect(
        paint: RemotePaint?,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = this@RemoteDrawScope.size,
        cornerRadius: RemoteOffset = RemoteOffset.Zero,
    ) {
        remoteCanvas.drawRoundRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            cornerRadius.x,
            cornerRadius.y,
            paint,
        )
    }

    public fun drawCircle(
        paint: RemotePaint?,
        radius: RemoteFloat,
        center: RemoteOffset = this@RemoteDrawScope.center,
    ) {
        RemoteSize(radius * 2f, radius * 2f)
        remoteCanvas.drawCircle(center.x, center.y, radius, paint)
    }

    public fun drawOval(
        paint: RemotePaint?,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = this@RemoteDrawScope.size,
    ) {
        remoteCanvas.drawOval(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            paint,
        )
    }

    public fun drawArc(
        paint: RemotePaint?,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
        useCenter: Boolean,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = this@RemoteDrawScope.size,
    ) {
        remoteCanvas.drawArc(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            startAngle,
            sweepAngle,
            useCenter,
            paint,
        )
    }

    public fun drawLine(paint: RemotePaint?, start: RemoteOffset, end: RemoteOffset) {
        remoteCanvas.drawLine(start.x, start.y, end.x, end.y, paint)
    }

    public fun drawImage(
        image: RemoteImageBitmap,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        paint: RemotePaint? = null,
    ) {
        RemoteSize(image.width, image.height)
        remoteCanvas.drawBitmap(image, topLeft.x, topLeft.y, paint)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawScaledBitmap(
        image: RemoteImageBitmap,
        srcOffset: RemoteOffset = RemoteOffset.Zero,
        srcSize: RemoteSize = RemoteSize(image.width, image.height),
        dstOffset: RemoteOffset = RemoteOffset.Zero,
        dstSize: RemoteSize = size,
        scaleType: RemoteContentScale = RemoteContentScale.Fit,
        scaleFactor: RemoteFloat = 1f.rf,
        contentDescription: String? = null,
    ) {
        remoteCanvas.drawScaledBitmap(
            image,
            srcOffset.x,
            srcOffset.y,
            srcOffset.x + srcSize.width,
            srcOffset.y + srcSize.height,
            dstOffset.x,
            dstOffset.y,
            dstOffset.x + dstSize.width,
            dstOffset.y + dstSize.height,
            scaleType.value,
            scaleFactor,
            contentDescription,
        )
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawPath(
        path: RemotePath,
        pathFillType: RemotePathFillType = RemotePathFillType.NonZero,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawPath(path, pathFillType, paint)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawPath(path: RemotePath, paint: RemotePaint?) {
        remoteCanvas.drawPath(path, paint = paint)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawTweenPath(
        path1: RemotePath,
        path2: RemotePath,
        tween: RemoteFloat,
        start: RemoteFloat = 0f.rf,
        stop: RemoteFloat = 1f.rf,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawTweenPath(path1, path2, tween, start, stop, paint)
    }

    public fun drawText(
        text: RemoteString,
        x: RemoteFloat,
        y: RemoteFloat,
        paint: RemotePaint? = null,
    ) {
        remoteCanvas.drawText(text, x, y, paint)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawAnchoredText(
        text: RemoteString,
        anchorX: RemoteFloat,
        anchorY: RemoteFloat,
        paint: RemotePaint? = null,
        panX: RemoteFloat = 0f.rf,
        panY: RemoteFloat = 0f.rf,
        flags: Int = 0,
    ) {
        remoteCanvas.drawAnchoredText(
            text = text,
            anchorX = anchorX,
            anchorY = anchorY,
            panx = panX,
            pany = panY,
            flags = flags,
            paint = paint,
        )
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawTextOnPath(
        text: RemoteString,
        path: RemotePath,
        hOffset: RemoteFloat = 0f.rf,
        vOffset: RemoteFloat = 0f.rf,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawTextOnPath(text, path, hOffset, vOffset, paint)
    }

    public fun rotate(
        degrees: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ rotate(degrees, pivot) }, block)
    }

    public fun translate(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ translate(left, top) }, block)
    }

    public fun scale(
        scale: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ scale(scale, scale, pivot) }, block)
    }

    public fun scale(
        scaleX: RemoteFloat,
        scaleY: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ scale(scaleX, scaleY, pivot) }, block)
    }

    public fun withTransform(
        transformBlock: RemoteDrawTransform.() -> Unit,
        drawBlock: RemoteDrawScope.() -> Unit,
    ) {
        remoteCanvas.save()
        RemoteCanvasDrawTransform(this).transformBlock()
        this.drawBlock()
        remoteCanvas.restore()
    }

    public fun drawTextOnCircle(
        text: RemoteString,
        center: RemoteOffset,
        radius: RemoteFloat,
        startAngle: RemoteFloat,
        warpRadiusOffset: RemoteFloat,
        paint: RemotePaint? = null,
        alignment: CircularAlignment = CircularAlignment.Center,
        placement: CircularPlacement = CircularPlacement.Outside,
    ) {
        remoteCanvas.drawTextOnCircle(
            text,
            center.x,
            center.y,
            radius,
            startAngle,
            warpRadiusOffset,
            alignment.toCore(),
            placement.toCore(),
            paint,
        )
    }

    public enum class CircularAlignment {
        Start,
        Center,
        End;

        internal fun toCore(): DrawTextOnCircle.Alignment =
            when (this) {
                Start -> DrawTextOnCircle.Alignment.START
                Center -> DrawTextOnCircle.Alignment.CENTER
                End -> DrawTextOnCircle.Alignment.END
            }
    }

    public enum class CircularPlacement {
        Outside,
        Inside;

        internal fun toCore(): DrawTextOnCircle.Placement =
            when (this) {
                Outside -> DrawTextOnCircle.Placement.OUTSIDE
                Inside -> DrawTextOnCircle.Placement.INSIDE
            }
    }

    public fun clipRect(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        right: RemoteFloat = width,
        bottom: RemoteFloat = height,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ clipRect(left, top, right, bottom) }, block)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun clipPath(path: RemotePath, block: RemoteDrawScope.() -> Unit) {
        remoteCanvas.save()
        remoteCanvas.clipPath(path)
        this.block()
        remoteCanvas.restore()
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawConditionally(condition: RemoteBoolean, body: RemoteDrawScope.() -> Unit) {
        remoteCanvas.drawConditionally(condition) { this.body() }
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawToOffscreenBitmap(bitmap: RemoteImageBitmap, body: RemoteDrawScope.() -> Unit) {
        remoteCanvas.drawToOffscreenBitmap(bitmap) { this.body() }
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun loop(
        from: RemoteFloat,
        until: RemoteFloat,
        step: RemoteFloat,
        body: RemoteDrawScope.(index: RemoteFloat) -> Unit,
    ) {
        remoteCanvas.loop(from, until, step) { index -> this.body(index) }
    }

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val remote: RemoteAccess = RemoteAccess(this)
}
