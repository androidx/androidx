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

package androidx.compose.remote.integration.demos.main

import androidx.compose.material3.Text
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.integration.demos.document.DocumentScreen
import androidx.compose.remote.integration.demos.document.DocumentViewState
import androidx.compose.remote.integration.demos.integration.DragPropagationDemo
import androidx.compose.remote.integration.demos.integration.GesturePropagationDemo
import androidx.compose.remote.integration.demos.integration.GesturePropagationViewDemo
import androidx.compose.remote.integration.demos.integration.HorizontalDragPropagationDemo
import androidx.compose.remote.integration.demos.layout.RemoteBoxAlignmentsDemo
import androidx.compose.remote.integration.demos.layout.RemoteComponentDemo
import androidx.compose.remote.integration.demos.layout.RemoteFitBoxSharedElementsDemo
import androidx.compose.remote.integration.demos.layout.RemoteFlowRowDemo
import androidx.compose.remote.integration.demos.layout.RemoteStateLayoutSharedElementsDemo
import androidx.compose.remote.integration.demos.layout.RemoteStateLayoutSimpleDemo
import androidx.compose.remote.integration.demos.modifier.AlphaDemo
import androidx.compose.remote.integration.demos.modifier.ClickableDemo
import androidx.compose.remote.integration.demos.modifier.CombinedClickableDemo
import androidx.compose.remote.integration.demos.modifier.ComponentIdDemo
import androidx.compose.remote.integration.demos.modifier.PaddingDemo
import androidx.compose.remote.integration.demos.modifier.RotateDemo
import androidx.compose.remote.integration.demos.modifier.ScaleDemo
import androidx.compose.remote.integration.demos.modifier.TouchActionDemo
import androidx.compose.remote.integration.demos.modifier.scroll.ControlledScrollableRowDemo
import androidx.compose.remote.integration.demos.modifier.scroll.HorizontalScrollDemo
import androidx.compose.remote.integration.demos.modifier.scroll.HorizontalScrollersInVerticalScrollerDemo
import androidx.compose.remote.integration.demos.modifier.scroll.HorizontalSnapScrollDemo
import androidx.compose.remote.integration.demos.modifier.scroll.NestedSnapScrollDemo
import androidx.compose.remote.integration.demos.modifier.scroll.VerticalScrollDemo
import androidx.compose.remote.integration.demos.modifier.scroll.VerticalSnapScrollDemo
import androidx.compose.remote.integration.demos.player.BitmapLoaderDemo
import androidx.compose.remote.integration.demos.player.RemoteAnnotatedStringDemo
import androidx.compose.remote.integration.demos.property.PropertyFocusDemo
import androidx.compose.remote.integration.demos.property.PropertyFocusPropertiesDemo
import androidx.compose.remote.integration.demos.property.PropertyListenDemo
import androidx.compose.remote.integration.demos.property.PropertyListenDslDemo
import androidx.compose.remote.integration.demos.property.PropertyListenPressedDemo
import androidx.compose.remote.integration.demos.property.PropertyMoveAndClearFocusDemo
import androidx.compose.remote.integration.demos.property.PropertyNoFocusCandidatesDemo
import androidx.compose.remote.integration.demos.property.PropertyNoFocusTargetsDemo
import androidx.compose.remote.integration.demos.property.PropertyRequestAndClearFocusDemo
import androidx.compose.remote.integration.demos.property.PropertySimpleDemo
import androidx.compose.remote.integration.demos.property.PropertyTwoDimensionalFocusSearchDemo
import androidx.compose.remote.integration.demos.settings.SettingsScreen
import androidx.compose.remote.integration.demos.style.standardvsremote.StandardVsRemoteDemo
import androidx.compose.runtime.Composable

