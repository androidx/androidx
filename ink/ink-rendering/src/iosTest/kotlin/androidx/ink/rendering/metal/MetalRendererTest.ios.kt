/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.rendering.metal

import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.ExperimentalInkCrossPlatformRenderingApi
import androidx.ink.brush.TextureImageStore
import androidx.ink.geometry.AffineTransform
import androidx.ink.rendering.test.AbstractStrokeRendererTest
import androidx.ink.storage.decode
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import androidx.kruth.assertThat
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGImageRelease
import platform.CoreImage.CIContext
import platform.CoreImage.CIImage
import platform.CoreImage.createCGImage
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSHashTable
import platform.Foundation.NSRunLoop
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Metal.MTLClearColorMake
import platform.Metal.MTLCreateSystemDefaultDevice
import platform.Metal.MTLLoadActionClear
import platform.Metal.MTLPixelFormatBGRA8Unorm_sRGB
import platform.Metal.MTLPixelFormatDepth32Float_Stencil8
import platform.Metal.MTLRenderCommandEncoderProtocol
import platform.Metal.MTLRenderPassDescriptor
import platform.Metal.MTLStorageModePrivate
import platform.Metal.MTLStoreActionDontCare
import platform.Metal.MTLStoreActionStore
import platform.Metal.MTLTextureDescriptor
import platform.Metal.MTLTextureProtocol
import platform.Metal.MTLTextureUsageRenderTarget
import platform.Metal.MTLTextureUsageShaderRead
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

@OptIn(
    ExperimentalInkAnimationApi::class,
    ExperimentalInkCrossPlatformRenderingApi::class,
    ExperimentalForeignApi::class,
)
class MetalRendererTest : AbstractStrokeRendererTest() {

