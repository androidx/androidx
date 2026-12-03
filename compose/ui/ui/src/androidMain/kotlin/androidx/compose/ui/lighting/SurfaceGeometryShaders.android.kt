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

package androidx.compose.ui.lighting

internal object SurfaceGeometryShaders {

    const val UOutlineBounds = "uOutlineBounds"
    const val UCornerRadius = "uCornerRadius"
    const val UInvBevel = "uInvBevel"

    private const val RoundedRectHelperShaderSource =
        """
        // Packs the outline bounds as (centerX, centerY, halfWidth, halfHeight).
        uniform float4 $UOutlineBounds;
        // Packs the four circular corner radii as (topLeft, topRight, bottomRight, bottomLeft).
        uniform float4 $UCornerRadius;

        const half HALF_PI = 1.5707963;

        /**
         * Outputs the 2D outward boundary normal at the pixel coordinate and returns the signed
         * distance to the rounded rectangle outline.
         */
        float roundedRectSdfAndNormal(float2 fragCoord, out float2 normal) {
            float2 rectCenter = $UOutlineBounds.xy;
            float2 halfSizes = $UOutlineBounds.zw;
            float2 local = fragCoord - rectCenter;
            float2 radii = local.x < 0.0 ? $UCornerRadius.xw : $UCornerRadius.yz;
            float radius = local.y < 0.0 ? radii.x : radii.y;
            float2 edgeDelta = abs(local) - halfSizes + radius;
            float2 q = max(edgeDelta, 0.0);
            float l = length(q);
            float2 n = l > 0.0 ? (q / l) : (edgeDelta.x > edgeDelta.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
            normal = n * sign(local);

            return min(max(edgeDelta.x, edgeDelta.y), 0.0) + l - radius;
        }
    """

    /**
     * Builds a normal shader whose interior is flat and whose outline is wrapped in a curved band
     * whose inverse width in pixels is given by [UInvBevel].
     *
     * [tiltSign] controls which way the band tilts: `1.0` tilts the normals away from the center,
     * which reads as a surface bulging towards the viewer, and `-1.0` tilts them towards the center
     * (in case of a concave surface).
     */
    private fun beveledSurfaceShader(tiltSign: String) =
        """
        $RoundedRectHelperShaderSource

        uniform float $UInvBevel;

        half4 main(float2 fragCoord) {
            float2 n;
            float sdf = roundedRectSdfAndNormal(fragCoord, n);
            if (sdf >= 0.5) {
                return half4(0.0);
            }

            half coverage = half(saturate(0.5 - sdf));

            float normalizedSdf = min(sdf, 0.0) * $UInvBevel;
            // The inside flat area
            if ($UInvBevel <= 0.0 || normalizedSdf <= -1.0) {
                return half4(0.0, 0.0, 1.0, coverage);
            }

            half angle = half(normalizedSdf + 1.0) * HALF_PI;

            half s = sin(angle);
            half c = cos(angle);

            half3 normal = half3(n * ($tiltSign * s), c);
            return half4(normal, coverage);
        }
    """

    val ConvexSurfaceShader = beveledSurfaceShader(tiltSign = "1.0")

    val ConcaveSurfaceShader = beveledSurfaceShader(tiltSign = "-1.0")

    const val FlatSurfaceShader =
        """
        // Packs the outline bounds as (centerX, centerY, halfWidth, halfHeight).
        uniform float4 $UOutlineBounds;
        // Packs the four circular corner radii as (topLeft, topRight, bottomRight, bottomLeft).
        uniform float4 $UCornerRadius;
        
        float roundRectSdf(float2 fragCoord) {
            float2 rectCenter = $UOutlineBounds.xy;
            float2 halfSizes = $UOutlineBounds.zw;
            float2 local = fragCoord - rectCenter;
            float2 radii = local.x < 0.0 ? $UCornerRadius.xw : $UCornerRadius.yz;
            float radius = local.y < 0.0 ? radii.x : radii.y;
            float2 edgeDelta = abs(local) - halfSizes + radius;
            return min(max(edgeDelta.x, edgeDelta.y), 0.0) + length(max(edgeDelta, 0.0)) - radius;
        }

        half4 main(float2 fragCoord) {
            // We only care about the sdf here
            float sdf = roundRectSdf(fragCoord);
            if (sdf >= 0.5) {
                return half4(0.0);
            }
            half coverage = half(saturate(0.5 - sdf));
            return half4(0.0, 0.0, 1.0, coverage);
        }
    """
}
