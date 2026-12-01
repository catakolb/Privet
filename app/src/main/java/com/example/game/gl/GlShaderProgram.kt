package com.example.game.gl

import android.opengl.GLES20
import android.util.Log

/**
 * Ultra-Realistic PBR + Dynamic Soft Shadow Shader for OpenGL ES 2.0 featuring:
 * - Real-time 9-tap Poisson-Disk Percentage-Closer Filtering (PCF) Soft Sunlight Shadows
 *   from a 2048x2048 depth-packed shadow map (`uShadowMap`, `uLightViewProjMatrix`)!
 * - Procedural high-frequency 4K micro-surface normal detail perturbation (asphalt aggregate pores,
 *   masonry stone micro-relief, metallic flake sparkle, and rain surface ripple micro-normals)
 * - Dual-lobe GGX-inspired specular + automotive clearcoat with real-time dynamic environment reflections
 *   (sky dome, golden/sunset horizon, drifting clouds, sun glint, and urban neon streak reflections)
 * - Procedural wet-asphalt rain puddle reflection masks & contact ambient occlusion
 * - ACES Filmic Tone Mapping + photographic contrast & color grading
 */
class LitShaderProgram {
    val programId: Int
    val aPosition: Int
    val aNormal: Int
    val aTexCoord: Int

    val uMvpMatrix: Int
    val uModelMatrix: Int
    val uLightViewProjMatrix: Int
    val uShadowMap: Int
    val uShadowEnabled: Int
    val uCameraPos: Int
    val uSunDir: Int
    val uSunColor: Int
    val uSkyAmbient: Int
    val uGroundAmbient: Int
    val uBaseColor: Int
    val uEmissive: Int
    val uSpecularStrength: Int
    val uShininess: Int
    val uClearcoat: Int
    val uWetness: Int
    val uMicroBump: Int
    val uNightFactor: Int
    val uTime: Int
    val uUseTexture: Int
    val uUvScale: Int
    val uTexture: Int
    val uNightWindowGlow: Int
    val uFogColor: Int
    val uFogStart: Int
    val uFogEnd: Int

    init {
        programId = compileProgram(VERTEX_SRC, FRAGMENT_SRC)
        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aNormal = GLES20.glGetAttribLocation(programId, "aNormal")
        aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")

        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uModelMatrix = GLES20.glGetUniformLocation(programId, "uModelMatrix")
        uLightViewProjMatrix = GLES20.glGetUniformLocation(programId, "uLightViewProjMatrix")
        uShadowMap = GLES20.glGetUniformLocation(programId, "uShadowMap")
        uShadowEnabled = GLES20.glGetUniformLocation(programId, "uShadowEnabled")
        uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
        uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
        uSkyAmbient = GLES20.glGetUniformLocation(programId, "uSkyAmbient")
        uGroundAmbient = GLES20.glGetUniformLocation(programId, "uGroundAmbient")
        uBaseColor = GLES20.glGetUniformLocation(programId, "uBaseColor")
        uEmissive = GLES20.glGetUniformLocation(programId, "uEmissive")
        uSpecularStrength = GLES20.glGetUniformLocation(programId, "uSpecularStrength")
        uShininess = GLES20.glGetUniformLocation(programId, "uShininess")
        uClearcoat = GLES20.glGetUniformLocation(programId, "uClearcoat")
        uWetness = GLES20.glGetUniformLocation(programId, "uWetness")
        uMicroBump = GLES20.glGetUniformLocation(programId, "uMicroBump")
        uNightFactor = GLES20.glGetUniformLocation(programId, "uNightFactor")
        uTime = GLES20.glGetUniformLocation(programId, "uTime")
        uUseTexture = GLES20.glGetUniformLocation(programId, "uUseTexture")
        uUvScale = GLES20.glGetUniformLocation(programId, "uUvScale")
        uTexture = GLES20.glGetUniformLocation(programId, "uTexture")
        uNightWindowGlow = GLES20.glGetUniformLocation(programId, "uNightWindowGlow")
        uFogColor = GLES20.glGetUniformLocation(programId, "uFogColor")
        uFogStart = GLES20.glGetUniformLocation(programId, "uFogStart")
        uFogEnd = GLES20.glGetUniformLocation(programId, "uFogEnd")
    }

