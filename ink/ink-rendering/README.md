# Ink Rendering Module

This module provides logic for rendering freehand strokes constructed with the
`strokes` module. Currently, there is a well-supported `android` submodule which
uses Android platform rendering APIs (`CanvasStrokeRenderer` and
`ViewStrokeRenderer`).

There is also an experimental `metal` submodule in alpha release
(`MetalRenderer`, opt-in via `@ExperimentalInkCrossPlatformRenderingApi`) which
can be used to do rendering on iOS 15.0 or higher. Note that the testing for the
Metal renderer is mostly upstream, due to lacking infrastructure for iOS
image-diff testing in Jetpack build/CI.
