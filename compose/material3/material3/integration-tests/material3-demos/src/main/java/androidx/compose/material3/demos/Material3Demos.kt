/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.material3.demos

import androidx.compose.integration.demos.common.ComposableDemo
import androidx.compose.integration.demos.common.DemoCategory

val Material3Demos =
    DemoCategory(
        "Material 3",
        listOf(
            DemoCategory(
                "Buttons",
                listOf(
                    ComposableDemo("Button variants") { ButtonVariantsDemo() },
                    ComposableDemo("Button sizes") { ButtonSizesDemo() },
                ),
            ),
            ComposableDemo("Button Groups") { ButtonGroupDemos() },
            ComposableDemo("Card") { CardDemo() },
            DemoCategory(
                "Carousel",
                listOf(
                    ComposableDemo("CarouselParallaxScrollEffectColumn") {
                        CarouselParallaxScrollEffectColumnDemo()
                    },
                    ComposableDemo("CarouselParallaxScrollEffectWithBorders") {
                        CarouselParallaxScrollEffectRowWithBordersDemo()
                    },
                    ComposableDemo("CarouselParallaxScrollEffectHorizontalGrid") {
                        CarouselParallaxScrollEffectHorizontalGridDemo()
                    },
                    ComposableDemo("CarouselParallaxScrollEffectVerticalGrid") {
                        CarouselParallaxScrollEffectVerticalGridDemo()
                    },
                ),
            ),
            ComposableDemo("Color Scheme") { ColorSchemeDemo() },
            ComposableDemo("FAB Menu") { FloatingActionButtonMenuDemo() },
            ComposableDemo("Pull To Refresh") { PullToRefreshDemo() },
            ComposableDemo("Swipe To Dismiss") { SwipeToDismissDemo() },
            ComposableDemo("Tooltip") { TooltipDemo() },
            ComposableDemo("Toggle Buttons") { ToggleButtonDemos() },
            DemoCategory(
                "Transitions",
                listOf(
                    ComposableDemo("Horizontal Shared Axis") {
                        HorizontalSharedAxisTransitionDemo()
                    },
                    ComposableDemo("Fade Through") { FadeThroughTransitionDemo() },
                ),
            ),
            DemoCategory(
                "Sliders",
                listOf(ComposableDemo("Volume Slider") { SysUiVolumeSliderDemo() }),
            ),
            ComposableDemo("Text fields") { MaterialTextFieldDemo() },
            DemoCategory(
                "Icon Buttons",
                listOf(
                    ComposableDemo("Sizes") { IconButtonMeasurementsDemo() },
                    ComposableDemo("Corners") { IconButtonCornerRadiusDemo() },
                    ComposableDemo("Icon button & icon toggle buttons") {
                        IconButtonAndToggleButtonsDemo()
                    },
                ),
            ),
            DemoCategory(
                "Shapes",
                listOf(
                    ComposableDemo("Shape") { ShapeDemo() },
                    ComposableDemo("Material Shape") { MaterialShapeDemo() },
                    ComposableDemo("Material Shape Morphing") { MaterialShapeMorphDemo() },
                ),
            ),
            ComposableDemo("Navigation Suite Scaffold") {
                NavigationSuiteScaffoldCustomConfigDemo()
            },
        ),
    )