    companion object {
        private const val VERTEX_SRC = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;
            uniform mat4 uLightViewProjMatrix;
            uniform vec2 uUvScale;

            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec2 aTexCoord;

            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec2 vTexCoord;
            varying vec4 vLightSpacePos;

            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize((uModelMatrix * vec4(aNormal, 0.0)).xyz);
                vTexCoord = aTexCoord * uUvScale;
                vLightSpacePos = uLightViewProjMatrix * worldPos;
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        private const val FRAGMENT_SRC = """
            precision highp float;

            uniform vec3 uCameraPos;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform vec3 uSkyAmbient;
            uniform vec3 uGroundAmbient;
            uniform vec4 uBaseColor;
            uniform vec3 uEmissive;
            uniform float uSpecularStrength;
            uniform float uShininess;
            uniform float uClearcoat;
            uniform float uWetness;
            uniform float uMicroBump;
            uniform float uNightFactor;
            uniform float uTime;
            uniform float uUseTexture;
            uniform sampler2D uTexture;
            uniform sampler2D uShadowMap;
            uniform float uShadowEnabled;
            uniform float uNightWindowGlow;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;

            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec2 vTexCoord;
            varying vec4 vLightSpacePos;

            float hash21(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash21(i);
                float b = hash21(i + vec2(1.0, 0.0));
                float c = hash21(i + vec2(0.0, 1.0));
                float d = hash21(i + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            // Unpacks 16-bit high-precision normalized depth from RG channels of RGBA8 shadow FBO
            float unpackDepth(vec4 rgba) {
                return rgba.r + rgba.g / 255.0;
            }

            // 9-tap Rotated Poisson-Disk Soft PCF Shadow Sampling with smooth penumbra & distance fade
            float computeSoftShadow(vec3 N, vec3 L) {
                if (uShadowEnabled < 0.5) return 1.0;
                vec3 proj = vLightSpacePos.xyz / max(vLightSpacePos.w, 0.0001);
                vec2 uv = proj.xy * 0.5 + 0.5;
                float currentDepth = proj.z * 0.5 + 0.5;

                if (uv.x <= 0.02 || uv.x >= 0.98 || uv.y <= 0.02 || uv.y >= 0.98 || currentDepth >= 0.995 || currentDepth <= 0.002) {
                    return 1.0;
                }

                // Smooth fade near shadow frustum edges so shadows never clip abruptly
                vec2 edgeDist = min(uv, 1.0 - uv);
                float edgeFade = smoothstep(0.02, 0.12, min(edgeDist.x, edgeDist.y));

                float ndotl = max(dot(N, L), 0.0);
                float bias = max(0.0038 * (1.0 - ndotl), 0.0014);
                float texel = 1.0 / 1450.0;

                float lit = 0.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2(-0.94, -0.34) * texel))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2( 0.94, -0.34) * texel))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2(-0.34,  0.94) * texel))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2( 0.34, -0.94) * texel))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2(-0.72, -0.72) * texel * 1.65))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2( 0.72,  0.72) * texel * 1.65))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2(-0.72,  0.72) * texel * 1.65))) ? 0.0 : 1.0;
                lit += (currentDepth - bias > unpackDepth(texture2D(uShadowMap, uv + vec2( 0.72, -0.72) * texel * 1.65))) ? 0.0 : 1.0;

                float shadow = lit / 9.0;
                return mix(1.0, shadow, edgeFade);
            }

            // ACES Filmic Tone Mapping + subtle S-curve photographic contrast
            vec3 acesToneMap(vec3 x) {
                vec3 mapped = clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
                return pow(mapped, vec3(0.95));
            }

            void main() {
                vec4 texSample = (uUseTexture > 0.5) ? texture2D(uTexture, vTexCoord) : vec4(1.0);
                vec3 albedo = uBaseColor.rgb * texSample.rgb;
                float alpha = uBaseColor.a * texSample.a;

                vec3 N = normalize(vWorldNormal);
                vec3 L = normalize(uSunDir);
                vec3 V = normalize(uCameraPos - vWorldPos);
                float dist = length(uCameraPos - vWorldPos);

                // 4K Ultra-Fine Procedural Micro-Bump Normal Perturbation (asphalt pores, stone grain, metallic flake)
                if (uMicroBump > 0.01 && dist < 85.0) {
                    float bumpFade = (1.0 - dist / 85.0) * uMicroBump;
                    vec2 bp = (N.y > 0.7) ? vWorldPos.xz * 7.5 : (vWorldPos.xy + vWorldPos.zy) * 4.2;
                    float h0 = vnoise(bp);
                    float hx = vnoise(bp + vec2(0.18, 0.0)) - h0;
                    float hz = vnoise(bp + vec2(0.0, 0.18)) - h0;
                    // Also derive subtle normal relief from the 2K texture luminance!
                    float texLum = dot(texSample.rgb, vec3(0.333));
                    N = normalize(N + vec3(hx, (texLum - 0.5) * 0.25, hz) * bumpFade * 0.32);
                }

                // Wet rain puddles on horizontal road/sidewalk surfaces: mirror-smooth dark reflective pools
                float puddle = 0.0;
                if (uWetness > 0.05 && N.y > 0.80) {
                    float n1 = vnoise(vWorldPos.xz * 0.085);
                    float n2 = vnoise(vWorldPos.xz * 0.23 + vec2(7.3, 2.9));
                    puddle = smoothstep(0.44, 0.70, n1 * 0.65 + n2 * 0.35) * uWetness;
                    albedo *= mix(1.0, 0.52, puddle);
                    // Flatten normal over mirror puddle water
                    N = normalize(mix(N, vec3(0.0, 1.0, 0.0), puddle * 0.88));
                }

                vec3 H = normalize(L + V);
                vec3 R = reflect(-V, N);
                float ndotv = max(dot(N, V), 0.0);
                float ndotl = max(dot(N, L), 0.0);

                // Soft sub-surface wrap lighting + real-time 9-tap PCF soft shadow
                float shadow = computeSoftShadow(N, L);
                float softWrapNdotL = clamp((dot(N, L) + 0.10) / 1.10, 0.0, 1.0);

                // Architectural ground-contact & crevice Ambient Occlusion (AO)
                float groundContactAo = mix(0.68, 1.0, smoothstep(0.0, 2.6, vWorldPos.y));
                float creviceAo = mix(0.64, 1.0, smoothstep(-0.6, 0.38, N.y)) * groundContactAo;

                // Hemisphere sky/ground ambient + warm sun bounce fill
                float hemi = N.y * 0.5 + 0.5;
                vec3 bounceAmbient = uGroundAmbient + uSunColor * 0.08 * (1.0 - hemi);
                vec3 ambient = mix(bounceAmbient, uSkyAmbient, hemi) * creviceAo;

                // Soft shadowed directional sunlight
                vec3 diffuse = uSunColor * (ndotl * 0.82 + softWrapNdotL * 0.42) * shadow;

                // Dual-lobe specular (base metallic + tight clearcoat sun glint, shadowed in umbra!)
                float effSpec = uSpecularStrength + puddle * 1.25;
                float effShine = uShininess + puddle * 105.0;
                float specPrimary = pow(max(dot(N, H), 0.0), effShine) * effSpec;
                float specBroad = pow(max(dot(N, H), 0.0), max(8.0, effShine * 0.20)) * effSpec * 0.36;

                // Real-time procedural HDR environment reflection (sky, horizon glow, clouds & city neon strips)
                float envUp = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                float horizonGlow = pow(1.0 - abs(R.y), 4.5);
                vec3 envCol = mix(uGroundAmbient * 0.50, uSkyAmbient * 2.25, smoothstep(0.30, 0.94, envUp));
                envCol += uFogColor * horizonGlow * 1.05;

                // Sun specular disc reflection in clearcoat / glass / puddles (attenuated inside building shadows)
                float sunRefl = pow(max(dot(R, L), 0.0), 48.0) * (0.85 + uClearcoat * 1.55 + puddle * 1.75) * shadow;
                envCol += uSunColor * sunRefl;

                // Moving urban skyline & neon streak reflections sweeping over glossy car bodywork & wet roads
                float glossMask = max(uClearcoat, puddle);
                if (glossMask > 0.05) {
                    float streak1 = sin(R.x * 12.0 + vWorldPos.x * 0.15) * cos(R.z * 10.0 + vWorldPos.z * 0.15);
                    float skylineMask = smoothstep(-0.10, 0.24, R.y) * (1.0 - smoothstep(0.24, 0.60, R.y));
                    vec3 cityTint = mix(vec3(0.88, 0.94, 1.0), vec3(0.16, 0.90, 1.0), uNightFactor);
                    vec3 warmTint = vec3(1.0, 0.56, 0.20);
                    float neonRibbon = smoothstep(0.32, 0.84, streak1) * skylineMask;
                    float warmRibbon = smoothstep(0.42, 0.90, -streak1) * skylineMask * (0.25 + uNightFactor * 0.85);
                    envCol += (cityTint * neonRibbon * (0.42 + uNightFactor * 1.05) + warmTint * warmRibbon * 0.72);

                    float cloudRefl = smoothstep(0.40, 0.76, vnoise(R.xz * 2.6 + vec2(uTime * 0.02, 0.0))) * smoothstep(0.08, 0.55, R.y);
                    envCol += (uSunColor * 0.38 + uSkyAmbient * 0.48) * cloudRefl * (1.0 - uNightFactor * 0.75);
                }

                // Schlick Fresnel reflection curve + soft atmospheric rim backlight on cars
                float f0 = mix(0.04, 0.26, uClearcoat);
                float fresnel = f0 + (1.0 - f0) * pow(1.0 - ndotv, 4.2);
                vec3 envSpec = envCol * fresnel * (uSpecularStrength * 0.74 + uClearcoat * 0.76 + puddle * 1.05) * mix(0.55, 1.0, shadow);

                // Subtle golden/sky rim-lighting halo on curved car silhouettes
                vec3 rimLight = (uSunColor * 0.45 * shadow + uSkyAmbient * 0.55) * pow(1.0 - ndotv, 3.4) * uClearcoat * 0.55;

                vec3 specular = uSunColor * (specPrimary + specBroad) * shadow + envSpec + rimLight;

                // Architectural window recess Ambient Occlusion, individual glass pane reflection tilt & nighttime interior depth
                float winBrightness = max(texSample.r, max(texSample.g, texSample.b));
                float isFacade = step(0.05, uNightWindowGlow);
                if (isFacade > 0.5 && abs(N.y) < 0.25) {
                    // Subtle per-pane glass reflection shimmer & recessed mullion cavity shadow
                    vec2 paneCell = floor(vTexCoord * 12.0);
                    float paneTilt = (hash21(paneCell) - 0.5) * 0.14;
                    float mullionCavityAo = smoothstep(0.08, 0.26, winBrightness);
                    ambient *= mix(0.68, 1.04, mullionCavityAo);
                    diffuse *= mix(0.72, 1.0 + paneTilt, mullionCavityAo);
                }

                float winMask = step(0.54, winBrightness) * uNightWindowGlow;
                // Parallax interior depth gradient inside lit windows based on view angle
                float viewParallax = 0.85 + 0.30 * sin(vWorldPos.y * 1.4 + dot(V.xz, vWorldPos.xz) * 0.25);
                vec3 windowLight = texSample.rgb * winMask * 1.85 * viewParallax;

                vec3 color = albedo * (ambient + diffuse) + specular + uEmissive + windowLight;

                // Smooth exponential-squared atmospheric distance fog with warm Mie sun in-scattering
                float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 1.0);
                float sunInscatter = pow(max(dot(-V, L), 0.0), 6.0) * (1.0 - uNightFactor * 0.8);
                vec3 atmosphericFog = mix(uFogColor, uFogColor + uSunColor * 0.32, sunInscatter);
                color = mix(color, atmosphericFog, fogFactor * fogFactor);

                // ACES Filmic Tone Mapping
                color = acesToneMap(color * 1.15);

                gl_FragColor = vec4(color, alpha);
            }
        """

        fun compileProgram(vsSrc: String, fsSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc)
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                Log.e("GlShaderProgram", "Link error: ${GLES20.glGetProgramInfoLog(prog)}")
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, src)
            GLES20.glCompileShader(id)
            val status = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e("GlShaderProgram", "Shader compile error: ${GLES20.glGetShaderInfoLog(id)}")
            }
            return id
        }
    }
}

