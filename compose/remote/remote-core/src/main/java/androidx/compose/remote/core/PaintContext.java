/*
 * Copyright (C) 2023 The Android Open Source Project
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
package androidx.compose.remote.core;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.paint.PaintBundle;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;

/** Specify an abstract paint context used by RemoteCompose commands to draw */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class PaintContext {
    public static final int TEXT_MEASURE_MONOSPACE_WIDTH = 0x01;
    public static final int TEXT_MEASURE_FONT_HEIGHT = 0x02;
    public static final int TEXT_MEASURE_SPACES = 0x04;
    public static final int TEXT_COMPLEX = 0x08;
    public static final int TEXT_MEASURE_AUTOSIZE = 0x10;
    /**
     * Opts into the old line height behavior, where lineHeightMultiplier scales the font's
     * ascent-to-descent height instead of the font size.
     */
    public static final int TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT = 0x20;
    protected @NonNull RemoteContext mContext;
    private boolean mNeedsRepaint = false;
    private int mMeasureVersion = LayoutManager.DEFAULT_MEASURE_TYPE;

    @NonNull
    public RemoteContext getContext() {
        return mContext;
    }

    /**
     * Returns true if the needsRepaint flag is set
     *
     * @return true if the document asks to be repainted
     */
    public boolean doesNeedsRepaint() {
        return mNeedsRepaint;
    }

    /** Clear the needsRepaint flag */
    public void clearNeedsRepaint() {
        mNeedsRepaint = false;
    }

    /**
     * Returns a monotonically increasing version for platform text-layout state (such as typeface
     * resolver changes or asynchronously loaded fonts). Text components caching {@link
     * RcPlatformServices.ComputedTextLayout} instances invalidate their cache when this version
     * changes.
     */
    public int getTextLayoutVersion() {
        return 0;
    }

    public PaintContext(@NonNull RemoteContext context) {
        this.mContext = context;
    }

    public void setContext(@NonNull RemoteContext context) {
        this.mContext = context;
    }

    /** convenience function to call matrixSave() */
    public void save() {
        matrixSave();
    }

    /** convenience function to call matrixRestore() */
    public void restore() {
        matrixRestore();
    }

    /** convenience function to call matrixSave() */
    public void saveLayer(float x, float y, float width, float height) {
        // TODO
        matrixSave();
    }

    /**
     * Set the custom support
     * @param customSupport
     */
    public void setCustomSupport(@NonNull CustomContext customSupport) {
    }

    private @Nullable TextInputSupport mTextInputSupport = null;

    /**
     * Installs the host support used to edit strings declared editable by a text input layout.
     * Without one, text input layouts behave like boxes.
     *
     * @param textInputSupport the support, or null to remove it
     */
    public void setTextInputSupport(@Nullable TextInputSupport textInputSupport) {
        mTextInputSupport = textInputSupport;
    }

    /** Returns the installed text input support, or null if the player does not support it. */
    public @Nullable TextInputSupport getTextInputSupport() {
        return mTextInputSupport;
    }

    public @NonNull RemoteClock getClock() {
        return mContext.getClock();
    }

    /**
     * Draw a bitmap
     *
     * @param imageId
     * @param srcLeft
     * @param srcTop
     * @param srcRight
     * @param srcBottom
     * @param dstLeft
     * @param dstTop
     * @param dstRight
     * @param dstBottom
     * @param cdId
     */
    public abstract void drawBitmap(
            int imageId,
            int srcLeft,
            int srcTop,
            int srcRight,
            int srcBottom,
            int dstLeft,
            int dstTop,
            int dstRight,
            int dstBottom,
            int cdId);

    /**
     * scale the following commands
     *
     * @param scaleX horizontal scale factor
     * @param scaleY vertical scale factor
     */
    public abstract void scale(float scaleX, float scaleY);

    /**
     * Rotate the following commands
     *
     * @param translateX horizontal translation
     * @param translateY vertical translation
     */
    public abstract void translate(float translateX, float translateY);

    /**
     * Draw an arc
     *
     * @param left
     * @param top
     * @param right
     * @param bottom
     * @param startAngle
     * @param sweepAngle
     */
    public abstract void drawArc(
            float left, float top, float right, float bottom, float startAngle, float sweepAngle);

    /**
     * Draw a sector
     *
     * @param left
     * @param top
     * @param right
     * @param bottom
     * @param startAngle
     * @param sweepAngle
     */
    public abstract void drawSector(
            float left, float top, float right, float bottom, float startAngle, float sweepAngle);

    /**
     * Draw a bitmap
     *
     * @param id
     * @param left
     * @param top
     * @param right
     * @param bottom
     */
    public abstract void drawBitmap(int id, float left, float top, float right, float bottom);

    /**
     * Draw a circle
     *
     * @param centerX
     * @param centerY
     * @param radius
     */
    public abstract void drawCircle(float centerX, float centerY, float radius);

    /**
     * Draw a line
     *
     * @param x1
     * @param y1
     * @param x2
     * @param y2
     */
    public abstract void drawLine(float x1, float y1, float x2, float y2);

    /**
     * Draw an oval
     *
     * @param left
     * @param top
     * @param right
     * @param bottom
     */
    public abstract void drawOval(float left, float top, float right, float bottom);

    /**
     * Draw a path
     *
     * @param id the path id
     * @param start starting point of the path where we start drawing it
     * @param end ending point of the path where we stop drawing it
     */
    public abstract void drawPath(int id, float start, float end);

    /**
     * Draw a rectangle
     *
     * @param left left coordinate of the rectangle
     * @param top top coordinate of the rectangle
     * @param right right coordinate of the rectangle
     * @param bottom bottom coordinate of the rectangle
     */
    public abstract void drawRect(float left, float top, float right, float bottom);

    /** this caches the paint to a paint stack */
    public abstract void savePaint();

    /** This restores the paint form the paint stack */
    public abstract void restorePaint();

    /**
     * Replace the current paint with the PaintBundle
     *
     * @param paintBundle
     */
    public abstract void replacePaint(@NonNull PaintBundle paintBundle);

    /**
     * draw a round rect
     *
     * @param left left coordinate of the rectangle
     * @param top top coordinate of the rectangle
     * @param right right coordinate of the rectangle
     * @param bottom bottom coordinate of the rectangle
     * @param radiusX horizontal radius of the rounded corner
     * @param radiusY vertical radius of the rounded corner
     */
    public abstract void drawRoundRect(
            float left, float top, float right, float bottom, float radiusX, float radiusY);

    /**
     * Draw the text glyphs on the provided path
     *
     * @param textId id of the text
     * @param pathId id of the path
     * @param hOffset horizontal offset
     * @param vOffset vertical offset
     */
    public abstract void drawTextOnPath(int textId, int pathId, float hOffset, float vOffset);

    /**
     * Draws text along a circular arc.
     *
     * <p>Calculates text width with current paint metrics, determines the arc sweep angle based
     * on the final radius ({@code radius + warpRadiusOffset}), and lays out text along an arc
     * centered at ({@code centerX}, {@code centerY}).
     *
     * <p>Angles use standard degrees (0&deg; at 3 o'clock, 90&deg; at 6 o'clock, 180&deg;
     * at 9 o'clock, 270&deg; at 12 o'clock).
     *
     * @param textId id of the text resource to draw
     * @param centerX x-coordinate of the circle center in pixels
     * @param centerY y-coordinate of the circle center in pixels
     * @param radius base radius of the circle in pixels
     * @param startAngle reference angle in degrees for text alignment
     * @param warpRadiusOffset offset added to {@code radius} to adjust the final path radius
     * @param alignment text alignment relative to {@code startAngle}: 0 (START), 1 (CENTER),
     *     2 (END)
     * @param placement arc direction and placement: 0 (OUTSIDE, clockwise), 1 (INSIDE,
     *     counter-clockwise)
     */
    public void drawTextOnCircle(
            int textId,
            float centerX,
            float centerY,
            float radius,
            float startAngle,
            float warpRadiusOffset,
            int alignment,
            int placement) {}

    /**
     * Return the dimensions (left, top, right, bottom). Relative to a drawTextRun x=0, y=0;
     *
     * @param textId
     * @param start
     * @param end if end is -1 it means the whole string
     * @param flags how to measure:
     *     <ul>
     *       <li>TEXT_MEASURE_MONOSPACE_WIDTH - measure as a monospace font
     *       <li>TEXT_MEASURE_FULL_HEIGHT - measure bounds of the given string using the max ascend
     *           and descent of the font (not just of the measured text).
     *       <li>TEXT_MEASURE_SPACES - make sure to include leading/trailing spaces in the measure
     *       <li>TEXT_MEASURE_COMPLEX - complex text
     *     </ul>
     *
     * @param bounds the bounds (left, top, right, bottom)
     */
    public abstract void getTextBounds(
            int textId, int start, int end, int flags, float @NonNull [] bounds);

    /**
     * Compute complex text layout
     *
     * @param textId
     * @param start
     * @param end if end is -1 it means the whole string
     * @param alignment draw the text aligned start/center/end in the available space if > text
     *     length
     * @param overflow overflow behavior when text length > max width
     * @param maxLines maximum number of lines to display
     * @param maxWidth maximum width to layout the text
     * @param flags how to measure:
     *     <ul>
     *       <li>TEXT_MEASURE_MONOSPACE_WIDTH - measure as a monospace font
     *       <li>TEXT_MEASURE_FULL_HEIGHT - measure bounds of the given string using the max ascend
     *           and descent of the font (not just of the measured text).
     *       <li>TEXT_MEASURE_SPACES - make sure to include leading/trailing spaces in the measure
     *       <li>TEXT_MEASURE_COMPLEX - complex text
     *     </ul>
     *
     * @return an instance of a ComputedTextLayout (typically if complex text drawing is used)
     */
    public abstract RcPlatformServices.@Nullable ComputedTextLayout layoutComplexText(
            int textId,
            int start,
            int end,
            int alignment,
            int overflow,
            int maxLines,
            float maxWidth,
            float maxHeight,
            float letterSpacing,
            float lineHeightAdd,
            float lineHeightMultiplier,
            int lineBreakStrategy,
            int hyphenationFrequency,
            int justificationMode,
            boolean useUnderline,
            boolean strikethrough,
            int flags);

    /**
     * Draw a text starting ast x,y
     *
     * @param textId reference to the text
     * @param start
     * @param end
     * @param contextStart
     * @param contextEnd
     * @param x
     * @param y
     * @param rtl
     */
    public abstract void drawTextRun(
            int textId,
            int start,
            int end,
            int contextStart,
            int contextEnd,
            float x,
            float y,
            boolean rtl);

    /**
     * Draw a complex text (multilines, etc.)
     *
     * @param computedTextLayout pre-computed text layout
     */
    public abstract void drawComplexText(
            RcPlatformServices.@Nullable ComputedTextLayout computedTextLayout);

    /**
     * Draw an interpolation between two paths
     *
     * @param path1Id
     * @param path2Id
     * @param tween 0.0 = is path1 1.0 is path2
     * @param start
     * @param end
     */
    public abstract void drawTweenPath(
            int path1Id, int path2Id, float tween, float start, float end);

    /**
     * Interpolate between two path and return the resulting path
     *
     * @param out the interpolated path
     * @param path1 start path
     * @param path2 end path
     * @param tween interpolation value from 0 (start path) to 1 (end path)
     */
    public abstract void tweenPath(int out, int path1, int path2, float tween);

    /**
     * Perform a between two path and return the resulting path
     *
     * @param out the interpolated path
     * @param path1 start path
     * @param path2 end path
     * @param operation 0 = difference , 1 = intersection, 2 = reverse_difference, 3 = union, 4 =
     *     xor
     */
    public abstract void combinePath(int out, int path1, int path2, byte operation);

    /**
     * This applies changes to the current paint
     *
     * @param mPaintData the list of changes
     */
    public abstract void applyPaint(@NonNull PaintBundle mPaintData);

    /**
     * Scale the rendering by scaleX and saleY (1.0 = no scale). Scaling is done about
     * centerX,centerY.
     *
     * @param scaleX
     * @param scaleY
     * @param centerX
     * @param centerY
     */
    public abstract void matrixScale(float scaleX, float scaleY, float centerX, float centerY);

    /**
     * Translate the rendering
     *
     * @param translateX
     * @param translateY
     */
    public abstract void matrixTranslate(float translateX, float translateY);

    /**
     * Skew the rendering
     *
     * @param skewX
     * @param skewY
     */
    public abstract void matrixSkew(float skewX, float skewY);

    /**
     * Rotate the rendering. Note rotates are cumulative.
     *
     * @param rotate angle to rotate
     * @param pivotX x-coordinate about which to rotate
     * @param pivotY y-coordinate about which to rotate
     */
    public abstract void matrixRotate(float rotate, float pivotX, float pivotY);

    /** Save the current state of the transform */
    public abstract void matrixSave();

    /** Restore the previously saved state of the transform */
    public abstract void matrixRestore();

    /**
     * Set the clip to a rectangle. Drawing outside the current clip region will have no effect
     *
     * @param left
     * @param top
     * @param right
     * @param bottom
     */
    public abstract void clipRect(float left, float top, float right, float bottom);

    /**
     * Clip based on a path.
     *
     * @param pathId
     * @param regionOp
     */
    public abstract void clipPath(int pathId, int regionOp);

    /**
     * Clip based ona round rect
     *
     * @param width
     * @param height
     * @param topStart
     * @param topEnd
     * @param bottomStart
     * @param bottomEnd
     */
    public abstract void roundedClipRect(
            float width,
            float height,
            float topStart,
            float topEnd,
            float bottomStart,
            float bottomEnd);

    /** Reset the paint */
    public abstract void reset();

    /**
     * Returns true if the context is in debug mode
     *
     * @return true if in debug mode, false otherwise
     */
    public boolean isDebug() {
        return mContext.isBasicDebug();
    }

    /**
     * Returns true if layout animations are enabled
     *
     * @return true if animations are enabled, false otherwise
     */
    public boolean isAnimationEnabled() {
        return mContext.isAnimationEnabled();
    }

    /**
     * Utility function to log comments
     *
     * @param content the content to log
     */
    public void log(@NonNull String content) {
        System.out.println("[LOG] " + content);
    }

    /** Indicates the document needs to be repainted */
    public void needsRepaint() {
        mNeedsRepaint = true;
    }

    /**
     * Repaint in the given time
     *
     * @param seconds the delay in seconds to the next render loop pass
     */
    public void wakeIn(float seconds) {
        mContext.mRemoteComposeState.wakeIn(seconds);
    }

    /**
     * Starts a graphics layer
     *
     * @param w
     * @param h
     */
    public abstract void startGraphicsLayer(int w, int h);

    /**
     * Starts a graphics layer
     *
     * @param attributes
     */
    public abstract void setGraphicsLayer(@NonNull HashMap<Integer, Object> attributes);

    /** Ends a graphics layer */
    public abstract void endGraphicsLayer();

    public boolean isVisualDebug() {
        return mContext.isVisualDebug();
    }

    /**
     * Returns a String from an id
     *
     * @param id
     * @return the string if found
     */
    public abstract @Nullable String getText(int id);

    /**
     * Returns true if the document has been encoded for at least the given version MAJOR.MINOR
     *
     * @param major major version number
     * @param minor minor version number
     * @param patch patch version number
     * @return true if the document was written at least with the given version
     */
    public boolean supportsVersion(int major, int minor, int patch) {
        return mContext.supportsVersion(major, minor, patch);
    }

    /**
     * Sets the Matrix from the path
     *
     * @param pathId id of the path
     * @param fraction fractional position in the path to use
     * @param vOffset vertical offset
     * @param flags flags
     */
    public abstract void matrixFromPath(int pathId, float fraction, float vOffset, int flags);

    /**
     * Store the geometry of a 2D vertex mesh.
     *
     * <p>The engine does all the work - expression evaluation, half float widening, expanding a
     * layout into a triangle list - and hands the backend flat arrays already in the shape {@code
     * Canvas.drawVertices} and {@code SkVertices} want, so a backend copies rather than converts.
     * Interleaved x,y is {@code SkPoint[]}; packed ARGB in an int32 is exactly {@code SkColor}'s
     * layout.
     *
     * <p>Separate from {@link #drawMesh} because a mesh defined once and drawn repeatedly under
     * different transforms should upload its vertices once. Backends that can cache get that for
     * free; backends that cannot may treat this as a store and do the work in {@link #drawMesh}.
     *
     * <p>An empty array means the channel is absent.
     *
     * @param meshId the id to store the mesh under
     * @param layout the mesh layout (one of {@code Mesh2DGenerator.LAYOUT_*})
     * @param uCount samples along u
     * @param vCount samples along v
     * @param verts x,y interleaved
     * @param uv u,v interleaved, normalised 0..1 with (0,0) at the top left, or empty
     * @param colors packed ARGB per vertex, or empty
     * @param indices triangle list
     */
    public void setMesh(
            int meshId,
            int layout,
            int uCount,
            int vCount,
            float @NonNull [] verts,
            float @NonNull [] uv,
            int @NonNull [] colors,
            int @NonNull [] indices) {}

    /**
     * Draw a 2D vertex mesh previously stored by {@link #setMesh}.
     *
     * <p><b>This must leave the paint exactly as it found it.</b> Whatever it sets - shader, blend
     * mode, style, colour - must be restored before it returns, including when the draw throws, and
     * a draw that follows it must render identically whether or not a mesh was drawn in between.
     * This is a hard requirement rather than a nicety: paint is canvas state, and a backend that
     * borrows it must give it back. Nothing errors when it does not; the shapes are all correct and
     * simply the wrong colour, which is the hardest kind of defect to attribute.
     *
     * <p>A mesh draw is not a paint command. It composes with {@code save}/{@code restore} exactly
     * as {@code drawRect} does, and a document should never need to wrap it in a save block
     * defensively.
     *
     * @param meshId the mesh to draw
     * @param blend how vertex colour and texel combine
     * @param imageId the bitmap to sample, 0 for untextured
     */
    public void drawMesh(int meshId, int blend, int imageId) {}

    /**
     * Multiply the local frame of a 2D mesh at {@code (u, v)} into the current canvas matrix.
     *
     * @param meshId the mesh to sample
     * @param u the u parameter, 0..1
     * @param v the v parameter, 0..1
     * @param flags which parts of the local frame to apply
     */
    public void matrixFromMesh(int meshId, float u, float v, int flags) {}

    /**
     * Redirect drawing to a bitmap (0 = back to main canvas)
     *
     * @param bitmapId id of bitmap to draw to or 0 to draw to the canvas
     * @param mode flags support init of bitmap 0 = clear to color, 1 = no clear
     * @param color set the initial color of the bitmap
     */
    public abstract void drawToBitmap(int bitmapId, int mode, int color);

    /**
     * Set the measure version
     *
     * @param measureVersion
     */
    public void setMeasureVersion(int measureVersion) {
        mMeasureVersion = measureVersion;
    }

    /**
     * Get the measure version
     *
     * @return
     */
    public int getMeasureVersion() {
        return mMeasureVersion;
    }

    /**
     * Return true if the provided feature is enabled in the document
     *
     * @param feature feature id
     * @return
     */
    public boolean useFeature(short feature) {
        return mContext.useFeature(feature);
    }

    /**
     * Return current density
     *
     * @return
     */
    public float getDensity() {
        return mContext.getDensity();
    }

    /**
     * Return density behavior
     *
     * @return
     */
    public int getDensityBehavior() {
        return mContext.mDocument.mDensityBehavior;
    }

    private final java.util.ArrayList<Boolean> mOffscreenClipStack = new java.util.ArrayList<>();
    private final java.util.ArrayList<Component>
            mOffscreenCompStack = new java.util.ArrayList<>();
    private final java.util.ArrayList<Integer> mOffscreenBitmapIdStack =
            new java.util.ArrayList<>();
    private @Nullable Component mOffscreenComponent = null;
    private int mOffscreenBitmapId = 0;

    /** Releases any active offscreen bitmaps back to the offscreen bitmap pool. */
    public void releaseOffscreenBitmaps() {
        androidx.compose.remote.core.operations.BitmapData.releaseOffscreenBitmaps(mContext);
    }

    /** Called at the end of a frame after all operations have been painted. */
    public void endFrame() {}

    /**
     * Pushes an offscreen target component, bitmap ID, and clip flag onto the offscreen rendering
     * stack.
     *
     * @param component the component currently being rendered offscreen, or null
     * @param bitmapId the bitmap ID of the offscreen target
     * @param clipped true if a clip rect was pushed on the offscreen canvas
     */
    public void pushOffscreenTarget(@Nullable Component component,
            int bitmapId,
            boolean clipped) {
        mOffscreenCompStack.add(mOffscreenComponent);
        mOffscreenBitmapIdStack.add(mOffscreenBitmapId);
        mOffscreenClipStack.add(clipped);
        mOffscreenComponent = component;
        mOffscreenBitmapId = bitmapId;
    }

    /**
     * Pops the current offscreen target component and returns whether a clip rect was pushed.
     *
     * @return true if a clip rect was pushed when this offscreen target was entered
     */
    @SuppressWarnings("ListRemoveAmbiguous")
    public boolean popOffscreenTarget() {
        mOffscreenComponent =
                mOffscreenCompStack.isEmpty()
                        ? null
                        : mOffscreenCompStack.remove(mOffscreenCompStack.size() - 1);
        mOffscreenBitmapId =
                mOffscreenBitmapIdStack.isEmpty()
                        ? 0
                        : mOffscreenBitmapIdStack.remove(mOffscreenBitmapIdStack.size() - 1);
        return !mOffscreenClipStack.isEmpty()
                && mOffscreenClipStack.remove(mOffscreenClipStack.size() - 1);
    }

    /**
     * Returns whether there is an active component offscreen target on the stack.
     *
     * @return true if currently inside a component offscreen target
     */
    public boolean hasActiveOffscreenTarget() {
        return mOffscreenBitmapId != 0 || !mOffscreenBitmapIdStack.isEmpty();
    }

    /**
     * Returns the bitmap ID of the enclosing offscreen target, or 0 if targeting the main canvas.
     *
     * @return the enclosing offscreen bitmap ID, or 0
     */
    public int getOffscreenBitmapId() {
        return mOffscreenBitmapId;
    }

    /**
     * Sets the component currently being rendered to an offscreen bitmap.
     *
     * @param component the offscreen target component, or null
     */
    public void setOffscreenComponent(@Nullable Component component) {
        mOffscreenComponent = component;
    }

    /**
     * Returns the component currently being rendered to an offscreen bitmap, if any.
     *
     * @return the offscreen target component, or null
     */
    public @Nullable Component getOffscreenComponent() {
        return mOffscreenComponent;
    }
}
