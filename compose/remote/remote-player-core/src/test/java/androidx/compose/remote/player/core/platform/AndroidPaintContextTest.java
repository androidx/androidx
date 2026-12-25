/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.remote.player.core.platform;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import androidx.compose.remote.core.Limits;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RcPlatformServices;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.layout.managers.CoreText;
import androidx.compose.remote.core.operations.layout.managers.TextStyle;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AndroidPaintContextTest {

    private AndroidRemoteContext mRemoteContext;
    private Canvas mCanvas;
    private AndroidPaintContext mPaintContext;

    @Before
    public void setUp() {
        mRemoteContext = new AndroidRemoteContext();
        Bitmap bitmap = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888);
        mCanvas = new Canvas(bitmap);
        mPaintContext = new AndroidPaintContext(mRemoteContext, mCanvas);
    }

    @Test
    public void getTightBoundingBox_textEndingWithNewline_doesNotThrow() {
        // A trailing newline yields an empty last line whose predecessor ends at the end of the
        // text; this used to read one character past the end when editing multi-line text.
        TextPaint paint = new TextPaint();
        String text = "first\nsecond\n";
        StaticLayout staticLayout =
                StaticLayout.Builder.obtain(text, 0, text.length(), paint, 500)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build();
        Rect bounds = new Rect();

        boolean hyphenated = mPaintContext.getTightBoundingBox(staticLayout, bounds);

        assertFalse(hyphenated);
        assertTrue(bounds.height() > 0);
    }

    @Test
    public void isLineHyphenated_emptyText_isFalse() {
        TextPaint paint = new TextPaint();
        StaticLayout staticLayout =
                StaticLayout.Builder.obtain("", 0, 0, paint, 500)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build();

        assertFalse(mPaintContext.isLineHyphenated(staticLayout, "", 0));
    }

    @Test
    public void testAndroidComputedTextLayout_properties() {
        TextPaint paint = new TextPaint();
        StaticLayout staticLayout =
                StaticLayout.Builder.obtain("Test", 0, 4, paint, 500)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build();

        AndroidComputedTextLayout layout =
                new AndroidComputedTextLayout(staticLayout, 25f, 100f, 50f, 1, false);

        assertEquals(staticLayout, layout.get());
        assertEquals(25f, layout.getLeft(), 0.001f);
        assertEquals(100f, layout.getWidth(), 0.001f);
        assertEquals(50f, layout.getHeight(), 0.001f);
        assertEquals(1, layout.getVisibleLineCount());
        assertFalse(layout.isHyphenatedText());
    }

    @Test
    public void testLayoutComplexText_centeredSingleLine_hasValidLeftAndPositiveWidth() {
        String text = "label";
        int textId = 1;
        mRemoteContext.loadText(textId, text);

        float maxWidth = 500f;
        RcPlatformServices.ComputedTextLayout layout =
                mPaintContext.layoutComplexText(
                        textId,
                        0,
                        text.length(),
                        CoreText.TEXT_ALIGN_CENTER,
                        CoreText.OVERFLOW_ELLIPSIS,
                        1,
                        maxWidth,
                        500f,
                        0f,
                        0f,
                        1f,
                        0,
                        0,
                        0,
                        false,
                        false,
                        0);

        assertNotNull(layout);
        AndroidComputedTextLayout androidLayout = (AndroidComputedTextLayout) layout;

        // Centered text inside a 500px container must have a positive left offset.
        assertTrue(
                "Centered text should have left offset > 0",
                androidLayout.getLeft() > 0f);

        // Width must be positive (maxRight - minLeft) and tightly bounded.
        assertTrue(
                "Tight bounding width must be positive",
                androidLayout.getWidth() > 0f);
        assertTrue(
                "Tight bounding width should be significantly smaller than maxWidth",
                androidLayout.getWidth() < maxWidth);

        assertEquals(1, androidLayout.getVisibleLineCount());
    }

    @Test
    public void testLayoutComplexText_multilineCentered_calculatesTightBounds() {
        String text = "First Line\nSecond Line";
        int textId = 2;
        mRemoteContext.loadText(textId, text);

        float maxWidth = 500f;
        RcPlatformServices.ComputedTextLayout layout =
                mPaintContext.layoutComplexText(
                        textId,
                        0,
                        text.length(),
                        CoreText.TEXT_ALIGN_CENTER,
                        CoreText.OVERFLOW_ELLIPSIS,
                        2,
                        maxWidth,
                        500f,
                        0f,
                        0f,
                        1f,
                        0,
                        0,
                        0,
                        false,
                        false,
                        0);

        assertNotNull(layout);
        AndroidComputedTextLayout androidLayout = (AndroidComputedTextLayout) layout;

        assertTrue(
                "Multiline centered text should have left offset > 0",
                androidLayout.getLeft() > 0f);
        assertTrue(
                "Multiline tight bounding width must be positive",
                androidLayout.getWidth() > 0f);
        assertEquals(2, androidLayout.getVisibleLineCount());
    }

    @Test
    public void testLayoutComplexText_startAligned_hasZeroLeftOffset() {
        String text = "Start Aligned";
        int textId = 3;
        mRemoteContext.loadText(textId, text);

        float maxWidth = 500f;
        RcPlatformServices.ComputedTextLayout layout =
                mPaintContext.layoutComplexText(
                        textId,
                        0,
                        text.length(),
                        CoreText.TEXT_ALIGN_START,
                        CoreText.OVERFLOW_ELLIPSIS,
                        1,
                        maxWidth,
                        500f,
                        0f,
                        0f,
                        1f,
                        0,
                        0,
                        0,
                        false,
                        false,
                        0);

        assertNotNull(layout);
        AndroidComputedTextLayout androidLayout = (AndroidComputedTextLayout) layout;

        // LTR start-aligned text starts at x = 0.
        assertEquals(0f, androidLayout.getLeft(), 0.001f);
        assertTrue(
                "Tight bounding width must be positive",
                androidLayout.getWidth() > 0f);
    }

    @Test
    public void testDrawComplexText_rendersWithoutError() {
        String text = "Centered Render";
        int textId = 4;
        mRemoteContext.loadText(textId, text);

        RcPlatformServices.ComputedTextLayout layout =
                mPaintContext.layoutComplexText(
                        textId,
                        0,
                        text.length(),
                        CoreText.TEXT_ALIGN_CENTER,
                        CoreText.OVERFLOW_ELLIPSIS,
                        1,
                        500f,
                        500f,
                        0f,
                        0f,
                        1f,
                        0,
                        0,
                        0,
                        false,
                        false,
                        0);

        assertNotNull(layout);
        // Ensure drawComplexText executes and translates canvas cleanly without exceptions
        mPaintContext.drawComplexText(layout);
    }

    @Test
    public void testDrawToBitmap_lazilyAcquiresAndReusesPooledBitmaps() {
        int bitmapId1 = 42;
        int bitmapId2 = 43;

        androidx.compose.remote.core.operations.BitmapData bd1 =
                new androidx.compose.remote.core.operations.BitmapData(
                        bitmapId1,
                        androidx.compose.remote.core.operations.BitmapData.TYPE_RAW8888,
                        (short) 1,
                        androidx.compose.remote.core.operations.BitmapData
                                .ENCODING_COMPONENT_OFFSCREEN_BUFFER,
                        (short) 1,
                        new byte[0]);
        androidx.compose.remote.core.operations.BitmapData bd2 =
                new androidx.compose.remote.core.operations.BitmapData(
                        bitmapId2,
                        androidx.compose.remote.core.operations.BitmapData.TYPE_RAW8888,
                        (short) 1,
                        androidx.compose.remote.core.operations.BitmapData
                                .ENCODING_COMPONENT_OFFSCREEN_BUFFER,
                        (short) 1,
                        new byte[0]);

        // Before a component is active, applying bd1 does not allocate a dummy 1x1 bitmap
        bd1.apply(mRemoteContext);
        assertEquals(null, mRemoteContext.mRemoteComposeState.getFromId(bitmapId1));

        // Simulate active component with runtime dimensions 320x90
        androidx.compose.remote.core.operations.layout.Component comp =
                new androidx.compose.remote.core.operations.layout.Component(
                        null, 10, -1, 0f, 0f, 320f, 90f);
        mRemoteContext.mLastComponent = comp;

        bd1.apply(mRemoteContext);
        mPaintContext.drawToBitmap(bitmapId1, 0, 0);
        mPaintContext.drawToBitmap(0, 0, 0);

        assertEquals(320, bd1.getWidth());
        assertEquals(90, bd1.getHeight());
        Bitmap firstAllocated = (Bitmap) mRemoteContext.mRemoteComposeState.getFromId(bitmapId1);
        assertNotNull(firstAllocated);
        assertEquals(320, firstAllocated.getWidth());
        assertEquals(90, firstAllocated.getHeight());

        // Simulate larger component (480x120): pool allocates a larger 480x120 bitmap
        comp.setWidth(480f);
        comp.setHeight(120f);
        bd1.apply(mRemoteContext);
        mPaintContext.drawToBitmap(bitmapId1, 0, 0);
        mPaintContext.drawToBitmap(0, 0, 0);

        assertEquals(480, bd1.getWidth());
        assertEquals(120, bd1.getHeight());
        Bitmap largerAllocated = (Bitmap) mRemoteContext.mRemoteComposeState.getFromId(bitmapId1);
        assertNotNull(largerAllocated);
        assertEquals(480, largerAllocated.getWidth());
        assertEquals(120, largerAllocated.getHeight());

        // Simulate next frame reset() and a smaller component (200x60) on a different bitmapId2:
        // The pool should reuse the existing 480x120 bitmap without allocating a new one!
        mPaintContext.reset();
        comp.setWidth(200f);
        comp.setHeight(60f);
        bd2.apply(mRemoteContext);
        mPaintContext.drawToBitmap(bitmapId2, 0, 0);
        mPaintContext.drawToBitmap(0, 0, 0);

        assertEquals(200, bd2.getWidth());
        assertEquals(60, bd2.getHeight());
        Bitmap reusedFromPool = (Bitmap) mRemoteContext.mRemoteComposeState.getFromId(bitmapId2);
        assertNotNull(reusedFromPool);
        assertEquals(largerAllocated, reusedFromPool);
        assertEquals(480, reusedFromPool.getWidth());
        assertEquals(120, reusedFromPool.getHeight());
    }

    @Test
    public void testLoadBitmap_zeroDimensions_updatesBitmapDataFromLoadedAndOverriddenBitmap() {
        boolean originalEnableImageUrls = Limits.ENABLE_IMAGE_URLS;
        try {
            Limits.ENABLE_IMAGE_URLS = true;
            int bitmapId = 77;
            byte[] urlBytes = "https://example.com/pic.png".getBytes(StandardCharsets.UTF_8);

            Bitmap sourceBitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            sourceBitmap.compress(Bitmap.CompressFormat.PNG, 100, bos);
            byte[] pngBytes = bos.toByteArray();

            mRemoteContext.setBitmapLoader(url -> new ByteArrayInputStream(pngBytes));

            BitmapData bd =
                    new BitmapData(
                            bitmapId,
                            BitmapData.TYPE_PNG,
                            (short) 0,
                            BitmapData.ENCODING_URL,
                            (short) 0,
                            urlBytes);
            bd.apply(mRemoteContext);

            assertEquals(64, bd.getWidth());
            assertEquals(48, bd.getHeight());

            // Overriding with a differently sized bitmap updates BitmapData dimensions too
            Bitmap overrideBitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888);
            mRemoteContext.overrideData(bitmapId, overrideBitmap);
            assertEquals(120, bd.getWidth());
            assertEquals(80, bd.getHeight());
        } finally {
            Limits.ENABLE_IMAGE_URLS = originalEnableImageUrls;
        }
    }

    @Test
    public void testLayoutComplexText_withLineHeight_setsSpacingFromFontSize() {
        mPaintContext.mPaint.setTextSize(32f);

        int textId = 80;
        String text = "A\nB";
        mRemoteContext.loadText(textId, text);

        AndroidComputedTextLayout layout =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_CLIP,
                                Integer.MAX_VALUE,
                                500f,
                                500f,
                                0f,
                                4f,
                                1.125f,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX);

        Paint.FontMetricsInt fontMetrics = layout.get().getPaint().getFontMetricsInt();
        assertEquals(
                40f - (fontMetrics.descent - fontMetrics.ascent),
                layout.get().getSpacingAdd(),
                0.001f);
        assertEquals(1f, layout.get().getSpacingMultiplier(), 0.001f);
    }

    @Test
    public void testLayoutComplexText_withoutLineHeight_keepsDefaultSpacing() {
        mPaintContext.mPaint.setTextSize(32f);

        int textId = 81;
        String text = "A\nB";
        mRemoteContext.loadText(textId, text);

        AndroidComputedTextLayout layout =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_CLIP,
                                Integer.MAX_VALUE,
                                500f,
                                500f,
                                0f,
                                Float.NaN,
                                Float.NaN,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX);

        assertEquals(0f, layout.get().getSpacingAdd(), 0.001f);
        assertEquals(1f, layout.get().getSpacingMultiplier(), 0.001f);
    }

    @Test
    public void testLayoutComplexText_relativeToFontHeightFlag_setsSpacingMultiplier() {
        mPaintContext.mPaint.setTextSize(32f);

        int textId = 82;
        String text = "A\nB";
        mRemoteContext.loadText(textId, text);

        int flags =
                PaintContext.TEXT_COMPLEX | PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT;
        AndroidComputedTextLayout layout =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_CLIP,
                                Integer.MAX_VALUE,
                                500f,
                                500f,
                                0f,
                                0f,
                                1.125f,
                                0,
                                0,
                                0,
                                false,
                                false,
                                flags);

        assertEquals(0f, layout.get().getSpacingAdd(), 0.001f);
        assertEquals(1.125f, layout.get().getSpacingMultiplier(), 0.001f);
    }

    @Test
    public void testCoreTextAutosize_respectsMaxLinesWithoutEllipsisInStaticLayout()
            throws Exception {
        int textId = 83;
        mRemoteContext.loadText(
                textId,
                "When is your flight to Haleiwa? To be best able to help you, I need to know the"
                        + " date of your flight.");
        mRemoteContext.setPaintContext(mPaintContext);

        CoreText coreText =
                new CoreText(
                        null,
                        1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        textId,
                        0xFF000000,
                        -1,
                        42f,
                        28f,
                        112f,
                        0,
                        TextStyle.DEFAULT_FONT_WEIGHT,
                        -1,
                        CoreText.TEXT_ALIGN_CENTER,
                        CoreText.OVERFLOW_ELLIPSIS,
                        7,
                        0f,
                        Float.NaN,
                        Float.NaN,
                        0,
                        0,
                        0,
                        false,
                        false,
                        null,
                        null,
                        true,
                        0,
                        -1);
        coreText.updateVariables(mRemoteContext);
        coreText.computeWrapSize(
                mPaintContext,
                0f,
                543f,
                0f,
                1100f,
                true,
                true,
                new MeasurePass(),
                new Size(0f, 0f));

        Field layoutField = CoreText.class.getDeclaredField("mComputedTextLayout");
        layoutField.setAccessible(true);
        AndroidComputedTextLayout computed = (AndroidComputedTextLayout) layoutField.get(coreText);
        assertNotNull(computed);
        StaticLayout staticLayout = computed.get();
        int lineCount = staticLayout.getLineCount();
        assertTrue("Expected <= 7 lines, got " + lineCount, lineCount <= 7);
        assertEquals(0, staticLayout.getEllipsisCount(lineCount - 1));
    }

    @Test
    @Config(sdk = 35)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void testSaveAndRestorePaint_doesNotLeakNativeColorFilterAfterClear() {
        Bitmap bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        AndroidPaintContext paintContext = new AndroidPaintContext(mRemoteContext, canvas);

        // Prime save/restore once so any pool has a recycled Paint.
        paintContext.savePaint();
        paintContext.restorePaint();

        // 1. Draw with a PorterDuffColorFilter (like RemoteIcon / RemoteVectorGlyph tinting).
        paintContext.mPaint.setColor(0xFFFFFFFF);
        paintContext.mPaint.setColorFilter(
                new PorterDuffColorFilter(0xFF6750A4, PorterDuff.Mode.SRC_IN));
        paintContext.drawRect(0f, 0f, 10f, 10f);
        assertEquals(0xFF6750A4, bitmap.getPixel(5, 5));

        // 2. Clear ColorFilter (lazy native update), then save/restore before drawing, AND also
        // test save/restore while ColorFilter is active followed by clearing ColorFilter.
        paintContext.savePaint();
        paintContext.mPaint.reset();
        paintContext.mPaint.setColor(0xFF0000FF);
        paintContext.drawRect(10f, 0f, 20f, 10f);
        paintContext.restorePaint();

        // Clear ColorFilter and draw a new solid rect — must NOT retain the previous purple tint.
        paintContext.mPaint.setColorFilter(null);
        paintContext.mPaint.setColor(0xFFE0F3FF);
        paintContext.drawRect(0f, 10f, 10f, 20f);
        assertEquals(
                "Cleared ColorFilter must not leak after savePaint/restorePaint",
                0xFFE0F3FF,
                bitmap.getPixel(5, 15));

        // Now test clearing ColorFilter BEFORE savePaint/restorePaint (deferred native flush).
        paintContext.mPaint.setColor(0xFFFFFFFF);
        paintContext.mPaint.setColorFilter(
                new PorterDuffColorFilter(0xFF49454F, PorterDuff.Mode.SRC_IN));
        paintContext.drawRect(0f, 0f, 10f, 10f);
        assertEquals(0xFF49454F, bitmap.getPixel(5, 5));

        paintContext.mPaint.setColorFilter(null);
        paintContext.savePaint();
        paintContext.mPaint.reset();
        paintContext.mPaint.setColor(0xFF00FF00);
        paintContext.restorePaint();

        paintContext.mPaint.setColor(0xFFE0F3FF);
        paintContext.drawRect(10f, 10f, 20f, 20f);
        assertEquals(
                "Deferred clear ColorFilter must not leak across savePaint/restorePaint",
                0xFFE0F3FF,
                bitmap.getPixel(15, 15));
    }

    @Test
    @Config(sdk = 35)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void testLayoutComplexText_autosizeReusesScratchPaint_nonAutosizeStaysIndependent() {
        int textId = 84;
        String text = "Hello Remote Compose";
        mRemoteContext.loadText(textId, text);

        mPaintContext.mPaint.setColor(0xFF111111);
        mPaintContext.mPaint.setTextSize(18f);
        AndroidComputedTextLayout probe1 =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_CLIP,
                                2,
                                300f,
                                100f,
                                0f,
                                Float.NaN,
                                Float.NaN,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX | PaintContext.TEXT_MEASURE_AUTOSIZE);

        mPaintContext.mPaint.setTextSize(26f);
        AndroidComputedTextLayout probe2 =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_CLIP,
                                2,
                                300f,
                                100f,
                                0f,
                                Float.NaN,
                                Float.NaN,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX | PaintContext.TEXT_MEASURE_AUTOSIZE);

        assertNotNull(probe1);
        assertNotNull(probe2);
        assertTrue(
                "Autosize probes should share a scratch TextPaint",
                probe1.get().getPaint() == probe2.get().getPaint());

        // Non-autosize drawable layouts must keep independent TextPaints so a later text layout
        // does not mutate an earlier cached StaticLayout's paint.
        mPaintContext.mPaint.setColor(0xFFFF0000);
        mPaintContext.mPaint.setTextSize(14f);
        AndroidComputedTextLayout layout1 =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_ELLIPSIS,
                                2,
                                300f,
                                100f,
                                0f,
                                Float.NaN,
                                Float.NaN,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX);

        mPaintContext.mPaint.setColor(0xFF0000FF);
        mPaintContext.mPaint.setTextSize(32f);
        AndroidComputedTextLayout layout2 =
                (AndroidComputedTextLayout)
                        mPaintContext.layoutComplexText(
                                textId,
                                0,
                                text.length(),
                                CoreText.TEXT_ALIGN_START,
                                CoreText.OVERFLOW_ELLIPSIS,
                                2,
                                300f,
                                100f,
                                0f,
                                Float.NaN,
                                Float.NaN,
                                0,
                                0,
                                0,
                                false,
                                false,
                                PaintContext.TEXT_COMPLEX);

        assertNotNull(layout1);
        assertNotNull(layout2);
        assertTrue(
                "Drawable StaticLayouts must not share a mutable TextPaint",
                layout1.get().getPaint() != layout2.get().getPaint());
        assertEquals(0xFFFF0000, layout1.get().getPaint().getColor());
        assertEquals(14f, layout1.get().getPaint().getTextSize(), 0.001f);
        assertEquals(0xFF0000FF, layout2.get().getPaint().getColor());
        assertEquals(32f, layout2.get().getPaint().getTextSize(), 0.001f);
    }

    @Test
    public void testSetTypefaceResolver_incrementsTextLayoutVersion() {
        int initialVersion = mPaintContext.getTextLayoutVersion();
        mPaintContext.setTypefaceResolver(new DefaultTypefaceResolver(mRemoteContext));
        assertTrue(mPaintContext.getTextLayoutVersion() > initialVersion);
    }
}