/**
 * High-speed 16-bit RG Depth-Packing Shadow Map Shader for OpenGL ES 2.0.
 * Renders buildings, highway gantries, trees, ramps, and the player's 3D car into the 2048x2048
 * sun-space depth FBO so real-time 9-tap PCF soft shadows fall across roads and bodywork!
 */
class ShadowDepthShader {
    val programId: Int
    val aPosition: Int
    val uLightMvpMatrix: Int

    init {
        programId = LitShaderProgram.compileProgram(VS, FS)
        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        uLightMvpMatrix = GLES20.glGetUniformLocation(programId, "uLightMvpMatrix")
    }

    companion object {
        private const val VS = """
            uniform mat4 uLightMvpMatrix;
            attribute vec3 aPosition;
            varying float vNormDepth;
            void main() {
                vec4 pos = uLightMvpMatrix * vec4(aPosition, 1.0);
                gl_Position = pos;
                vNormDepth = (pos.z / max(pos.w, 0.0001)) * 0.5 + 0.5;
            }
        """

        private const val FS = """
            precision highp float;
            varying float vNormDepth;
            void main() {
                float d = clamp(vNormDepth, 0.0, 1.0);
                float r = floor(d * 255.0) / 255.0;
                float g = fract(d * 255.0);
                gl_FragColor = vec4(r, g, 0.0, 1.0);
            }
        """
    }
}