private object ScreenKeys {
    const val REMOTE_BOX_ALIGNMENT = "REMOTE_BOX_ALIGNMENT"
    const val REMOTE_COMPONENT = "REMOTE_COMPONENT"
    const val REMOTE_FLOW_ROW = "REMOTE_FLOW_ROW"
    const val REMOTE_STATE_LAYOUT = "REMOTE_STATE_LAYOUT"
    const val REMOTE_STATE_LAYOUT_SHARED_ELEMENTS = "REMOTE_STATE_LAYOUT_SHARED_ELEMENTS"
    const val REMOTE_FIT_BOX_SHARED_ELEMENTS = "REMOTE_FIT_BOX_SHARED_ELEMENTS"
    const val CLICKABLE = "CLICKABLE"
    const val COMBINED_CLICKABLE = "COMBINED_CLICKABLE"
    const val PADDING = "PADDING"
    const val ALPHA = "ALPHA"
    const val ROTATE = "ROTATE"
    const val SCALE = "SCALE"
    const val VERTICAL_SCROLL = "VERTICAL_SCROLL"
    const val HORIZONTAL_SCROLL = "HORIZONTAL_SCROLL"
    const val NESTED_SCROLL = "NESTED_SCROLL"
    const val VERTICAL_SNAP_SCROLL = "VERTICAL_SNAP_SCROLL"
    const val HORIZONTAL_SNAP_SCROLL = "HORIZONTAL_SNAP_SCROLL"
    const val CONTROLLED_SCROLL = "CONTROLLED_SCROLL"
    const val NESTED_SNAP_SCROLL = "NESTED_SNAP_SCROLL"
    const val TOUCH_ACTION = "TOUCH_ACTION"
    const val COMPONENT_ID = "COMPONENT_ID"
    const val PROPERTY_SIMPLE = "PROPERTY_SIMPLE"
    const val PROPERTY_LISTEN = "PROPERTY_LISTEN"
    const val PROPERTY_LISTEN_DSL = "PROPERTY_LISTEN_DSL"
    const val PROPERTY_LISTEN_PRESSED = "PROPERTY_LISTEN_PRESSED"
    const val PROPERTY_FOCUS = "PROPERTY_FOCUS"
    const val PROPERTY_FOCUS_PROPERTIES = "PROPERTY_FOCUS_PROPERTIES"
    const val PROPERTY_TWO_DIMENSIONAL_FOCUS_SEARCH = "PROPERTY_TWO_DIMENSIONAL_FOCUS_SEARCH"
    const val PROPERTY_REQUEST_AND_CLEAR_FOCUS = "PROPERTY_REQUEST_AND_CLEAR_FOCUS"
    const val PROPERTY_MOVE_AND_CLEAR_FOCUS = "PROPERTY_MOVE_AND_CLEAR_FOCUS"
    const val PROPERTY_NO_FOCUS_TARGETS = "PROPERTY_NO_FOCUS_TARGETS"
    const val PROPERTY_NO_FOCUS_CANDIDATES = "PROPERTY_NO_FOCUS_CANDIDATES"
    const val BITMAP_LOADER = "BITMAP_LOADER"
    const val REMOTE_ANNOTATED_STRING = "REMOTE_ANNOTATED_STRING"
    const val GESTURE_PROPAGATION = "GESTURE_PROPAGATION"
    const val GESTURE_PROPAGATION_VIEW = "GESTURE_PROPAGATION_VIEW"
    const val DRAG_PROPAGATION = "REMOTE_PLAYER_DRAG_PROPAGATION"
    const val HORIZONTAL_DRAG_PROPAGATION = "REMOTE_PLAYER_HORIZONTAL_DRAG_PROPAGATION"
    const val STANDARD_VS_REMOTE = "STANDARD_VS_REMOTE"
    const val SETTINGS = "SETTINGS"
    const val DOCUMENT = "DOCUMENT"
}

