package com.example.game.gl

import com.example.data.CarBodyStyle
import com.example.game.sim.TrafficVehicleType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class WheelMount(
    val x: Float,
    val y: Float,
    val z: Float,
    val radius: Float,
    val width: Float,
    val isFront: Boolean
)

/**
 * High-realism multi-material sculpted 3D car model with smooth-normal clearcoat paintwork,
 * curved reflective glass canopy, matte carbon aero/trim/interior, polished chrome/titanium parts,
 * glowing LED headlights/taillights/reverse lamps, and optional illuminated cyber/plasma accents.
 */
data class DetailedCarModel(
    val bodyMesh: GlMesh,
    val glassMesh: GlMesh,
    val trimMesh: GlMesh,
    val chromeMesh: GlMesh,
    val headlightMesh: GlMesh,
    val taillightMesh: GlMesh,
    val reverseLightMesh: GlMesh,
    val accentNeonMesh: GlMesh? = null,
    val wheels: List<WheelMount>,
    val exhaustX: Float,
    val exhaustZ: Float,
    val headlightX: Float,
    val headlightZ: Float
)

data class DetailedWheelMeshes(
    val tireMesh: GlMesh,
    val rimMesh: GlMesh,
    val hubMesh: GlMesh
)

/**
 * Procedurally sculpts realistic, smooth-shaded 3D automotive models for all 7 playable vehicles
 * (including the 2nd-Gen Tesla Roadster SpaceX and the unlimited Hyperion X-∞ hyper-prototype)
 * using 11-point curved body lofts, teardrop glass canopies, curved wheel-arch flares,
 * cambered airfoil wings, cylindrical COPV tanks, and round de Laval rocket nozzles.
 */
object CarMeshBuilder {

    fun buildWheelMeshes(): DetailedWheelMeshes {
        // High-poly 28-segment sculpted radial performance tire with rounded shoulder bevels
        val tire = MeshBuilder(6144).apply {
            addCylinderZ(0f, 0f, 0f, radius = 1.0f, widthZ = 0.86f, segments = 28)
            addCylinderZ(0f, 0f, 0f, radius = 0.96f, widthZ = 0.98f, segments = 28)
            addCylinderZ(0f, 0f, 0f, radius = 0.88f, widthZ = 1.02f, segments = 28)
        }.build()

        // Concave 10-spoke twin-blade forged metallic alloy rim + deep lip barrel
        val rim = MeshBuilder(6144).apply {
            addCylinderZ(0f, 0f, 0f, radius = 0.74f, widthZ = 1.03f, segments = 24)
            addCylinderZ(0f, 0f, 0f, radius = 0.24f, widthZ = 1.06f, segments = 16)
            for (s in 0 until 10) {
                val a = (s * 2.0 * PI / 10.0).toFloat()
                val c = cos(a); val sn = sin(a)
                val sx = c * 0.37f
                val sy = sn * 0.37f
                val px = -sn * 0.042f
                val py = c * 0.042f
                for (zFace in floatArrayOf(0.538f, -0.538f)) {
                    val zCenter = if (zFace > 0f) 0.485f else -0.485f
                    if (zFace > 0f) {
                        addQuad(
                            -px, -py, zCenter, 0f, 0f,
                            sx * 1.96f - px, sy * 1.96f - py, zFace, 1f, 0f,
                            sx * 1.96f + px, sy * 1.96f + py, zFace, 1f, 1f,
                            px, py, zCenter, 0f, 1f
                        )
                    } else {
                        addQuad(
                            px, py, zCenter, 0f, 1f,
                            sx * 1.96f + px, sy * 1.96f + py, zFace, 1f, 1f,
                            sx * 1.96f - px, sy * 1.96f - py, zFace, 1f, 0f,
                            -px, -py, zCenter, 0f, 0f
                        )
                    }
                }
            }
        }.build()

        // Ventilated carbon-ceramic brake rotor disc + oversized 6-piston caliper (glows hot under hard braking!)
        val hub = MeshBuilder(2048).apply {
            addCylinderZ(0f, 0f, 0f, radius = 0.62f, widthZ = 0.74f, segments = 18)
            addCylinderZ(0f, 0f, 0f, radius = 0.19f, widthZ = 1.11f, segments = 14)
            addBox(-0.36f, 0.24f, 0f, 0.26f, 0.38f, 0.90f)
        }.build()

        return DetailedWheelMeshes(tire, rim, hub)
    }

    fun buildPlayerCarModel(style: CarBodyStyle): DetailedCarModel {
        val body = MeshBuilder(12288)
        val glass = MeshBuilder(4096)
        val trim = MeshBuilder(8192)
        val chrome = MeshBuilder(6144)
        val headlights = MeshBuilder(2048)
        val taillights = MeshBuilder(2048)
        val reverseLights = MeshBuilder(1024)
        val accentNeon = MeshBuilder(2048)

        val (wheelR, wheelW, frontX, rearX, trackZ) = when (style) {
            CarBodyStyle.SUPERCAR -> listOf(0.38f, 0.34f, 1.46f, -1.42f, 1.00f)
            CarBodyStyle.LUXURY_SUV -> listOf(0.46f, 0.36f, 1.56f, -1.52f, 1.04f)
            CarBodyStyle.EXECUTIVE_SEDAN -> listOf(0.37f, 0.29f, 1.50f, -1.48f, 0.96f)
            CarBodyStyle.CYBER_EV -> listOf(0.39f, 0.31f, 1.48f, -1.46f, 0.98f)
            CarBodyStyle.SPORT_COUPE -> listOf(0.38f, 0.31f, 1.42f, -1.38f, 0.95f)
            CarBodyStyle.TESLA_ROADSTER_SPACEX -> listOf(0.38f, 0.34f, 1.44f, -1.42f, 0.97f)
            CarBodyStyle.HYPERION_UNLIMITED -> listOf(0.39f, 0.37f, 1.54f, -1.48f, 1.04f)
        }

        // Recessed wheel arch liners + sculpted 3D cockpit interior (racing buckets, console, yoke/steering wheel)
        addCockpitAndWheelWells(
            trim = trim,
            chrome = chrome,
            frontX = frontX,
            rearX = rearX,
            trackZ = trackZ,
            wheelR = wheelR,
            seatY = when (style) {
                CarBodyStyle.LUXURY_SUV -> 0.78f
                CarBodyStyle.HYPERION_UNLIMITED -> 0.44f
                else -> 0.50f
            }
        )

        var hasAccentNeon = false
        when (style) {
            CarBodyStyle.SPORT_COUPE -> buildSmoothSportCoupe(
                body, glass, trim, chrome, headlights, taillights, reverseLights,
                len = 4.68f, wid = 2.04f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
            )
            CarBodyStyle.SUPERCAR -> buildSmoothSupercar(
                body, glass, trim, chrome, headlights, taillights, reverseLights,
                len = 4.80f, wid = 2.18f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
            )
            CarBodyStyle.EXECUTIVE_SEDAN -> buildSmoothSedan(
                body, glass, trim, chrome, headlights, taillights, reverseLights,
                len = 4.96f, wid = 2.08f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
            )
            CarBodyStyle.LUXURY_SUV -> buildSmoothSuv(
                body, glass, trim, chrome, headlights, taillights, reverseLights,
                len = 5.06f, wid = 2.24f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
            )
            CarBodyStyle.CYBER_EV -> {
                hasAccentNeon = true
                buildSmoothCyberEv(
                    body, glass, trim, chrome, headlights, taillights, reverseLights, accentNeon,
                    len = 4.84f, wid = 2.12f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
                )
            }
            CarBodyStyle.TESLA_ROADSTER_SPACEX -> {
                hasAccentNeon = true
                buildSmoothTeslaRoadsterSpaceX(
                    body, glass, trim, chrome, headlights, taillights, reverseLights, accentNeon,
                    len = 4.74f, wid = 2.10f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
                )
            }
            CarBodyStyle.HYPERION_UNLIMITED -> {
                hasAccentNeon = true
                buildSmoothHyperionUnlimited(
                    body, glass, trim, chrome, headlights, taillights, reverseLights, accentNeon,
                    len = 4.96f, wid = 2.22f, frontX = frontX, rearX = rearX, wheelR = wheelR, trackZ = trackZ
                )
            }
        }

        val wheels = listOf(
            WheelMount(frontX, wheelR, -trackZ, wheelR, wheelW, isFront = true),
            WheelMount(frontX, wheelR, trackZ, wheelR, wheelW, isFront = true),
            WheelMount(rearX, wheelR, -trackZ, wheelR, wheelW, isFront = false),
            WheelMount(rearX, wheelR, trackZ, wheelR, wheelW, isFront = false)
        )

        val halfL = when (style) {
            CarBodyStyle.SUPERCAR -> 2.40f
            CarBodyStyle.LUXURY_SUV -> 2.53f
            CarBodyStyle.EXECUTIVE_SEDAN -> 2.48f
            CarBodyStyle.CYBER_EV -> 2.42f
            CarBodyStyle.SPORT_COUPE -> 2.34f
            CarBodyStyle.TESLA_ROADSTER_SPACEX -> 2.37f
            CarBodyStyle.HYPERION_UNLIMITED -> 2.48f
        }

        return DetailedCarModel(
            bodyMesh = body.build(),
            glassMesh = glass.build(),
            trimMesh = trim.build(),
            chromeMesh = chrome.build(),
            headlightMesh = headlights.build(),
            taillightMesh = taillights.build(),
            reverseLightMesh = reverseLights.build(),
            accentNeonMesh = if (hasAccentNeon) accentNeon.build() else null,
            wheels = wheels,
            exhaustX = -halfL - 0.05f,
            exhaustZ = if (style == CarBodyStyle.SUPERCAR) 0.24f else 0.50f,
            headlightX = halfL,
            headlightZ = 0.66f
        )
    }

