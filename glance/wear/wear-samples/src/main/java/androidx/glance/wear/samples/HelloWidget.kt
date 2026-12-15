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

package androidx.glance.wear.samples

import android.content.Context
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.tooling.preview.GlanceWearWidgetPreview
import androidx.glance.wear.tooling.preview.SquircleLargeWidgetPreviewParams
import androidx.glance.wear.tooling.preview.SquircleSmallWidgetPreviewParams
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteText

@AssociateWithGlanceWearWidget(HelloWidget::class)
class HelloWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = HelloWidget()
}

internal class HelloWidget : GlanceWearWidget() {
    override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val backgroundColor = getBackgroundColor(params.containerType)
        return WearWidgetDocument(
            background = {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(backgroundColor.rc))
            }
        ) {
            HelloWidgetContent(params.containerType)
        }
    }
}

@RemoteComposable
@Composable
private fun HelloWidgetContent(@ContainerInfo.ContainerType containerType: Int) {
    RemoteMaterialTheme {
        RemoteBox(
            modifier = RemoteModifier.fillMaxSize(),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteText(
                text =
                    when (containerType) {
                        ContainerInfo.CONTAINER_TYPE_SMALL -> stringResource(R.string.hello_small)
                        ContainerInfo.CONTAINER_TYPE_LARGE -> stringResource(R.string.hello_large)
                        else -> stringResource(R.string.hello)
                    }.rs,
                style = RemoteMaterialTheme.typography.displayMedium,
                fontVariationSettings =
                    RemoteFontVariation.Settings(RemoteFontVariation.Setting("ROND", 100f.rf)),
            )
        }
    }
}

private fun getBackgroundColor(@ContainerInfo.ContainerType containerType: Int): Color =
    when (containerType) {
        ContainerInfo.CONTAINER_TYPE_SMALL -> Color.Red
        ContainerInfo.CONTAINER_TYPE_LARGE -> Color.Blue
        else -> Color.DarkGray
    }

/**
 * Demonstrates previewing the full widget by passing an instance of [HelloWidget].
 *
 * This approach is useful when you want to verify the entire [GlanceWearWidget] logic, including
 * how it selects backgrounds or handles state in [GlanceWearWidget.provideWidgetData].
 */
@Preview
@Composable
fun HelloLargeWidgetPreview(
    @PreviewParameter(SquircleLargeWidgetPreviewParams::class) params: WearWidgetParams
) = GlanceWearWidgetPreview(HelloWidget(), params = params)

/**
 * Demonstrates previewing a [WearWidgetDocument] directly for [HelloWidgetContent].
 *
 * This is ideal for rapid UI prototyping or for previewing internal sub-composables (like
 * [HelloWidgetContent]) in isolation. It avoids the need to instantiate the full widget class or
 * its dependencies, which is particularly convenient for complex widgets with multiple layouts.
 */
@Preview
@Composable
fun HelloSmallWidgetPreview(
    @PreviewParameter(SquircleSmallWidgetPreviewParams::class) params: WearWidgetParams
) =
    GlanceWearWidgetPreview(
        document =
            WearWidgetDocument(
                background = {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxSize()
                                .background(getBackgroundColor(params.containerType).rc)
                    )
                }
            ) {
                HelloWidgetContent(params.containerType)
            },
        params = params,
    )

/**
 * Demonstrates previewing a [WearWidgetDocument] directly with `edgeToEdge = true`, allowing the
 * content area to extend to the container edges without inner safe padding while remaining clipped
 * to the container's corner radius.
 */
@Preview
@Composable
fun HelloEdgeToEdgeWidgetPreview(
    @PreviewParameter(SquircleSmallWidgetPreviewParams::class) params: WearWidgetParams
) =
    GlanceWearWidgetPreview(
        document =
            WearWidgetDocument(edgeToEdge = true) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .background(getBackgroundColor(params.containerType).rc)
                            .padding(8.rdp)
                ) {
                    HelloWidgetContent(params.containerType)
                }
            },
        params = params,
    )
