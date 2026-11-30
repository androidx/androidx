/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.vector

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import kotlin.collections.ArrayList

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Suppress("NotCloseable")
public class RemotePathScope constructor() {

    // 88% of Material icons use 32 or fewer path nodes
    private val _nodes = ArrayList<RemotePathNode>(32)

    /** Returns the list of [RemotePathNode] currently held in this builder. */
    internal val nodes: List<RemotePathNode>
        get() = _nodes

    public fun close() {
        _nodes.add(RemotePathNode.Close)
    }

    public fun moveTo(x: RemoteFloat, y: RemoteFloat) {
        _nodes.add(RemotePathNode.MoveTo(x, y))
    }

    public fun moveTo(point: RemoteOffset) {
        moveTo(point.x, point.y)
    }

    public fun moveToRelative(dx: RemoteFloat, dy: RemoteFloat) {
        _nodes.add(RemotePathNode.RelativeMoveTo(dx, dy))
    }

    public fun moveToRelative(offset: RemoteOffset) {
        moveToRelative(offset.x, offset.y)
    }

    public fun lineTo(x: RemoteFloat, y: RemoteFloat) {
        _nodes.add(RemotePathNode.LineTo(x, y))
    }

    public fun lineTo(point: RemoteOffset) {
        lineTo(point.x, point.y)
    }

    public fun lineToRelative(dx: RemoteFloat, dy: RemoteFloat) {
        _nodes.add(RemotePathNode.RelativeLineTo(dx, dy))
    }

    public fun lineToRelative(offset: RemoteOffset) {
        lineToRelative(offset.x, offset.y)
    }

    public fun horizontalLineTo(x: RemoteFloat) {
        _nodes.add(RemotePathNode.HorizontalTo(x))
    }

    public fun horizontalLineToRelative(dx: RemoteFloat) {
        _nodes.add(RemotePathNode.RelativeHorizontalTo(dx))
    }

    public fun verticalLineTo(y: RemoteFloat) {
        _nodes.add(RemotePathNode.VerticalTo(y))
    }

    public fun verticalLineToRelative(dy: RemoteFloat) {
        _nodes.add(RemotePathNode.RelativeVerticalTo(dy))
    }