    private fun addCockpitAndWheelWells(
        trim: MeshBuilder,
        chrome: MeshBuilder,
        frontX: Float,
        rearX: Float,
        trackZ: Float,
        wheelR: Float,
        seatY: Float
    ) {
        for (wx in floatArrayOf(frontX, rearX)) {
            for (side in floatArrayOf(-1f, 1f)) {
                trim.addBox(wx, wheelR + 0.04f, side * (trackZ - 0.16f), wheelR * 1.92f, wheelR * 1.28f, 0.24f)
            }
        }
        // Dual racing bucket seats, headrests, center console & yoke wheel
        for (side in floatArrayOf(-0.36f, 0.36f)) {
            trim.addBox(-0.14f, seatY, side, 0.44f, 0.14f, 0.42f)
            trim.addBox(-0.32f, seatY + 0.26f, side, 0.14f, 0.44f, 0.40f)
            chrome.addBox(-0.34f, seatY + 0.50f, side, 0.10f, 0.15f, 0.22f)
        }
        trim.addBox(0.05f, seatY + 0.08f, 0f, 0.95f, 0.22f, 0.20f)
        trim.addBox(0.42f, seatY + 0.22f, 0f, 0.34f, 0.20f, 1.22f)
        chrome.addBox(0.24f, seatY + 0.26f, -0.36f, 0.08f, 0.20f, 0.26f)
    }

    private fun addFourWheelArches(
        target: MeshBuilder,
        frontX: Float,
        rearX: Float,
        wheelR: Float,
        sideZ: Float,
        archThickness: Float = 0.11f,
        depthZ: Float = 0.14f
    ) {
        for (wx in floatArrayOf(frontX, rearX)) {
            for (side in floatArrayOf(-1f, 1f)) {
                target.addWheelArchFlare(
                    cx = wx,
                    cy = wheelR * 0.92f,
                    sideZ = side * sideZ,
                    innerR = wheelR + 0.04f,
                    outerR = wheelR + 0.04f + archThickness,
                    depthZ = depthZ,
                    segments = 12
                )
            }
        }
    }

    fun buildTrafficModel(type: TrafficVehicleType): DetailedCarModel {
        val body = MeshBuilder(2048)
        val glass = MeshBuilder(1024)
        val trim = MeshBuilder(1024)
        val chrome = MeshBuilder(512)
        val headlights = MeshBuilder(256)
        val taillights = MeshBuilder(256)
        val reverseLights = MeshBuilder(128)
        buildSmoothSedan(body, glass, trim, chrome, headlights, taillights, reverseLights, 4.6f, 1.96f, 1.4f, -1.4f, 0.35f, 0.92f)
        val wheels = listOf(
            WheelMount(1.4f, 0.35f, -0.92f, 0.35f, 0.26f, true),
            WheelMount(1.4f, 0.35f, 0.92f, 0.35f, 0.26f, true),
            WheelMount(-1.4f, 0.35f, -0.92f, 0.35f, 0.26f, false),
            WheelMount(-1.4f, 0.35f, 0.92f, 0.35f, 0.26f, false)
        )
        return DetailedCarModel(
            bodyMesh = body.build(),
            glassMesh = glass.build(),
            trimMesh = trim.build(),
            chromeMesh = chrome.build(),
            headlightMesh = headlights.build(),
            taillightMesh = taillights.build(),
            reverseLightMesh = reverseLights.build(),
            accentNeonMesh = null,
            wheels = wheels,
            exhaustX = -2.35f,
            exhaustZ = 0.48f,
            headlightX = 2.3f,
            headlightZ = 0.65f
        )
    }