@Suppress("RestrictedApiAndroidX")
@Composable
internal fun ComposableScreenNavigation(
    key: String,
    onNavigateUp: () -> Unit,
    documentViewState: DocumentViewState,
    onDocument: (CoreDocument) -> Unit = {},
) {
    when (key) {
        ScreenKeys.REMOTE_BOX_ALIGNMENT -> RemoteBoxAlignmentsDemo(onDocument)
        ScreenKeys.REMOTE_COMPONENT -> RemoteComponentDemo(onDocument)
        ScreenKeys.REMOTE_FLOW_ROW -> RemoteFlowRowDemo(onDocument)
        ScreenKeys.REMOTE_STATE_LAYOUT -> RemoteStateLayoutSimpleDemo(onDocument)
        ScreenKeys.REMOTE_STATE_LAYOUT_SHARED_ELEMENTS ->
            RemoteStateLayoutSharedElementsDemo(onDocument)
        ScreenKeys.REMOTE_FIT_BOX_SHARED_ELEMENTS -> RemoteFitBoxSharedElementsDemo(onDocument)
        ScreenKeys.PADDING -> PaddingDemo(onDocument)
        ScreenKeys.ALPHA -> AlphaDemo(onDocument)
        ScreenKeys.ROTATE -> RotateDemo(onDocument)
        ScreenKeys.SCALE -> ScaleDemo(onDocument)
        ScreenKeys.VERTICAL_SCROLL -> VerticalScrollDemo(onDocument)
        ScreenKeys.HORIZONTAL_SCROLL -> HorizontalScrollDemo(onDocument)
        ScreenKeys.NESTED_SCROLL -> HorizontalScrollersInVerticalScrollerDemo(onDocument)
        ScreenKeys.VERTICAL_SNAP_SCROLL -> VerticalSnapScrollDemo(onDocument)
        ScreenKeys.HORIZONTAL_SNAP_SCROLL -> HorizontalSnapScrollDemo(onDocument)
        ScreenKeys.NESTED_SNAP_SCROLL -> NestedSnapScrollDemo(onDocument)
        ScreenKeys.CONTROLLED_SCROLL -> ControlledScrollableRowDemo(onDocument)
        ScreenKeys.CLICKABLE -> ClickableDemo(onDocument)
        ScreenKeys.COMBINED_CLICKABLE -> CombinedClickableDemo(onDocument)
        ScreenKeys.TOUCH_ACTION -> TouchActionDemo(onDocument)
        ScreenKeys.COMPONENT_ID -> ComponentIdDemo(onDocument)
        ScreenKeys.PROPERTY_SIMPLE -> PropertySimpleDemo(onDocument)
        ScreenKeys.PROPERTY_LISTEN -> PropertyListenDemo(onDocument)
        ScreenKeys.PROPERTY_LISTEN_DSL -> PropertyListenDslDemo(onDocument)
        ScreenKeys.PROPERTY_LISTEN_PRESSED -> PropertyListenPressedDemo(onDocument)
        ScreenKeys.PROPERTY_FOCUS -> PropertyFocusDemo(onDocument)
        ScreenKeys.PROPERTY_FOCUS_PROPERTIES -> PropertyFocusPropertiesDemo(onDocument)
        ScreenKeys.PROPERTY_TWO_DIMENSIONAL_FOCUS_SEARCH ->
            PropertyTwoDimensionalFocusSearchDemo(onDocument)
        ScreenKeys.PROPERTY_REQUEST_AND_CLEAR_FOCUS -> PropertyRequestAndClearFocusDemo(onDocument)
        ScreenKeys.PROPERTY_MOVE_AND_CLEAR_FOCUS -> PropertyMoveAndClearFocusDemo(onDocument)
        ScreenKeys.PROPERTY_NO_FOCUS_TARGETS -> PropertyNoFocusTargetsDemo(onDocument)
        ScreenKeys.PROPERTY_NO_FOCUS_CANDIDATES -> PropertyNoFocusCandidatesDemo(onDocument)
        ScreenKeys.BITMAP_LOADER -> BitmapLoaderDemo(onDocument)
        ScreenKeys.REMOTE_ANNOTATED_STRING -> RemoteAnnotatedStringDemo(onDocument)
        ScreenKeys.GESTURE_PROPAGATION -> GesturePropagationDemo(onDocument)
        ScreenKeys.GESTURE_PROPAGATION_VIEW -> GesturePropagationViewDemo()
        ScreenKeys.DRAG_PROPAGATION -> DragPropagationDemo(onDocument)
        ScreenKeys.HORIZONTAL_DRAG_PROPAGATION -> HorizontalDragPropagationDemo(onDocument)
        ScreenKeys.STANDARD_VS_REMOTE -> StandardVsRemoteDemo(onDocument)
        ScreenKeys.SETTINGS -> SettingsScreen()
        ScreenKeys.DOCUMENT -> DocumentScreen(documentViewState)
        else -> Text("Unknown screen: $key")
    }
}

