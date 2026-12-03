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

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal actual fun LightShader.Companion.isSupported(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal actual fun LightShader(
    lights: List<Light>,
    surfaceMaterial: SurfaceMaterial,
    surfaceGeometrySpec: SurfaceGeometrySpec,
    density: Density,
    layoutDirection: LayoutDirection,
    size: Size,
): LightShader {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        throw UnsupportedOperationException("LightShader is supported from API 33")
    }
    return AndroidLightShader(
        lights = lights,
        surfaceMaterial = surfaceMaterial,
        surfaceGeometrySpec = surfaceGeometrySpec,
        density = density,
        layoutDirection = layoutDirection,
        size = size,
    )
}

internal actual val LightShader.Companion.MaxLightsAllowed: Int
    get() = 4

/**
 * Android implementation of [LightShader] that evaluates a Blinn-Phong and Schlick Fresnel lighting
 * model for up to [LightShader.MaxLightsAllowed] lights via [RuntimeShader].
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidLightShader(
    lights: List<Light>,
    surfaceMaterial: SurfaceMaterial,
    surfaceGeometrySpec: SurfaceGeometrySpec,
    density: Density,
    layoutDirection: LayoutDirection,
    size: Size,
) :
    BaseLightShader(
        lights = lights,
        surfaceMaterial = surfaceMaterial,
        surfaceGeometrySpec = surfaceGeometrySpec,
        density = density,
        layoutDirection = layoutDirection,
        size = size,
    ) {

    private val runtimeShader = RuntimeShader(BlinnPhongShader)

    override val nativeShader: Shader
        get() = runtimeShader

    init {
        initialize()
    }

    override fun uploadLights(
        lightCount: Int,
        lightTypes: IntArray,
        lightColors: FloatArray,
        lightPositions: FloatArray,
        lightDirections: FloatArray,
    ) {
        runtimeShader.setIntUniform(ULightCount, lightCount)
        runtimeShader.setIntUniform(ULightTypes, lightTypes)
        runtimeShader.setFloatUniform(ULightColors, lightColors)
        runtimeShader.setFloatUniform(ULightPositions, lightPositions)
        runtimeShader.setFloatUniform(ULightDirVectors, lightDirections)
    }

    override fun uploadMaterial(material: SurfaceMaterial) {
        if (material.isDiffuseEnabled) {
            runtimeShader.setIntUniform(UDiffuseEnabled, 1)
            runtimeShader.setFloatUniform(UDiffuseColor, material.packDiffuseColor(materialColor))
        } else {
            runtimeShader.setIntUniform(UDiffuseEnabled, 0)
        }

        if (material.isSpecularEnabled) {
            runtimeShader.setIntUniform(USpecularEnabled, 1)
            runtimeShader.setFloatUniform(USpecularColor, material.packSpecularColor(materialColor))
            runtimeShader.setFloatUniform(USpecularShininess, material.specularShininess)
        } else {
            runtimeShader.setIntUniform(USpecularEnabled, 0)
        }

        if (material.isFresnelEnabled) {
            runtimeShader.setIntUniform(UFresnelEnabled, 1)
            val reflectivity = material.fresnelReflectivity
            val intensity = material.fresnelIntensity
            runtimeShader.setFloatUniform(
                UFresnelParams,
                reflectivity * intensity,
                (1f - reflectivity) * intensity,
            )
        } else {
            runtimeShader.setIntUniform(UFresnelEnabled, 0)
        }
    }

    override fun uploadGeometry(geometry: SurfaceGeometry) {
        runtimeShader.setInputShader(UGeometryNormalShader, geometry.getOrBuildNormalShader())
    }

    companion object {
        // Light related uniforms
        const val ULightCount = "uLightCount"
        const val ULightTypes = "uLightTypes"
        const val ULightColors = "uLightColors"
        const val ULightPositions = "uLightPositions"
        const val ULightDirVectors = "uLightDirVectors"

        // Material related uniforms
        const val UDiffuseEnabled = "uDiffuseEnabled"
        const val USpecularEnabled = "uSpecularEnabled"
        const val UFresnelEnabled = "uFresnelEnabled"
        const val UDiffuseColor = "uDiffuseColor"
        const val USpecularColor = "uSpecularColor"
        const val USpecularShininess = "uSpecularShininess"
        const val UFresnelParams = "uFresnelParams"

        // Geometry related uniforms
        const val UGeometryNormalShader = "uGeometryNormalShader"
        val BlinnPhongShader =
            """
            const int MAX_LIGHTS = ${LightShader.MaxLightsAllowed};

            const int LIGHT_TYPE_DIRECTIONAL = $LightTypeDirectional;
            const int LIGHT_TYPE_POINT = $LightTypePoint;
            const int LIGHT_TYPE_SPOT = $LightTypeSpot;

            /* Material related props */
            uniform int $UDiffuseEnabled;
            uniform int $USpecularEnabled;
            uniform int $UFresnelEnabled;
            uniform shader $UGeometryNormalShader;
            uniform half4 $UDiffuseColor;
            uniform half4 $USpecularColor;
            uniform float $USpecularShininess;
            // Fresnel (reflectivity * intensity, (1 - reflectivity) * intensity)
            uniform float2 $UFresnelParams;

            /* Light related props */
            uniform int $ULightCount;
            uniform int $ULightTypes[MAX_LIGHTS];
            // The rgb and intensity of light
            uniform float4 $ULightColors[MAX_LIGHTS];
            // For directional light, xyz is the normalized direction vector and w is 0.
            // For spot lights, xyz is normalized spotaxis * scale and w is -cosOuter * scale.
            // Where scale is calculated as 1 / (cosInner - cosOuter).
            // Refer Filament's 5.2.3.5 eq 64 [link](https://google.github.io/filament/Filament.md.html#mjx-eqn%3AspotAngleAtt).
            uniform float4 $ULightDirVectors[MAX_LIGHTS];
            // Light position xyz (z is elevation - surfacethickness) and invFalloffRadius (w)
            uniform float4 $ULightPositions[MAX_LIGHTS];

            half3 safeNormalize(half3 value) {
                half lengthSquared = dot(value, value);
                return lengthSquared > 0.0 ? value * inversesqrt(lengthSquared) : half3(0.0);
            }

            half pow5(half x) {
                half x2 = x * x;
                return x2 * x2 * x;
            }

            half4 main(float2 fragCoord) {
                half4 normalSample = $UGeometryNormalShader.eval(fragCoord);

                // The geometry shader marks fragments outside of the surface with a zero alpha,
                // on the edge of the surface with a value in (0, 1) for anti-aliasing and inside
                // as 1.
                if (normalSample.a == 0.0) {
                    return half4(0.0);
                }
                half3 normal = normalSample.xyz;

                half3 viewDir = half3(0.0, 0.0, 1.0);

                half3 rgb = half3(0.0);
                half a = 0.0;

                half f = 0.0;
                if ($UFresnelEnabled == 1) {
                    half fresnelFactor = pow5(1.0 - saturate(dot(normal, viewDir)));
                    f = $UFresnelParams.x + $UFresnelParams.y * fresnelFactor;
                }

                for (int i = 0; i < MAX_LIGHTS; i++) {
                    if (i >= $ULightCount) {
                        break;
                    }

                    half attenuation = half($ULightColors[i].a);
                    if (attenuation <= 0) {
                        continue;
                    }
                    half3 lightDir = half3(0.0);

                    if ($ULightTypes[i] == LIGHT_TYPE_DIRECTIONAL) {
                        lightDir = half3($ULightDirVectors[i].xyz);
                    } else {
                        float3 toLight = float3($ULightPositions[i].xy - fragCoord, $ULightPositions[i].z);
                        float distSquared = dot(toLight, toLight);
                        float invDist = inversesqrt(max(distSquared, 1e-6));
                        float3 lightDir_fullp = toLight * invDist;
                        lightDir = half3(lightDir_fullp);
                        float dist = distSquared * invDist;

                        float invRadius = $ULightPositions[i].w;
                        half falloff =
                            invRadius > 0.0 ? half(saturate(1.0 - dist * invRadius)) : 1.0;
                        attenuation *= falloff * falloff;

                        if ($ULightTypes[i] == LIGHT_TYPE_SPOT) {
                            half spotFallOff =
                                half(saturate(dot(-lightDir_fullp, $ULightDirVectors[i].xyz) + $ULightDirVectors[i].w));
                            attenuation *= spotFallOff * spotFallOff;
                        }
                    }

                    half nDotL = dot(normal, lightDir);
                    if (nDotL > 0.0 && attenuation > 0.0) {
                        half3 lightRgb = half3($ULightColors[i].rgb);

                        if ($UDiffuseEnabled == 1) {
                            half w = $UDiffuseColor.a * attenuation * nDotL;
                            rgb += $UDiffuseColor.rgb * lightRgb * w;
                            a += w;
                        }

                        if ($USpecularEnabled == 1) {
                            half3 halfDir = safeNormalize(lightDir + viewDir);
                            half specularFactor =
                                half(pow(max(dot(normal, halfDir), 0.0), half($USpecularShininess)));
                            half w = $USpecularColor.a * attenuation * specularFactor;
                            rgb += $USpecularColor.rgb * lightRgb * w;
                            a += w;
                        }

                        if ($UFresnelEnabled == 1) {
                            half w = attenuation * f * nDotL;
                            rgb += lightRgb * w;
                            a += w;
                        }
                    }
                }

                half outA = saturate(a);
                half3 color = fromLinearSrgb(rgb / (outA + 1e-4));
                return half4(saturate(color) * outA, outA) * normalSample.a;
            }
            """
    }
}