    /**
     * 1. Apex GT-R — Sculpted widebody JDM/GT coupe with smooth curved fenders, hood vents,
     * quad round titanium exhaust pipes, and swan-neck cambered airfoil GT wing.
     */
    private fun buildSmoothSportCoupe(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.24f

        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.14f, 0.56f, 0.80f, 0.86f, hw * 0.86f, hw * 0.91f, hw * 0.88f, hw * 0.74f, 0.03f),
                BodyStation(-hl * 0.82f, gy + 0.04f, 0.55f, 0.86f, 0.92f, hw * 0.98f, hw * 1.04f, hw * 0.99f, hw * 0.84f, 0.04f),
                BodyStation(-hl * 0.48f, gy,         0.54f, 0.87f, 0.91f, hw * 1.00f, hw * 1.04f, hw * 0.99f, hw * 0.85f, 0.04f),
                BodyStation(-hl * 0.10f, gy,         0.52f, 0.83f, 0.87f, hw * 0.94f, hw * 0.96f, hw * 0.94f, hw * 0.82f, 0.03f),
                BodyStation(hl * 0.38f,  gy,         0.50f, 0.80f, 0.83f, hw * 0.98f, hw * 1.02f, hw * 0.97f, hw * 0.82f, 0.04f),
                BodyStation(hl * 0.74f,  gy + 0.01f, 0.46f, 0.72f, 0.74f, hw * 0.96f, hw * 0.99f, hw * 0.92f, hw * 0.76f, 0.05f),
                BodyStation(hl * 0.93f,  gy + 0.03f, 0.42f, 0.60f, 0.62f, hw * 0.88f, hw * 0.90f, hw * 0.82f, hw * 0.66f, 0.04f),
                BodyStation(hl,          gy + 0.07f, 0.38f, 0.50f, 0.52f, hw * 0.76f, hw * 0.78f, hw * 0.70f, hw * 0.56f, 0.02f)
            )
        )

        // Sculpted curved wheel-arch fender flares
        addFourWheelArches(body, frontX, rearX, wheelR, trackZ + 0.03f, archThickness = 0.11f, depthZ = 0.14f)

        // Curved smooth-normal fastback glass cabin + metallic roof skin
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.62f, 0.88f, 0.92f, 0.94f, hw * 0.78f, hw * 0.74f, hw * 0.64f, 0.02f),
                CanopyStation(-hl * 0.28f, 0.86f, 1.12f, 1.25f, hw * 0.80f, hw * 0.72f, hw * 0.56f, 0.035f),
                CanopyStation(hl * 0.16f,  0.84f, 1.12f, 1.25f, hw * 0.80f, hw * 0.72f, hw * 0.56f, 0.035f),
                CanopyStation(hl * 0.50f,  0.80f, 0.85f, 0.87f, hw * 0.78f, hw * 0.74f, hw * 0.64f, 0.02f)
            )
        )
        body.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.30f, 1.23f, 1.26f, 1.28f, hw * 0.58f, hw * 0.54f, hw * 0.44f, 0.03f),
                CanopyStation(hl * 0.18f,  1.23f, 1.26f, 1.28f, hw * 0.58f, hw * 0.54f, hw * 0.44f, 0.03f)
            )
        )

        // Aero mirrors, hood NACA vents, carbon front splitter, side skirts & rear diffuser
        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(hl * 0.34f, 0.88f, side * hw * 0.94f, 0.10f, 0.06f, 0.16f)
            body.addBox(hl * 0.32f, 0.92f, side * hw * 1.04f, 0.22f, 0.11f, 0.16f)
            trim.addBox(hl * 0.58f, 0.80f, side * hw * 0.42f, 0.44f, 0.04f, 0.18f)
            trim.addBox(0f, gy - 0.01f, side * hw * 0.97f, len * 0.56f, 0.07f, 0.12f)
        }
        trim.addBox(hl * 0.95f, gy - 0.01f, 0f, 0.30f, 0.06f, wid * 0.94f)
        trim.addBox(hl * 0.99f, gy + 0.16f, 0f, 0.08f, 0.22f, wid * 0.58f)
        trim.addBox(-hl + 0.05f, gy + 0.07f, 0f, 0.24f, 0.22f, wid * 0.82f)
        for (fz in floatArrayOf(-0.44f, -0.22f, 0f, 0.22f, 0.44f)) {
            trim.addBox(-hl - 0.03f, gy + 0.05f, fz, 0.14f, 0.18f, 0.035f)
        }

        // Swan-neck cambered carbon airfoil GT wing
        val wx = -hl + 0.18f
        trim.addBox(wx, 1.03f, -hw * 0.38f, 0.18f, 0.30f, 0.045f)
        trim.addBox(wx, 1.03f, hw * 0.38f, 0.18f, 0.30f, 0.045f)
        trim.addAirfoilWing(wx - 0.05f, 1.18f, wid * 0.94f, chordX = 0.34f, thickness = 0.04f, pitchUp = 0.06f)
        body.addBox(wx - 0.05f, 1.19f, -hw * 0.94f, 0.38f, 0.22f, 0.035f)
        body.addBox(wx - 0.05f, 1.19f, hw * 0.94f, 0.38f, 0.22f, 0.035f)

        // Quad round polished titanium exhaust pipes
        for (ez in floatArrayOf(-0.56f, -0.42f, 0.42f, 0.56f)) {
            chrome.addTaperedCylinderX(-hl - 0.11f, -hl + 0.06f, gy + 0.10f, ez, 0.055f, 0.060f, segments = 12)
        }
        chrome.addBox(hl + 0.01f, gy + 0.22f, 0f, 0.04f, 0.035f, wid * 0.50f)

        // Razor LED Headlights & Iconic Quad-Element GT Taillights
        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addBox(hl * 0.93f, 0.56f, side * hw * 0.65f, 0.26f, 0.08f, 0.38f)
            headlights.addBox(hl * 0.97f, 0.48f, side * hw * 0.68f, 0.14f, 0.035f, 0.32f)
            taillights.addTaperedCylinderX(-hl - 0.03f, -hl + 0.03f, 0.74f, side * hw * 0.66f, 0.085f, 0.085f, segments = 12)
            taillights.addTaperedCylinderX(-hl - 0.03f, -hl + 0.03f, 0.74f, side * hw * 0.44f, 0.072f, 0.072f, segments = 12)
            reverseLights.addBox(-hl - 0.01f, 0.62f, side * hw * 0.30f, 0.06f, 0.055f, 0.16f)
        }
    }

    /**
     * 2. Valkyrie V10 — Ultra-low mid-engine exotic supercar with hourglass waist, dramatic side intakes,
     * louvered mid-engine glass bay, twin high-mount round center titanium exhausts, and full-width LED blade.
     */
    private fun buildSmoothSupercar(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.20f

        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.16f, 0.54f, 0.78f, 0.82f, hw * 0.88f, hw * 0.94f, hw * 0.90f, hw * 0.78f, 0.025f),
                BodyStation(-hl * 0.76f, gy + 0.02f, 0.52f, 0.82f, 0.86f, hw * 1.00f, hw * 1.06f, hw * 1.02f, hw * 0.86f, 0.035f),
                BodyStation(-hl * 0.42f, gy,         0.50f, 0.80f, 0.83f, hw * 0.98f, hw * 1.04f, hw * 0.98f, hw * 0.84f, 0.03f),
                BodyStation(-hl * 0.06f, gy,         0.48f, 0.74f, 0.77f, hw * 0.88f, hw * 0.91f, hw * 0.89f, hw * 0.78f, 0.025f),
                BodyStation(hl * 0.42f,  gy,         0.46f, 0.73f, 0.75f, hw * 0.97f, hw * 1.02f, hw * 0.96f, hw * 0.80f, 0.035f),
                BodyStation(hl * 0.78f,  gy,         0.40f, 0.62f, 0.63f, hw * 0.94f, hw * 0.96f, hw * 0.88f, hw * 0.72f, 0.04f),
                BodyStation(hl * 0.94f,  gy + 0.02f, 0.34f, 0.48f, 0.49f, hw * 0.84f, hw * 0.86f, hw * 0.76f, hw * 0.60f, 0.03f),
                BodyStation(hl,          gy + 0.05f, 0.28f, 0.39f, 0.40f, hw * 0.70f, hw * 0.72f, hw * 0.62f, hw * 0.48f, 0.02f)
            )
        )

        addFourWheelArches(body, frontX, rearX, wheelR, trackZ + 0.04f, archThickness = 0.10f, depthZ = 0.14f)

        // Forward-shifted teardrop jet-fighter supercar glass canopy + glass engine cover louvers
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.74f, 0.83f, 0.86f, 0.88f, hw * 0.68f, hw * 0.60f, hw * 0.48f, 0.02f),
                CanopyStation(-hl * 0.24f, 0.80f, 1.04f, 1.13f, hw * 0.76f, hw * 0.66f, hw * 0.50f, 0.035f),
                CanopyStation(hl * 0.22f,  0.76f, 1.02f, 1.12f, hw * 0.76f, hw * 0.66f, hw * 0.50f, 0.035f),
                CanopyStation(hl * 0.58f,  0.71f, 0.76f, 0.78f, hw * 0.74f, hw * 0.68f, hw * 0.58f, 0.02f)
            )
        )
        body.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.22f, 1.11f, 1.14f, 1.16f, hw * 0.50f, hw * 0.46f, hw * 0.38f, 0.025f),
                CanopyStation(hl * 0.20f,  1.11f, 1.14f, 1.16f, hw * 0.50f, hw * 0.46f, hw * 0.38f, 0.025f)
            )
        )
        // Carbon engine bay louvers over V10 deck
        for (lx in floatArrayOf(-hl * 0.64f, -hl * 0.52f, -hl * 0.40f)) {
            trim.addBox(lx, 0.90f, 0f, 0.12f, 0.03f, hw * 0.82f)
        }

        // Dramatic deep carbon side intercooler blades, splitters, mirrors & diffuser
        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(-hl * 0.18f, 0.54f, side * hw * 0.94f, 0.96f, 0.34f, 0.14f)
            trim.addBox(hl * 0.36f, 0.82f, side * hw * 0.96f, 0.10f, 0.05f, 0.18f)
            body.addBox(hl * 0.34f, 0.86f, side * hw * 1.06f, 0.22f, 0.09f, 0.16f)
            trim.addBox(0f, gy - 0.01f, side * hw * 0.96f, len * 0.62f, 0.06f, 0.14f)
        }
        trim.addBox(hl * 0.96f, gy - 0.01f, 0f, 0.34f, 0.05f, wid * 0.96f)
        trim.addBox(-hl + 0.06f, gy + 0.08f, 0f, 0.26f, 0.24f, wid * 0.88f)
        for (fz in floatArrayOf(-0.56f, -0.34f, -0.14f, 0.14f, 0.34f, 0.56f)) {
            trim.addBox(-hl - 0.04f, gy + 0.06f, fz, 0.16f, 0.20f, 0.035f)
        }

        // High-downforce sculpted active airfoil rear wing
        val wx = -hl + 0.20f
        trim.addBox(wx, 0.98f, -0.44f, 0.18f, 0.28f, 0.045f)
        trim.addBox(wx, 0.98f, 0.44f, 0.18f, 0.28f, 0.045f)
        trim.addAirfoilWing(wx - 0.04f, 1.12f, wid * 0.96f, chordX = 0.36f, thickness = 0.042f, pitchUp = 0.07f)
        body.addBox(wx - 0.04f, 1.13f, -hw * 0.96f, 0.40f, 0.20f, 0.035f)
        body.addBox(wx - 0.04f, 1.13f, hw * 0.96f, 0.40f, 0.20f, 0.035f)

        // Twin high-mount round center titanium V10 exhaust pipes!
        for (ez in floatArrayOf(-0.22f, 0.22f)) {
            chrome.addTaperedCylinderX(-hl - 0.12f, -hl + 0.08f, 0.52f, ez, 0.072f, 0.065f, segments = 14)
        }

        // Exotic angular LED headlights & continuous supercar laser tail blade
        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addBox(hl * 0.90f, 0.48f, side * hw * 0.64f, 0.32f, 0.07f, 0.34f)
            taillights.addBox(-hl - 0.01f, 0.72f, side * hw * 0.66f, 0.08f, 0.10f, 0.48f)
            reverseLights.addBox(-hl - 0.01f, 0.60f, side * hw * 0.42f, 0.06f, 0.05f, 0.16f)
        }
        taillights.addBox(-hl - 0.01f, 0.72f, 0f, 0.07f, 0.055f, wid * 0.80f)
    }

    /**
     * 3. Urban M5 — Executive 4-door sports saloon with smooth sculpted haunches, chrome window trim,
     * twin kidney grille, subtle carbon trunk airfoil lip, and quad round chrome exhausts.
     */
    private fun buildSmoothSedan(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.26f

        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.12f, 0.58f, 0.86f, 0.91f, hw * 0.88f, hw * 0.93f, hw * 0.90f, hw * 0.78f, 0.03f),
                BodyStation(-hl * 0.80f, gy + 0.02f, 0.58f, 0.90f, 0.94f, hw * 0.97f, hw * 1.01f, hw * 0.98f, hw * 0.86f, 0.035f),
                BodyStation(-hl * 0.45f, gy,         0.56f, 0.90f, 0.93f, hw * 0.98f, hw * 1.01f, hw * 0.98f, hw * 0.86f, 0.035f),
                BodyStation(0f,          gy,         0.56f, 0.88f, 0.91f, hw * 0.96f, hw * 0.99f, hw * 0.96f, hw * 0.85f, 0.03f),
                BodyStation(hl * 0.52f,  gy,         0.54f, 0.86f, 0.89f, hw * 0.97f, hw * 1.00f, hw * 0.96f, hw * 0.84f, 0.04f),
                BodyStation(hl * 0.82f,  gy + 0.02f, 0.50f, 0.76f, 0.78f, hw * 0.93f, hw * 0.95f, hw * 0.89f, hw * 0.76f, 0.045f),
                BodyStation(hl,          gy + 0.06f, 0.44f, 0.64f, 0.66f, hw * 0.82f, hw * 0.85f, hw * 0.78f, hw * 0.64f, 0.03f)
            )
        )

        addFourWheelArches(body, frontX, rearX, wheelR, trackZ + 0.02f, archThickness = 0.09f, depthZ = 0.11f)

        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.64f, 0.92f, 0.96f, 0.98f, hw * 0.82f, hw * 0.78f, hw * 0.68f, 0.02f),
                CanopyStation(-hl * 0.34f, 0.91f, 1.22f, 1.38f, hw * 0.84f, hw * 0.76f, hw * 0.64f, 0.04f),
                CanopyStation(hl * 0.24f,  0.89f, 1.22f, 1.38f, hw * 0.84f, hw * 0.76f, hw * 0.64f, 0.04f),
                CanopyStation(hl * 0.52f,  0.87f, 0.91f, 0.93f, hw * 0.82f, hw * 0.78f, hw * 0.68f, 0.02f)
            )
        )
        body.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.36f, 1.36f, 1.39f, 1.41f, hw * 0.66f, hw * 0.62f, hw * 0.52f, 0.035f),
                CanopyStation(hl * 0.26f,  1.36f, 1.39f, 1.41f, hw * 0.66f, hw * 0.62f, hw * 0.52f, 0.035f)
            )
        )

        for (side in floatArrayOf(-1f, 1f)) {
            body.addBox(hl * 0.34f, 0.98f, side * hw * 1.03f, 0.18f, 0.11f, 0.16f)
            chrome.addBox(-0.08f, 0.88f, side * hw * 0.99f, len * 0.44f, 0.03f, 0.03f)
        }
        // Subtle carbon trunk lip airfoil
        trim.addAirfoilWing(-hl + 0.09f, 0.96f, wid * 0.80f, chordX = 0.18f, thickness = 0.028f, pitchUp = 0.035f)

        // Executive twin-kidney grille & rear diffuser
        trim.addBox(hl + 0.01f, gy + 0.24f, 0f, 0.07f, 0.28f, wid * 0.48f)
        chrome.addBox(hl + 0.025f, gy + 0.24f, 0f, 0.04f, 0.30f, 0.05f)
        chrome.addBox(hl + 0.02f, gy + 0.38f, 0f, 0.04f, 0.03f, wid * 0.50f)
        trim.addBox(-hl + 0.04f, gy + 0.07f, 0f, 0.18f, 0.20f, wid * 0.80f)

        for (ez in floatArrayOf(-0.58f, -0.45f, 0.45f, 0.58f)) {
            chrome.addTaperedCylinderX(-hl - 0.10f, -hl + 0.05f, gy + 0.10f, ez, 0.05f, 0.052f, segments = 12)
        }

        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addBox(hl * 0.95f, 0.66f, side * hw * 0.66f, 0.20f, 0.10f, 0.38f)
            taillights.addBox(-hl - 0.01f, 0.78f, side * hw * 0.66f, 0.08f, 0.13f, 0.48f)
            reverseLights.addBox(-hl - 0.01f, 0.76f, side * hw * 0.32f, 0.07f, 0.06f, 0.16f)
        }
    }

    /**
     * 4. Titan G-Class — Iconic commanding luxury off-roader with sculpted muscular fenders,
     * round rear spare wheel housing, roof rails, brush bar, and side-exit AMG exhausts.
     */
    private fun buildSmoothSuv(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.42f

        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.04f, 0.78f, 1.12f, 1.16f, hw * 0.92f, hw * 0.96f, hw * 0.95f, hw * 0.88f, 0.02f),
                BodyStation(-hl * 0.72f, gy,         0.78f, 1.14f, 1.18f, hw * 0.96f, hw * 1.00f, hw * 0.97f, hw * 0.90f, 0.025f),
                BodyStation(hl * 0.42f,  gy,         0.78f, 1.14f, 1.18f, hw * 0.96f, hw * 1.00f, hw * 0.97f, hw * 0.90f, 0.025f),
                BodyStation(hl * 0.78f,  gy + 0.02f, 0.76f, 1.10f, 1.14f, hw * 0.94f, hw * 0.96f, hw * 0.92f, hw * 0.84f, 0.035f),
                BodyStation(hl,          gy + 0.06f, 0.72f, 1.02f, 1.05f, hw * 0.88f, hw * 0.90f, hw * 0.86f, hw * 0.78f, 0.025f)
            )
        )

        // Bold wide matte-black off-road fender arches
        addFourWheelArches(trim, frontX, rearX, wheelR, trackZ + 0.05f, archThickness = 0.14f, depthZ = 0.18f)

        // Tall panoramic glass cabin + metallic roof
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.92f, 1.15f, 1.50f, 1.82f, hw * 0.88f, hw * 0.84f, hw * 0.78f, 0.03f),
                CanopyStation(hl * 0.28f,  1.15f, 1.50f, 1.82f, hw * 0.88f, hw * 0.84f, hw * 0.78f, 0.03f),
                CanopyStation(hl * 0.48f,  1.14f, 1.18f, 1.20f, hw * 0.88f, hw * 0.84f, hw * 0.78f, 0.02f)
            )
        )
        body.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.92f, 1.80f, 1.84f, 1.87f, hw * 0.80f, hw * 0.78f, hw * 0.70f, 0.035f),
                CanopyStation(hl * 0.28f,  1.80f, 1.84f, 1.87f, hw * 0.80f, hw * 0.78f, hw * 0.70f, 0.035f)
            )
        )

        // Roof rails, side steps, mirrors, round rear spare tire carrier & AMG side-exit pipes
        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(-hl * 0.32f, 1.94f, side * hw * 0.70f, len * 0.56f, 0.06f, 0.06f)
            body.addBox(hl * 0.36f, 1.28f, side * hw * 1.06f, 0.18f, 0.15f, 0.18f)
            chrome.addBox(0f, gy - 0.03f, side * hw * 1.02f, len * 0.46f, 0.06f, 0.14f)
            // Twin side-exit chrome exhausts tucked under rear doors
            chrome.addTaperedCylinderX(-hl * 0.30f, -hl * 0.10f, gy - 0.07f, side * hw * 1.03f, 0.045f, 0.045f, segments = 10)
        }
        // Round cylindrical rear spare wheel case!
        trim.addTaperedCylinderX(-hl - 0.26f, -hl + 0.02f, 1.08f, 0f, 0.40f, 0.40f, segments = 18)
        body.addTaperedCylinderX(-hl - 0.29f, -hl - 0.22f, 1.08f, 0f, 0.34f, 0.34f, segments = 18)

        // Chrome brush guard & grille
        trim.addBox(hl + 0.03f, gy + 0.36f, 0f, 0.10f, 0.46f, wid * 0.68f)
        chrome.addBox(hl + 0.06f, gy + 0.46f, 0f, 0.06f, 0.055f, wid * 0.56f)
        chrome.addBox(hl + 0.06f, gy + 0.28f, 0f, 0.06f, 0.055f, wid * 0.56f)

        // Iconic round LED headlights & rectangular rear taillights
        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addTaperedCylinderX(hl - 0.02f, hl + 0.05f, 0.90f, side * hw * 0.72f, 0.115f, 0.115f, segments = 14)
            taillights.addBox(-hl - 0.01f, 0.88f, side * hw * 0.76f, 0.08f, 0.24f, 0.26f)
            reverseLights.addBox(-hl - 0.01f, 0.70f, side * hw * 0.76f, 0.07f, 0.09f, 0.18f)
        }
    }

    /**
     * 5. Volt Cyber — Sleek futuristic aero EV fastback with seamless panoramic glass dome,
     * continuous wraparound front/rear LED visors, and cyan rocker energy accent strips.
     */
    private fun buildSmoothCyberEv(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder, accentNeon: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.25f

        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.16f, 0.62f, 0.92f, 0.96f, hw * 0.90f, hw * 0.94f, hw * 0.90f, hw * 0.78f, 0.025f),
                BodyStation(-hl * 0.70f, gy + 0.02f, 0.60f, 0.92f, 0.96f, hw * 0.99f, hw * 1.03f, hw * 0.98f, hw * 0.84f, 0.035f),
                BodyStation(0f,          gy,         0.56f, 0.88f, 0.91f, hw * 0.98f, hw * 1.02f, hw * 0.96f, hw * 0.84f, 0.03f),
                BodyStation(hl * 0.50f,  gy,         0.52f, 0.84f, 0.86f, hw * 0.98f, hw * 1.01f, hw * 0.94f, hw * 0.80f, 0.035f),
                BodyStation(hl * 0.84f,  gy + 0.02f, 0.46f, 0.72f, 0.74f, hw * 0.92f, hw * 0.94f, hw * 0.86f, hw * 0.72f, 0.04f),
                BodyStation(hl,          gy + 0.08f, 0.40f, 0.58f, 0.60f, hw * 0.82f, hw * 0.84f, hw * 0.76f, hw * 0.62f, 0.025f)
            )
        )

        addFourWheelArches(trim, frontX, rearX, wheelR, trackZ + 0.02f, archThickness = 0.09f, depthZ = 0.12f)

        // Seamless panoramic aerodynamic teardrop canopy
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.84f, 0.94f, 0.98f, 1.01f, hw * 0.80f, hw * 0.74f, hw * 0.64f, 0.02f),
                CanopyStation(-hl * 0.16f, 0.91f, 1.22f, 1.36f, hw * 0.82f, hw * 0.72f, hw * 0.58f, 0.04f),
                CanopyStation(hl * 0.18f,  0.88f, 1.20f, 1.34f, hw * 0.82f, hw * 0.72f, hw * 0.58f, 0.04f),
                CanopyStation(hl * 0.64f,  0.80f, 0.84f, 0.86f, hw * 0.78f, hw * 0.72f, hw * 0.62f, 0.02f)
            )
        )
        body.addBox(-hl * 0.04f, 1.36f, 0f, 0.56f, 0.05f, hw * 1.12f)

        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(0f, gy - 0.01f, side * hw * 0.97f, len * 0.78f, 0.08f, 0.10f)
            accentNeon.addBox(0f, gy + 0.04f, side * hw * 1.01f, len * 0.54f, 0.03f, 0.03f)
        }
        trim.addBox(-hl + 0.04f, gy + 0.08f, 0f, 0.20f, 0.24f, wid * 0.86f)
        chrome.addBox(hl * 0.98f, gy + 0.08f, 0f, 0.06f, 0.045f, wid * 0.72f)

        // Wraparound full-width LED Visors
        headlights.addBox(hl + 0.01f, 0.60f, 0f, 0.09f, 0.08f, wid * 0.86f)
        taillights.addBox(-hl - 0.01f, 0.92f, 0f, 0.08f, 0.08f, wid * 0.88f)
        reverseLights.addBox(-hl - 0.01f, 0.80f, 0f, 0.06f, 0.055f, wid * 0.28f)
    }

    /**
     * 6. Tesla Roadster SpaceX — Showcase smooth-curved 2nd-gen Roadster widebody featuring
     * sculpted targa canopy, flying buttresses, recessed propulsion bay with 2 true cylindrical COPV tanks,
     * chrome manifold regulators, twin round de Laval supersonic cold-gas rocket bells,
     * 4 underside hover nozzles, active airfoil wing, and cryo-cyan thruster throat glow!
     */
    private fun buildSmoothTeslaRoadsterSpaceX(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder, accentNeon: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.21f

        // Smooth 9-station sculpted Roadster widebody: low sleek nose, pinched aero waist, flared rear haunches
        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.16f, 0.56f, 0.80f, 0.84f, hw * 0.86f, hw * 0.92f, hw * 0.88f, hw * 0.74f, 0.025f),
                BodyStation(-hl * 0.80f, gy + 0.03f, 0.55f, 0.84f, 0.89f, hw * 0.99f, hw * 1.06f, hw * 1.01f, hw * 0.84f, 0.035f),
                BodyStation(-hl * 0.50f, gy,         0.53f, 0.84f, 0.87f, hw * 1.00f, hw * 1.05f, hw * 0.99f, hw * 0.84f, 0.03f),
                BodyStation(-hl * 0.12f, gy,         0.50f, 0.78f, 0.81f, hw * 0.91f, hw * 0.94f, hw * 0.91f, hw * 0.80f, 0.025f),
                BodyStation(hl * 0.32f,  gy,         0.48f, 0.77f, 0.79f, hw * 0.96f, hw * 1.01f, hw * 0.96f, hw * 0.80f, 0.035f),
                BodyStation(hl * 0.66f,  gy,         0.44f, 0.70f, 0.71f, hw * 0.96f, hw * 1.00f, hw * 0.92f, hw * 0.74f, 0.045f),
                BodyStation(hl * 0.86f,  gy + 0.02f, 0.39f, 0.58f, 0.59f, hw * 0.88f, hw * 0.90f, hw * 0.82f, hw * 0.64f, 0.035f),
                BodyStation(hl * 0.95f,  gy + 0.04f, 0.35f, 0.49f, 0.50f, hw * 0.80f, hw * 0.82f, hw * 0.72f, hw * 0.56f, 0.025f),
                BodyStation(hl,          gy + 0.07f, 0.31f, 0.43f, 0.44f, hw * 0.70f, hw * 0.72f, hw * 0.62f, hw * 0.48f, 0.02f)
            )
        )

        addFourWheelArches(body, frontX, rearX, wheelR, trackZ + 0.03f, archThickness = 0.10f, depthZ = 0.14f)

        // Curved panoramic glass targa dome + body-colored targa roll hoop
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.60f, 0.85f, 0.90f, 0.92f, hw * 0.76f, hw * 0.68f, hw * 0.56f, 0.02f),
                CanopyStation(-hl * 0.18f, 0.81f, 1.06f, 1.15f, hw * 0.78f, hw * 0.68f, hw * 0.52f, 0.035f),
                CanopyStation(hl * 0.22f,  0.79f, 1.05f, 1.14f, hw * 0.78f, hw * 0.68f, hw * 0.52f, 0.035f),
                CanopyStation(hl * 0.58f,  0.74f, 0.79f, 0.81f, hw * 0.76f, hw * 0.70f, hw * 0.60f, 0.02f)
            )
        )
        body.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.26f, 1.13f, 1.16f, 1.18f, hw * 0.54f, hw * 0.50f, hw * 0.42f, 0.03f),
                CanopyStation(-hl * 0.06f, 1.13f, 1.16f, 1.18f, hw * 0.54f, hw * 0.50f, hw * 0.42f, 0.03f)
            )
        )

        // Sculpted aero channels, wing mirrors, carbon splitter, side ground-effect blades & diffuser
        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(hl * 0.58f, 0.71f, side * hw * 0.38f, 0.48f, 0.035f, 0.16f)
            trim.addBox(hl * 0.10f, 0.48f, side * hw * 0.94f, 1.10f, 0.20f, 0.09f)
            trim.addBox(hl * 0.34f, 0.84f, side * hw * 0.96f, 0.14f, 0.045f, 0.16f)
            body.addBox(hl * 0.32f, 0.87f, side * hw * 1.03f, 0.20f, 0.08f, 0.15f)
            trim.addBox(0f, gy - 0.01f, side * hw * 0.97f, len * 0.62f, 0.06f, 0.12f)
        }
        trim.addBox(hl * 0.96f, gy - 0.01f, 0f, 0.30f, 0.055f, wid * 0.94f)
        trim.addBox(-hl + 0.05f, gy + 0.08f, 0f, 0.26f, 0.24f, wid * 0.86f)
        for (fz in floatArrayOf(-0.56f, -0.36f, -0.16f, 0.16f, 0.36f, 0.56f)) {
            trim.addBox(-hl - 0.04f, gy + 0.05f, fz, 0.15f, 0.18f, 0.035f)
        }

        // Deployed active carbon airfoil aero wing
        val wx = -hl + 0.16f
        trim.addBox(wx, 0.96f, -0.46f, 0.14f, 0.20f, 0.045f)
        trim.addBox(wx, 0.96f, 0.46f, 0.14f, 0.20f, 0.045f)
        trim.addAirfoilWing(wx - 0.03f, 1.07f, wid * 0.86f, chordX = 0.26f, thickness = 0.035f, pitchUp = 0.05f)

        // SpaceX Propulsion Bay: Twin true CYLINDRICAL COPV tanks + manifold + twin round de Laval rocket bells!
        trim.addBox(-hl * 0.62f, 0.83f, 0f, 0.92f, 0.08f, 0.92f)
        chrome.addCylinderZ(-hl * 0.80f, 0.95f, 0f, radius = 0.042f, widthZ = 0.70f, segments = 12)
        for (side in floatArrayOf(-1f, 1f)) {
            val tz = side * 0.30f
            // Genuine smooth cylindrical COPV high-pressure vessel with hemispherical domed ends
            chrome.addTaperedCylinderX(-hl * 0.78f, -hl * 0.42f, 0.95f, tz, 0.115f, 0.115f, segments = 16)
            chrome.addTaperedCylinderX(-hl * 0.86f, -hl * 0.78f, 0.95f, tz, 0.065f, 0.115f, segments = 14)
            chrome.addTaperedCylinderX(-hl * 0.42f, -hl * 0.35f, 0.95f, tz, 0.115f, 0.065f, segments = 14)
            // Carbon mounting straps + cryo pressure ring glow
            trim.addTaperedCylinderX(-hl * 0.72f, -hl * 0.66f, 0.95f, tz, 0.128f, 0.128f, segments = 14, capStart = false, capEnd = false)
            trim.addTaperedCylinderX(-hl * 0.54f, -hl * 0.48f, 0.95f, tz, 0.128f, 0.128f, segments = 14, capStart = false, capEnd = false)
            accentNeon.addTaperedCylinderX(-hl * 0.62f, -hl * 0.58f, 0.95f, tz, 0.122f, 0.122f, segments = 14, capStart = false, capEnd = false)

            // Twin round flared SpaceX de Laval Supersonic Cold-Gas Rocket Bells
            trim.addTaperedCylinderX(-hl - 0.14f, -hl + 0.06f, 0.50f, tz, 0.125f, 0.085f, segments = 16)
            chrome.addTaperedCylinderX(-hl - 0.15f, -hl - 0.06f, 0.50f, tz, 0.112f, 0.092f, segments = 16)
            accentNeon.addTaperedCylinderX(-hl - 0.16f, -hl - 0.09f, 0.50f, tz, 0.075f, 0.055f, segments = 12)

            // 4 Underside circular hover-vectoring thruster bells
            for (hx in floatArrayOf(hl * 0.52f, -hl * 0.52f)) {
                trim.addCylinderY(hx, gy - 0.09f, gy + 0.02f, side * 0.76f, rBot = 0.12f, rTop = 0.08f, segments = 12)
                chrome.addCylinderY(hx, gy - 0.11f, gy - 0.07f, side * 0.76f, rBot = 0.10f, rTop = 0.11f, segments = 12)
            }
        }

        // Razor LED Matrix Headlights & Continuous SpaceX Rear Laser Blade
        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addBox(hl * 0.93f, 0.52f, side * hw * 0.64f, 0.28f, 0.065f, 0.42f)
            headlights.addBox(hl * 0.97f, 0.34f, side * hw * 0.70f, 0.14f, 0.035f, 0.30f)
            taillights.addBox(-hl - 0.01f, 0.78f, side * hw * 0.64f, 0.08f, 0.075f, 0.48f)
            reverseLights.addBox(-hl - 0.01f, 0.68f, side * hw * 0.26f, 0.06f, 0.05f, 0.16f)
        }
        taillights.addBox(-hl - 0.01f, 0.78f, 0f, 0.07f, 0.05f, wid * 0.74f)
    }

    /**
     * 7. Hyperion X-∞ — Unlimited Experimental Aero-Plasma Hypercar Prototype!
     * Features needle-nose twin front splitter, smooth LMP widebody sculpted haunches,
     * fighter-jet teardrop bubble glass canopy, towering central dorsal aero shark-fin,
     * dual-boom swept airfoil rear hyper-wing, QUAD round plasma-ion rocket afterburners,
     * 4 underside grav-thrusters, and glowing violet-cyan plasma energy conduits!
     */
    private fun buildSmoothHyperionUnlimited(
        body: MeshBuilder, glass: MeshBuilder, trim: MeshBuilder, chrome: MeshBuilder,
        headlights: MeshBuilder, taillights: MeshBuilder, reverseLights: MeshBuilder, accentNeon: MeshBuilder,
        len: Float, wid: Float, frontX: Float, rearX: Float, wheelR: Float, trackZ: Float
    ) {
        val hl = len * 0.5f
        val hw = wid * 0.5f
        val gy = 0.18f

        // 9-station extreme LMP-1 / Fighter-Jet hypercar silhouette
        body.addSmoothBodyLoft(
            listOf(
                BodyStation(-hl,         gy + 0.18f, 0.54f, 0.78f, 0.80f, hw * 0.88f, hw * 0.96f, hw * 0.92f, hw * 0.78f, 0.02f),
                BodyStation(-hl * 0.78f, gy + 0.02f, 0.54f, 0.84f, 0.88f, hw * 1.02f, hw * 1.08f, hw * 1.04f, hw * 0.88f, 0.03f),
                BodyStation(-hl * 0.46f, gy,         0.50f, 0.80f, 0.82f, hw * 0.98f, hw * 1.04f, hw * 0.98f, hw * 0.84f, 0.025f),
                BodyStation(-hl * 0.08f, gy,         0.46f, 0.72f, 0.74f, hw * 0.84f, hw * 0.88f, hw * 0.86f, hw * 0.76f, 0.025f),
                BodyStation(hl * 0.36f,  gy,         0.48f, 0.76f, 0.78f, hw * 0.99f, hw * 1.05f, hw * 1.00f, hw * 0.82f, 0.035f),
                BodyStation(hl * 0.70f,  gy,         0.44f, 0.68f, 0.70f, hw * 0.98f, hw * 1.02f, hw * 0.94f, hw * 0.74f, 0.04f),
                BodyStation(hl * 0.88f,  gy + 0.01f, 0.36f, 0.52f, 0.53f, hw * 0.88f, hw * 0.90f, hw * 0.80f, hw * 0.60f, 0.03f),
                BodyStation(hl * 0.96f,  gy + 0.03f, 0.30f, 0.42f, 0.43f, hw * 0.76f, hw * 0.78f, hw * 0.66f, hw * 0.48f, 0.025f),
                BodyStation(hl,          gy + 0.06f, 0.24f, 0.34f, 0.35f, hw * 0.58f, hw * 0.60f, hw * 0.48f, hw * 0.34f, 0.02f)
            )
        )

        // Sculpted LMP widebody wheel arches
        addFourWheelArches(body, frontX, rearX, wheelR, trackZ + 0.04f, archThickness = 0.11f, depthZ = 0.16f)

        // Fighter-Jet Teardrop Bubble Glass Canopy!
        glass.addSmoothCanopyLoft(
            listOf(
                CanopyStation(-hl * 0.54f, 0.82f, 0.88f, 0.90f, hw * 0.58f, hw * 0.48f, hw * 0.34f, 0.02f),
                CanopyStation(-hl * 0.14f, 0.76f, 1.02f, 1.12f, hw * 0.68f, hw * 0.56f, hw * 0.38f, 0.04f),
                CanopyStation(hl * 0.26f,  0.74f, 1.00f, 1.10f, hw * 0.68f, hw * 0.56f, hw * 0.38f, 0.04f),
                CanopyStation(hl * 0.62f,  0.68f, 0.74f, 0.76f, hw * 0.62f, hw * 0.54f, hw * 0.42f, 0.02f)
            )
        )

        // Iconic Central LMP Dorsal Aero Shark-Fin Stabilizer + Glowing Plasma Spine Strip!
        trim.addSculptedLoft(
            -hl * 0.88f, 0.82f, 1.24f, 0.032f, 0.018f,
            -hl * 0.16f, 0.84f, 1.14f, 0.048f, 0.024f,
            capStart = true, capEnd = true
        )
        accentNeon.addBox(-hl * 0.52f, 1.21f, 0f, hl * 0.68f, 0.032f, 0.042f)

        // Aggressive ground-effect Venturi aero blades, twin front splitter dive-planes & plasma energy conduits
        trim.addBox(hl * 0.96f, gy - 0.01f, 0f, 0.42f, 0.05f, wid * 0.98f)
        accentNeon.addBox(hl * 1.03f, gy + 0.015f, 0f, 0.05f, 0.03f, wid * 0.88f)
        for (side in floatArrayOf(-1f, 1f)) {
            // Side Venturi tunnel intake blades & plasma strip
            trim.addBox(-hl * 0.08f, 0.44f, side * hw * 0.94f, 1.38f, 0.28f, 0.14f)
            trim.addBox(0f, gy - 0.01f, side * hw * 0.98f, len * 0.68f, 0.06f, 0.16f)
            accentNeon.addBox(-hl * 0.04f, gy + 0.045f, side * hw * 1.05f, len * 0.56f, 0.032f, 0.032f)
            // Front splitter carbon canards
            trim.addBox(hl * 0.88f, gy + 0.12f, side * hw * 0.92f, 0.36f, 0.04f, 0.16f)
            // Sleek blade aero mirrors
            body.addBox(hl * 0.34f, 0.84f, side * hw * 1.05f, 0.24f, 0.07f, 0.18f)
        }

        // Deep multi-channel Venturi rear diffuser
        trim.addBox(-hl + 0.06f, gy + 0.08f, 0f, 0.28f, 0.24f, wid * 0.92f)
        for (fz in floatArrayOf(-0.66f, -0.44f, -0.22f, 0f, 0.22f, 0.44f, 0.66f)) {
            trim.addBox(-hl - 0.05f, gy + 0.06f, fz, 0.18f, 0.20f, 0.035f)
        }

        // Dual-Element Swept Hyper-Wing + Sculpted Endplates with Plasma Accent Strips
        val wx = -hl + 0.22f
        for (side in floatArrayOf(-1f, 1f)) {
            trim.addBox(wx + 0.04f, 1.02f, side * 0.50f, 0.22f, 0.34f, 0.045f)
            body.addBox(wx - 0.04f, 1.18f, side * hw * 1.01f, 0.48f, 0.28f, 0.04f)
            accentNeon.addBox(wx - 0.04f, 1.24f, side * hw * 1.035f, 0.42f, 0.032f, 0.025f)
        }
        trim.addAirfoilWing(wx - 0.04f, 1.20f, wid * 1.02f, chordX = 0.40f, thickness = 0.045f, pitchUp = 0.08f)
        trim.addAirfoilWing(wx - 0.12f, 1.06f, wid * 0.90f, chordX = 0.24f, thickness = 0.030f, pitchUp = 0.05f)

        // QUAD Large Round Plasma-Ion Afterburner Rocket Nozzles + Exposed Quantum Core Conduit!
        for (tz in floatArrayOf(-0.56f, -0.22f, 0.22f, 0.56f)) {
            val ty = if (kotlin.math.abs(tz) > 0.35f) 0.48f else 0.56f
            trim.addTaperedCylinderX(-hl - 0.18f, -hl + 0.08f, ty, tz, 0.145f, 0.105f, segments = 16)
            chrome.addTaperedCylinderX(-hl - 0.19f, -hl - 0.08f, ty, tz, 0.132f, 0.112f, segments = 16)
            accentNeon.addTaperedCylinderX(-hl - 0.20f, -hl - 0.12f, ty, tz, 0.095f, 0.068f, segments = 14)
        }
        // Exposed central plasma reactor core cylinders behind the bubble canopy
        for (side in floatArrayOf(-1f, 1f)) {
            chrome.addTaperedCylinderX(-hl * 0.80f, -hl * 0.36f, 0.88f, side * 0.26f, 0.095f, 0.095f, segments = 14)
            accentNeon.addTaperedCylinderX(-hl * 0.76f, -hl * 0.40f, 0.88f, side * 0.26f, 0.102f, 0.102f, segments = 12, capStart = false, capEnd = false)
            // 4 Underside Grav-Ion Hover Thruster Bells
            for (hx in floatArrayOf(hl * 0.54f, -hl * 0.54f)) {
                trim.addCylinderY(hx, gy - 0.09f, gy + 0.02f, side * 0.78f, rBot = 0.14f, rTop = 0.09f, segments = 12)
                accentNeon.addCylinderY(hx, gy - 0.11f, gy - 0.07f, side * 0.78f, rBot = 0.10f, rTop = 0.11f, segments = 12)
            }
        }

        // Sharp Cyber-Fang LED Headlights & Wraparound Afterburner Taillights
        for (side in floatArrayOf(-1f, 1f)) {
            headlights.addBox(hl * 0.88f, 0.46f, side * hw * 0.64f, 0.38f, 0.055f, 0.32f)
            headlights.addBox(hl * 0.96f, 0.34f, side * hw * 0.54f, 0.22f, 0.035f, 0.26f)
            taillights.addBox(-hl - 0.01f, 0.76f, side * hw * 0.68f, 0.08f, 0.075f, 0.46f)
            reverseLights.addBox(-hl - 0.01f, 0.68f, side * hw * 0.30f, 0.06f, 0.045f, 0.14f)
        }
        taillights.addBox(-hl - 0.01f, 0.76f, 0f, 0.07f, 0.045f, wid * 0.84f)
    }
}