val Screens =
    Category(
        key = "root",
        title = "Remote Compose Demos",
        screens =
            listOf(
                Category(
                    key = "layout_category",
                    title = "Layout",
                    screens =
                        listOf(
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_BOX_ALIGNMENT,
                                title = "RemoteBox alignment",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_COMPONENT,
                                title = "RemoteComponent",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_FLOW_ROW,
                                title = "RemoteFlowRow",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_STATE_LAYOUT,
                                title = "RemoteStateLayout",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_STATE_LAYOUT_SHARED_ELEMENTS,
                                title = "RemoteStateLayout Shared Elements",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_FIT_BOX_SHARED_ELEMENTS,
                                title = "RemoteFitBox Shared Elements",
                            ),
                        ),
                ),
                Category(
                    key = "action_category",
                    title = "Modifier",
                    screens =
                        listOf(
                            ComposableScreen(key = ScreenKeys.PADDING, title = "Padding"),
                            ComposableScreen(key = ScreenKeys.ALPHA, title = "Alpha"),
                            ComposableScreen(key = ScreenKeys.ROTATE, title = "Rotate"),
                            ComposableScreen(key = ScreenKeys.SCALE, title = "Scale"),
                            ComposableScreen(
                                key = ScreenKeys.VERTICAL_SCROLL,
                                title = "VerticalScroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.HORIZONTAL_SCROLL,
                                title = "HorizontalScroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.NESTED_SCROLL,
                                title = "Nested scroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.VERTICAL_SNAP_SCROLL,
                                title = "Vertical snap scroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.HORIZONTAL_SNAP_SCROLL,
                                title = "Horizontal snap scroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.NESTED_SNAP_SCROLL,
                                title = "Nested snap scroll",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.CONTROLLED_SCROLL,
                                title = "Controlled scrollable row",
                            ),
                            ComposableScreen(key = ScreenKeys.CLICKABLE, title = "Clickable"),
                            ComposableScreen(
                                key = ScreenKeys.COMBINED_CLICKABLE,
                                title = "CombinedClickable",
                            ),
                            ComposableScreen(key = ScreenKeys.TOUCH_ACTION, title = "TouchAction"),
                            ComposableScreen(key = ScreenKeys.COMPONENT_ID, title = "ComponentId"),
                        ),
                ),
                Category(
                    key = "property_category",
                    title = "Properties",
                    screens =
                        listOf(
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_SIMPLE,
                                title = "Property simple",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_LISTEN,
                                title = "Property listen",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_LISTEN_DSL,
                                title = "Property listen (DSL)",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_LISTEN_PRESSED,
                                title = "Property listen pressed",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_FOCUS,
                                title = "Property focus",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_FOCUS_PROPERTIES,
                                title = "Property focus properties",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_TWO_DIMENSIONAL_FOCUS_SEARCH,
                                title = "Property 2D focus search",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_REQUEST_AND_CLEAR_FOCUS,
                                title = "Property request & clear focus",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_MOVE_AND_CLEAR_FOCUS,
                                title = "Property move & clear focus",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_NO_FOCUS_TARGETS,
                                title = "Property no focus targets",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.PROPERTY_NO_FOCUS_CANDIDATES,
                                title = "Property no focus candidates",
                            ),
                        ),
                ),
                Category(
                    key = "player_category",
                    title = "Player",
                    screens =
                        listOf(
                            ComposableScreen(
                                key = ScreenKeys.BITMAP_LOADER,
                                title = "BitmapLoader",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.REMOTE_ANNOTATED_STRING,
                                title = "Custom AnnotatedString",
                            ),
                        ),
                ),
                Category(
                    key = "integration_category",
                    title = "Integration",
                    screens =
                        listOf(
                            ComposableScreen(
                                key = ScreenKeys.GESTURE_PROPAGATION,
                                title = "Gesture Propagation",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.GESTURE_PROPAGATION_VIEW,
                                title = "Gesture Propagation View Demo",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.DRAG_PROPAGATION,
                                title = "Drag Propagation",
                            ),
                            ComposableScreen(
                                key = ScreenKeys.HORIZONTAL_DRAG_PROPAGATION,
                                title = "Horizontal Drag Propagation",
                            ),
                        ),
                ),
                Category(
                    key = "style_category",
                    title = "Styles",
                    screens =
                        listOf(
                            ComposableScreen(
                                key = ScreenKeys.STANDARD_VS_REMOTE,
                                title = "Standard vs Remote",
                            )
                        ),
                ),
            ),
    )

val SettingsScreen = ComposableScreen(key = ScreenKeys.SETTINGS, title = "Settings")

val DocumentScreen = ComposableScreen(key = ScreenKeys.DOCUMENT, title = "Document")