/**
 * Photorealistic procedural 3D Atmospheric Sky Dome Shader featuring:
 * - Physical Rayleigh zenith-to-horizon scattering + sunset golden/crimson horizon glow
 * - Blazing 3D Sun disc with Mie atmospheric solar corona halo & warm crepuscular horizon rays
 * - Animated layered 3D volumetric FBM clouds with sunlit silver/gold rims & dark storm bases
 * - Twinkling 3D starfield & luminous crescent Moon at night AND high stratosphere altitudes!
 */
class AtmosphericSkyShader {
    val programId: Int
    val aPosition: Int
    val aTexCoord: Int
    val uMvpMatrix: Int
    val uHorizonColor: Int
    val uZenithColor: Int
    val uSunDir: Int
    val uSunColor: Int
    val uNightFactor: Int
    val uSunsetFactor: Int
    val uCloudCover: Int
    val uSpaceFactor: Int
    val uTime: Int

    init {
        programId = LitShaderProgram.compileProgram(VS, FS)
        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uHorizonColor = GLES20.glGetUniformLocation(programId, "uHorizonColor")
        uZenithColor = GLES20.glGetUniformLocation(programId, "uZenithColor")
        uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
        uNightFactor = GLES20.glGetUniformLocation(programId, "uNightFactor")
        uSunsetFactor = GLES20.glGetUniformLocation(programId, "uSunsetFactor")
        uCloudCover = GLES20.glGetUniformLocation(programId, "uCloudCover")
        uSpaceFactor = GLES20.glGetUniformLocation(programId, "uSpaceFactor")
        uTime = GLES20.glGetUniformLocation(programId, "uTime")
    }

