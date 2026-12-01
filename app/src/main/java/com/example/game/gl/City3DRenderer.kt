package com.example.game.gl

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.ui.graphics.Color
import com.example.data.CarBodyStyle
import com.example.data.CarCatalog
import com.example.data.PaintFinish
import com.example.game.ActiveOverlay
import com.example.game.ActiveScreen
import com.example.game.CameraMode
import com.example.game.DrivingViewModel
import com.example.game.WeatherMode
import com.example.game.render.CityRenderer
import com.example.game.sim.ParticleKind
import com.example.game.world.Building
import com.example.game.world.CityBlock
import com.example.game.world.CityWorld
import com.example.game.world.DistrictType
import com.example.game.world.HighwayArch
import com.example.game.world.RoofStyle
import com.example.game.world.StuntRamp
import com.example.game.world.TrafficLightPhase
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Hardware-accelerated OpenGL ES 2.0 3D Third-Person Open-World City Renderer.
 * Coordinates live 60fps simulation stepping, dynamic chase camera + 360° garage showroom orbit,
 * textured 3D buildings, working 3D traffic lights, detailed sculpted 3D cars with spinning wheels,
 * atmospheric sky dome, rain streaks, tire smoke, and GPS sky beacons.
 */
class City3DRenderer(
    private val viewModel: DrivingViewModel,
    private val gyroSteerProvider: () -> Float,
    private val onImpactHaptic: (Float) -> Unit,
    private val onAudioTelemetry: (rpm: Float, throttle: Float, slip: Float, nitro: Boolean, horn: Boolean, coldGas: Boolean) -> Unit
) : GLSurfaceView.Renderer {

    private lateinit var litShader: LitShaderProgram
    private lateinit var shadowDepthShader: ShadowDepthShader
    private lateinit var atmosphericSkyShader: AtmosphericSkyShader
    private lateinit var skyShader: SkyAndEffectShader
    private lateinit var textures: ProceduralTextures

    // Real-time Dynamic Soft Shadow Map FBO (16-bit RG depth packed in 1536x1536 RGBA8 texture)
    private val SHADOW_MAP_SIZE = 1536
    private var shadowFboId = 0
    private var shadowTexId = 0
    private var shadowDepthRbId = 0
    private var shadowFboReady = false

    // Reusable 3D primitive & prop meshes
    private lateinit var unitQuad: GlMesh
    private lateinit var unitBox: GlMesh
    private lateinit var unitWallBox: GlMesh
    private lateinit var rampWedgeMesh: GlMesh
    private lateinit var shockRingMesh: GlMesh
    private lateinit var machConeMesh: GlMesh
    private lateinit var skyDome: GlMesh
    private lateinit var lampPostMesh: GlMesh
    private lateinit var treeTrunkMesh: GlMesh
    private lateinit var treeCrownMesh: GlMesh
    private lateinit var nitroFlameMesh: GlMesh
    private lateinit var headlightConeMesh: GlMesh
    private lateinit var wheelMeshes: DetailedWheelMeshes
    private lateinit var gpsBeamMesh: GlMesh

    private val playerCarModels = HashMap<CarBodyStyle, DetailedCarModel>()

    // Reusable GL matrices (zero per-frame heap allocations!)
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val wheelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val lightProjMatrix = FloatArray(16)
    private val lightViewMatrix = FloatArray(16)
    private val lightViewProjMatrix = FloatArray(16)
    private val lightMvpMatrix = FloatArray(16)

    private var viewportW = 1280
    private var viewportH = 720
    private var lastFrameNanos = 0L

    // Smooth 3D Chase Camera state
    private var camYaw = 0f
    private var camPosX = -7.5f
    private var camPosY = 2.8f
    private var camPosZ = 0f
    private var camLookX = 6f
    private var camLookY = 1.0f
    private var camLookZ = 0f
    private var currentFov = 60f
    private var garageOrbitAngle = 0.6f
    private var cameraInitialized = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glClearColor(0.03f, 0.05f, 0.09f, 1f)

        litShader = LitShaderProgram()
        shadowDepthShader = ShadowDepthShader()
        atmosphericSkyShader = AtmosphericSkyShader()
        skyShader = SkyAndEffectShader()
        textures = ProceduralTextures()
        initShadowMapFbo()

        buildSharedMeshes()
        CarBodyStyle.entries.forEach { style ->
            playerCarModels[style] = CarMeshBuilder.buildPlayerCarModel(style)
        }
        lastFrameNanos = System.nanoTime()
        cameraInitialized = false
    }

    private fun initShadowMapFbo() {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbs = IntArray(1)

        GLES20.glGenTextures(1, texs, 0)
        shadowTexId = texs[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shadowTexId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
            SHADOW_MAP_SIZE, SHADOW_MAP_SIZE, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        GLES20.glGenRenderbuffers(1, rbs, 0)
        shadowDepthRbId = rbs[0]
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, shadowDepthRbId)
        GLES20.glRenderbufferStorage(
            GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16,
            SHADOW_MAP_SIZE, SHADOW_MAP_SIZE
        )

        GLES20.glGenFramebuffers(1, fbos, 0)
        shadowFboId = fbos[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, shadowFboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, shadowTexId, 0
        )
        GLES20.glFramebufferRenderbuffer(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT,
            GLES20.GL_RENDERBUFFER, shadowDepthRbId
        )

        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        shadowFboReady = (status == GLES20.GL_FRAMEBUFFER_COMPLETE)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = (((now - lastFrameNanos) / 1_000_000_000.0).toFloat()).coerceIn(0.001f, 0.045f)
        lastFrameNanos = now

        val state = viewModel.uiState.value
        if (state.screen == ActiveScreen.DRIVING && state.overlay == ActiveOverlay.NONE) {
            // Update gyro steering if active
            viewModel.applyGyroSteerIfActive(gyroSteerProvider())
            val impact = viewModel.stepSimulation(dt, minOf(viewportW, viewportH).toFloat())
            if (impact > 0f) onImpactHaptic(impact)
        } else {
            // Drain any pending teleports/car resets even while overlay is open
            viewModel.drainPendingActions()
            if (state.overlay == ActiveOverlay.GARAGE) {
                garageOrbitAngle += dt * 0.42f
            }
        }

        val activeDriving = state.screen == ActiveScreen.DRIVING && state.overlay == ActiveOverlay.NONE
        onAudioTelemetry(
            if (activeDriving) viewModel.physics.rpm else 850f,
            if (activeDriving) viewModel.currentInputs.throttle else 0f,
            if (activeDriving) viewModel.physics.slipRatio else 0f,
            activeDriving && viewModel.physics.isNitroActive,
            activeDriving && viewModel.hornPressed,
            activeDriving && viewModel.physics.isFlightThrusterActive
        )

        val player = viewModel.physics
        val hour = viewModel.hourOfDay
        val nightFactor = CityRenderer.computeNightFactor(hour)
        val sunsetFactor = CityRenderer.computeSunsetFactor(hour)
        val weather = state.weatherMode
        val isRain = weather == WeatherMode.RAIN
        val isFog = weather == WeatherMode.FOG

        updateThirdPersonCamera(dt, state.cameraMode, state.overlay == ActiveOverlay.GARAGE)

        val aspect = viewportW.toFloat() / viewportH.toFloat()
        val farClip = (1600f + player.altitudeMeters * 3.0f).coerceAtMost(8000f)
        Matrix.perspectiveM(projMatrix, 0, currentFov, aspect, 0.35f, farClip)
        Matrix.setLookAtM(
            viewMatrix, 0,
            camPosX, camPosY, camPosZ,
            camLookX, camLookY, camLookZ,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Compute atmospheric lighting palette for current time of day, weather & stratosphere altitude
        val spaceFactor = ((player.altitudeMeters - 75f) / 600f).coerceIn(0f, 1f)
        var fogR: Float; var fogG: Float; var fogB: Float
        var skyTopR: Float; var skyTopG: Float; var skyTopB: Float
        val sunR: Float; val sunG: Float; val sunB: Float
        val ambSkyR: Float; val ambSkyG: Float; val ambSkyB: Float

        when {
            isFog -> {
                fogR = lerpF(0.62f, 0.14f, nightFactor)
                fogG = lerpF(0.68f, 0.18f, nightFactor)
                fogB = lerpF(0.74f, 0.24f, nightFactor)
                skyTopR = fogR * 0.85f; skyTopG = fogG * 0.88f; skyTopB = fogB * 0.94f
                sunR = 0.45f * (1f - nightFactor) + 0.12f
                sunG = 0.48f * (1f - nightFactor) + 0.14f
                sunB = 0.52f * (1f - nightFactor) + 0.18f
                ambSkyR = 0.42f * (1f - nightFactor * 0.65f)
                ambSkyG = 0.46f * (1f - nightFactor * 0.62f)
                ambSkyB = 0.52f * (1f - nightFactor * 0.55f)
            }
            else -> {
                val dayFogR = lerpF(0.62f, 0.94f, sunsetFactor)
                val dayFogG = lerpF(0.80f, 0.48f, sunsetFactor)
                val dayFogB = lerpF(0.94f, 0.32f, sunsetFactor)
                fogR = lerpF(dayFogR, 0.055f, nightFactor) * (if (isRain) 0.72f else 1f)
                fogG = lerpF(dayFogG, 0.095f, nightFactor) * (if (isRain) 0.76f else 1f)
                fogB = lerpF(dayFogB, 0.175f, nightFactor) * (if (isRain) 0.82f else 1f)

                val dayTopR = lerpF(0.14f, 0.18f, sunsetFactor)
                val dayTopG = lerpF(0.42f, 0.16f, sunsetFactor)
                val dayTopB = lerpF(0.76f, 0.38f, sunsetFactor)
                skyTopR = lerpF(dayTopR, 0.015f, nightFactor)
                skyTopG = lerpF(dayTopG, 0.030f, nightFactor)
                skyTopB = lerpF(dayTopB, 0.075f, nightFactor)

                sunR = lerpF(lerpF(1.05f, 1.15f, sunsetFactor), 0.24f, nightFactor)
                sunG = lerpF(lerpF(0.98f, 0.62f, sunsetFactor), 0.32f, nightFactor)
                sunB = lerpF(lerpF(0.88f, 0.36f, sunsetFactor), 0.54f, nightFactor)

                ambSkyR = lerpF(lerpF(0.50f, 0.45f, sunsetFactor), 0.16f, nightFactor)
                ambSkyG = lerpF(lerpF(0.58f, 0.34f, sunsetFactor), 0.22f, nightFactor)
                ambSkyB = lerpF(lerpF(0.70f, 0.42f, sunsetFactor), 0.34f, nightFactor)
            }
        }

        // Stratosphere / Upper Atmosphere transition for unlimited altitude flights!
        if (spaceFactor > 0.001f) {
            skyTopR = lerpF(skyTopR, 0.004f, spaceFactor)
            skyTopG = lerpF(skyTopG, 0.008f, spaceFactor)
            skyTopB = lerpF(skyTopB, 0.026f, spaceFactor)
            fogR = lerpF(fogR, 0.045f, spaceFactor * 0.62f)
            fogG = lerpF(fogG, 0.11f, spaceFactor * 0.58f)
            fogB = lerpF(fogB, 0.24f, spaceFactor * 0.48f)
        }

        val sunAngle = ((hour - 6f) / 12f * PI).toFloat()
        val sunX = cos(sunAngle) * 0.7f
        val sunY = (sin(sunAngle) * 0.75f).coerceAtLeast(0.28f)
        val sunZ = 0.45f

        val altVisBoost = player.altitudeMeters * 2.5f
        val fogStart = when {
            isFog -> 34f + altVisBoost * 0.55f
            isRain -> 86f + altVisBoost * 0.65f
            else -> 130f + altVisBoost * 0.70f
        }
        val fogEnd = when {
            isFog -> 145f + altVisBoost * 1.9f
            isRain -> 285f + altVisBoost * 2.3f
            else -> 410f + altVisBoost * 2.7f
        }

        val cloudCover = when {
            isRain -> 0.88f
            isFog -> 0.74f
            else -> 0.36f
        }

        // Determine visible city blocks around camera & player (expanded grid when airborne!)
        val world = viewModel.world
        val camForwardX = cos(camYaw)
        val camForwardZ = sin(camYaw)
        val radiusBlocks = if (player.altitudeMeters > 38f) 3 else 2
        val leadDist = if (player.altitudeMeters > 38f) 55f else 90f
        val centerBx = world.blockCoord(camPosX + camForwardX * leadDist)
        val centerBy = world.blockCoord(camPosZ + camForwardZ * leadDist)
        val minBx = centerBx - radiusBlocks
        val maxBx = centerBx + radiusBlocks
        val minBy = centerBy - radiusBlocks
        val maxBy = centerBy + radiusBlocks

        // PASS 0: Dynamic Real-Time Directional Sun Shadow Map Pass (buildings, gantries, trees, ramps & player car)
        if (shadowFboReady) {
            renderShadowMapPass(
                minBx = minBx, maxBx = maxBx,
                minBy = minBy, maxBy = maxBy,
                sunX = sunX, sunY = sunY, sunZ = sunZ,
                carStyle = state.selectedCar.bodyStyle
            )
        }

        GLES20.glClearColor(0.03f, 0.05f, 0.09f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // PASS 1: 3D Procedural Atmospheric Sky Dome (Rayleigh+Mie sky, blazing 3D Sun, animated volumetric clouds, stars & Moon)
        drawSkyDome(
            botR = fogR, botG = fogG, botB = fogB,
            topR = skyTopR, topG = skyTopG, topB = skyTopB,
            sunX = sunX, sunY = sunY, sunZ = sunZ,
            sunR = sunR, sunG = sunG, sunB = sunB,
            nightFactor = nightFactor,
            sunsetFactor = sunsetFactor,
            cloudCover = cloudCover,
            spaceFactor = spaceFactor,
            timeSec = viewModel.simTimeSec,
            domeRadius = farClip * 0.72f
        )

        // Setup Lit PBR + Soft Shadow shader globals
        GLES20.glUseProgram(litShader.programId)
        GLES20.glUniform3f(litShader.uCameraPos, camPosX, camPosY, camPosZ)
        GLES20.glUniform3f(litShader.uSunDir, sunX, sunY, sunZ)
        GLES20.glUniform3f(litShader.uSunColor, sunR, sunG, sunB)
        GLES20.glUniform3f(litShader.uSkyAmbient, ambSkyR, ambSkyG, ambSkyB)
        GLES20.glUniform3f(litShader.uGroundAmbient, ambSkyR * 0.44f, ambSkyG * 0.44f, ambSkyB * 0.48f)
        GLES20.glUniform1f(litShader.uNightFactor, nightFactor)
        GLES20.glUniform1f(litShader.uTime, viewModel.simTimeSec)
        GLES20.glUniform3f(litShader.uFogColor, fogR, fogG, fogB)
        GLES20.glUniform1f(litShader.uFogStart, fogStart)
        GLES20.glUniform1f(litShader.uFogEnd, fogEnd)
        GLES20.glUniformMatrix4fv(litShader.uLightViewProjMatrix, 1, false, lightViewProjMatrix, 0)

        // Bind real-time shadow map texture to GL_TEXTURE1
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shadowTexId)
        GLES20.glUniform1i(litShader.uShadowMap, 1)
        GLES20.glUniform1f(litShader.uShadowEnabled, if (shadowFboReady) 1f else 0f)

        // Restore GL_TEXTURE0 for 4K/2K surface material textures
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(litShader.uTexture, 0)

        // PASS 2: 3D Road Grid, Highway Medians, Intersections, Sidewalks, Parks, Multi-Tier Skyscrapers, Gantries & Trees
        drawRoadsAndIntersections(minBx, maxBx + 1, minBy, maxBy + 1, isRain, nightFactor, viewModel.simTimeSec)

        for (by in minBy..maxBy) {
            for (bx in minBx..maxBx) {
                val block = world.getBlock(bx, by)
                drawCityBlock3D(block, nightFactor, isRain, viewModel.simTimeSec)
            }
        }

        // PASS 3: Detailed Sculpted 3D Player Car (Open traffic-free megacity!)
        val carSpec = state.selectedCar
        val paint = CarCatalog.paintAt(state.paintIndex)
        drawPlayerCar3D(
            carStyle = carSpec.bodyStyle,
            paint = paint,
            headlightsOn = state.headlightsOn || nightFactor > 0.35f
        )

        // PASS 4: Transparent 3D Effects (Soft sun-cast contact shadows, Skid marks, Streetlamp pools, Headlight cones, Nitro & SpaceX Thrusters, Lingering Volumetric Smoke, Sparks, Rain, GPS Beam)
        drawTransparentEffects(
            nightFactor = nightFactor,
            headlightsOn = state.headlightsOn || nightFactor > 0.35f,
            isRain = isRain,
            sunX = sunX,
            sunY = sunY,
            sunZ = sunZ,
            minBx = minBx,
            maxBx = maxBx,
            minBy = minBy,
            maxBy = maxBy,
            waypoint = state.waypoint
        )
    }

    /**
     * Renders nearby 3D buildings, overhead highway gantries, stunt ramps, trees, and the player's
     * sculpted 3D car into the off-screen 1536x1536 sun-space depth shadow map so real-time 9-tap
     * PCF soft shadows fall across asphalt, sidewalks, and bodywork.
     */
    private fun renderShadowMapPass(
        minBx: Int, maxBx: Int,
        minBy: Int, maxBy: Int,
        sunX: Float, sunY: Float, sunZ: Float,
        carStyle: CarBodyStyle
    ) {
        val p = viewModel.physics
        val focusX = p.x + cos(camYaw) * 14f
        val focusY = (p.altitudeMeters * 0.5f).coerceIn(0f, 80f)
        val focusZ = p.y + sin(camYaw) * 14f

        val sunLen = kotlin.math.sqrt(sunX * sunX + sunY * sunY + sunZ * sunZ).coerceAtLeast(0.001f)
        val dirX = sunX / sunLen
        val dirY = sunY / sunLen
        val dirZ = sunZ / sunLen

        val orthoRadius = 118f
        Matrix.orthoM(lightProjMatrix, 0, -orthoRadius, orthoRadius, -orthoRadius, orthoRadius, 8f, 380f)
        Matrix.setLookAtM(
            lightViewMatrix, 0,
            focusX + dirX * 185f, focusY + dirY * 185f, focusZ + dirZ * 185f,
            focusX, focusY, focusZ,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(lightViewProjMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, shadowFboId)
        GLES20.glViewport(0, 0, SHADOW_MAP_SIZE, SHADOW_MAP_SIZE)
        // Clear RG depth to 1.0 (far plane)
        GLES20.glClearColor(1f, 1f, 1f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        GLES20.glUseProgram(shadowDepthShader.programId)
        val world = viewModel.world
        val maxShadowDistSq = 155f * 155f

        for (by in minBy..maxBy) {
            for (bx in minBx..maxBx) {
                val block = world.getBlock(bx, by)
                val blockCenterX = bx * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                val blockCenterZ = by * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                val bdx = blockCenterX - focusX
                val bdz = blockCenterZ - focusZ
                if (bdx * bdx + bdz * bdz > 240f * 240f) continue

                // 1. Skyscrapers & multi-tier buildings casting long architectural shadows across avenues
                for (i in block.buildings.indices) {
                    val b = block.buildings[i]
                    val dx = b.centerX - focusX
                    val dz = b.centerY - focusZ
                    if (dx * dx + dz * dz > maxShadowDistSq) continue
                    val h = b.heightMeters
                    val baseGround = 0.24f
                    drawShadowMesh(unitBox, b.centerX, baseGround + h * 0.5f, b.centerY, b.width, h, b.depth, 0f)
                    if (b.hasSetbackTier) {
                        val tierW = b.width * 0.66f
                        val tierD = b.depth * 0.66f
                        val tierH = (h * 0.22f).coerceIn(6.5f, 18.0f)
                        drawShadowMesh(unitBox, b.centerX, baseGround + h + 0.8f + tierH * 0.5f, b.centerY, tierW, tierH, tierD, 0f)
                    }
                }

                // 2. Stunt launch ramps & overhead expressway gantry arches
                for (i in block.stuntRamps.indices) {
                    val r = block.stuntRamps[i]
                    val dx = r.centerX - focusX; val dz = r.centerY - focusZ
                    if (dx * dx + dz * dz > maxShadowDistSq) continue
                    drawShadowMesh(rampWedgeMesh, r.centerX, 0.02f, r.centerY, r.length, r.height, r.width, r.yawDeg)
                }
                for (i in block.highwayArches.indices) {
                    val arch = block.highwayArches[i]
                    val dx = arch.x - focusX; val dz = arch.y - focusZ
                    if (dx * dx + dz * dz > maxShadowDistSq) continue
                    val halfSpan = arch.spanWidth * 0.5f
                    val rad = (arch.rotYDeg * PI / 180.0).toFloat()
                    val sideX = -sin(rad)
                    val sideZ = cos(rad)
                    for (side in floatArrayOf(-1f, 1f)) {
                        val px = arch.x + sideX * (halfSpan * side)
                        val pz = arch.y + sideZ * (halfSpan * side)
                        drawShadowMesh(unitBox, px, arch.height * 0.5f, pz, 0.92f, arch.height, 0.92f, arch.rotYDeg)
                    }
                    drawShadowMesh(unitBox, arch.x, arch.height, arch.y, 1.35f, 1.35f, arch.spanWidth + 1.2f, arch.rotYDeg)
                }

                // 3. Boulevard trees casting natural foliage shadows
                for (i in block.trees.indices) {
                    val t = block.trees[i]
                    val dx = t.x - focusX; val dz = t.y - focusZ
                    if (dx * dx + dz * dz > 110f * 110f) continue
                    drawShadowMesh(treeCrownMesh, t.x, 0.25f + t.heightMeters * 0.30f, t.y, t.radius * 1.18f, t.heightMeters * 0.56f, t.radius * 1.18f, 0f)
                    drawShadowMesh(treeCrownMesh, t.x, 0.25f + t.heightMeters * 0.60f, t.y, t.radius * 0.82f, t.heightMeters * 0.44f, t.radius * 0.82f, 0f)
                }
            }
        }

        // 4. Player's sculpted 3D car body, cabin & 4 wheels casting crisp real-time sun shadow!
        playerCarModels[carStyle]?.let { model ->
            val yawDeg = -(p.heading * 180.0 / PI).toFloat()
            val pitchDeg = (p.bodyPitchRad * 180.0 / PI).toFloat()
            val rollDeg = (p.bodyRollRad * 180.0 / PI).toFloat()

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
            Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
            Matrix.multiplyMM(lightMvpMatrix, 0, lightViewProjMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(shadowDepthShader.uLightMvpMatrix, 1, false, lightMvpMatrix, 0)

            model.bodyMesh.drawShadowDepth(shadowDepthShader)
            model.glassMesh.drawShadowDepth(shadowDepthShader)
            model.trimMesh.drawShadowDepth(shadowDepthShader)

            val hoverWheelTuck = (p.altitudeMeters / 3.0f).coerceIn(0f, 1f) * 0.09f
            for (wm in model.wheels) {
                Matrix.setIdentityM(wheelMatrix, 0)
                Matrix.translateM(wheelMatrix, 0, p.x, p.altitudeMeters + hoverWheelTuck, p.y)
                Matrix.rotateM(wheelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.rotateM(wheelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                Matrix.rotateM(wheelMatrix, 0, rollDeg, 1f, 0f, 0f)
                Matrix.translateM(wheelMatrix, 0, wm.x, wm.y, wm.z)
                Matrix.scaleM(wheelMatrix, 0, wm.radius, wm.radius, wm.width)
                Matrix.multiplyMM(lightMvpMatrix, 0, lightViewProjMatrix, 0, wheelMatrix, 0)
                GLES20.glUniformMatrix4fv(shadowDepthShader.uLightMvpMatrix, 1, false, lightMvpMatrix, 0)
                wheelMeshes.tireMesh.drawShadowDepth(shadowDepthShader)
            }
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewportW, viewportH)
    }

    private fun drawShadowMesh(
        mesh: GlMesh,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        rotYDeg: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, tx, ty, tz)
        if (rotYDeg != 0f) Matrix.rotateM(modelMatrix, 0, rotYDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(lightMvpMatrix, 0, lightViewProjMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(shadowDepthShader.uLightMvpMatrix, 1, false, lightMvpMatrix, 0)
        mesh.drawShadowDepth(shadowDepthShader)
    }

    private fun updateThirdPersonCamera(dt: Float, mode: CameraMode, isGarage: Boolean) {
        val p = viewModel.physics
        if (!cameraInitialized) {
            camYaw = p.heading
            cameraInitialized = true
        }

        if (isGarage) {
            // Smooth 360° low-angle showroom orbit around the player's actual 3D car!
            val orbitDist = 6.2f
            val orbitHeight = 1.65f
            val angle = p.heading + garageOrbitAngle
            val targetX = p.x + cos(angle) * orbitDist
            val targetZ = p.y + sin(angle) * orbitDist
            // Offset look target slightly to right of camera so car sits cleanly on left half of landscape screen
            val rightX = -sin(angle)
            val rightZ = cos(angle)
            val lookX = p.x + rightX * 1.15f
            val lookZ = p.y + rightZ * 1.15f

            val lerp = min(1f, dt * 6f)
            camPosX += (targetX - camPosX) * lerp
            camPosY += (orbitHeight - camPosY) * lerp
            camPosZ += (targetZ - camPosZ) * lerp
            camLookX += (lookX - camLookX) * lerp
            camLookY += (0.85f - camLookY) * lerp
            camLookZ += (lookZ - camLookZ) * lerp
            currentFov += (48f - currentFov) * lerp
            return
        }

        // Smooth drift-trailing yaw: camera follows heading with spring lag so drifting looks cinematic!
        val twoPi = (2.0 * PI).toFloat()
        var yawDiff = p.heading - camYaw
        while (yawDiff > PI) yawDiff -= twoPi
        while (yawDiff < -PI) yawDiff += twoPi
        val yawSpeed = if (p.isDrifting) 3.8f else 6.8f
        camYaw += yawDiff * min(1f, dt * yawSpeed)

        val speedNorm = (p.speedKmh / 420f).coerceIn(0f, 1.35f)
        val (baseDist, baseHeight, lookHeight, baseFov) = when (mode) {
            CameraMode.DYNAMIC -> floatArrayOf(7.2f + speedNorm * 1.15f, 2.55f + speedNorm * 0.24f, 1.15f, 58f + speedNorm * 13.5f)
            CameraMode.CLOSE -> floatArrayOf(4.7f + speedNorm * 0.55f, 1.85f, 1.05f, 62f + speedNorm * 12.5f)
            CameraMode.WIDE -> floatArrayOf(11.8f + speedNorm * 1.55f, 5.10f, 1.10f, 55f + speedNorm * 11.5f)
        }
        val nitroFovBoost = when {
            p.isFlightThrusterActive -> 7.0f
            p.isNitroActive -> 6.0f
            else -> 0f
        }
        val targetFov = (baseFov + nitroFovBoost).coerceAtMost(84f)
        currentFov += (targetFov - currentFov) * min(1f, dt * 5f)

        val shake = viewModel.camera.shakeMag
        val shakeOffX = if (shake > 0.01f) sin(viewModel.simTimeSec * 72f) * shake * 0.25f else 0f
        val shakeOffY = if (shake > 0.01f) cos(viewModel.simTimeSec * 61f) * shake * 0.18f else 0f

        val flyPullback = min(p.altitudeMeters * 0.12f, 4.2f)
        val flyLift = min(p.altitudeMeters * 0.05f, 2.0f)
        val targetCamX = p.x - cos(camYaw) * (baseDist + flyPullback) + shakeOffX
        val targetCamZ = p.y - sin(camYaw) * (baseDist + flyPullback)
        val targetCamY = (baseHeight + p.altitudeMeters + flyLift + shakeOffY).coerceAtLeast(0.85f)

        // At unlimited altitude, keep look-target tightly locked to the car's vertical level so 3D pitch & roll stay readable
        val lookForward = if (p.altitudeMeters > 3f) 5.5f else 7.5f
        val targetLookX = p.x + cos(p.heading) * lookForward
        val targetLookZ = p.y + sin(p.heading) * lookForward
        val targetLookY = lookHeight + p.altitudeMeters

        val follow = min(1f, dt * 13f)
        camPosX += (targetCamX - camPosX) * follow
        camPosY += (targetCamY - camPosY) * follow
        camPosZ += (targetCamZ - camPosZ) * follow
        camLookX += (targetLookX - camLookX) * follow
        camLookY += (targetLookY - camLookY) * follow
        camLookZ += (targetLookZ - camLookZ) * follow
    }

    private fun drawSkyDome(
        botR: Float, botG: Float, botB: Float,
        topR: Float, topG: Float, topB: Float,
        sunX: Float, sunY: Float, sunZ: Float,
        sunR: Float, sunG: Float, sunB: Float,
        nightFactor: Float,
        sunsetFactor: Float,
        cloudCover: Float,
        spaceFactor: Float,
        timeSec: Float,
        domeRadius: Float
    ) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        GLES20.glUseProgram(atmosphericSkyShader.programId)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, camPosX, camPosY, camPosZ)
        Matrix.scaleM(modelMatrix, 0, domeRadius, domeRadius, domeRadius)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        GLES20.glUniformMatrix4fv(atmosphericSkyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniform3f(atmosphericSkyShader.uHorizonColor, botR, botG, botB)
        GLES20.glUniform3f(atmosphericSkyShader.uZenithColor, topR, topG, topB)
        GLES20.glUniform3f(atmosphericSkyShader.uSunDir, sunX, sunY, sunZ)
        GLES20.glUniform3f(atmosphericSkyShader.uSunColor, sunR, sunG, sunB)
        GLES20.glUniform1f(atmosphericSkyShader.uNightFactor, nightFactor)
        GLES20.glUniform1f(atmosphericSkyShader.uSunsetFactor, sunsetFactor)
        GLES20.glUniform1f(atmosphericSkyShader.uCloudCover, cloudCover)
        GLES20.glUniform1f(atmosphericSkyShader.uSpaceFactor, spaceFactor)
        GLES20.glUniform1f(atmosphericSkyShader.uTime, timeSec)
        skyDome.drawSky(atmosphericSkyShader)

        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun drawRoadsAndIntersections(
        minBx: Int, maxBx: Int,
        minBy: Int, maxBy: Int,
        isRain: Boolean,
        nightFactor: Float,
        simTimeSec: Float
    ) {
        val roadSpec = if (isRain) 0.72f else 0.16f
        val roadShine = if (isRain) 52f else 16f
        val roadTint = if (isRain) 0.78f else 1.0f
        val roadWet = if (isRain) 1.0f else 0f
        val segLen = CityWorld.BLOCK_SIZE - CityWorld.ROAD_WIDTH

        // Straight 6-lane 2048px 4K-grade weathered asphalt segments with real-time wet rain puddles & micro-bump relief
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.roadStraight)
        setMaterial(roadTint, roadTint, roadTint, 1f, 0f, 0f, 0f, roadSpec, roadShine, useTex = true, uvX = 1f, uvY = 4.5f, wetness = roadWet, microBump = 0.88f)

        // Vertical avenues (along Z at x = ix * BLOCK_SIZE)
        for (ix in minBx..maxBx) {
            val rx = ix * CityWorld.BLOCK_SIZE
            for (iy in minBy until maxBy) {
                val rz = iy * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                drawTransformedMesh(unitQuad, rx, 0f, rz, CityWorld.ROAD_WIDTH, 1f, segLen, 0f)
            }
        }

        // Horizontal avenues (along X at z = iy * BLOCK_SIZE, rotated 90 deg)
        for (iy in minBy..maxBy) {
            val rz = iy * CityWorld.BLOCK_SIZE
            for (ix in minBx until maxBx) {
                val rx = ix * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                drawTransformedMesh(unitQuad, rx, 0f, rz, CityWorld.ROAD_WIDTH, 1f, segLen, 90f)
            }
        }

        // Intersections with 1024px zebra crosswalks, manhole detail & wet puddle reflections
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.intersection)
        setMaterial(roadTint, roadTint, roadTint, 1f, 0f, 0f, 0f, roadSpec, roadShine, useTex = true, uvX = 1f, uvY = 1f, wetness = roadWet, microBump = 0.82f)
        for (iy in minBy..maxBy) {
            val rz = iy * CityWorld.BLOCK_SIZE
            for (ix in minBx..maxBx) {
                val rx = ix * CityWorld.BLOCK_SIZE
                drawTransformedMesh(unitQuad, rx, 0.006f, rz, CityWorld.ROAD_WIDTH, 1f, CityWorld.ROAD_WIDTH, 0f)
            }
        }

        // 3D Grand Expressway Concrete Jersey Median Barriers + Reflective Safety Beacons
        val world = viewModel.world
        val barrierLen = segLen - 18f
        val beaconGlow = 0.55f + nightFactor * 0.95f
        for (ix in minBx..maxBx) {
            if (!world.isHighwayAvenueX(ix)) continue
            val rx = ix * CityWorld.BLOCK_SIZE
            for (iy in minBy until maxBy) {
                val rz = iy * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                val dx = rx - camPosX; val dz = rz - camPosZ
                if (dx * dx + dz * dz > 340f * 340f) continue
                setMaterial(0.46f, 0.50f, 0.56f, 1f, 0f, 0f, 0f, 0.22f, 16f, useTex = false)
                drawTransformedMesh(unitBox, rx, 0.36f, rz, 0.62f, 0.72f, barrierLen, 0f)
                setMaterial(0.0f, 0.90f, 1.0f, 1f, 0.0f, 0.85f * beaconGlow, 1.0f * beaconGlow, 0.3f, 16f, useTex = false)
                drawTransformedMesh(unitBox, rx, 0.76f, rz, 0.24f, 0.12f, barrierLen * 0.92f, 0f)
            }
        }
        for (iy in minBy..maxBy) {
            if (!world.isHighwayAvenueY(iy)) continue
            val rz = iy * CityWorld.BLOCK_SIZE
            for (ix in minBx until maxBx) {
                val rx = ix * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f
                val dx = rx - camPosX; val dz = rz - camPosZ
                if (dx * dx + dz * dz > 340f * 340f) continue
                setMaterial(0.46f, 0.50f, 0.56f, 1f, 0f, 0f, 0f, 0.22f, 16f, useTex = false)
                drawTransformedMesh(unitBox, rx, 0.36f, rz, barrierLen, 0.72f, 0.62f, 0f)
                setMaterial(1.0f, 0.74f, 0.08f, 1f, 1.0f * beaconGlow, 0.68f * beaconGlow, 0.05f * beaconGlow, 0.3f, 16f, useTex = false)
                drawTransformedMesh(unitBox, rx, 0.76f, rz, barrierLen * 0.92f, 0.12f, 0.24f, 0f)
            }
        }

        // 3D Cantilevered Overhead Steel Traffic Signal Gantries at nearby intersections
        val half = CityWorld.ROAD_HALF + 1.5f
        for (iy in minBy..maxBy) {
            val rz = iy * CityWorld.BLOCK_SIZE
            for (ix in minBx..maxBx) {
                val rx = ix * CityWorld.BLOCK_SIZE
                val dx = rx - camPosX
                val dz = rz - camPosZ
                if (dx * dx + dz * dz > 240f * 240f) continue

                val phase = world.trafficLightPhase(ix, iy, simTimeSec)
                val nsCol = when (phase) {
                    TrafficLightPhase.NS_GREEN -> floatArrayOf(0.05f, 1.0f, 0.45f)
                    TrafficLightPhase.NS_AMBER -> floatArrayOf(1.0f, 0.78f, 0.05f)
                    else -> floatArrayOf(1.0f, 0.14f, 0.24f)
                }
                val ewCol = when (phase) {
                    TrafficLightPhase.EW_GREEN -> floatArrayOf(0.05f, 1.0f, 0.45f)
                    TrafficLightPhase.EW_AMBER -> floatArrayOf(1.0f, 0.78f, 0.05f)
                    else -> floatArrayOf(1.0f, 0.14f, 0.24f)
                }

                // 2 diagonal cantilevered gantries overhanging the 6-lane intersection
                drawTrafficLightGantry(rx + half, rz - half, armDirX = -1f, armDirZ = 0f, signalRgb = nsCol, nightFactor = nightFactor)
                drawTrafficLightGantry(rx - half, rz + half, armDirX = 0f, armDirZ = -1f, signalRgb = ewCol, nightFactor = nightFactor)
            }
        }
    }

    private fun drawTrafficLightGantry(
        wx: Float,
        wz: Float,
        armDirX: Float,
        armDirZ: Float,
        signalRgb: FloatArray,
        nightFactor: Float
    ) {
        val armLen = 6.2f
        val armMidX = wx + armDirX * (armLen * 0.5f)
        val armMidZ = wz + armDirZ * (armLen * 0.5f)
        val headX = wx + armDirX * (armLen - 0.7f)
        val headZ = wz + armDirZ * (armLen - 0.7f)

        // Concrete base plinth & brushed steel vertical mast + cantilevered mast arm
        setMaterial(0.28f, 0.31f, 0.36f, 1f, 0f, 0f, 0f, 0.28f, 18f, useTex = false)
        drawTransformedMesh(unitBox, wx, 0.35f, wz, 0.65f, 0.70f, 0.65f, 0f)
        setMaterial(0.18f, 0.22f, 0.27f, 1f, 0f, 0f, 0f, 0.48f, 28f, useTex = false)
        drawTransformedMesh(unitBox, wx, 3.6f, wz, 0.30f, 6.8f, 0.30f, 0f)
        // Overhead horizontal mast arm
        val armW = if (armDirX != 0f) armLen else 0.24f
        val armD = if (armDirZ != 0f) armLen else 0.24f
        drawTransformedMesh(unitBox, armMidX, 6.75f, armMidZ, armW, 0.24f, armD, 0f)

        // Matte black 3-aspect signal housing hanging from arm
        setMaterial(0.08f, 0.09f, 0.11f, 1f, 0f, 0f, 0f, 0.2f, 12f, useTex = false)
        drawTransformedMesh(unitBox, headX, 5.95f, headZ, 0.56f, 1.38f, 0.56f, 0f)

        // Bright glowing 3D LED signal lens
        val boost = 0.90f + nightFactor * 0.55f
        setMaterial(
            signalRgb[0], signalRgb[1], signalRgb[2], 1f,
            signalRgb[0] * boost, signalRgb[1] * boost, signalRgb[2] * boost,
            0.25f, 10f, useTex = false
        )
        drawTransformedMesh(unitBox, headX, 5.95f, headZ, 0.64f, 0.42f, 0.64f, 0f)
    }

    private fun drawCityBlock3D(block: CityBlock, nightFactor: Float, isRain: Boolean, simTimeSec: Float) {
        val blockLeft = block.bx * CityWorld.BLOCK_SIZE + CityWorld.ROAD_HALF
        val blockTop = block.by * CityWorld.BLOCK_SIZE + CityWorld.ROAD_HALF
        val islandSize = CityWorld.BLOCK_SIZE - CityWorld.ROAD_WIDTH
        val centerX = blockLeft + islandSize * 0.5f
        val centerZ = blockTop + islandSize * 0.5f

        // 1. Raised 3D Concrete Sidewalk Island with crisp dark granite curb lip & stone micro-relief
        setMaterial(0.36f, 0.39f, 0.44f, 1f, 0f, 0f, 0f, 0.18f, 14f, useTex = false, microBump = 0.65f)
        drawTransformedMesh(unitBox, centerX, 0.10f, centerZ, islandSize + 0.35f, 0.20f, islandSize + 0.35f, 0f)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.sidewalk)
        setMaterial(0.88f, 0.90f, 0.94f, 1f, 0f, 0f, 0f, if (isRain) 0.42f else 0.10f, 18f, useTex = true, uvX = 16f, uvY = 16f, wetness = if (isRain) 0.62f else 0f, microBump = 0.72f)
        drawTransformedMesh(unitBox, centerX, 0.13f, centerZ, islandSize, 0.24f, islandSize, 0f)

        // 2. Park Grass & Reflective Waterfront Pond
        val innerSize = islandSize - CityWorld.SIDEWALK_WIDTH * 2f
        if (block.isPark) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.grass)
            setMaterial(0.95f, 1.0f, 0.95f, 1f, 0f, 0f, 0f, 0.05f, 8f, useTex = true, uvX = 10f, uvY = 10f, microBump = 0.85f)
            drawTransformedMesh(unitQuad, centerX, 0.26f, centerZ, innerSize, 1f, innerSize, 0f)

            block.waterPool?.let { pool ->
                val pw = pool.right - pool.left
                val pd = pool.bottom - pool.top
                // Stone fountain rim around pond
                setMaterial(0.55f, 0.58f, 0.62f, 1f, 0f, 0f, 0f, 0.2f, 12f, useTex = false)
                drawTransformedMesh(unitBox, (pool.left + pool.right) * 0.5f, 0.32f, (pool.top + pool.bottom) * 0.5f, pw + 1.2f, 0.26f, pd + 1.2f, 0f)

                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.water)
                setMaterial(0.9f, 0.96f, 1.0f, 1f, 0f, 0.05f, 0.10f, 0.90f, 54f, useTex = true, uvX = 5f, uvY = 5f)
                drawTransformedMesh(unitQuad, (pool.left + pool.right) * 0.5f, 0.46f, (pool.top + pool.bottom) * 0.5f, pw, 1f, pd, 0f)
            }
        }

        // 3. Hardcore Multi-Tier Detailed 3D Skyscrapers & Urban Buildings
        val facadeTex = when (block.district) {
            DistrictType.DOWNTOWN, DistrictType.HIGHWAY -> textures.facadeGlass
            DistrictType.MIDTOWN -> textures.facadeBrick
            DistrictType.INDUSTRIAL -> textures.facadeIndustrial
            DistrictType.PARK_WATERFRONT -> textures.facadeGlass
        }
        val winGlow = (0.12f + nightFactor * 0.95f).coerceIn(0.1f, 1.05f)

        val bdx = centerX - camPosX
        val bdz = centerZ - camPosZ
        val blockDistSq = bdx * bdx + bdz * bdz
        val highDetail = blockDistSq < 420f * 420f

        for (i in block.buildings.indices) {
            val b = block.buildings[i]
            drawBuilding3D(b, facadeTex, winGlow, nightFactor, highDetail, simTimeSec)
        }

        // 3b. 3D Stunt Launch Ramps & Overhead Grand Expressway Gantry Arches
        if (blockDistSq < 350f * 350f) {
            for (i in block.stuntRamps.indices) {
                drawStuntRamp3D(block.stuntRamps[i], nightFactor)
            }
            for (i in block.highwayArches.indices) {
                drawHighwayArch3D(block.highwayArches[i], nightFactor)
            }
        }

        // 4. 3D Layered Trees (within 265m)
        if (blockDistSq < 265f * 265f) {
            for (i in block.trees.indices) {
                val t = block.trees[i]
                setMaterial(0.32f, 0.22f, 0.14f, 1f, 0f, 0f, 0f, 0.05f, 6f, useTex = false)
                drawTransformedMesh(treeTrunkMesh, t.x, 0.25f, t.y, t.radius * 0.24f, t.heightMeters * 0.45f, t.radius * 0.24f, 0f)

                val gShade = when (t.shadeVariant) {
                    0 -> floatArrayOf(0.12f, 0.44f, 0.20f)
                    1 -> floatArrayOf(0.09f, 0.37f, 0.17f)
                    else -> floatArrayOf(0.15f, 0.50f, 0.25f)
                }
                setMaterial(gShade[0], gShade[1], gShade[2], 1f, 0f, 0f, 0f, 0.08f, 8f, useTex = false)
                drawTransformedMesh(treeCrownMesh, t.x, 0.25f + t.heightMeters * 0.30f, t.y, t.radius * 1.18f, t.heightMeters * 0.56f, t.radius * 1.18f, 0f)
                drawTransformedMesh(treeCrownMesh, t.x, 0.25f + t.heightMeters * 0.60f, t.y, t.radius * 0.82f, t.heightMeters * 0.44f, t.radius * 0.82f, 0f)
            }

            // 5. Modern 3D Cantilevered Streetlamp Posts along sidewalks
            for (i in block.lamps.indices) {
                val lamp = block.lamps[i]
                val ldx = lamp.x - camPosX
                val ldz = lamp.y - camPosZ
                if (ldx * ldx + ldz * ldz > 185f * 185f) continue

                setMaterial(0.22f, 0.26f, 0.33f, 1f, 0f, 0f, 0f, 0.48f, 28f, useTex = false)
                drawTransformedMesh(lampPostMesh, lamp.x, 0.25f, lamp.y, 1f, 1f, 1f, 0f)

                val lEm = 0.22f + nightFactor * 1.25f
                val lr = if (lamp.warm) 1.0f else 0.72f
                val lg = if (lamp.warm) 0.78f else 0.94f
                val lb = if (lamp.warm) 0.40f else 1.0f
                setMaterial(lr, lg, lb, 1f, lr * lEm, lg * lEm, lb * lEm, 0.25f, 10f, useTex = false)
                drawTransformedMesh(unitBox, lamp.x + 0.55f, 7.12f, lamp.y, 0.85f, 0.16f, 0.42f, 0f)
            }
        }
    }

    private fun drawStuntRamp3D(r: StuntRamp, nightFactor: Float) {
        // Metallic titanium/carbon ramp body
        setMaterial(0.20f, 0.25f, 0.32f, 1f, 0f, 0f, 0f, 0.65f, 36f, useTex = false)
        drawTransformedMesh(rampWedgeMesh, r.centerX, 0.02f, r.centerY, r.length, r.height, r.width, r.yawDeg)

        // Glowing neon side guide rails & top launch lip beacon
        val glow = 0.65f + nightFactor * 0.85f
        val cr = r.accentColor.red
        val cg = r.accentColor.green
        val cb = r.accentColor.blue
        setMaterial(cr, cg, cb, 1f, cr * glow, cg * glow, cb * glow, 0.5f, 24f, useTex = false)
        val lipX = r.centerX + r.dirX * (r.length * 0.46f)
        val lipZ = r.centerY + r.dirY * (r.length * 0.46f)
        drawTransformedMesh(unitBox, lipX, r.height - 0.08f, lipZ, 0.65f, 0.22f, r.width + 0.18f, r.yawDeg)
    }

    private fun drawHighwayArch3D(arch: HighwayArch, nightFactor: Float) {
        val halfSpan = arch.spanWidth * 0.5f
        val rad = (arch.rotYDeg * PI / 180.0).toFloat()
        val sideX = -sin(rad)
        val sideZ = cos(rad)

        // Twin steel support columns on either side of the highway + concrete footings
        setMaterial(0.28f, 0.32f, 0.38f, 1f, 0f, 0f, 0f, 0.3f, 16f, useTex = false)
        for (side in floatArrayOf(-1f, 1f)) {
            val px = arch.x + sideX * (halfSpan * side)
            val pz = arch.y + sideZ * (halfSpan * side)
            drawTransformedMesh(unitBox, px, 0.7f, pz, 1.45f, 1.4f, 1.45f, arch.rotYDeg)
        }
        setMaterial(0.18f, 0.22f, 0.28f, 1f, 0f, 0f, 0f, 0.58f, 36f, useTex = false)
        for (side in floatArrayOf(-1f, 1f)) {
            val px = arch.x + sideX * (halfSpan * side)
            val pz = arch.y + sideZ * (halfSpan * side)
            drawTransformedMesh(unitBox, px, arch.height * 0.5f, pz, 0.92f, arch.height, 0.92f, arch.rotYDeg)
        }
        // Overhead structural truss gantry cross-beam
        drawTransformedMesh(unitBox, arch.x, arch.height, arch.y, 1.25f, 1.25f, arch.spanWidth + 1.2f, arch.rotYDeg)

        // Glowing neon highway directional sign board & overhead cyber strip
        val glow = 0.70f + nightFactor * 0.95f
        val nr = arch.neonColor.red
        val ng = arch.neonColor.green
        val nb = arch.neonColor.blue
        setMaterial(nr, ng, nb, 1f, nr * glow, ng * glow, nb * glow, 0.45f, 24f, useTex = false)
        drawTransformedMesh(unitBox, arch.x, arch.height + 0.16f, arch.y, 1.44f, 0.62f, arch.spanWidth * 0.72f, arch.rotYDeg)
    }

    private fun drawBuilding3D(
        b: Building,
        facadeTex: Int,
        winGlow: Float,
        nightFactor: Float,
        highDetail: Boolean,
        simTimeSec: Float
    ) {
        val cx = b.centerX
        val cz = b.centerY
        val w = b.width
        val d = b.depth
        val h = b.heightMeters
        val baseGround = 0.24f
        val podiumH = b.podiumHeight.coerceAtMost(h * 0.32f)
        val isGlassTower = (facadeTex == textures.facadeGlass)
        val isBrickMidtown = (facadeTex == textures.facadeBrick)
        val isCloseDetail = highDetail && ((cx - camPosX) * (cx - camPosX) + (cz - camPosZ) * (cz - camPosZ) < 285f * 285f)

        // 1. Ground-Floor Architectural Granite/Steel Lobby Podium + Glowing Glass Atrium + Colonnade Pillars + Canopy
        if (highDetail) {
            setMaterial(
                b.baseColor.red * 0.58f,
                b.baseColor.green * 0.58f,
                b.baseColor.blue * 0.64f,
                1f, 0f, 0f, 0f, spec = 0.46f, shine = 28f, useTex = false, microBump = 0.55f
            )
            drawTransformedMesh(unitBox, cx, baseGround + podiumH * 0.5f, cz, w + 0.88f, podiumH, d + 0.88f, 0f)

            // Recessed illuminated double-height glass lobby atrium strip
            val lobbyEm = 0.30f + nightFactor * 0.78f
            setMaterial(
                b.windowTint.red, b.windowTint.green, b.windowTint.blue, 1f,
                b.windowTint.red * lobbyEm, b.windowTint.green * lobbyEm, b.windowTint.blue * lobbyEm,
                spec = 1.05f, shine = 76f, useTex = false, clearcoat = 0.75f, microBump = 0.0f
            )
            drawTransformedMesh(unitBox, cx, baseGround + podiumH * 0.46f, cz, w + 0.98f, podiumH * 0.54f, d + 0.98f, 0f)

            // Ground-floor architectural colonnade pillars around the lobby perimeter + cantilevered entrance canopy marquee
            if (isCloseDetail) {
                setMaterial(0.32f, 0.35f, 0.40f, 1f, 0f, 0f, 0f, 0.55f, 36f, useTex = false, microBump = 0.45f)
                val colW = 0.68f
                for (sx in floatArrayOf(-0.48f, -0.18f, 0.18f, 0.48f)) {
                    for (sz in floatArrayOf(-0.5f, 0.5f)) {
                        drawTransformedMesh(unitBox, cx + sx * w, baseGround + podiumH * 0.5f, cz + sz * (d + 1.12f), colW, podiumH, colW, 0f)
                    }
                }
                // Cantilevered steel & illuminated glass entrance canopy projecting over the sidewalk on +Z and -Z entrances
                val canopyW = (w * 0.38f).coerceIn(5.0f, 12.0f)
                val canopyY = baseGround + podiumH * 0.68f
                setMaterial(0.18f, 0.21f, 0.26f, 1f, 0f, 0f, 0f, 0.65f, 42f, useTex = false)
                drawTransformedMesh(unitBox, cx, canopyY, cz + d * 0.5f + 1.35f, canopyW, 0.34f, 2.2f, 0f)
                drawTransformedMesh(unitBox, cx, canopyY, cz - d * 0.5f - 1.35f, canopyW, 0.34f, 2.2f, 0f)
                // Warm under-canopy downlight strip illuminating the entrance doorway
                val entryGlow = 0.48f + nightFactor * 0.85f
                setMaterial(1.0f, 0.86f, 0.62f, 1f, 1.0f * entryGlow, 0.84f * entryGlow, 0.56f * entryGlow, 0.3f, 16f, useTex = false)
                drawTransformedMesh(unitBox, cx, canopyY - 0.18f, cz + d * 0.5f + 1.30f, canopyW * 0.86f, 0.08f, 1.5f, 0f)
                drawTransformedMesh(unitBox, cx, canopyY - 0.18f, cz - d * 0.5f - 1.30f, canopyW * 0.86f, 0.08f, 1.5f, 0f)
            }

            // Podium stone cornice ledge with stepped architectural molding
            setMaterial(0.44f, 0.48f, 0.54f, 1f, 0f, 0f, 0f, 0.28f, 18f, useTex = false, microBump = 0.60f)
            drawTransformedMesh(unitBox, cx, baseGround + podiumH + 0.28f, cz, w + 1.24f, 0.58f, d + 1.24f, 0f)
        }

        // 2. Main 2048px/1024px Textured Skyscraper Shaft with Architectural Mullions & Glowing Windows
        val shaftBottom = if (highDetail) baseGround + podiumH else baseGround
        val shaftH = (h - (if (highDetail) podiumH else 0f)).coerceAtLeast(4f)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, facadeTex)
        val uvX = (w / 14f).coerceAtLeast(1f)
        val uvY = (shaftH / 16f).coerceAtLeast(1f)
        val facadeMicroBump = if (isGlassTower) 0.16f else 0.68f
        val facadeClearcoat = if (isGlassTower) 0.52f else 0.06f
        GLES20.glUniform1f(litShader.uNightWindowGlow, winGlow)
        setMaterial(
            0.78f + b.baseColor.red * 0.35f,
            0.78f + b.baseColor.green * 0.35f,
            0.78f + b.baseColor.blue * 0.35f,
            1f, 0f, 0f, 0f,
            spec = if (isGlassTower) 0.78f else 0.40f,
            shine = if (isGlassTower) 64f else 28f,
            useTex = true, uvX = uvX, uvY = uvY,
            clearcoat = facadeClearcoat,
            microBump = facadeMicroBump
        )
        drawTransformedMesh(unitWallBox, cx, shaftBottom + shaftH * 0.5f, cz, w, shaftH, d, 0f)
        GLES20.glUniform1f(litShader.uNightWindowGlow, 0f)

        // 2b. Full-Height 3D Architectural Structural Exoskeleton Pillars & Vertical Facade Fin Mullions!
        if (highDetail) {
            val pillarR = b.roofColor.red * 0.74f
            val pillarG = b.roofColor.green * 0.76f
            val pillarB = b.roofColor.blue * 0.82f
            setMaterial(
                pillarR, pillarG, pillarB, 1f, 0f, 0f, 0f,
                spec = if (isGlassTower) 0.62f else 0.28f,
                shine = if (isGlassTower) 42f else 18f,
                useTex = false,
                clearcoat = if (isGlassTower) 0.30f else 0f,
                microBump = 0.50f
            )
            // 4 Heavy 3D Corner Megacolumns framing the entire tower
            val cornerSize = if (h > 40f) 1.05f else 0.78f
            val halfW = w * 0.5f
            val halfD = d * 0.5f
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    drawTransformedMesh(
                        unitBox,
                        cx + sx * halfW,
                        shaftBottom + shaftH * 0.5f,
                        cz + sz * halfD,
                        cornerSize, shaftH, cornerSize, 0f
                    )
                }
            }

            // Intermediate vertical 3D structural fin piers along all 4 facades (eliminates flat-box look!)
            if (isCloseDetail) {
                val finThick = 0.42f
                val finDepth = 0.56f
                for (frac in floatArrayOf(-0.24f, 0.24f)) {
                    // Front (+Z) & Back (-Z) vertical fins
                    drawTransformedMesh(unitBox, cx + frac * w, shaftBottom + shaftH * 0.5f, cz + halfD + 0.14f, finThick, shaftH, finDepth, 0f)
                    drawTransformedMesh(unitBox, cx + frac * w, shaftBottom + shaftH * 0.5f, cz - halfD - 0.14f, finThick, shaftH, finDepth, 0f)
                    // Left (-X) & Right (+X) vertical fins
                    drawTransformedMesh(unitBox, cx + halfW + 0.14f, shaftBottom + shaftH * 0.5f, cz + frac * d, finDepth, shaftH, finThick, 0f)
                    drawTransformedMesh(unitBox, cx - halfW - 0.14f, shaftBottom + shaftH * 0.5f, cz + frac * d, finDepth, shaftH, finThick, 0f)
                }
            }
        }

        // 2c. 3D Protruding Cantilevered Apartment Balconies with Tinted Glass Railings on Midtown & Waterfront Buildings!
        if (isCloseDetail && (isBrickMidtown || (!isGlassTower && h > 18f) || (isGlassTower && (b.litSeed and 3) == 1))) {
            val balcW = (w * 0.24f).coerceIn(3.4f, 6.2f)
            val balcOut = 1.15f
            var floorY = shaftBottom + 4.8f
            while (floorY < baseGround + h - 4.5f) {
                // Concrete balcony floor slab on -0.24W and +0.24W bays
                setMaterial(0.48f, 0.50f, 0.55f, 1f, 0f, 0f, 0f, 0.25f, 16f, useTex = false, microBump = 0.55f)
                for (bxOff in floatArrayOf(-w * 0.24f, w * 0.24f)) {
                    drawTransformedMesh(unitBox, cx + bxOff, floorY, cz + d * 0.5f + balcOut * 0.45f, balcW, 0.24f, balcOut, 0f)
                    drawTransformedMesh(unitBox, cx + bxOff, floorY, cz - d * 0.5f - balcOut * 0.45f, balcW, 0.24f, balcOut, 0f)
                }
                // Smoked glass / steel balcony safety parapet railing
                setMaterial(0.16f, 0.26f, 0.36f, 1f, 0f, 0f, 0f, 0.85f, 56f, useTex = false, clearcoat = 0.65f)
                for (bxOff in floatArrayOf(-w * 0.24f, w * 0.24f)) {
                    drawTransformedMesh(unitBox, cx + bxOff, floorY + 0.56f, cz + d * 0.5f + balcOut * 0.86f, balcW, 0.85f, 0.12f, 0f)
                    drawTransformedMesh(unitBox, cx + bxOff, floorY + 0.56f, cz - d * 0.5f - balcOut * 0.86f, balcW, 0.85f, 0.12f, 0f)
                }
                floorY += 5.4f
            }
        }

        // 3. Intermediate Horizontal Architectural Cornice Ledges & Mechanical Louver Bands on tall towers
        if (highDetail && h > 24f) {
            setMaterial(
                b.roofColor.red * 0.85f, b.roofColor.green * 0.85f, b.roofColor.blue * 0.90f,
                1f, 0f, 0f, 0f, spec = 0.38f, shine = 24f, useTex = false, microBump = 0.55f
            )
            var bandY = baseGround + podiumH + 18f
            var bandIdx = 0
            while (bandY < baseGround + h - 7f) {
                drawTransformedMesh(unitBox, cx, bandY, cz, w + 0.78f, 0.62f, d + 0.78f, 0f)
                // Every second band on mega-skyscrapers features a recessed dark mechanical sky-lobby band with accent LEDs
                if (bandIdx % 2 == 1 && h > 48f) {
                    setMaterial(0.12f, 0.15f, 0.20f, 1f, 0f, 0f, 0f, 0.35f, 20f, useTex = false)
                    drawTransformedMesh(unitBox, cx, bandY + 1.25f, cz, w + 0.36f, 1.8f, d + 0.36f, 0f)
                    b.neonAccent?.let { neon ->
                        val mGlow = 0.40f + nightFactor * 0.85f
                        setMaterial(neon.red, neon.green, neon.blue, 1f, neon.red * mGlow, neon.green * mGlow, neon.blue * mGlow, 0.4f, 18f, useTex = false)
                        drawTransformedMesh(unitBox, cx, bandY + 2.22f, cz, w + 0.82f, 0.18f, d + 0.82f, 0f)
                    }
                    setMaterial(
                        b.roofColor.red * 0.85f, b.roofColor.green * 0.85f, b.roofColor.blue * 0.90f,
                        1f, 0f, 0f, 0f, spec = 0.38f, shine = 24f, useTex = false, microBump = 0.55f
                    )
                }
                bandY += 20f
                bandIdx++
            }
        }

        // 4. Rooftop Parapet Crown Slab + Recessed Tar/Gravel Roof Deck + Perimeter Safety Parapet Walls
        val roofY = baseGround + h
        setMaterial(b.roofColor.red, b.roofColor.green, b.roofColor.blue, 1f, 0f, 0f, 0f, 0.22f, 16f, useTex = false, microBump = 0.65f)
        drawTransformedMesh(unitBox, cx, roofY + 0.36f, cz, w + 0.65f, 0.72f, d + 0.65f, 0f)
        if (highDetail && !b.hasSetbackTier) {
            // 4 Raised perimeter parapet walls surrounding the rooftop deck
            val pWallH = 0.85f
            val pWallT = 0.42f
            drawTransformedMesh(unitBox, cx, roofY + 0.72f + pWallH * 0.5f, cz + d * 0.5f, w + 0.4f, pWallH, pWallT, 0f)
            drawTransformedMesh(unitBox, cx, roofY + 0.72f + pWallH * 0.5f, cz - d * 0.5f, w + 0.4f, pWallH, pWallT, 0f)
            drawTransformedMesh(unitBox, cx + w * 0.5f, roofY + 0.72f + pWallH * 0.5f, cz, pWallT, pWallH, d + 0.4f, 0f)
            drawTransformedMesh(unitBox, cx - w * 0.5f, roofY + 0.72f + pWallH * 0.5f, cz, pWallT, pWallH, d + 0.4f, 0f)
        }

        // 5. Glowing 3D Multi-Face Cyber Billboards & Vertical Blade Signs mounted on Downtown / Highway Tower Facades
        if (highDetail && b.billboardColor != null && h > 22f) {
            val bbY = baseGround + podiumH + (h - podiumH) * 0.34f
            val bbW = (w * 0.56f).coerceIn(5.5f, 15.0f)
            val bbH = (h * 0.14f).coerceIn(3.2f, 6.5f)
            val bbGlow = 0.65f + nightFactor * 0.95f
            val bc = b.billboardColor
            // Metallic billboard frame & illuminated screen panel on +Z face
            setMaterial(0.10f, 0.12f, 0.16f, 1f, 0f, 0f, 0f, 0.45f, 24f, useTex = false)
            drawTransformedMesh(unitBox, cx, bbY, cz + d * 0.5f + 0.34f, bbW + 0.65f, bbH + 0.65f, 0.48f, 0f)
            setMaterial(bc.red, bc.green, bc.blue, 1f, bc.red * bbGlow, bc.green * bbGlow, bc.blue * bbGlow, 0.65f, 36f, useTex = false)
            drawTransformedMesh(unitBox, cx, bbY, cz + d * 0.5f + 0.54f, bbW, bbH, 0.18f, 0f)

            // Secondary vertical architectural neon fin blade sign on +X or -X corner
            if (isCloseDetail && h > 36f) {
                val bladeH = (h * 0.28f).coerceIn(8.0f, 18.0f)
                val bladeY = baseGround + podiumH + (h - podiumH) * 0.56f
                val sideSign = if ((b.litSeed and 1) == 0) 1f else -1f
                setMaterial(0.10f, 0.12f, 0.16f, 1f, 0f, 0f, 0f, 0.45f, 24f, useTex = false)
                drawTransformedMesh(unitBox, cx + sideSign * (w * 0.5f + 0.65f), bladeY, cz, 1.15f, bladeH + 0.5f, 0.36f, 0f)
                setMaterial(bc.red, bc.green, bc.blue, 1f, bc.red * bbGlow, bc.green * bbGlow, bc.blue * bbGlow, 0.65f, 36f, useTex = false)
                drawTransformedMesh(unitBox, cx + sideSign * (w * 0.5f + 0.78f), bladeY, cz, 0.95f, bladeH, 0.44f, 0f)
            }
        }

        // 6. Stepped Upper Setback Tiers (1st & 2nd Tapered Crown Tiers) + Architectural Rooftop Infrastructure
        var crownTopY = roofY + 0.72f
        var topSpanW = w
        var topSpanD = d
        if (b.hasSetbackTier) {
            val tierW = w * 0.68f
            val tierD = d * 0.68f
            val tierH = (h * 0.22f).coerceIn(6.5f, 18.0f)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, facadeTex)
            GLES20.glUniform1f(litShader.uNightWindowGlow, winGlow)
            setMaterial(
                0.80f + b.baseColor.red * 0.30f,
                0.80f + b.baseColor.green * 0.30f,
                0.80f + b.baseColor.blue * 0.30f,
                1f, 0f, 0f, 0f,
                spec = if (isGlassTower) 0.72f else 0.45f,
                shine = if (isGlassTower) 56f else 36f,
                useTex = true,
                uvX = (tierW / 12f).coerceAtLeast(1f),
                uvY = (tierH / 14f).coerceAtLeast(1f),
                clearcoat = facadeClearcoat,
                microBump = facadeMicroBump
            )
            drawTransformedMesh(unitWallBox, cx, crownTopY + tierH * 0.5f, cz, tierW, tierH, tierD, 0f)
            GLES20.glUniform1f(litShader.uNightWindowGlow, 0f)

            // Corner columns on setback tier
            if (highDetail) {
                setMaterial(b.roofColor.red * 0.78f, b.roofColor.green * 0.78f, b.roofColor.blue * 0.84f, 1f, 0f, 0f, 0f, 0.45f, 28f, useTex = false)
                for (sx in floatArrayOf(-1f, 1f)) {
                    for (sz in floatArrayOf(-1f, 1f)) {
                        drawTransformedMesh(unitBox, cx + sx * tierW * 0.5f, crownTopY + tierH * 0.5f, cz + sz * tierD * 0.5f, 0.72f, tierH, 0.72f, 0f)
                    }
                }
            }

            setMaterial(b.roofColor.red, b.roofColor.green, b.roofColor.blue, 1f, 0f, 0f, 0f, 0.22f, 16f, useTex = false, microBump = 0.60f)
            drawTransformedMesh(unitBox, cx, crownTopY + tierH + 0.32f, cz, tierW + 0.55f, 0.64f, tierD + 0.55f, 0f)
            crownTopY += tierH + 0.64f
            topSpanW = tierW
            topSpanD = tierD

            // Second upper tapered crown tier on tallest mega-towers (> 64m)
            if (highDetail && h > 64f) {
                val tier2W = tierW * 0.64f
                val tier2D = tierD * 0.64f
                val tier2H = (h * 0.12f).coerceIn(5.0f, 10.5f)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, facadeTex)
                GLES20.glUniform1f(litShader.uNightWindowGlow, winGlow)
                setMaterial(
                    0.82f + b.baseColor.red * 0.28f,
                    0.82f + b.baseColor.green * 0.28f,
                    0.82f + b.baseColor.blue * 0.28f,
                    1f, 0f, 0f, 0f,
                    spec = 0.75f, shine = 60f, useTex = true,
                    uvX = (tier2W / 10f).coerceAtLeast(1f),
                    uvY = (tier2H / 10f).coerceAtLeast(1f),
                    clearcoat = facadeClearcoat,
                    microBump = facadeMicroBump
                )
                drawTransformedMesh(unitWallBox, cx, crownTopY + tier2H * 0.5f, cz, tier2W, tier2H, tier2D, 0f)
                GLES20.glUniform1f(litShader.uNightWindowGlow, 0f)
                setMaterial(b.roofColor.red, b.roofColor.green, b.roofColor.blue, 1f, 0f, 0f, 0f, 0.25f, 18f, useTex = false)
                drawTransformedMesh(unitBox, cx, crownTopY + tier2H + 0.28f, cz, tier2W + 0.45f, 0.56f, tier2D + 0.45f, 0f)
                crownTopY += tier2H + 0.56f
                topSpanW = tier2W
                topSpanD = tier2D
            }
        }

        if (b.roofStyle == RoofStyle.HELIPAD) {
            // Flat illuminated 3D Rooftop Helipad ('H') + Perimeter Safety Deck + 4 Blinking Corner Beacons
            val padY = roofY + 0.86f
            val padSize = min(w, d) * 0.62f
            val hGlow = 0.60f + nightFactor * 0.90f

            // Elevated steel helipad support pedestal & octagon-inspired landing deck slab
            setMaterial(0.22f, 0.25f, 0.30f, 1f, 0f, 0f, 0f, 0.35f, 22f, useTex = false)
            drawTransformedMesh(unitBox, cx, padY - 0.16f, cz, padSize * 0.82f, 0.24f, padSize * 0.82f, 0f)
            setMaterial(0.14f, 0.16f, 0.20f, 1f, 0f, 0f, 0f, 0.24f, 18f, useTex = false, microBump = 0.70f)
            drawTransformedMesh(unitBox, cx, padY - 0.02f, cz, padSize * 1.08f, 0.12f, padSize * 1.08f, 0f)

            // Golden glowing 'H' marking + perimeter landing ring bars
            setMaterial(0.98f, 0.80f, 0.08f, 1f, 0.95f * hGlow, 0.75f * hGlow, 0.05f * hGlow, 0.3f, 16f, useTex = false)
            drawTransformedMesh(unitBox, cx - padSize * 0.25f, padY + 0.05f, cz, 0.55f, 0.08f, padSize * 0.58f, 0f)
            drawTransformedMesh(unitBox, cx + padSize * 0.25f, padY + 0.05f, cz, 0.55f, 0.08f, padSize * 0.58f, 0f)
            drawTransformedMesh(unitBox, cx, padY + 0.05f, cz, padSize * 0.50f, 0.08f, 0.55f, 0f)

            // 4 pulsing cyan helipad corner beacons
            if (highDetail) {
                val pulse = 0.55f + 0.45f * sin(simTimeSec * 4.5f)
                setMaterial(0.05f, 0.92f, 1.0f, 1f, 0.05f * pulse, 0.95f * pulse, 1.0f * pulse, 0.3f, 16f, useTex = false)
                val cOff = padSize * 0.48f
                for (sx in floatArrayOf(-1f, 1f)) {
                    for (sz in floatArrayOf(-1f, 1f)) {
                        drawTransformedMesh(unitBox, cx + sx * cOff, padY + 0.22f, cz + sz * cOff, 0.42f, 0.36f, 0.42f, 0f)
                    }
                }
            }
        } else if (highDetail) {
            // Detailed 3D Rooftop Architecture: Elevator Overrun Penthouse, Cylindrical Cooling Towers, HVAC Ducts, Glass Skylight or Water Tank!
            val mechW = topSpanW * 0.36f
            val mechD = topSpanD * 0.34f
            setMaterial(b.roofColor.red * 0.80f, b.roofColor.green * 0.80f, b.roofColor.blue * 0.86f, 1f, 0f, 0f, 0f, 0.28f, 18f, useTex = false, microBump = 0.55f)
            drawTransformedMesh(unitBox, cx - topSpanW * 0.14f, crownTopY + 1.55f, cz - topSpanD * 0.12f, mechW, 3.1f, mechD, 0f)
            // Penthouse roof overhang slab
            setMaterial(0.45f, 0.49f, 0.55f, 1f, 0f, 0f, 0f, 0.35f, 22f, useTex = false)
            drawTransformedMesh(unitBox, cx - topSpanW * 0.14f, crownTopY + 3.22f, cz - topSpanD * 0.12f, mechW + 0.45f, 0.28f, mechD + 0.45f, 0f)

            // Twin 3D Cylindrical Industrial Cooling Towers & Silver HVAC Ducting Pipes
            setMaterial(0.58f, 0.63f, 0.70f, 1f, 0f, 0f, 0f, 0.62f, 38f, useTex = false, clearcoat = 0.25f)
            val chillR = (min(topSpanW, topSpanD) * 0.09f).coerceIn(0.85f, 1.65f)
            val chillX = cx + topSpanW * 0.22f
            drawTransformedMesh(treeTrunkMesh, chillX, crownTopY, cz - chillR * 1.35f, chillR, 2.2f, chillR, 0f)
            drawTransformedMesh(treeTrunkMesh, chillX, crownTopY, cz + chillR * 1.35f, chillR, 2.2f, chillR, 0f)
            // Horizontal steel HVAC duct connecting cooling towers to elevator machine room
            drawTransformedMesh(unitBox, cx + topSpanW * 0.04f, crownTopY + 1.15f, cz, topSpanW * 0.34f, 0.58f, 0.68f, 0f)

            if (b.roofStyle == RoofStyle.GLASS_SKYLIGHT) {
                // Glowing Pyramid Glass Atrium Skylight on the roof
                val skyEm = 0.28f + nightFactor * 0.75f
                setMaterial(
                    b.windowTint.red, b.windowTint.green, b.windowTint.blue, 1f,
                    b.windowTint.red * skyEm, b.windowTint.green * skyEm, b.windowTint.blue * skyEm,
                    spec = 1.15f, shine = 88f, useTex = false, clearcoat = 0.85f
                )
                drawTransformedMesh(treeCrownMesh, cx + topSpanW * 0.16f, crownTopY, cz + topSpanD * 0.18f, topSpanW * 0.22f, 2.6f, topSpanD * 0.22f, 45f)
            } else if (isBrickMidtown && isCloseDetail) {
                // Classic elevated timber/steel rooftop water tower on Midtown brick buildings
                val wtX = cx + topSpanW * 0.22f
                val wtZ = cz + topSpanD * 0.22f
                setMaterial(0.24f, 0.26f, 0.30f, 1f, 0f, 0f, 0f, 0.3f, 16f, useTex = false)
                drawTransformedMesh(unitBox, wtX, crownTopY + 0.8f, wtZ, 1.3f, 1.6f, 1.3f, 0f)
                setMaterial(0.46f, 0.32f, 0.22f, 1f, 0f, 0f, 0f, 0.15f, 12f, useTex = false, microBump = 0.70f)
                drawTransformedMesh(treeTrunkMesh, wtX, crownTopY + 1.5f, wtZ, 2.1f, 2.5f, 2.1f, 0f)
                drawTransformedMesh(treeCrownMesh, wtX, crownTopY + 4.0f, wtZ, 1.25f, 1.1f, 1.25f, 0f)
            }
        }

        // 7. Towering Tapered Multi-Stage Communications Mast + Microwave Dish + Blinking Red Aviation Warning Beacon
        if (b.hasSpire) {
            val spireH = 15f + (b.litSeed and 7) * 1.6f
            setMaterial(0.72f, 0.76f, 0.82f, 1f, 0f, 0f, 0f, 0.82f, 56f, useTex = false, clearcoat = 0.45f)
            // Lower lattice mast base
            drawTransformedMesh(treeTrunkMesh, cx, crownTopY, cz, 0.85f, spireH * 0.45f, 0.85f, 0f)
            // Upper needle antenna
            drawTransformedMesh(unitBox, cx, crownTopY + spireH * 0.5f, cz, 0.42f, spireH, 0.42f, 0f)
            // Crossed microwave telemetry dishes & horizontal crossbar on mast
            if (highDetail) {
                drawTransformedMesh(unitBox, cx, crownTopY + spireH * 0.48f, cz, 2.8f, 0.18f, 0.18f, 0f)
                drawTransformedMesh(unitBox, cx, crownTopY + spireH * 0.68f, cz, 0.18f, 0.18f, 2.1f, 0f)
            }
            // Pulsing red aircraft strobe at spire tip
            val strobe = if (sin(simTimeSec * 3.8f + (b.litSeed and 15)) > 0.15f) 1.75f else 0.20f
            setMaterial(1.0f, 0.12f, 0.16f, 1f, 1.0f * strobe, 0.08f * strobe, 0.10f * strobe, 0.3f, 12f, useTex = false)
            drawTransformedMesh(unitBox, cx, crownTopY + spireH + 0.45f, cz, 0.78f, 0.78f, 0.78f, 0f)
        }

        // 8. Downtown Neon Crown Trim + Vertical Corner Accent Strips glowing brightly at night
        b.neonAccent?.let { neon ->
            val glow = 0.52f + nightFactor * 0.98f
            setMaterial(neon.red, neon.green, neon.blue, 1f, neon.red * glow, neon.green * glow, neon.blue * glow, 0.50f, 22f, useTex = false)
            drawTransformedMesh(unitBox, cx, roofY + 0.85f, cz, w + 0.74f, 0.38f, d + 0.74f, 0f)
            if (b.hasSetbackTier && highDetail) {
                drawTransformedMesh(unitBox, cx, crownTopY + 0.12f, cz, topSpanW + 0.62f, 0.30f, topSpanD + 0.62f, 0f)
            }
        }
    }

    private fun drawPlayerCar3D(
        carStyle: CarBodyStyle,
        paint: PaintFinish,
        headlightsOn: Boolean
    ) {
        val p = viewModel.physics
        val model = playerCarModels[carStyle] ?: return
        val yawDeg = -(p.heading * 180.0 / PI).toFloat()
        val pitchDeg = (p.bodyPitchRad * 180.0 / PI).toFloat()
        val rollDeg = (p.bodyRollRad * 180.0 / PI).toFloat()

        // Base car world transform with realistic suspension pitch, cornering roll, and 3D flight altitude!
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
        Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        uploadCurrentModelMatrix()

        // 1. Metallic clearcoat body paint (dual-lobe PBR reflections + subtle metallic flake micro-bump!)
        setMaterial(
            paint.primaryColor.red, paint.primaryColor.green, paint.primaryColor.blue, 1f,
            0f, 0f, 0f, spec = 1.32f, shine = 96f, useTex = false, clearcoat = 1.0f, microBump = 0.14f
        )
        model.bodyMesh.drawLit(litShader)

        // 2. Dark mirror-gloss smoked windshield & curved bubble glass canopy
        setMaterial(0.04f, 0.07f, 0.12f, 1f, 0f, 0f, 0f, spec = 1.55f, shine = 136f, useTex = false, clearcoat = 1.0f, microBump = 0.0f)
        model.glassMesh.drawLit(litShader)

        // 3. Satin matte carbon-fiber aero splitter, diffuser, grille, interior & GT wing
        setMaterial(0.08f, 0.09f, 0.11f, 1f, 0f, 0f, 0f, spec = 0.36f, shine = 24f, useTex = false, clearcoat = 0.14f, microBump = 0.35f)
        model.trimMesh.drawLit(litShader)

        // 4. Mirror-polished chrome/titanium exhaust bells, COPV tanks & trim
        setMaterial(0.86f, 0.89f, 0.94f, 1f, 0.04f, 0.05f, 0.06f, spec = 1.42f, shine = 112f, useTex = false, clearcoat = 0.88f)
        model.chromeMesh.drawLit(litShader)

        // 4b. Illuminated cyber / cryo / plasma energy accents (Hyperion X-∞, Tesla SpaceX, Volt Cyber)
        model.accentNeonMesh?.let { neonMesh ->
            val pulse = 0.82f + 0.18f * sin(viewModel.simTimeSec * 6.5f)
            val surge = if (p.isFlightThrusterActive || p.isNitroActive) 1.65f else 1.0f
            when (carStyle) {
                CarBodyStyle.HYPERION_UNLIMITED -> {
                    val nr = 0.62f; val ng = 0.28f; val nb = 1.0f
                    setMaterial(nr, ng, nb, 1f, nr * 1.35f * pulse * surge, ng * 1.45f * pulse * surge, nb * 1.55f * pulse * surge, 0.8f, 48f, useTex = false, clearcoat = 0.6f)
                }
                else -> {
                    val nr = 0.10f; val ng = 0.92f; val nb = 1.0f
                    setMaterial(nr, ng, nb, 1f, nr * 1.15f * pulse * surge, ng * 1.25f * pulse * surge, nb * 1.35f * pulse * surge, 0.8f, 48f, useTex = false, clearcoat = 0.6f)
                }
            }
            neonMesh.drawLit(litShader)
        }

        // 5. Glowing LED Headlights
        val hlEm = if (headlightsOn) 1.45f else 0.18f
        setMaterial(0.94f, 0.98f, 1.0f, 1f, 0.88f * hlEm, 0.96f * hlEm, 1.0f * hlEm, 0.6f, 36f, useTex = false)
        model.headlightMesh.drawLit(litShader)

        // 6. LED Taillights + Intense Crimson Brake Flare!
        val tailEm = when {
            p.isBraking -> 2.15f
            headlightsOn -> 0.90f
            else -> 0.24f
        }
        setMaterial(0.95f, 0.08f, 0.14f, 1f, 1.0f * tailEm, 0.06f * tailEm, 0.10f * tailEm, 0.45f, 24f, useTex = false)
        model.taillightMesh.drawLit(litShader)

        // 7. Pure White Reverse Lamps
        val revEm = if (p.isReversing) 1.55f else 0.04f
        setMaterial(0.95f, 0.97f, 1.0f, 1f, revEm, revEm, revEm, 0.25f, 16f, useTex = false)
        model.reverseLightMesh.drawLit(litShader)

        // 8. Four Independently Spinning & Front-Steerable 3D Alloy Wheels + Glowing Hot Brake Discs!
        val steerDeg = -(p.steerVisualAngle * 180.0 / PI).toFloat()
        val spinDeg = -(p.wheelSpinRad * 180.0 / PI).toFloat()
        val hoverWheelTuck = (p.altitudeMeters / 3.0f).coerceIn(0f, 1f) * 0.09f
        val heat = p.brakeHeat.coerceIn(0f, 1f)

        for (wm in model.wheels) {
            Matrix.setIdentityM(wheelMatrix, 0)
            Matrix.translateM(wheelMatrix, 0, p.x, p.altitudeMeters + hoverWheelTuck, p.y)
            Matrix.rotateM(wheelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(wheelMatrix, 0, pitchDeg, 0f, 0f, 1f)
            Matrix.rotateM(wheelMatrix, 0, rollDeg, 1f, 0f, 0f)
            Matrix.translateM(wheelMatrix, 0, wm.x, wm.y, wm.z)
            if (wm.isFront) {
                Matrix.rotateM(wheelMatrix, 0, steerDeg, 0f, 1f, 0f)
            }
            Matrix.rotateM(wheelMatrix, 0, spinDeg, 0f, 0f, 1f)
            Matrix.scaleM(wheelMatrix, 0, wm.radius, wm.radius, wm.width)

            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, wheelMatrix, 0)
            GLES20.glUniformMatrix4fv(litShader.uModelMatrix, 1, false, wheelMatrix, 0)
            GLES20.glUniformMatrix4fv(litShader.uMvpMatrix, 1, false, mvpMatrix, 0)

            // Rubber radial performance tire
            setMaterial(0.07f, 0.08f, 0.09f, 1f, 0f, 0f, 0f, 0.22f, 14f, useTex = false)
            wheelMeshes.tireMesh.drawLit(litShader)
            // Concave forged metallic alloy rim
            setMaterial(0.78f, 0.82f, 0.88f, 1f, 0f, 0f, 0f, 1.25f, 84f, useTex = false, clearcoat = 0.65f)
            wheelMeshes.rimMesh.drawLit(litShader)
            // Brake caliper & carbon-ceramic rotor disc (glows red-hot under hard braking!)
            val discR = lerpF(0.72f, 1.0f, heat)
            val discG = lerpF(0.18f, 0.34f, heat)
            val discB = lerpF(0.18f, 0.06f, heat)
            setMaterial(
                discR, discG, discB, 1f,
                heat * 2.10f, heat * 0.56f, heat * 0.06f,
                0.65f, 36f, useTex = false
            )
            wheelMeshes.hubMesh.drawLit(litShader)
        }
    }

    private fun drawTransparentEffects(
        nightFactor: Float,
        headlightsOn: Boolean,
        isRain: Boolean,
        sunX: Float,
        sunY: Float,
        sunZ: Float,
        minBx: Int,
        maxBx: Int,
        minBy: Int,
        maxBy: Int,
        waypoint: com.example.game.Waypoint?
    ) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        GLES20.glUseProgram(skyShader.programId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(skyShader.uTexture, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.softGlow)

        val p = viewModel.physics
        val carSpec = viewModel.uiState.value.selectedCar
        val yawDeg = -(p.heading * 180.0 / PI).toFloat()

        // 1. Dual-Layer Soft Ambient Occlusion + Sun-Offset Directional Penumbra Shadow under Player Car
        val sunScaleY = sunY.coerceAtLeast(0.28f)
        val sunShadowOffX = -(sunX / sunScaleY) * (0.28f + p.altitudeMeters * 0.55f).coerceAtMost(14f)
        val sunShadowOffZ = -(sunZ / sunScaleY) * (0.28f + p.altitudeMeters * 0.55f).coerceAtMost(14f)
        val shadowScale = 1f + (p.altitudeMeters * 0.042f).coerceAtMost(0.95f)
        val shadowAlpha = (0.72f * (1f - p.altitudeMeters / 28f)).coerceIn(0.10f, 0.72f)

        // Outer sun-projected soft penumbra
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, p.x + sunShadowOffX, 0.026f, p.y + sunShadowOffZ)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, carSpec.lengthMeters * 1.38f * shadowScale, 1f, carSpec.widthMeters * 1.52f * shadowScale)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniform4f(skyShader.uColorBottom, 0f, 0f, 0.02f, shadowAlpha * 0.62f * (1f - nightFactor * 0.5f))
        GLES20.glUniform4f(skyShader.uColorTop, 0f, 0f, 0.02f, shadowAlpha * 0.62f * (1f - nightFactor * 0.5f))
        GLES20.glUniform1f(skyShader.uUseTexture, 1f)
        unitQuad.drawUnlit(skyShader)

        // Tight deep under-chassis contact ambient occlusion core
        if (p.altitudeMeters < 6f) {
            val contactAoAlpha = (0.82f * (1f - p.altitudeMeters / 6f)).coerceIn(0f, 0.82f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, 0.032f, p.y)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, carSpec.lengthMeters * 1.08f, 1f, carSpec.widthMeters * 1.16f)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(skyShader.uColorBottom, 0f, 0f, 0f, contactAoAlpha)
            GLES20.glUniform4f(skyShader.uColorTop, 0f, 0f, 0f, contactAoAlpha)
            unitQuad.drawUnlit(skyShader)
        }

        // 2. Persistent 3D Tire Skid Marks on asphalt
        GLES20.glUniform1f(skyShader.uUseTexture, 0f)
        for (mark in p.skidMarks) {
            val dx = mark.x2 - mark.x1
            val dz = mark.y2 - mark.y1
            val segLen = kotlin.math.hypot(dx, dz)
            if (segLen < 0.05f) continue
            val angDeg = -(kotlin.math.atan2(dz, dx) * 180.0 / PI).toFloat()
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, (mark.x1 + mark.x2) * 0.5f, 0.025f, (mark.y1 + mark.y2) * 0.5f)
            Matrix.rotateM(modelMatrix, 0, angDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, segLen + 0.08f, 1f, 0.34f)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            val a = (mark.alpha * 0.72f).coerceIn(0f, 0.75f)
            GLES20.glUniform4f(skyShader.uColorBottom, 0.04f, 0.04f, 0.05f, a)
            GLES20.glUniform4f(skyShader.uColorTop, 0.04f, 0.04f, 0.05f, a)
            unitQuad.drawUnlit(skyShader)
        }

        // Additive glow pass for headlights, road light pools, backfire, nitro, plasma/SpaceX plumes, Mach cone & GPS beacon!
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        val pitchDeg = (p.bodyPitchRad * 180.0 / PI).toFloat()
        val rollDeg = (p.bodyRollRad * 180.0 / PI).toFloat()
        val isHyperion = carSpec.bodyStyle == CarBodyStyle.HYPERION_UNLIMITED

        // 2b. Ground Light Reflection Pools (Streetlamp pools at dusk/night + Crimson Brake Glow + Thruster Ground Illumination!)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.softGlow)
        GLES20.glUniform1f(skyShader.uUseTexture, 1f)

        if (nightFactor > 0.14f && p.altitudeMeters < 95f) {
            val world = viewModel.world
            val lampPoolAlpha = (nightFactor * (if (isRain) 0.24f else 0.16f)).coerceIn(0.03f, 0.26f)
            for (by in minBy..maxBy) {
                for (bx in minBx..maxBx) {
                    val block = world.getBlock(bx, by)
                    val bdx = (bx * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f) - camPosX
                    val bdz = (by * CityWorld.BLOCK_SIZE + CityWorld.BLOCK_SIZE * 0.5f) - camPosZ
                    if (bdx * bdx + bdz * bdz > 210f * 210f) continue
                    for (i in block.lamps.indices) {
                        val lamp = block.lamps[i]
                        val ldx = lamp.x - camPosX
                        val ldz = lamp.y - camPosZ
                        if (ldx * ldx + ldz * ldz > 135f * 135f) continue
                        Matrix.setIdentityM(modelMatrix, 0)
                        Matrix.translateM(modelMatrix, 0, lamp.x + 0.55f, 0.27f, lamp.y)
                        Matrix.scaleM(modelMatrix, 0, 9.2f, 1f, 9.2f)
                        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                        GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                        if (lamp.warm) {
                            GLES20.glUniform4f(skyShader.uColorBottom, 1.0f, 0.76f, 0.36f, lampPoolAlpha)
                            GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.76f, 0.36f, lampPoolAlpha)
                        } else {
                            GLES20.glUniform4f(skyShader.uColorBottom, 0.58f, 0.88f, 1.0f, lampPoolAlpha)
                            GLES20.glUniform4f(skyShader.uColorTop, 0.58f, 0.88f, 1.0f, lampPoolAlpha)
                        }
                        unitQuad.drawUnlit(skyShader)
                    }
                }
            }
        }
        if (p.isBraking && p.altitudeMeters < 3.5f) {
            val brakePoolAlpha = (0.32f + nightFactor * 0.34f + (if (isRain) 0.18f else 0f)) * (1f - p.altitudeMeters / 3.5f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x - cos(p.heading) * 2.5f, 0.05f, p.y - sin(p.heading) * 2.5f)
            Matrix.scaleM(modelMatrix, 0, 4.4f, 1f, 3.6f)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(skyShader.uColorBottom, 1.0f, 0.08f, 0.12f, brakePoolAlpha)
            GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.08f, 0.12f, brakePoolAlpha)
            unitQuad.drawUnlit(skyShader)
        }
        if ((p.isFlightThrusterActive || isHyperion) && p.altitudeMeters < 18f) {
            val poolFade = (1f - p.altitudeMeters / 18f).coerceIn(0f, 1f)
            val baseAlpha = if (p.isFlightThrusterActive) 0.65f else (0.18f + nightFactor * 0.20f)
            val poolSize = if (p.isFlightThrusterActive) (6.4f + p.altitudeMeters * 0.25f) else 4.2f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, 0.055f, p.y)
            Matrix.scaleM(modelMatrix, 0, poolSize, 1f, poolSize)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            if (isHyperion) {
                GLES20.glUniform4f(skyShader.uColorBottom, 0.58f, 0.24f, 1.0f, baseAlpha * poolFade)
                GLES20.glUniform4f(skyShader.uColorTop, 0.24f, 0.90f, 1.0f, baseAlpha * poolFade)
            } else {
                GLES20.glUniform4f(skyShader.uColorBottom, 0.15f, 0.88f, 1.0f, baseAlpha * poolFade)
                GLES20.glUniform4f(skyShader.uColorTop, 0.15f, 0.88f, 1.0f, baseAlpha * poolFade)
            }
            unitQuad.drawUnlit(skyShader)
        }

        // 3. Projected 3D Headlight Beams onto asphalt
        val airBeamFade = (1f - p.altitudeMeters / 8f).coerceIn(0f, 1f)
        if (headlightsOn && airBeamFade > 0.05f) {
            val beamAlpha = (0.16f + nightFactor * 0.38f).coerceIn(0.14f, 0.52f) * airBeamFade
            val model = playerCarModels[carSpec.bodyStyle]
            val hx = model?.headlightX ?: 2.3f
            val hz = model?.headlightZ ?: 0.65f
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            for (side in floatArrayOf(-1f, 1f)) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, 0.09f, p.y)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.translateM(modelMatrix, 0, hx, 0f, side * hz)
                Matrix.scaleM(modelMatrix, 0, 15f + nightFactor * 9f, 1f, 3.9f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                GLES20.glUniform4f(skyShader.uColorBottom, 0.86f, 0.96f, 1.0f, beamAlpha)
                GLES20.glUniform4f(skyShader.uColorTop, 0.55f, 0.82f, 1.0f, 0.0f)
                headlightConeMesh.drawUnlit(skyShader)
            }
        }

        // 3b. Authentic ICE Exhaust Backfire Flame Pop on High-RPM Upshifts & Throttle Lift-Off!
        val isIceCar = !isHyperion &&
            carSpec.bodyStyle != CarBodyStyle.TESLA_ROADSTER_SPACEX &&
            carSpec.bodyStyle != CarBodyStyle.CYBER_EV
        if (isIceCar && p.backfireFlashSec > 0.005f) {
            val model = playerCarModels[carSpec.bodyStyle]
            val ex = model?.exhaustX ?: -2.35f
            val ez = model?.exhaustZ ?: 0.48f
            val popScale = (p.backfireFlashSec / 0.14f).coerceIn(0.2f, 1.0f)
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            for (side in floatArrayOf(-1f, 1f)) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                Matrix.translateM(modelMatrix, 0, ex, if (carSpec.bodyStyle == CarBodyStyle.SUPERCAR) 0.52f else 0.34f, side * ez)
                Matrix.scaleM(modelMatrix, 0, 1.05f * popScale, 0.22f * popScale, 0.22f * popScale)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                GLES20.glUniform4f(skyShader.uColorBottom, 0.42f, 0.78f, 1.0f, 0.95f)
                GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.44f, 0.06f, 0.0f)
                nitroFlameMesh.drawUnlit(skyShader)
            }
        }

        // 4. 3D Nitro Exhaust Flame Cones (Quad Plasma Overdrive on Hyperion X-∞ / Twin Nitro on others)
        if (p.isNitroActive) {
            val model = playerCarModels[carSpec.bodyStyle]
            val ex = model?.exhaustX ?: -2.35f
            val ez = model?.exhaustZ ?: 0.50f
            val flicker = 0.88f + sin(viewModel.simTimeSec * 56f) * 0.24f
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            if (isHyperion) {
                for (tz in floatArrayOf(-0.56f, -0.22f, 0.22f, 0.56f)) {
                    val ty = if (abs(tz) > 0.35f) 0.48f else 0.56f
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                    Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                    Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                    Matrix.translateM(modelMatrix, 0, -2.62f, ty, tz)
                    Matrix.scaleM(modelMatrix, 0, 3.40f * flicker, 0.30f, 0.30f)
                    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.92f, 0.85f, 1.0f, 0.98f)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.65f, 0.15f, 1.0f, 0.0f)
                    nitroFlameMesh.drawUnlit(skyShader)
                }
            } else {
                for (side in floatArrayOf(-1f, 1f)) {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                    Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                    Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                    Matrix.translateM(modelMatrix, 0, ex, if (carSpec.bodyStyle == CarBodyStyle.SUPERCAR) 0.52f else 0.34f, side * ez)
                    Matrix.scaleM(modelMatrix, 0, 1.85f * flicker, 0.24f, 0.24f)
                    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.05f, 0.92f, 1.0f, 0.94f)
                    GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.42f, 0.08f, 0.0f)
                    nitroFlameMesh.drawUnlit(skyShader)
                }
            }
        }

        // 4b. Flight Thrusters: Quad Plasma-Ion Afterburners (Hyperion X-∞) OR SpaceX COPV Cold-Gas Rockets (Tesla Roadster)
        if (p.isFlightThrusterActive) {
            val jetFlicker = 0.92f + sin(viewModel.simTimeSec * 68f) * 0.22f
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)

            val nozzleZs = if (isHyperion) floatArrayOf(-0.56f, -0.22f, 0.22f, 0.56f) else floatArrayOf(-0.30f, 0.30f)
            val nozzleX = if (isHyperion) -2.62f else -2.48f
            val plumeLen = if (isHyperion) 4.40f else 3.05f

            for (tz in nozzleZs) {
                val ty = if (isHyperion) (if (abs(tz) > 0.35f) 0.48f else 0.56f) else 0.50f
                // Inner incandescent core
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                Matrix.translateM(modelMatrix, 0, nozzleX, ty, tz)
                Matrix.scaleM(modelMatrix, 0, plumeLen * jetFlicker, 0.25f, 0.25f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                if (isHyperion) {
                    GLES20.glUniform4f(skyShader.uColorBottom, 1.0f, 0.95f, 1.0f, 0.98f)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.55f, 0.28f, 1.0f, 0.0f)
                } else {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.95f, 0.99f, 1.0f, 0.98f)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.25f, 0.92f, 1.0f, 0.0f)
                }
                nitroFlameMesh.drawUnlit(skyShader)

                // Outer wide plasma / cryo sheath
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                Matrix.translateM(modelMatrix, 0, nozzleX + 0.03f, ty, tz)
                Matrix.scaleM(modelMatrix, 0, (plumeLen + 0.75f) * jetFlicker, 0.48f, 0.48f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                if (isHyperion) {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.52f, 0.16f, 1.0f, 0.62f)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.05f, 0.85f, 1.0f, 0.0f)
                } else {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.05f, 0.78f, 1.0f, 0.55f)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.05f, 0.45f, 1.0f, 0.0f)
                }
                nitroFlameMesh.drawUnlit(skyShader)

                // 3 Supersonic Mach Shock-Diamond Rings along each plume!
                for (dIdx in 0..2) {
                    val distBack = nozzleX - 0.34f - dIdx * (if (isHyperion) 0.85f else 0.66f) * jetFlicker
                    val ringScale = (0.23f - dIdx * 0.048f) * jetFlicker
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                    Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                    Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                    Matrix.translateM(modelMatrix, 0, distBack, ty, tz)
                    Matrix.rotateM(modelMatrix, 0, 90f, 0f, 0f, 1f)
                    Matrix.scaleM(modelMatrix, 0, ringScale, 0.16f, ringScale)
                    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                    if (isHyperion) {
                        GLES20.glUniform4f(skyShader.uColorBottom, 0.96f, 0.82f, 1.0f, 0.88f - dIdx * 0.22f)
                        GLES20.glUniform4f(skyShader.uColorTop, 0.32f, 0.92f, 1.0f, 0.0f)
                    } else {
                        GLES20.glUniform4f(skyShader.uColorBottom, 0.85f, 0.98f, 1.0f, 0.82f - dIdx * 0.22f)
                        GLES20.glUniform4f(skyShader.uColorTop, 0.25f, 0.90f, 1.0f, 0.0f)
                    }
                    shockRingMesh.drawUnlit(skyShader)
                }
            }

            // Four downward hover jets beneath the chassis
            for (hx in floatArrayOf(1.26f, -1.26f)) {
                for (hz in floatArrayOf(-0.77f, 0.77f)) {
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.02f, p.y)
                    Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                    Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
                    Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
                    Matrix.translateM(modelMatrix, 0, hx, 0.14f, hz)
                    Matrix.rotateM(modelMatrix, 0, 90f, 0f, 0f, 1f)
                    Matrix.scaleM(modelMatrix, 0, (if (isHyperion) 2.45f else 1.95f) * jetFlicker, 0.38f, 0.38f)
                    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                    if (isHyperion) {
                        GLES20.glUniform4f(skyShader.uColorBottom, 0.95f, 0.86f, 1.0f, 0.95f)
                        GLES20.glUniform4f(skyShader.uColorTop, 0.45f, 0.18f, 1.0f, 0.0f)
                    } else {
                        GLES20.glUniform4f(skyShader.uColorBottom, 0.90f, 0.99f, 1.0f, 0.94f)
                        GLES20.glUniform4f(skyShader.uColorTop, 0.18f, 0.85f, 1.0f, 0.0f)
                    }
                    nitroFlameMesh.drawUnlit(skyShader)
                }
            }

            // Pulsing Ground Hover Shockwave Ring when flying close to the ground (< 14m)
            if (p.altitudeMeters < 14f) {
                val wavePhase = (viewModel.simTimeSec * 3.1f) % 1f
                val waveRadius = 2.4f + wavePhase * 5.2f
                val waveAlpha = (1f - wavePhase) * (1f - p.altitudeMeters / 14f) * 0.60f
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, 0.06f, p.y)
                Matrix.scaleM(modelMatrix, 0, waveRadius, 0.40f, waveRadius)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                if (isHyperion) {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.72f, 0.36f, 1.0f, waveAlpha)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.25f, 0.95f, 1.0f, 0.0f)
                } else {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.45f, 0.95f, 1.0f, waveAlpha)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.45f, 0.95f, 1.0f, 0.0f)
                }
                shockRingMesh.drawUnlit(skyShader)
            }
        }

        // 4c. Supersonic Prandtl-Glauert Mach Vapor Cone when exceeding 720 km/h!
        if (p.speedKmh > 720f) {
            val machAlpha = ((p.speedKmh - 720f) / 360f).coerceIn(0f, 1f) * (0.28f + 0.08f * sin(viewModel.simTimeSec * 38f))
            val conePulse = 1.0f + sin(viewModel.simTimeSec * 44f) * 0.06f
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, p.altitudeMeters + 0.65f, p.y)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 0f, 0f, 1f)
            Matrix.rotateM(modelMatrix, 0, rollDeg, 1f, 0f, 0f)
            Matrix.translateM(modelMatrix, 0, 0.35f, 0f, 0f)
            Matrix.scaleM(modelMatrix, 0, 3.2f * conePulse, 2.5f * conePulse, 2.7f * conePulse)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            if (isHyperion) {
                GLES20.glUniform4f(skyShader.uColorBottom, 0.88f, 0.86f, 1.0f, machAlpha)
                GLES20.glUniform4f(skyShader.uColorTop, 0.55f, 0.35f, 1.0f, 0.0f)
            } else {
                GLES20.glUniform4f(skyShader.uColorBottom, 0.88f, 0.96f, 1.0f, machAlpha)
                GLES20.glUniform4f(skyShader.uColorTop, 0.45f, 0.88f, 1.0f, 0.0f)
            }
            machConeMesh.drawUnlit(skyShader)
        }

        // 5. Towering 3D Glowing Cyan GPS Sky Beacon (visible even from high altitude!)
        if (waypoint != null) {
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            val pulse = 1.0f + sin(viewModel.simTimeSec * 4.5f) * 0.16f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, waypoint.x, 0f, waypoint.y)
            Matrix.scaleM(modelMatrix, 0, 2.6f * pulse, 420f, 2.6f * pulse)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(skyShader.uColorBottom, 0.0f, 0.92f, 1.0f, 0.58f)
            GLES20.glUniform4f(skyShader.uColorTop, 0.0f, 0.92f, 1.0f, 0.0f)
            gpsBeamMesh.drawUnlit(skyShader)
        }

        // 6. 3D Volumetric Rotating Wispy Smoke Clouds (Cryo Contrails, Plasma Trails, Tire Smoke, Rain Spray & Sparks)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUniform1f(skyShader.uUseTexture, 1f)
        val billboardYawDeg = -(camYaw * 180.0 / PI).toFloat() + 90f
        var boundSmokeTex = false
        for (i in p.particles.indices) {
            val pt = p.particles[i]
            val useCloud = pt.kind != ParticleKind.SPARK && pt.kind != ParticleKind.NITRO_FLAME
            if (useCloud && !boundSmokeTex) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.smokeCloud)
                boundSmokeTex = true
            } else if (!useCloud && boundSmokeTex) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures.softGlow)
                boundSmokeTex = false
            }

            val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
            val age = 1f - frac
            val elev = when (pt.kind) {
                ParticleKind.TIRE_SMOKE -> pt.alt.coerceAtLeast(0.25f) + age * 1.65f
                ParticleKind.RAIN_SPRAY -> pt.alt.coerceAtLeast(0.20f) + age * 0.95f
                ParticleKind.SPARK -> pt.alt.coerceAtLeast(0.45f) + sin(frac * PI.toFloat()) * 0.9f
                ParticleKind.NITRO_FLAME -> pt.alt.coerceAtLeast(0.38f)
                ParticleKind.COLD_GAS, ParticleKind.PLASMA_GAS -> pt.alt.coerceAtLeast(0.14f)
            }
            val sz = pt.radius * when (pt.kind) {
                ParticleKind.TIRE_SMOKE -> 2.75f
                ParticleKind.RAIN_SPRAY -> 2.25f
                ParticleKind.COLD_GAS -> 3.20f
                ParticleKind.PLASMA_GAS -> 3.55f
                else -> 1.25f
            }

            when (pt.kind) {
                ParticleKind.TIRE_SMOKE -> {
                    val fadeIn = (age / 0.08f).coerceIn(0f, 1f)
                    val a = fadeIn * frac.pow(0.85f) * 0.56f
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.86f, 0.90f, 0.95f, a)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.80f, 0.85f, 0.92f, a)
                }
                ParticleKind.RAIN_SPRAY -> {
                    val fadeIn = (age / 0.06f).coerceIn(0f, 1f)
                    val a = fadeIn * frac.pow(0.8f) * 0.36f
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.78f, 0.88f, 0.98f, a)
                    GLES20.glUniform4f(skyShader.uColorTop, 0.70f, 0.82f, 0.94f, a)
                }
                ParticleKind.SPARK -> {
                    GLES20.glUniform4f(skyShader.uColorBottom, 1.0f, 0.84f, 0.36f, frac)
                    GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.52f, 0.14f, frac)
                }
                ParticleKind.NITRO_FLAME -> {
                    GLES20.glUniform4f(skyShader.uColorBottom, 0.0f, 0.92f, 1.0f, frac * 0.74f)
                    GLES20.glUniform4f(skyShader.uColorTop, 1.0f, 0.45f, 0.14f, frac * 0.74f)
                }
                ParticleKind.COLD_GAS -> {
                    val fadeIn = (age / 0.05f).coerceIn(0f, 1f)
                    val a = fadeIn * frac.pow(0.70f) * 0.64f
                    val tintMix = age.coerceIn(0f, 1f)
                    val r = lerpF(0.94f, 0.80f, tintMix)
                    val g = lerpF(0.99f, 0.93f, tintMix)
                    val b = 1.0f
                    GLES20.glUniform4f(skyShader.uColorBottom, r, g, b, a)
                    GLES20.glUniform4f(skyShader.uColorTop, r * 0.88f, g * 0.96f, b, a * 0.86f)
                }
                ParticleKind.PLASMA_GAS -> {
                    val fadeIn = (age / 0.05f).coerceIn(0f, 1f)
                    val a = fadeIn * frac.pow(0.70f) * 0.68f
                    val tintMix = age.coerceIn(0f, 1f)
                    val r = lerpF(0.86f, 0.48f, tintMix)
                    val g = lerpF(0.65f, 0.88f, tintMix)
                    val b = 1.0f
                    GLES20.glUniform4f(skyShader.uColorBottom, r, g, b, a)
                    GLES20.glUniform4f(skyShader.uColorTop, r * 0.75f, g * 0.92f, b, a * 0.88f)
                }
            }

            // Camera-facing rotating organic cloud billboard
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pt.x, elev, pt.y)
            Matrix.rotateM(modelMatrix, 0, billboardYawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
            if (useCloud) {
                Matrix.rotateM(modelMatrix, 0, pt.rotDeg, 0f, 1f, 0f)
            }
            Matrix.scaleM(modelMatrix, 0, sz, 1f, sz)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
            unitQuad.drawUnlit(skyShader)

            // Crossed horizontal cloud puff for COLD_GAS / PLASMA_GAS so contrails stay dense even when looking straight down!
            if (pt.kind == ParticleKind.COLD_GAS || pt.kind == ParticleKind.PLASMA_GAS) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, pt.x, elev, pt.y)
                Matrix.rotateM(modelMatrix, 0, pt.rotDeg, 0f, 1f, 0f)
                Matrix.scaleM(modelMatrix, 0, sz * 0.92f, 1f, sz * 0.92f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                unitQuad.drawUnlit(skyShader)
            }
        }

        // 7. 3D Falling Rain Streaks around the camera (fades out cleanly above the cloud deck > 160m)
        if (isRain && p.altitudeMeters < 180f) {
            val rainFade = (1f - ((p.altitudeMeters - 120f) / 60f)).coerceIn(0f, 1f)
            GLES20.glUniform1f(skyShader.uUseTexture, 0f)
            GLES20.glUniform4f(skyShader.uColorBottom, 0.72f, 0.88f, 1.0f, 0.34f * rainFade)
            GLES20.glUniform4f(skyShader.uColorTop, 0.72f, 0.88f, 1.0f, 0.05f * rainFade)
            val t = viewModel.simTimeSec
            val baseAlt = p.altitudeMeters
            for (i in 0 until 54) {
                val ox = (((i * 73) % 100) / 100f - 0.5f) * 32f
                val oz = (((i * 137) % 100) / 100f - 0.5f) * 32f
                val oy = baseAlt + 14f - ((t * 24f + i * 1.7f) % 16f)
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x + ox, oy, p.y + oz)
                Matrix.rotateM(modelMatrix, 0, billboardYawDeg, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
                Matrix.scaleM(modelMatrix, 0, 0.05f, 1f, 1.1f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(skyShader.uMvpMatrix, 1, false, mvpMatrix, 0)
                unitQuad.drawUnlit(skyShader)
            }
        }

        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun setMaterial(
        r: Float, g: Float, b: Float, a: Float,
        er: Float, eg: Float, eb: Float,
        spec: Float, shine: Float,
        useTex: Boolean,
        uvX: Float = 1f,
        uvY: Float = 1f,
        clearcoat: Float = 0f,
        wetness: Float = 0f,
        microBump: Float = 0.25f
    ) {
        GLES20.glUniform4f(litShader.uBaseColor, r, g, b, a)
        GLES20.glUniform3f(litShader.uEmissive, er, eg, eb)
        GLES20.glUniform1f(litShader.uSpecularStrength, spec)
        GLES20.glUniform1f(litShader.uShininess, shine)
        GLES20.glUniform1f(litShader.uClearcoat, clearcoat)
        GLES20.glUniform1f(litShader.uWetness, wetness)
        GLES20.glUniform1f(litShader.uMicroBump, microBump)
        GLES20.glUniform1f(litShader.uUseTexture, if (useTex) 1f else 0f)
        GLES20.glUniform2f(litShader.uUvScale, uvX, uvY)
    }

    private fun drawTransformedMesh(
        mesh: GlMesh,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        rotYDeg: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, tx, ty, tz)
        if (rotYDeg != 0f) Matrix.rotateM(modelMatrix, 0, rotYDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        uploadCurrentModelMatrix()
        mesh.drawLit(litShader)
    }

    private fun uploadCurrentModelMatrix() {
        GLES20.glUniformMatrix4fv(litShader.uModelMatrix, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(litShader.uMvpMatrix, 1, false, mvpMatrix, 0)
    }

    private fun buildSharedMeshes() {
        unitQuad = MeshBuilder(64).apply { addHorizontalUnitQuad() }.build()
        unitBox = MeshBuilder(320).apply { addBox(0f, 0f, 0f, 1f, 1f, 1f) }.build()
        unitWallBox = MeshBuilder(256).apply { addBoxSideWalls(0f, 0f, 0f, 1f, 1f, 1f) }.build()

        // 3D Wedge Stunt Ramp mesh: rises from Y=0 at X=-0.5 to Y=1 at X=+0.5 across Z in [-0.5, +0.5]
        rampWedgeMesh = MeshBuilder(320).apply {
            // Sloped ramp deck
            addQuad(-0.5f, 0f, 0.5f, 0f, 0f, 0.5f, 1f, 0.5f, 1f, 0f, 0.5f, 1f, -0.5f, 1f, 1f, -0.5f, 0f, -0.5f, 0f, 1f)
            // Vertical back face at X=+0.5
            addQuad(0.5f, 0f, -0.5f, 0f, 0f, 0.5f, 1f, -0.5f, 0f, 1f, 0.5f, 1f, 0.5f, 1f, 1f, 0.5f, 0f, 0.5f, 1f, 0f)
            // Left & right triangular side walls
            addTriangle(-0.5f, 0f, 0.5f, 0f, 0f, 0.5f, 0f, 0.5f, 1f, 0f, 0.5f, 1f, 0.5f, 1f, 1f)
            addTriangle(0.5f, 0f, -0.5f, 1f, 0f, -0.5f, 0f, -0.5f, 0f, 0f, 0.5f, 1f, -0.5f, 1f, 1f)
        }.build()

        // Hollow glowing ring mesh for Mach shock diamonds and hover shockwaves
        shockRingMesh = MeshBuilder(512).apply {
            val segs = 16
            val step = (2.0 * PI / segs).toFloat()
            for (i in 0 until segs) {
                val a0 = i * step; val a1 = (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                addQuad(c0, 0f, s0, 0f, 0f, c1, 0f, s1, 1f, 0f, c1 * 0.72f, 1f, s1 * 0.72f, 1f, 1f, c0 * 0.72f, 1f, s0 * 0.72f, 0f, 1f)
            }
        }.build()

        // Supersonic Prandtl-Glauert Mach vapor shock cone sweeping back along -X (V=0 at bright ring, V=1 at tail)
        machConeMesh = MeshBuilder(1024).apply {
            val segs = 22
            val step = (2.0 * PI / segs).toFloat()
            for (i in 0 until segs) {
                val a0 = i * step; val a1 = (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                addQuad(
                    0.20f, c0 * 0.42f, s0 * 0.42f, 0f, 0f,
                    0.20f, c1 * 0.42f, s1 * 0.42f, 1f, 0f,
                    -1.0f, c1 * 1.0f, s1 * 1.0f, 1f, 1f,
                    -1.0f, c0 * 1.0f, s0 * 1.0f, 0f, 1f
                )
            }
        }.build()

        // Smooth unit-sphere 3D atmospheric sky dome (32 azimuth x 7 elevation bands from -40° to +90°)
        skyDome = MeshBuilder(8192).apply {
            val segs = 32
            val step = (2.0 * PI / segs).toFloat()
            val latDegs = floatArrayOf(-45f, -15f, 0f, 14f, 34f, 58f, 78f, 90f)
            for (r in 0 until latDegs.size - 1) {
                val lat0 = (latDegs[r] * PI / 180.0).toFloat()
                val lat1 = (latDegs[r + 1] * PI / 180.0).toFloat()
                val y0 = sin(lat0); val rad0 = cos(lat0)
                val y1 = sin(lat1); val rad1 = cos(lat1)
                val v0 = ((latDegs[r] + 45f) / 135f).coerceIn(0f, 1f)
                val v1 = ((latDegs[r + 1] + 45f) / 135f).coerceIn(0f, 1f)
                for (i in 0 until segs) {
                    val a0 = i * step; val a1 = (i + 1) * step
                    val c0 = cos(a0); val s0 = sin(a0)
                    val c1 = cos(a1); val s1 = sin(a1)
                    if (r == latDegs.size - 2) {
                        addTriangle(
                            c0 * rad0, y0, s0 * rad0, 0f, v0,
                            c1 * rad0, y0, s1 * rad0, 1f, v0,
                            0f, 1f, 0f, 0.5f, 1f
                        )
                    } else {
                        addQuad(
                            c0 * rad0, y0, s0 * rad0, 0f, v0,
                            c1 * rad0, y0, s1 * rad0, 1f, v0,
                            c1 * rad1, y1, s1 * rad1, 1f, v1,
                            c0 * rad1, y1, s0 * rad1, 0f, v1
                        )
                    }
                }
            }
        }.build()

        // Modern cantilevered boulevard streetlamp post
        lampPostMesh = MeshBuilder(640).apply {
            addBox(0f, 0.30f, 0f, 0.42f, 0.60f, 0.42f)
            addCylinderY(0f, 0.5f, 7.2f, 0f, 0.14f, 0.08f, segments = 6)
            addBox(0.45f, 7.22f, 0f, 1.05f, 0.14f, 0.22f)
        }.build()

        treeTrunkMesh = MeshBuilder(320).apply {
            addCylinderY(0f, 0f, 1f, 0f, 0.5f, 0.3f, segments = 7)
        }.build()

        treeCrownMesh = MeshBuilder(640).apply {
            val segs = 8
            val step = (2.0 * PI / segs).toFloat()
            for (i in 0 until segs) {
                val a0 = i * step; val a1 = (i + 1) * step
                addTriangle(
                    cos(a1), 0f, sin(a1), 1f, 1f,
                    cos(a0), 0f, sin(a0), 0f, 1f,
                    0f, 1f, 0f, 0.5f, 0f
                )
            }
        }.build()

        // Ground-projected headlight wedge (V=0 at lamp, V=1 at far tip)
        headlightConeMesh = MeshBuilder(128).apply {
            addQuad(
                0f, 0f, -0.10f, 0f, 0f,
                0f, 0f, 0.10f, 1f, 0f,
                1f, 0f, 0.55f, 1f, 1f,
                1f, 0f, -0.55f, 0f, 1f
            )
        }.build()

        // Tapered 3D Nitro Flame Cone along -X (V=0 at exhaust pipe, V=1 at tip)
        nitroFlameMesh = MeshBuilder(256).apply {
            addQuad(0f, -0.5f, 0f, 0f, 0f, 0f, 0.5f, 0f, 1f, 0f, -1f, 0f, 0f, 0.5f, 1f, -1f, 0f, 0f, 0.5f, 1f)
            addQuad(0f, 0f, -0.5f, 0f, 0f, 0f, 0f, 0.5f, 1f, 0f, -1f, 0f, 0f, 0.5f, 1f, -1f, 0f, 0f, 0.5f, 1f)
        }.build()

        // Vertical glowing GPS Sky Pillar (V=0 at road, V=1 high in sky)
        gpsBeamMesh = MeshBuilder(384).apply {
            val segs = 8
            val step = (2.0 * PI / segs).toFloat()
            for (i in 0 until segs) {
                val a0 = i * step; val a1 = (i + 1) * step
                addQuad(
                    cos(a0), 0f, sin(a0), 0f, 0f,
                    cos(a1), 0f, sin(a1), 1f, 0f,
                    cos(a1) * 0.5f, 1f, sin(a1) * 0.5f, 1f, 1f,
                    cos(a0) * 0.5f, 1f, sin(a0) * 0.5f, 0f, 1f
                )
            }
        }.build()

        wheelMeshes = CarMeshBuilder.buildWheelMeshes()
    }

    private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
}