    public fun curveTo(
        x1: RemoteFloat,
        y1: RemoteFloat,
        x2: RemoteFloat,
        y2: RemoteFloat,
        x3: RemoteFloat,
        y3: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.CurveTo(x1, y1, x2, y2, x3, y3))
    }

    public fun curveTo(control1: RemoteOffset, control2: RemoteOffset, end: RemoteOffset) {
        curveTo(control1.x, control1.y, control2.x, control2.y, end.x, end.y)
    }

    public fun curveToRelative(
        dx1: RemoteFloat,
        dy1: RemoteFloat,
        dx2: RemoteFloat,
        dy2: RemoteFloat,
        dx3: RemoteFloat,
        dy3: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.RelativeCurveTo(dx1, dy1, dx2, dy2, dx3, dy3))
    }

    public fun curveToRelative(
        control1Offset: RemoteOffset,
        control2Offset: RemoteOffset,
        endOffset: RemoteOffset,
    ) {
        curveToRelative(
            control1Offset.x,
            control1Offset.y,
            control2Offset.x,
            control2Offset.y,
            endOffset.x,
            endOffset.y,
        )
    }

    public fun reflectiveCurveTo(
        x1: RemoteFloat,
        y1: RemoteFloat,
        x2: RemoteFloat,
        y2: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.ReflectiveCurveTo(x1, y1, x2, y2))
    }

    public fun reflectiveCurveToRelative(
        dx1: RemoteFloat,
        dy1: RemoteFloat,
        dx2: RemoteFloat,
        dy2: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.RelativeReflectiveCurveTo(dx1, dy1, dx2, dy2))
    }

    public fun quadTo(x1: RemoteFloat, y1: RemoteFloat, x2: RemoteFloat, y2: RemoteFloat) {
        _nodes.add(RemotePathNode.QuadTo(x1, y1, x2, y2))
    }

    public fun quadTo(control: RemoteOffset, end: RemoteOffset) {
        quadTo(control.x, control.y, end.x, end.y)
    }

    public fun quadToRelative(
        dx1: RemoteFloat,
        dy1: RemoteFloat,
        dx2: RemoteFloat,
        dy2: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.RelativeQuadTo(dx1, dy1, dx2, dy2))
    }

    public fun quadToRelative(controlOffset: RemoteOffset, endOffset: RemoteOffset) {
        quadToRelative(controlOffset.x, controlOffset.y, endOffset.x, endOffset.y)
    }

    public fun reflectiveQuadTo(x1: RemoteFloat, y1: RemoteFloat) {
        _nodes.add(RemotePathNode.ReflectiveQuadTo(x1, y1))
    }

    public fun reflectiveQuadToRelative(dx1: RemoteFloat, dy1: RemoteFloat) {
        _nodes.add(RemotePathNode.RelativeReflectiveQuadTo(dx1, dy1))
    }

    public fun conicTo(
        x1: RemoteFloat,
        y1: RemoteFloat,
        x2: RemoteFloat,
        y2: RemoteFloat,
        weight: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.ConicTo(x1, y1, x2, y2, weight))
    }

    public fun conicTo(control: RemoteOffset, end: RemoteOffset, weight: RemoteFloat) {
        conicTo(control.x, control.y, end.x, end.y, weight)
    }

    public fun conicToRelative(
        dx1: RemoteFloat,
        dy1: RemoteFloat,
        dx2: RemoteFloat,
        dy2: RemoteFloat,
        weight: RemoteFloat,
    ) {
        _nodes.add(RemotePathNode.RelativeConicTo(dx1, dy1, dx2, dy2, weight))
    }

    public fun conicToRelative(
        controlOffset: RemoteOffset,
        endOffset: RemoteOffset,
        weight: RemoteFloat,
    ) {
        conicToRelative(controlOffset.x, controlOffset.y, endOffset.x, endOffset.y, weight)
    }

    public fun arcTo(
        horizontalEllipseRadius: RemoteFloat,
        verticalEllipseRadius: RemoteFloat,
        theta: RemoteFloat,
        isMoreThanHalf: RemoteBoolean,
        isPositiveArc: RemoteBoolean,
        x1: RemoteFloat,
        y1: RemoteFloat,
    ) {
        _nodes.add(
            RemotePathNode.ArcTo(
                horizontalEllipseRadius,
                verticalEllipseRadius,
                theta,
                isMoreThanHalf,
                isPositiveArc,
                x1,
                y1,
            )
        )
    }

    public fun arcToRelative(
        horizontalEllipseRadius: RemoteFloat,
        verticalEllipseRadius: RemoteFloat,
        theta: RemoteFloat,
        isMoreThanHalf: RemoteBoolean,
        isPositiveArc: RemoteBoolean,
        dx1: RemoteFloat,
        dy1: RemoteFloat,
    ) {
        _nodes.add(
            RemotePathNode.RelativeArcTo(
                horizontalEllipseRadius,
                verticalEllipseRadius,
                theta,
                isMoreThanHalf,
                isPositiveArc,
                dx1,
                dy1,
            )
        )
    }

    public fun arcTo(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
        forceMoveTo: Boolean = false,
    ) {
        _nodes.add(
            RemotePathNode.AddArc(
                left,
                top,
                right,
                bottom,
                startAngle,
                sweepAngle,
                forceMoveTo = forceMoveTo,
            )
        )
    }

    public fun addArc(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
    ) {
        arcTo(left, top, right, bottom, startAngle, sweepAngle, forceMoveTo = true)
    }

    public fun arcTo(
        topLeft: RemoteOffset,
        size: RemoteSize,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
        forceMoveTo: Boolean = false,
    ) {
        arcTo(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            startAngle,
            sweepAngle,
            forceMoveTo = forceMoveTo,
        )
    }

    public fun addArc(
        topLeft: RemoteOffset,
        size: RemoteSize,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
    ) {
        arcTo(topLeft, size, startAngle, sweepAngle, forceMoveTo = true)
    }

    public fun addArc(size: RemoteSize, startAngle: RemoteFloat, sweepAngle: RemoteFloat) {
        addArc(RemoteOffset.Zero, size, startAngle, sweepAngle)
    }

    public fun addRect(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
    ) {
        moveTo(left, top)
        lineTo(right, top)
        lineTo(right, bottom)
        lineTo(left, bottom)
        close()
    }

    public fun addRect(topLeft: RemoteOffset, size: RemoteSize) {
        addRect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height)
    }

    public fun addRect(size: RemoteSize) {
        addRect(RemoteOffset.Zero, size)
    }

    public fun addOval(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
    ) {
        arcTo(left, top, right, bottom, 0f.rf, 360f.rf, forceMoveTo = true)
        close()
    }

    public fun addOval(topLeft: RemoteOffset, size: RemoteSize) {
        addOval(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height)
    }

    public fun addOval(size: RemoteSize) {
        addOval(RemoteOffset.Zero, size)
    }

    public fun addCircle(center: RemoteOffset, radius: RemoteFloat) {
        addOval(center.x - radius, center.y - radius, center.x + radius, center.y + radius)
    }

    public fun addCircle(centerX: RemoteFloat, centerY: RemoteFloat, radius: RemoteFloat) {
        addOval(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
    }

    public fun addRoundRect(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
        radiusX: RemoteFloat,
        radiusY: RemoteFloat = radiusX,
    ) {
        val rx2 = radiusX * 2f
        val ry2 = radiusY * 2f
        moveTo(left + radiusX, top)
        lineTo(right - radiusX, top)
        arcTo(right - rx2, top, right, top + ry2, 270f.rf, 90f.rf, forceMoveTo = false)
        lineTo(right, bottom - radiusY)
        arcTo(right - rx2, bottom - ry2, right, bottom, 0f.rf, 90f.rf, forceMoveTo = false)
        lineTo(left + radiusX, bottom)
        arcTo(left, bottom - ry2, left + rx2, bottom, 90f.rf, 90f.rf, forceMoveTo = false)
        lineTo(left, top + radiusY)
        arcTo(left, top, left + rx2, top + ry2, 180f.rf, 90f.rf, forceMoveTo = false)
        close()
    }

    public fun addRoundRect(topLeft: RemoteOffset, size: RemoteSize, cornerRadius: RemoteOffset) {
        addRoundRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            cornerRadius.x,
            cornerRadius.y,
        )
    }

    public fun addRoundRect(size: RemoteSize, cornerRadius: RemoteOffset) {
        addRoundRect(RemoteOffset.Zero, size, cornerRadius)
    }

    public fun addRoundRect(
        topLeft: RemoteOffset,
        size: RemoteSize,
        radiusX: RemoteFloat,
        radiusY: RemoteFloat = radiusX,
    ) {
        addRoundRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            radiusX,
            radiusY,
        )
    }

    public fun addRoundRect(
        size: RemoteSize,
        radiusX: RemoteFloat,
        radiusY: RemoteFloat = radiusX,
    ) {
        addRoundRect(RemoteOffset.Zero, size, radiusX, radiusY)
    }

    public fun addPath(path: RemotePathScope) {
        _nodes.addAll(path.nodes)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun addPath(nodes: List<RemotePathNode>) {
        _nodes.addAll(nodes)
    }
}