    override fun loadCursiveHelloInputs(): ImmutableStrokeInputBatch {
        val path =
            checkNotNull(findPathForResource("cursive_stylus", "inputbatch")) {
                "Could not find cursive_stylus.inputbatch in the test bundle."
            }
        val nsData = checkNotNull(NSData.dataWithContentsOfFile(path))
        val bytes = ByteArray(nsData.length.toInt())
        if (bytes.isNotEmpty()) {
            bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), nsData.bytes, nsData.length) }
        }
        return StrokeInputBatch.decode(bytes)
    }

    private fun findPathForResource(name: String, extension: String): String =
        checkNotNull(
            // Resources are packed into bundles differently across different build systems, so look
            // at all bundles and use the first one that has the file being looked up. This looks
            // for the file in the root directory of each bundle.
            @Suppress("UNCHECKED_CAST") // Kotlin doesn't understand the type of NSBundle.allBundles
            (NSBundle.allBundles as List<NSBundle>).firstNotNullOfOrNull {
                it.pathForResource(name, ofType = extension)
            }
        ) {
            "Could not find resource $name.$extension in any bundles."
        }

    private val device =
        checkNotNull(MTLCreateSystemDefaultDevice()) { "Could not create Metal device." }
    private val commandQueue =
        checkNotNull(device.newCommandQueue()) { "Could not create Metal command queue." }
    private val checkerboardUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("checkerboard", "png"))
    }
    private val circleUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("circle", "png"))
    }
    private val airplaneEmojiUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("airplane_emoji", "png"))
    }
    private val poopEmojiUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("poop_emoji", "png"))
    }
    private val numbers32x3260framesUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("numbers_32x32_60frames", "png"))
    }
    private val solidGray41UIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("solid_gray_41", "png"))
    }
    private val solidGreenUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("solid_green", "png"))
    }
    private val solidRedHalfAlphaUIImage: UIImage by lazy {
        UIImage(contentsOfFile = findPathForResource("solid_red_half_alpha", "png"))
    }
    private val defaultTextureStore = TextureImageStore { id ->
        when (id) {
            TEXTURE_ID_CHECKERBOARD -> checkerboardUIImage
            TEXTURE_ID_CIRCLE -> circleUIImage
            TEXTURE_ID_AIRPLANE_EMOJI -> airplaneEmojiUIImage
            TEXTURE_ID_POOP_EMOJI -> poopEmojiUIImage
            TEXTURE_ID_NUMBERS_32X32_60FRAMES -> numbers32x3260framesUIImage
            TEXTURE_ID_SOLID_GRAY_41 -> solidGray41UIImage
            TEXTURE_ID_SOLID_GREEN -> solidGreenUIImage
            TEXTURE_ID_SOLID_RED_HALF_ALPHA -> solidRedHalfAlphaUIImage
            else -> null
        }
    }
    private val defaultRenderer by lazy {
        MetalRenderer(
            device,
            MTLPixelFormatBGRA8Unorm_sRGB,
            MTLPixelFormatDepth32Float_Stencil8,
            sampleCount = null,
            textureImageStore = defaultTextureStore,
        )
    }

    fun MTLTextureProtocol.toImage(): UIImage {
        val ciImage =
            checkNotNull(
                CIImage.imageWithMTLTexture(
                    this as objcnames.protocols.MTLTextureProtocol,
                    options = null,
                )
            )
        // Metal is Y-down while Core Image is Y-up, so we need to flip the image vertically.
        val flippedImage = ciImage.imageByApplyingTransform(CGAffineTransformMakeScale(1.0, -1.0))
        val cgImage =
            checkNotNull(
                CIContext.context().createCGImage(flippedImage, fromRect = flippedImage.extent)
            )
        return try {
            UIImage(cgImage)
        } finally {
            CGImageRelease(cgImage)
        }
    }

    fun renderToImage(
        width: Int,
        height: Int,
        block: (MetalRenderer, MTLRenderCommandEncoderProtocol) -> Unit,
    ): UIImage {
        return renderToImage(width, height, defaultTextureStore, block)
    }

    fun renderToImage(
        width: Int,
        height: Int,
        textureStore: TextureImageStore,
        block: (MetalRenderer, MTLRenderCommandEncoderProtocol) -> Unit,
    ): UIImage {
        val renderer =
            if (textureStore === defaultTextureStore) {
                defaultRenderer
            } else {
                MetalRenderer(
                    device,
                    MTLPixelFormatBGRA8Unorm_sRGB,
                    MTLPixelFormatDepth32Float_Stencil8,
                    sampleCount = null,
                    textureImageStore = textureStore,
                )
            }
        return renderToImage(width, height, renderer, block)
    }

    private fun renderToImage(
        width: Int,
        height: Int,
        renderer: MetalRenderer,
        block: (MetalRenderer, MTLRenderCommandEncoderProtocol) -> Unit,
    ): UIImage {
        val colorTexture =
            checkNotNull(
                device.newTextureWithDescriptor(
                    MTLTextureDescriptor.texture2DDescriptorWithPixelFormat(
                            pixelFormat = MTLPixelFormatBGRA8Unorm_sRGB,
                            width = width.toULong(),
                            height = height.toULong(),
                            mipmapped = false,
                        )
                        .apply { usage = MTLTextureUsageShaderRead or MTLTextureUsageRenderTarget }
                )
            )

        val stencilTexture =
            checkNotNull(
                device.newTextureWithDescriptor(
                    MTLTextureDescriptor.texture2DDescriptorWithPixelFormat(
                            pixelFormat = MTLPixelFormatDepth32Float_Stencil8,
                            width = width.toULong(),
                            height = height.toULong(),
                            mipmapped = false,
                        )
                        .apply {
                            storageMode = MTLStorageModePrivate
                            usage = MTLTextureUsageRenderTarget or MTLTextureUsageShaderRead
                        }
                )
            )

        val renderPassDescriptor =
            MTLRenderPassDescriptor().apply {
                colorAttachments.objectAtIndexedSubscript(0UL).apply {
                    texture = colorTexture
                    loadAction = MTLLoadActionClear
                    storeAction = MTLStoreActionStore
                    clearColor = MTLClearColorMake(0.0, 0.0, 0.0, 0.0)
                }
                stencilAttachment.apply {
                    this.texture = stencilTexture
                    loadAction = MTLLoadActionClear
                    storeAction = MTLStoreActionDontCare
                    clearStencil = 0U
                }
                depthAttachment.apply {
                    this.texture = stencilTexture
                    loadAction = MTLLoadActionClear
                    storeAction = MTLStoreActionDontCare
                }
            }

        val commandBuffer = checkNotNull(commandQueue.commandBuffer())
        val renderEncoder =
            checkNotNull(commandBuffer.renderCommandEncoderWithDescriptor(renderPassDescriptor))

        block(renderer, renderEncoder)

        renderEncoder.endEncoding()
        commandBuffer.commit()
        commandBuffer.waitUntilCompleted()

        return colorTexture.toImage()
    }

    private val emptyImageData =
        UIImagePNGRepresentation(
            renderToImage(width = 200, height = 200) { renderer, renderEncoder ->
                // No-op.
            }
        )!!

    @Test
    fun renderToImage_comparisonTest() {
        // Verifies that comparing the results of renderToImage works as expected.
        val otherEmptyImageData =
            UIImagePNGRepresentation(
                renderToImage(width = 200, height = 200) { renderer, renderEncoder ->
                    // No-op.
                }
            )
        assertThat(emptyImageData).isEqualTo(otherEmptyImageData)
        assertThat(emptyImageData).isNotSameInstanceAs(otherEmptyImageData)
    }

    @Test
    fun textureStore_containsUiImageWrappingCiImage() {
        val testCase = simpleStrokeTexturedTestCase
        val params = computeRenderParams(testCase)
        val uiImageWrappingCiImage = UIImage(CIImage(checkerboardUIImage?.CGImage!!))
        assertThat(uiImageWrappingCiImage.CGImage).isNull()
        val textureStore = TextureImageStore { id ->
            when (id) {
                "checkerboard" -> uiImageWrappingCiImage
                else -> null
            }
        }
        val image =
            renderToImage(
                width = params.width,
                height = params.height,
                textureStore = textureStore,
            ) { renderer, renderEncoder ->
                renderer.draw(
                    renderEncoder,
                    testCase.dryStroke,
                    params.width.toDouble(),
                    params.height.toDouble(),
                    params.transform,
                )
            }
        assertImage(image, "stroke_with_texture_from_ci_image")
    }

    // Regression test for b/598163486: verify an uncached UIImage returned from TextureImageStore
    // survives the Kotlin/Native-to-ObjC++ callback boundary to render and is released afterward.
    @OptIn(NativeRuntimeApi::class)
    @Test
    fun textureStore_ephemeralUiImage_rendersAndReleases() {
        val testCase = simpleStrokeTexturedTestCase
        val params = computeRenderParams(testCase)
        val expectedPngData =
            checkNotNull(
                UIImagePNGRepresentation(
                    renderToImage(width = params.width, height = params.height) {
                        renderer,
                        renderEncoder ->
                        renderer.draw(
                            renderEncoder,
                            testCase.dryStroke,
                            params.width.toDouble(),
                            params.height.toDouble(),
                            params.transform,
                        )
                    }
                )
            )
        val checkerboardPath = findPathForResource("checkerboard", "png")
        val weakImages = NSHashTable.weakObjectsHashTable()
        var lookupCount = 0
        val actualPngData =
            renderWithEphemeralTexture(testCase, params, checkerboardPath, weakImages) {
                lookupCount++
            }

        // Kotlin/Native releases ObjC wrappers created on the main thread via finalizers posted to
        // the main run loop (MainThreadFinalizerProcessor), so collect and pump the main run loop.
        for (attempt in 0 until 100) {
            GC.collect()
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.02))
            if (hasNoLiveObjects(weakImages)) {
                break
            }
        }

        assertThat(lookupCount).isEqualTo(1)
        assertThat(actualPngData).isEqualTo(expectedPngData)
        assertThat(hasNoLiveObjects(weakImages)).isTrue()
    }

    // Regression test for b/598163486: verify creating and collecting textured renderers while
    // drawing with new ones preserves texture lookup without shared-map races or stale-pointer
    // eviction.
    @OptIn(NativeRuntimeApi::class)
    @Test
    fun createAndCollectRenderers_preservesTextureLookup() {
        val testCase = simpleStrokeTexturedTestCase
        val params = computeRenderParams(testCase)
        val checkerboard = checkerboardUIImage
        val expectedPngData =
            checkNotNull(
                UIImagePNGRepresentation(
                    renderToImage(width = params.width, height = params.height) {
                        renderer,
                        renderEncoder ->
                        renderer.draw(
                            renderEncoder,
                            testCase.dryStroke,
                            params.width.toDouble(),
                            params.height.toDouble(),
                            params.transform,
                        )
                    }
                )
            )
        val store = TextureImageStore { id ->
            if (id == TEXTURE_ID_CHECKERBOARD) checkerboard else null
        }
        val mismatches =
            (0 until 25).count { i ->
                MetalRenderer(
                    device,
                    MTLPixelFormatBGRA8Unorm_sRGB,
                    MTLPixelFormatDepth32Float_Stencil8,
                    sampleCount = null,
                    textureImageStore = if (i % 2 == 0) store else null,
                )
                if (i % 5 == 0) {
                    GC.collect()
                }
                val image =
                    renderToImage(
                        width = params.width,
                        height = params.height,
                        textureStore = store,
                    ) { renderer, renderEncoder ->
                        renderer.draw(
                            renderEncoder,
                            testCase.dryStroke,
                            params.width.toDouble(),
                            params.height.toDouble(),
                            params.transform,
                        )
                    }
                checkNotNull(UIImagePNGRepresentation(image)) != expectedPngData
            }

        assertThat(mismatches).isEqualTo(0)
    }

    // Regression test for b/598163486: verify a TextureImageStore capturing an owner of
    // MetalRenderer stays alive while the owner is reachable and is collected once unreachable (no
    // retain cycle through the native StableRef).
    @OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)
    @Test
    fun textureStore_capturingRendererOwner_isRetainedWhileLiveAndCollectedWhenUnreachable() {
        val testCase = simpleStrokeTexturedTestCase
        val params = computeRenderParams(testCase)
        val expectedPngData =
            checkNotNull(
                UIImagePNGRepresentation(
                    renderToImage(width = params.width, height = params.height) {
                        renderer,
                        renderEncoder ->
                        renderer.draw(
                            renderEncoder,
                            testCase.dryStroke,
                            params.width.toDouble(),
                            params.height.toDouble(),
                            params.transform,
                        )
                    }
                )
            )
        val result = createAndRenderWithCapturingOwner(testCase, params)

        for (attempt in 0 until 100) {
            GC.collect()
            if (isCleared(result.owner) && isCleared(result.renderer)) {
                break
            }
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.02))
        }

        assertThat(result.renderedPngData).isEqualTo(expectedPngData)
        assertThat(isCleared(result.owner)).isTrue()
        assertThat(isCleared(result.renderer)).isTrue()
    }

    override fun renderAndCompareToGolden(
        stroke: Stroke,
        transform: AffineTransform,
        imageWidth: Int,
        imageHeight: Int,
        goldenName: String,
        animatorClockStateMillis: Long,
    ) {
        val image =
            renderToImage(width = imageWidth, height = imageHeight) { renderer, renderEncoder ->
                renderer.draw(
                    renderEncoder,
                    stroke,
                    imageWidth.toDouble(),
                    imageHeight.toDouble(),
                    transform,
                    animatorClockStateMillis = animatorClockStateMillis,
                )
            }
        assertImage(image, goldenName)
    }

    override fun renderAndCompareToGolden(
        inProgressStroke: InProgressStroke,
        transform: AffineTransform,
        imageWidth: Int,
        imageHeight: Int,
        goldenName: String,
        animatorClockStateMillis: Long,
    ) {
        val image =
            renderToImage(width = imageWidth, height = imageHeight) { renderer, renderEncoder ->
                renderer.draw(
                    renderEncoder,
                    inProgressStroke,
                    imageWidth.toDouble(),
                    imageHeight.toDouble(),
                    transform,
                    animatorClockStateMillis = animatorClockStateMillis,
                )
            }
        assertImage(image, goldenName)
    }

    override fun assertLazyAssertsPass() {
        // TODO(b/542290747): Specific image-diff assertion is currently upstream only.
    }

    override fun cleanUp() {}

    private fun assertImage(image: UIImage, goldenName: String) {
        // As a smoke-test that can deal with the lack of Jetpack image-diff test infra that works
        // on Kotlin-native / iOS, we compare the rendered image to an empty image.
        val pngData = checkNotNull(UIImagePNGRepresentation(image))
        assertThat(pngData).isNotEqualTo(emptyImageData)

        // TODO(b/542290747): Specific image-diff assertion is currently upstream only.
    }

    // Separate non-inline helper so the test's Kotlin/Native stack frame does not retain the
    // UIImage wrapper across subsequent GC.collect() calls.
    @OptIn(BetaInteropApi::class)
    private fun renderWithEphemeralTexture(
        testCase: TestCase,
        params: RenderParams,
        checkerboardPath: String,
        weakImages: NSHashTable,
        onLookup: () -> Unit,
    ): NSData = autoreleasepool {
        val textureStore = TextureImageStore { id ->
            when (id) {
                TEXTURE_ID_CHECKERBOARD -> {
                    onLookup()
                    // Return an uncached UIImage with no remaining strong reference after this
                    // callback.
                    UIImage(contentsOfFile = checkerboardPath).also { weakImages.addObject(it) }
                }
                else -> null
            }
        }
        val image =
            renderToImage(
                width = params.width,
                height = params.height,
                textureStore = textureStore,
            ) { renderer, renderEncoder ->
                renderer.draw(
                    renderEncoder,
                    testCase.dryStroke,
                    params.width.toDouble(),
                    params.height.toDouble(),
                    params.transform,
                )
            }
        checkNotNull(UIImagePNGRepresentation(image))
    }

    // Separate non-inline helper so -[NSHashTable anyObject]'s autoreleased result is released
    // before the next GC.collect() call.
    @OptIn(BetaInteropApi::class)
    private fun hasNoLiveObjects(weakImages: NSHashTable): Boolean = autoreleasepool {
        weakImages.anyObject() == null
    }

    @OptIn(ExperimentalNativeApi::class)
    private data class CapturingOwnerRenderResult(
        val owner: WeakReference<Any>,
        val renderer: WeakReference<Any>,
        val renderedPngData: NSData,
    )

    // Separate helper so the test's Kotlin/Native stack frame does not retain `owner` or `renderer`
    // across subsequent GC.collect() calls.
    @OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)
    private fun createAndRenderWithCapturingOwner(
        testCase: TestCase,
        params: RenderParams,
    ): CapturingOwnerRenderResult {
        val checkerboard = checkerboardUIImage
        class RendererOwner {
            val image = checkerboard
            val renderer =
                MetalRenderer(
                    device,
                    MTLPixelFormatBGRA8Unorm_sRGB,
                    MTLPixelFormatDepth32Float_Stencil8,
                    sampleCount = null,
                    // Capture `this` and hold no external reference to the lambda so only
                    // `renderer` retains it.
                    textureImageStore =
                        TextureImageStore { id ->
                            if (id == TEXTURE_ID_CHECKERBOARD) this.image else null
                        },
                )
        }
        val owner = RendererOwner()
        // Verify the weakly-referenced store stays alive while `owner.renderer` is still reachable.
        GC.collect()
        val rendered =
            renderToImage(
                width = params.width,
                height = params.height,
                renderer = owner.renderer,
            ) { renderer, renderEncoder ->
                renderer.draw(
                    renderEncoder,
                    testCase.dryStroke,
                    params.width.toDouble(),
                    params.height.toDouble(),
                    params.transform,
                )
            }
        return CapturingOwnerRenderResult(
            owner = WeakReference(owner),
            renderer = WeakReference(owner.renderer),
            renderedPngData = checkNotNull(UIImagePNGRepresentation(rendered)),
        )
    }

    // Separate helper so WeakReference.get()'s return value is not kept on the caller's stack
    // frame.
    @OptIn(ExperimentalNativeApi::class)
    private fun isCleared(weakRef: WeakReference<Any>): Boolean = weakRef.get() == null
}