    companion object {
        private const val VS = """
            uniform mat4 uMvpMatrix;
            attribute vec3 aPosition;
            attribute vec2 aTexCoord;
            varying vec3 vRayDir;
            varying vec2 vUv;
            void main() {
                vRayDir = aPosition;
                vUv = aTexCoord;
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        private const val FS = """
            precision highp float;

            uniform vec3 uHorizonColor;
            uniform vec3 uZenithColor;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform float uNightFactor;
            uniform float uSunsetFactor;
            uniform float uCloudCover;
            uniform float uSpaceFactor;
            uniform float uTime;

            varying vec3 vRayDir;
            varying vec2 vUv;

            float hash21(vec2 p) {
                p = fract(p * vec2(234.34, 435.345));
                p += dot(p, p + 34.23);
                return fract(p.x * p.y);
            }

            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash21(i);
                float b = hash21(i + vec2(1.0, 0.0));
                float c = hash21(i + vec2(0.0, 1.0));
                float d = hash21(i + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            // 5-octave FBM for rich volumetric cumulus & cirrus clouds
            float fbm(vec2 p) {
                float v = 0.0;
                float a = 0.52;
                for (int i = 0; i < 5; i++) {
                    v += a * vnoise(p);
                    p = p * 2.03 + vec2(17.1, 31.7);
                    a *= 0.49;
                }
                return v;
            }

            vec3 acesToneMap(vec3 x) {
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            void main() {
                vec3 dir = normalize(vRayDir);
                vec3 sunD = normalize(uSunDir);
                float elev = clamp(dir.y, 0.0, 1.0);

                // 1. Physical Rayleigh Zenith-to-Horizon Sky Gradient
                float curve = pow(elev, 0.50);
                vec3 sky = mix(uHorizonColor, uZenithColor, curve);

                // Warm twilight horizon scattering band
                float horizonBand = pow(1.0 - elev, 4.2);
                float sunAzimuth = max(dot(normalize(vec3(dir.x, 0.0, dir.z)), normalize(vec3(sunD.x, 0.0, sunD.z))), 0.0);
                vec3 sunsetGlow = vec3(1.30, 0.48, 0.16) * pow(sunAzimuth, 2.2) * horizonBand * uSunsetFactor * 1.25;
                sky += sunsetGlow;

                // Subtle urban light pollution warm-cyan haze near horizon at night
                vec3 cityHaze = vec3(0.06, 0.15, 0.26) * horizonBand * uNightFactor * (1.0 - uSpaceFactor);
                sky += cityHaze;

                // 2. Blazing 3D Sun Disc + Mie Atmospheric Solar Corona + Crepuscular God-Ray Shimmer
                float dayVis = 1.0 - smoothstep(0.55, 0.92, uNightFactor);
                float sunDot = max(dot(dir, sunD), 0.0);
                float rayAngle = atan(dir.y - sunD.y, dir.x - sunD.x);
                float godRays = (0.75 + 0.25 * sin(rayAngle * 14.0 + uTime * 0.4)) * pow(sunDot, 7.0) * 0.24;
                float sunCorona = pow(sunDot, 14.0) * 0.48 + pow(sunDot, 110.0) * 1.05 + godRays;
                float sunDisc = smoothstep(0.9980, 0.9995, sunDot) * 4.6;
                sky += uSunColor * (sunCorona + sunDisc) * dayVis * smoothstep(-0.02, 0.06, dir.y);

                // 3. Crisp 3D Starfield + Luminous Moon Disc (Night & High Stratosphere Space Flight!)
                float starVis = clamp(max(uNightFactor * 1.15, uSpaceFactor * 1.25), 0.0, 1.0) * smoothstep(0.04, 0.30, dir.y);
                if (starVis > 0.02) {
                    vec2 starUv = dir.xz / (dir.y + 0.35) * 44.0;
                    vec2 cell = floor(starUv);
                    float rnd = hash21(cell);
                    if (rnd > 0.966) {
                        vec2 local = fract(starUv) - 0.5;
                        float d = length(local);
                        float twinkle = 0.65 + 0.35 * sin(uTime * 3.2 + rnd * 90.0);
                        float starBright = smoothstep(0.24, 0.02, d) * twinkle * starVis * 1.9;
                        vec3 starCol = mix(vec3(0.75, 0.88, 1.0), vec3(1.0, 0.92, 0.78), fract(rnd * 37.0));
                        sky += starCol * starBright;
                    }

                    vec3 moonD = normalize(vec3(-0.55, 0.52, -0.65));
                    float moonDot = max(dot(dir, moonD), 0.0);
                    float moonHalo = pow(moonDot, 28.0) * 0.30 + pow(moonDot, 180.0) * 0.70;
                    float moonDisc = smoothstep(0.9986, 0.9993, moonDot) * 2.4;
                    sky += vec3(0.84, 0.92, 1.0) * (moonHalo + moonDisc) * uNightFactor;
                }

                // 4. Layered Animated 3D Volumetric FBM Clouds with Silver-Lining Forward Scattering
                float cloudFade = smoothstep(0.03, 0.22, dir.y) * (1.0 - smoothstep(0.35, 0.85, uSpaceFactor));
                if (cloudFade > 0.01 && uCloudCover > 0.02) {
                    vec2 cloudUv = dir.xz / (dir.y + 0.16) * 1.32 + vec2(uTime * 0.014, uTime * 0.008);
                    float c1 = fbm(cloudUv);
                    float c2 = fbm(cloudUv * 2.15 - vec2(uTime * 0.022, -uTime * 0.011));
                    float density = smoothstep(0.55 - uCloudCover * 0.24, 0.83 - uCloudCover * 0.12, c1 * 0.70 + c2 * 0.30);

                    float silverLining = pow(sunDot, 5.0) * 0.85 + 0.35;
                    vec3 cloudBright = mix(vec3(0.98, 0.99, 1.0), vec3(1.22, 0.70, 0.42), uSunsetFactor);
                    cloudBright = mix(cloudBright, vec3(0.15, 0.22, 0.34), uNightFactor);
                    vec3 cloudDark = mix(vec3(0.40, 0.46, 0.56), vec3(0.34, 0.22, 0.30), uSunsetFactor);
                    cloudDark = mix(cloudDark, vec3(0.05, 0.08, 0.14), uNightFactor);

                    vec3 cloudCol = mix(cloudDark, cloudBright, clamp(c2 * 1.18 * silverLining, 0.0, 1.0));
                    sky = mix(sky, cloudCol, density * cloudFade * 0.90);
                }

                if (dir.y < 0.0) {
                    sky = mix(uHorizonColor, uHorizonColor * 0.72, clamp(-dir.y * 2.5, 0.0, 1.0));
                }

                sky = acesToneMap(sky * 1.14);
                gl_FragColor = vec4(sky, 1.0);
            }
        """
    }
}

/**
 * Unlit gradient / textured volumetric particle & beam shader for wispy smoke clouds,
 * headlight cones, rocket plumes, supersonic Mach vapor cones, and GPS beacons.
 */
class SkyAndEffectShader {
    val programId: Int
    val aPosition: Int
    val aTexCoord: Int
    val uMvpMatrix: Int
    val uColorBottom: Int
    val uColorTop: Int
    val uUseTexture: Int
    val uTexture: Int

    init {
        programId = LitShaderProgram.compileProgram(VS, FS)
        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uColorBottom = GLES20.glGetUniformLocation(programId, "uColorBottom")
        uColorTop = GLES20.glGetUniformLocation(programId, "uColorTop")
        uUseTexture = GLES20.glGetUniformLocation(programId, "uUseTexture")
        uTexture = GLES20.glGetUniformLocation(programId, "uTexture")
    }

    companion object {
        private const val VS = """
            uniform mat4 uMvpMatrix;
            attribute vec3 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vUv;
            void main() {
                vUv = aTexCoord;
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        private const val FS = """
            precision mediump float;
            uniform vec4 uColorBottom;
            uniform vec4 uColorTop;
            uniform float uUseTexture;
            uniform sampler2D uTexture;
            varying vec2 vUv;
            void main() {
                vec4 grad = mix(uColorBottom, uColorTop, clamp(vUv.y, 0.0, 1.0));
                if (uUseTexture > 0.5) {
                    vec4 tex = texture2D(uTexture, vUv);
                    gl_FragColor = grad * tex;
                } else {
                    gl_FragColor = grad;
                }
            }
        """
    }
}
