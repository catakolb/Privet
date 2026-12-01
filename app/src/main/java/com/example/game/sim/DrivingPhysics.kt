package com.example.game.sim

import com.example.data.CarSpec
import com.example.data.DrivetrainType
import com.example.data.EngineSoundProfile
import com.example.game.world.CityWorld
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class DrivingInputs(
    val throttle: Float = 0f,       // 0..1
    val brake: Float = 0f,          // 0..1
    val steer: Float = 0f,          // -1 (left) .. +1 (right)
    val stickY: Float = 0f,         // -1 (backward/down) .. +1 (forward/up)
    val stickSpin: Float = 0f,      // circular stick rotation velocity (rad/s)
    val handbrake: Boolean = false,
    val nitro: Boolean = false,
    val flyThruster: Boolean = false
)

data class SkidMark(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    var alpha: Float
)

data class Particle(
    var x: Float,
    var y: Float,
    var alt: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var radius: Float,
    var life: Float,
    var maxLife: Float,
    var rotDeg: Float,
    var rotVel: Float,
    val kind: ParticleKind
)

enum class ParticleKind {
    TIRE_SMOKE,
    NITRO_FLAME,
    SPARK,
    COLD_GAS,
    PLASMA_GAS,
    RAIN_SPRAY
}

/**
 * High-realism 3D vehicle dynamics & aerospace propulsion engine:
 * - Distinct per-car drivetrain physics (RWD power-oversteer, AWD launch bite, Quad-EV torque vectoring)
 * - Realistic torque curves, gear shifts with ICE exhaust backfire, aerodynamic drag & per-car top speed limits
 * - Dynamic suspension weight transfer (nose dive, rear squat, SUV body roll vs stiff track chassis) & aero downforce
 * - Tesla Roadster SpaceX: 408 km/h realistic road limit, breaks speed & altitude limits on SpaceX rocket thrust
 * - Hyperion X-∞: unlimited speed/altitude, infinite flight & nitro, 0–1000 km/h in ~2 seconds
 * - True 3D vector-thrust flight with weighty gravity & rotating volumetric billowing smoke contrails
 */
class DrivingPhysics {
    var x: Float = 0f
    var y: Float = CityWorld.LANE_INNER_OFFSET
    var altitudeMeters: Float = 0f        // unlimited 3D height above ground
    var verticalVelMs: Float = 0f
    var heading: Float = 0f               // radians, 0 = East (+X)
    var vx: Float = 0f
    var vy: Float = 0f
    var angularVel: Float = 0f
    var steerVisualAngle: Float = 0f      // front wheel angle for renderer
    var wheelSpinRad: Float = 0f          // cumulative 3D wheel rotation
    var bodyPitchRad: Float = 0f          // nose up (+) / nose down (-) around local Z
    var bodyRollRad: Float = 0f           // bank right (+) / bank left (-) around local X
    private var airPitchVel: Float = 0f
    private var airRollVel: Float = 0f

    var speedMs: Float = 0f
    var forwardSpeedMs: Float = 0f
    var lateralSpeedMs: Float = 0f
    var speedKmh: Float = 0f
    var rpm: Float = 900f
    var rpmFraction: Float = 0.08f
    var gear: Int = 1                     // -1 = R, 0 = N, 1..6
    private var prevGear: Int = 1
    var nitroCharge: Float = 1f           // 0..1
    var isNitroActive: Boolean = false
    var isBraking: Boolean = false
    var isReversing: Boolean = false

    // Realistic visual feedback telemetry
    var brakeHeat: Float = 0f             // 0..1 glowing hot brake discs under hard braking
    var backfireFlashSec: Float = 0f      // > 0 triggers ICE exhaust pop flame on upshift/lift-off
    private var prevThrottle: Float = 0f
    private var smoothedSteerInput: Float = 0f
    private var longitudinalAccelG: Float = 0f
    private var lateralAccelG: Float = 0f

    // SpaceX COPV Cold-Gas Thrusters / Hyperion Infinite Plasma Core
    var thrusterGas: Float = 1f           // 0..1 pressure remaining
    var isFlightThrusterActive: Boolean = false
    var isThrusterRecharging: Boolean = false
    private var thrusterCooldownLocked: Boolean = false

    // Drift telemetry
    var slipRatio: Float = 0f             // 0..1 tire screech / smoke intensity
    var isDrifting: Boolean = false
    var currentDriftPoints: Float = 0f
    var driftMultiplier: Float = 1f
    private var driftEndGraceSec: Float = 0f
    var completedDriftScore: Int = 0

    // Camera shake & collision feedback
    var impactIntensity: Float = 0f
    var distanceTraveledMeters: Float = 0f

    // Visual effects pools
    val skidMarks = ArrayDeque<SkidMark>(260)
    val particles = ArrayList<Particle>(520)

    private var prevRearLeftX = Float.NaN
    private var prevRearLeftY = Float.NaN
    private var prevRearRightX = Float.NaN
    private var prevRearRightY = Float.NaN
    private var particleAccum = 0f
    private var particleJitterCounter = 0

    fun resetAt(nx: Float, ny: Float, newHeading: Float = 0f) {
        x = nx
        y = ny
        altitudeMeters = 0f
        verticalVelMs = 0f
        heading = newHeading
        vx = 0f
        vy = 0f
        angularVel = 0f
        speedMs = 0f
        forwardSpeedMs = 0f
        lateralSpeedMs = 0f
        speedKmh = 0f
        rpm = 900f
        gear = 0
        prevGear = 0
        bodyPitchRad = 0f
        bodyRollRad = 0f
        airPitchVel = 0f
        airRollVel = 0f
        brakeHeat = 0f
        backfireFlashSec = 0f
        smoothedSteerInput = 0f
        longitudinalAccelG = 0f
        lateralAccelG = 0f
        thrusterGas = 1f
        nitroCharge = 1f
        isFlightThrusterActive = false
        isThrusterRecharging = false
        thrusterCooldownLocked = false
        currentDriftPoints = 0f
        driftMultiplier = 1f
        isDrifting = false
        prevRearLeftX = Float.NaN
        skidMarks.clear()
        particles.clear()
    }

    fun step(
        dt: Float,
        inputs: DrivingInputs,
        car: CarSpec,
        world: CityWorld,
        isRainy: Boolean
    ) {
        impactIntensity = 0f
        completedDriftScore = 0
        if (backfireFlashSec > 0f) backfireFlashSec = max(0f, backfireFlashSec - dt)

        val cosH = cos(heading)
        val sinH = sin(heading)
        val cosP = cos(bodyPitchRad)
        val sinP = sin(bodyPitchRad)
        val cosR = cos(bodyRollRad)
        val sinR = sin(bodyRollRad)

        // Exact 3D car orientation unit vectors matching OpenGL matrix order:
        // R_y(-heading) * R_z(bodyPitchRad) * R_x(bodyRollRad)
        val fwdX = cosP * cosH
        val fwdAlt = sinP
        val fwdY = cosP * sinH

        val upX = -sinP * cosR * cosH - sinR * sinH
        val upAlt = cosP * cosR
        val upY = -sinP * cosR * sinH + sinR * cosH

        val rightX = sinP * sinR * cosH - cosR * sinH
        val rightAlt = -cosP * sinR
        val rightY = sinP * sinR * sinH + cosR * cosH

        val isAirborne = altitudeMeters > 0.42f
        val inPark = !isAirborne && world.isInParkGrass(x, y)
        val rainGripMult = if (isRainy && !isAirborne) {
            if (car.drivetrain == DrivetrainType.AWD || car.drivetrain == DrivetrainType.EV_QUAD) 0.84f else 0.72f
        } else 1.0f
        val surfaceGripMult = (if (inPark) (0.62f + car.offroadRetention * 0.28f) else 1.0f) * rainGripMult

        // 1. Flight Propulsion (SpaceX COPV Thrusters on Tesla Roadster, Infinite Plasma Core on Hyperion X-∞)
        if (car.hasFlightThrusters) {
            val wantsFly = if (car.isUnlimited) {
                thrusterGas = 1f
                isThrusterRecharging = false
                thrusterCooldownLocked = false
                inputs.flyThruster
            } else {
                inputs.flyThruster && !thrusterCooldownLocked && thrusterGas > 0.01f
            }
            isFlightThrusterActive = wantsFly

            if (wantsFly) {
                if (!car.isUnlimited) {
                    thrusterGas = max(0f, thrusterGas - dt * 0.112f)
                    isThrusterRecharging = false
                    if (thrusterGas <= 0.01f) thrusterCooldownLocked = true
                }

                // True 3D vector thrust strictly along car orientation!
                val bellyThrustAccel = if (car.isUnlimited) 68.0f else 46.5f
                vx += upX * bellyThrustAccel * dt
                vy += upY * bellyThrustAccel * dt
                verticalVelMs += upAlt * bellyThrustAccel * dt

                // Rear rocket nozzles (Hyperion blasts 0-1000 in ~2s even in flight; Tesla breaks its 408 km/h ground limit!)
                val rearThrustAccel = if (car.isUnlimited) {
                    when {
                        inputs.brake > 0.2f -> -58.0f * inputs.brake
                        inputs.throttle > 0.1f -> 142.0f * inputs.throttle
                        else -> 14.0f
                    }
                } else {
                    when {
                        inputs.brake > 0.2f -> -20.0f * inputs.brake
                        inputs.throttle > 0.1f -> 44.0f * inputs.throttle
                        else -> 8.5f
                    }
                }
                vx += fwdX * rearThrustAccel * dt
                vy += fwdY * rearThrustAccel * dt
                verticalVelMs += fwdAlt * rearThrustAccel * dt
            } else if (!car.isUnlimited) {
                val rechargeRate = if (!isAirborne) 0.34f else 0.17f
                if (thrusterGas < 1f) {
                    thrusterGas = min(1f, thrusterGas + dt * rechargeRate)
                    isThrusterRecharging = true
                } else {
                    isThrusterRecharging = false
                }
                if (thrusterCooldownLocked && thrusterGas >= 0.12f) {
                    thrusterCooldownLocked = false
                }
            }
        } else {
            isFlightThrusterActive = false
            isThrusterRecharging = false
            thrusterGas = 1f
            thrusterCooldownLocked = false
        }

        // 2. Nitro System (Infinite on Hyperion X-∞, rechargeable N2O bottle on all other cars)
        if (car.isUnlimited) {
            nitroCharge = 1f
            isNitroActive = inputs.nitro && (inputs.throttle > 0.05f || isAirborne || speedMs > 2f)
        } else {
            isNitroActive = inputs.nitro && nitroCharge > 0.04f && (inputs.throttle > 0.05f || isAirborne || speedMs > 3f)
            if (isNitroActive) {
                nitroCharge = max(0f, nitroCharge - dt * 0.28f)
            } else {
                val driftBonus = if (isDrifting) 0.24f else 0.095f
                nitroCharge = min(1f, nitroCharge + dt * driftBonus)
            }
        }

        if (isNitroActive && isAirborne) {
            val airNitroAccel = if (car.isUnlimited) 95.0f else car.acceleration * 1.45f
            vx += fwdX * airNitroAccel * dt
            vy += fwdY * airNitroAccel * dt
            verticalVelMs += fwdAlt * airNitroAccel * dt
        }

        // Smooth realistic steering rack response (heavier SUV turns slower, crisp sports rack turns faster)
        val rackResponse = (11.5f + car.suspensionStiffness * 4.5f).coerceIn(10f, 20f)
        smoothedSteerInput += (inputs.steer - smoothedSteerInput) * min(1f, dt * rackResponse)
        val targetWheelAngle = smoothedSteerInput * 0.56f
        steerVisualAngle += (targetWheelAngle - steerVisualAngle) * min(1f, dt * 16f)

        isBraking = false
        isReversing = false
        val preStepFwd = vx * cosH + vy * sinH
        val preStepLat = -vx * sinH + vy * cosH

        if (!isAirborne) {
            // ================= REALISTIC PER-CAR GROUND VEHICLE DYNAMICS =================
            var vFwd = preStepFwd
            var vLat = preStepLat
            val absFwd = abs(vFwd)

            val offroadMult = if (inPark) car.offroadRetention else 1.0f
            val baseMaxMs = car.maxSpeedKmh / 3.6f
            // Normal cars & Tesla on tires have realistic top speed limits (+14% temporary Nitro overboost).
            // Tesla SpaceX firing flight thrusters OR Hyperion X-∞ break past all speed limits!
            val limitBypassed = car.isUnlimited || (car.canBreakLimitInFlight && isFlightThrusterActive)
            val effectiveMaxMs = if (isNitroActive) baseMaxMs * 1.14f else baseMaxMs

            // Realistic engine torque curve per engine architecture!
            val torqueCurve = computeEngineTorqueCurve(car, rpmFraction, vFwd, baseMaxMs)

            if (inputs.throttle > 0.02f) {
                if (vFwd < -1.2f) {
                    vFwd += car.brakeDecel * dt
                    isBraking = true
                } else if (car.isUnlimited) {
                    // Hyperion X-∞: blistering 0 -> 1000 km/h in ~2.0 seconds (140 m/s^2), faster with infinite nitro!
                    val hyperAccel = car.acceleration * (if (isNitroActive) 1.52f else 1.0f)
                    vFwd += inputs.throttle * hyperAccel * dt
                } else {
                    val nitroMult = if (isNitroActive) 1.48f else 1.0f
                    val speedRatio = (vFwd / effectiveMaxMs).coerceAtLeast(0f)
                    // Realistic top-end tapering as engine approaches redline / aerodynamic limit
                    val topEndTaper = if (limitBypassed) {
                        1.0f
                    } else {
                        when {
                            speedRatio < 0.72f -> 1.0f - speedRatio * 0.24f
                            speedRatio < 1.0f -> ((1.0f - speedRatio) / 0.28f).coerceIn(0f, 1f) * 0.82f
                            else -> 0f
                        }
                    }
                    // Traction-limited launch on wet roads / grass (RWD spins wheels more than AWD/EV!)
                    val launchTraction = if (absFwd < 18f) {
                        when (car.drivetrain) {
                            DrivetrainType.RWD -> (0.82f + 0.18f * surfaceGripMult)
                            DrivetrainType.AWD -> (0.94f + 0.06f * surfaceGripMult)
                            DrivetrainType.EV_QUAD -> 1.0f
                        }
                    } else 1.0f

                    val driveAccel = inputs.throttle * car.acceleration * torqueCurve * nitroMult * topEndTaper * offroadMult * launchTraction
                    vFwd += driveAccel * dt
                }
            }

            // Realistic progressive braking & reverse
            if (inputs.brake > 0.02f) {
                if (vFwd > 1.0f) {
                    // Aerodynamic downforce improves high-speed braking!
                    val aeroBrakeBonus = 1f + (car.downforceCoef * (vFwd / 70f).coerceAtMost(1.8f) * 0.35f)
                    vFwd = max(0f, vFwd - inputs.brake * car.brakeDecel * surfaceGripMult * aeroBrakeBonus * dt)
                    isBraking = true
                } else {
                    val revCap = if (car.isUnlimited) 45f else 22f
                    if (vFwd > -revCap) {
                        vFwd = max(-revCap, vFwd - inputs.brake * car.acceleration.coerceAtMost(18f) * 0.55f * dt)
                    }
                    isReversing = true
                }
            }

            // Handbrake rear lockup
            if (inputs.handbrake) {
                isBraking = true
                val hbDrag = (12.5f * surfaceGripMult) * dt
                if (vFwd > 0f) vFwd = max(0f, vFwd - hbDrag)
                else if (vFwd < 0f) vFwd = min(0f, vFwd + hbDrag)
            }

            // Realistic aerodynamic drag (Cd * v^2) & rolling resistance + soft speed-limiter pullback on ground
            if (!limitBypassed) {
                val rollingRes = if (inPark) 3.2f else 0.62f
                val aeroDrag = car.dragCoef * 0.0022f * vFwd * abs(vFwd)
                if (inputs.throttle < 0.05f && abs(vFwd) > 0.05f) {
                    val engineBraking = if (car.soundProfile == EngineSoundProfile.ELECTRIC_WHINE) 1.65f else 1.15f
                    val totalDecel = (rollingRes + engineBraking + abs(aeroDrag)) * dt
                    vFwd = if (vFwd > 0f) max(0f, vFwd - totalDecel) else min(0f, vFwd + totalDecel)
                } else if (vFwd > effectiveMaxMs) {
                    // Smooth aerodynamic overspeed decay (e.g., landing from Tesla rocket flight or letting off Nitro)
                    val overDecel = (3.8f + (vFwd - effectiveMaxMs) * 0.38f) * dt
                    vFwd = max(effectiveMaxMs, vFwd - overDecel)
                } else if (abs(vFwd) <= 0.05f && inputs.throttle < 0.02f && inputs.brake < 0.02f) {
                    vFwd = 0f
                }
            } else {
                // Hyperion X-∞ / active Tesla rocket: crisp gentle coasting only when off throttle
                if (inputs.throttle < 0.02f && !isFlightThrusterActive && abs(vFwd) > 0.05f) {
                    val coastDrag = (0.55f + abs(vFwd) * 0.004f) * dt
                    vFwd = if (vFwd > 0f) max(0f, vFwd - coastDrag) else min(0f, vFwd + coastDrag)
                }
            }

            // Longitudinal weight transfer: braking loads front tires (sharper turn-in!), hard throttle loads rear
            val instantLongAccel = (vFwd - preStepFwd) / dt
            longitudinalAccelG += (instantLongAccel / 9.81f - longitudinalAccelG) * min(1f, dt * 8f)
            val frontLoadFactor = (1.0f - (longitudinalAccelG * 0.14f / car.suspensionStiffness)).coerceIn(0.76f, 1.24f)

            // Realistic speed-sensitive Ackermann steering + high-speed stability
            val speedForSteer = abs(vFwd)
            val steerCurve = when {
                speedForSteer < 0.25f -> 0f
                speedForSteer < 8.0f -> speedForSteer / 8.0f
                else -> (1f / (1f + (speedForSteer - 8.0f) * (if (car.isUnlimited) 0.0095f else 0.0175f))).coerceAtLeast(0.18f)
            }
            val reverseDir = if (vFwd >= -0.2f) 1f else -1f

            // Drivetrain character: RWD kicks tail out under full throttle while cornering!
            val rwdPowerOversteer = if (car.drivetrain == DrivetrainType.RWD && inputs.throttle > 0.65f && speedForSteer in 10f..68f && abs(smoothedSteerInput) > 0.25f) {
                car.oversteerBias * 0.28f * inputs.throttle
            } else 0f

            val driftTurnBoost = if (inputs.handbrake && speedForSteer > 8f) 1.34f else (1.0f + rwdPowerOversteer)
            // Realistic subtle self-aligning countersteer assist when sliding
            val selfAlignYaw = if (abs(vLat) > 3.5f && !inputs.handbrake) {
                (-vLat * 0.032f).coerceIn(-0.45f, 0.45f)
            } else 0f

            val targetAngVel = (smoothedSteerInput * car.turnRate * steerCurve * frontLoadFactor * driftTurnBoost * reverseDir) + selfAlignYaw
            val yawInertia = (8.5f + car.suspensionStiffness * 3.8f - (car.massKg - 1300f) * 0.0022f).coerceIn(6.0f, 15.5f)
            angularVel += (targetAngVel - angularVel) * min(1f, dt * yawInertia)
            heading = normalizeAngle(heading + angularVel * dt)

            val newCos = cos(heading)
            val newSin = sin(heading)
            val preWorldVx = vFwd * cosH - vLat * sinH
            val preWorldVy = vFwd * sinH + vLat * cosH
            vFwd = preWorldVx * newCos + preWorldVy * newSin
            vLat = -preWorldVx * newSin + preWorldVy * newCos

            // Tire lateral grip with aerodynamic downforce & progressive breakaway into drift!
            val aeroDownforceGrip = 1.0f + car.downforceCoef * ((vFwd / 58f).coerceIn(0f, 2.2f)).let { it * it } * 0.35f
            val throttleBreakaway = if (car.drivetrain == DrivetrainType.RWD && inputs.throttle > 0.72f && abs(smoothedSteerInput) > 0.40f && speedForSteer > 14f) {
                1.0f - car.oversteerBias * 0.48f
            } else 1.0f

            val baseLatGrip = if (inputs.handbrake) car.driftGrip else car.gripLateral * aeroDownforceGrip * throttleBreakaway
            val lateralGrip = baseLatGrip * surfaceGripMult
            val slideBreakaway = if (abs(vLat) > 6.2f) 0.70f else 1.0f
            val damping = (lateralGrip * slideBreakaway * dt).coerceIn(0f, 0.96f)
            vLat *= (1f - damping)
            if (abs(vLat) < 0.04f) vLat = 0f

            val instantLatAccel = (vLat - preStepLat) / dt + angularVel * vFwd
            lateralAccelG += (instantLatAccel / 9.81f - lateralAccelG) * min(1f, dt * 8f)

            vx = vFwd * newCos - vLat * newSin
            vy = vFwd * newSin + vLat * newCos
        } else {
            // ================= TRUE 3D AIRBORNE BALLISTIC & ROCKET PHYSICS =================
            val airDragFactor = (1f - (if (car.isUnlimited) 0.06f else 0.14f) * dt).coerceIn(0.90f, 1f)
            vx *= airDragFactor
            vy *= airDragFactor

            val bankYaw = sin(bodyRollRad) * 0.85f
            val circleSpin = (inputs.stickSpin * 0.95f).coerceIn(-2.2f, 2.2f)
            val targetAirYaw = bankYaw + circleSpin
            angularVel += (targetAirYaw - angularVel) * min(1f, dt * 5.0f)
            heading = normalizeAngle(heading + angularVel * dt)

            if (inputs.brake > 0.2f) isBraking = true
            longitudinalAccelG *= (1f - min(1f, dt * 4f))
            lateralAccelG *= (1f - min(1f, dt * 4f))
        }

        // Glowing hot brake rotors under heavy high-speed braking!
        if (isBraking && speedKmh > 60f) {
            brakeHeat = min(1f, brakeHeat + dt * 0.95f)
        } else {
            brakeHeat = max(0f, brakeHeat - dt * 0.28f)
        }

        // Integrate horizontal 3D position
        val prevX = x
        val prevY = y
        val prevAlt = altitudeMeters
        x += vx * dt
        y += vy * dt

        // Resolve 3D building collisions & rooftop landing support
        val carRadius = car.widthMeters * 0.56f
        val hit = world.resolveBuildingCollision(x, y, carRadius, altitudeMeters)
        if (hit.hit) {
            x = hit.resolvedX
            y = hit.resolvedY
            val vn = vx * hit.normalX + vy * hit.normalY
            if (vn < 0f) {
                val impactSpeed = -vn
                vx -= (1.28f * vn) * hit.normalX
                vy -= (1.28f * vn) * hit.normalY
                vx *= 0.82f
                vy *= 0.82f
                if (impactSpeed > 4.5f) {
                    impactIntensity = (impactSpeed / 30f).coerceIn(0.2f, 1f)
                    spawnCollisionSparks(x - hit.normalX * carRadius, y - hit.normalY * carRadius, hit.normalX, hit.normalY, impactSpeed)
                    if (impactSpeed > 12f) {
                        currentDriftPoints = 0f
                        driftMultiplier = 1f
                        isDrifting = false
                    }
                }
            }
        }

        // Check 3D Stunt Launch Ramps
        val ramp = world.sampleRampAt(x, y)
        var floorH = hit.floorHeight
        if (ramp.onRamp && ramp.rampHeight > floorH && altitudeMeters <= ramp.rampHeight + 1.1f) {
            floorH = ramp.rampHeight
            val rampFwdSpeed = vx * ramp.dirX + vy * ramp.dirY
            if (rampFwdSpeed > 3.5f) {
                val launchVy = rampFwdSpeed * ramp.slopeRatio * 1.18f
                if (launchVy > verticalVelMs) {
                    verticalVelMs = launchVy
                }
            }
        }

        // Integrate 3D altitude with weighty realistic gravity & unlimited sky height!
        val realisticGravity = 23.5f
        if (altitudeMeters > floorH || verticalVelMs > 0f || isFlightThrusterActive) {
            verticalVelMs -= realisticGravity * dt
            altitudeMeters += verticalVelMs * dt
            if (altitudeMeters <= floorH) {
                if (verticalVelMs < -9.5f) {
                    impactIntensity = max(impactIntensity, ((-verticalVelMs - 8f) / 22f).coerceIn(0.18f, 0.85f))
                    spawnCollisionSparks(x, y, 0f, 1f, -verticalVelMs)
                }
                altitudeMeters = floorH
                if (verticalVelMs < 0f) verticalVelMs = 0f
            }
        } else {
            altitudeMeters = floorH
            verticalVelMs = 0f
        }

        // 3D Odometer
        val dxStep = x - prevX
        val dyStep = y - prevY
        val dAltStep = altitudeMeters - prevAlt
        distanceTraveledMeters += sqrt(dxStep * dxStep + dyStep * dyStep + dAltStep * dAltStep)

        // 3D Telemetry
        val finalCos = cos(heading)
        val finalSin = sin(heading)
        forwardSpeedMs = vx * finalCos + vy * finalSin
        lateralSpeedMs = -vx * finalSin + vy * finalCos
        speedMs = sqrt(vx * vx + vy * vy + verticalVelMs * verticalVelMs)
        speedKmh = speedMs * 3.6f

        // 3D wheel rolling spin
        if (altitudeMeters <= floorH + 0.15f) {
            wheelSpinRad = (wheelSpinRad + (forwardSpeedMs / 0.38f) * dt) % (2.0 * PI).toFloat()
        } else {
            wheelSpinRad = (wheelSpinRad + (forwardSpeedMs / 1.1f) * dt) % (2.0 * PI).toFloat()
        }

        // 3D Attitude / Per-Car Realistic Suspension Pitch & Roll
        val airborneAttitude = altitudeMeters > floorH + 0.45f
        if (airborneAttitude) {
            if (inputs.handbrake) {
                airRollVel *= (1f - min(1f, dt * 8f))
                airPitchVel *= (1f - min(1f, dt * 8f))
                bodyRollRad = normalizeAngle(bodyRollRad + shortestAngleDelta(bodyRollRad, 0f) * min(1f, dt * 5.5f))
                bodyPitchRad = normalizeAngle(bodyPitchRad + shortestAngleDelta(bodyPitchRad, 0f) * min(1f, dt * 5.5f))
            } else {
                if (abs(inputs.steer) > 0.08f) {
                    val targetRollRate = inputs.steer * 2.45f
                    airRollVel += (targetRollRate - airRollVel) * min(1f, dt * 6.5f)
                } else {
                    airRollVel *= (1f - min(1f, dt * 7.5f))
                    if (abs(bodyRollRad) < 0.18f && abs(airRollVel) < 0.15f) {
                        bodyRollRad = normalizeAngle(bodyRollRad + shortestAngleDelta(bodyRollRad, 0f) * min(1f, dt * 2.2f))
                    }
                }
                bodyRollRad = normalizeAngle(bodyRollRad + airRollVel * dt)

                if (abs(inputs.stickY) > 0.08f) {
                    val targetPitchRate = -inputs.stickY * 2.25f
                    airPitchVel += (targetPitchRate - airPitchVel) * min(1f, dt * 6.5f)
                } else {
                    airPitchVel *= (1f - min(1f, dt * 7.5f))
                    if (abs(bodyPitchRad) < 0.18f && abs(airPitchVel) < 0.15f) {
                        bodyPitchRad = normalizeAngle(bodyPitchRad + shortestAngleDelta(bodyPitchRad, 0f) * min(1f, dt * 2.2f))
                    }
                }
                bodyPitchRad = normalizeAngle(bodyPitchRad + airPitchVel * dt)
            }
        } else {
            airPitchVel = 0f
            airRollVel = 0f
            val rampPitch = if (ramp.onRamp) {
                val align = finalCos * ramp.dirX + finalSin * ramp.dirY
                atan2(ramp.slopeRatio * align, 1f).coerceIn(-0.32f, 0.35f)
            } else 0f

            // Realistic per-car suspension squat, brake dive & cornering body roll!
            val compliance = 1.0f / car.suspensionStiffness
            val accelSquat = (longitudinalAccelG * 0.022f * compliance).coerceIn(-0.075f, 0.065f)
            val cornerRoll = (-lateralAccelG * 0.036f * compliance).coerceIn(-0.145f, 0.145f)
            val targetPitch = rampPitch + accelSquat
            val suspDamp = (7.5f + car.suspensionStiffness * 3.0f).coerceIn(7f, 14f)

            bodyPitchRad = normalizeAngle(bodyPitchRad + shortestAngleDelta(bodyPitchRad, targetPitch) * min(1f, dt * suspDamp))
            bodyRollRad = normalizeAngle(bodyRollRad + shortestAngleDelta(bodyRollRad, cornerRoll) * min(1f, dt * suspDamp))
        }

        // Lift-off exhaust crackle for combustion sports cars!
        if (car.soundProfile != EngineSoundProfile.ELECTRIC_WHINE && prevThrottle > 0.7f && inputs.throttle < 0.15f && rpmFraction > 0.65f) {
            backfireFlashSec = 0.14f
        }
        prevThrottle = inputs.throttle

        updateGearboxAndRpm(car, inputs.throttle, dt)
        updateDriftAndEffects(
            dt = dt,
            car = car,
            cosH = finalCos,
            sinH = finalSin,
            fwdX = fwdX, fwdAlt = fwdAlt, fwdY = fwdY,
            upX = upX, upAlt = upAlt, upY = upY,
            rightX = rightX, rightAlt = rightAlt, rightY = rightY,
            inPark = inPark,
            isRainy = isRainy,
            handbrake = inputs.handbrake,
            airborne = altitudeMeters > floorH + 0.25f
        )
    }

    private fun computeEngineTorqueCurve(car: CarSpec, rpmFrac: Float, vFwd: Float, maxMs: Float): Float {
        return when (car.soundProfile) {
            EngineSoundProfile.ELECTRIC_WHINE -> 1.05f // Instant flat EV torque from 0 RPM!
            EngineSoundProfile.TURBO_I6 -> {
                // Turbo spools strongly in mid-range (0.32 .. 0.85 RPM)
                0.78f + sin((rpmFrac.coerceIn(0.05f, 1f)) * PI.toFloat()) * 0.36f
            }
            EngineSoundProfile.V10_EXOTIC -> {
                // High-revving naturally aspirated V10 screams at upper RPMs
                0.72f + rpmFrac * 0.42f
            }
            EngineSoundProfile.V8_MUSCLE, EngineSoundProfile.HEAVY_V8 -> {
                // Meaty low-to-mid grunt, tapers gently near redline
                1.08f - (rpmFrac * rpmFrac) * 0.24f
            }
        } * (if (vFwd < maxMs * 0.18f) 1.08f else 1.0f)
    }

    fun applyTrafficBump(nx: Float, ny: Float, relSpeed: Float) {
        vx += nx * relSpeed * 0.45f
        vy += ny * relSpeed * 0.45f
        if (relSpeed > 4f) {
            impactIntensity = max(impactIntensity, (relSpeed / 26f).coerceIn(0.18f, 0.9f))
            spawnCollisionSparks(x - nx * 1.1f, y - ny * 1.1f, nx, ny, relSpeed)
        }
    }

    private fun updateGearboxAndRpm(car: CarSpec, throttle: Float, dt: Float) {
        val kmh = speedKmh
        val maxKmh = if (car.isUnlimited) 1000f else car.maxSpeedKmh
        val targetGear = when {
            forwardSpeedMs < -0.6f && altitudeMeters < 0.4f -> -1
            kmh < 1.5f && throttle < 0.05f -> 0
            kmh < maxKmh * 0.20f -> 1
            kmh < maxKmh * 0.37f -> 2
            kmh < maxKmh * 0.55f -> 3
            kmh < maxKmh * 0.72f -> 4
            kmh < maxKmh * 0.88f -> 5
            else -> 6
        }
        // Trigger realistic ICE exhaust backfire pop on high-throttle upshift!
        if (targetGear > prevGear && prevGear >= 1 && throttle > 0.65f && car.soundProfile != EngineSoundProfile.ELECTRIC_WHINE) {
            backfireFlashSec = 0.13f
        }
        prevGear = gear
        gear = targetGear

        val targetRpm = when (gear) {
            0 -> 900f + throttle * 3600f
            -1 -> 1200f + (kmh / 70f).coerceIn(0f, 1f) * 5200f
            else -> {
                val bandMin = when (gear) {
                    1 -> 0f
                    2 -> maxKmh * 0.16f
                    3 -> maxKmh * 0.33f
                    4 -> maxKmh * 0.51f
                    5 -> maxKmh * 0.68f
                    else -> maxKmh * 0.84f
                }
                val bandMax = when (gear) {
                    1 -> maxKmh * 0.22f
                    2 -> maxKmh * 0.39f
                    3 -> maxKmh * 0.57f
                    4 -> maxKmh * 0.74f
                    5 -> maxKmh * 0.90f
                    else -> maxKmh * 1.25f
                }
                val frac = ((kmh - bandMin) / (bandMax - bandMin)).coerceIn(0f, 1f)
                1400f + frac * 6800f + throttle * 550f
            }
        }.coerceIn(850f, 8600f)

        rpm += (targetRpm - rpm) * min(1f, dt * 11f)
        rpmFraction = ((rpm - 850f) / (8600f - 850f)).coerceIn(0f, 1f)
    }

    private fun updateDriftAndEffects(
        dt: Float,
        car: CarSpec,
        cosH: Float,
        sinH: Float,
        fwdX: Float, fwdAlt: Float, fwdY: Float,
        upX: Float, upAlt: Float, upY: Float,
        rightX: Float, rightAlt: Float, rightY: Float,
        inPark: Boolean,
        isRainy: Boolean,
        handbrake: Boolean,
        airborne: Boolean
    ) {
        val absLat = abs(lateralSpeedMs)
        val activeSlide = !airborne && speedKmh > 26f && (absLat > 4.0f || (handbrake && absLat > 2.0f))
        slipRatio = when {
            airborne -> 0f
            activeSlide -> ((absLat - 1.8f) / 13.5f).coerceIn(0.25f, 1f)
            isBraking && speedKmh > 45f && handbrake -> 0.65f
            else -> 0f
        }

        if (activeSlide) {
            isDrifting = true
            driftEndGraceSec = 0.75f
            val pointsDelta = (absLat * speedMs * 0.44f) * dt
            currentDriftPoints += pointsDelta
            driftMultiplier = (1f + currentDriftPoints / 420f).coerceAtMost(5.0f)
        } else if (isDrifting) {
            driftEndGraceSec -= dt
            if (driftEndGraceSec <= 0f) {
                val total = (currentDriftPoints * driftMultiplier).toInt()
                if (total >= 60) {
                    completedDriftScore = total
                }
                currentDriftPoints = 0f
                driftMultiplier = 1f
                isDrifting = false
            }
        }

        // Rear wheel positions in world space
        val rearOffset = -car.lengthMeters * 0.34f
        val trackHalf = car.widthMeters * 0.41f
        val rlx = x + cosH * rearOffset - sinH * trackHalf
        val rly = y + sinH * rearOffset + cosH * trackHalf
        val rrx = x + cosH * rearOffset + sinH * trackHalf
        val rry = y + sinH * rearOffset - cosH * trackHalf

        if (slipRatio > 0.22f && !inPark && !airborne) {
            if (!prevRearLeftX.isNaN()) {
                val segDistSq = (rlx - prevRearLeftX) * (rlx - prevRearLeftX) + (rly - prevRearLeftY) * (rly - prevRearLeftY)
                if (segDistSq in 0.08f..36f) {
                    addSkid(SkidMark(prevRearLeftX, prevRearLeftY, rlx, rly, (0.38f + slipRatio * 0.44f).coerceAtMost(0.80f)))
                    addSkid(SkidMark(prevRearRightX, prevRearRightY, rrx, rry, (0.38f + slipRatio * 0.44f).coerceAtMost(0.80f)))
                }
            }
            prevRearLeftX = rlx
            prevRearLeftY = rly
            prevRearRightX = rrx
            prevRearRightY = rry
        } else {
            prevRearLeftX = Float.NaN
        }

        val skidIter = skidMarks.iterator()
        while (skidIter.hasNext()) {
            val s = skidIter.next()
            s.alpha -= dt * 0.025f
            if (s.alpha <= 0.01f) skidIter.remove()
        }

        // Emit rotating wispy volumetric smoke, rain spray, nitro & persistent cold-gas / plasma contrails!
        particleAccum += dt
        if (particleAccum >= 0.022f) {
            particleAccum = 0f
            particleJitterCounter++
            val j1 = (((particleJitterCounter * 37) % 100) / 100f - 0.5f) * 1.4f
            val j2 = (((particleJitterCounter * 73) % 100) / 100f - 0.5f) * 1.4f
            val randAngle = ((particleJitterCounter * 53) % 360).toFloat()
            val randSpin = (if (particleJitterCounter % 2 == 0) 1f else -1f) * (18f + (particleJitterCounter % 24))

            if (slipRatio > 0.26f) {
                spawnParticle(rlx, rly, altitudeMeters + 0.26f, -vx * 0.08f + j1, -vy * 0.08f + j2, 0.95f, 0.62f + slipRatio * 0.48f, 2.5f, randAngle, randSpin, ParticleKind.TIRE_SMOKE)
                spawnParticle(rrx, rry, altitudeMeters + 0.26f, -vx * 0.08f - j1, -vy * 0.08f - j2, 0.95f, 0.62f + slipRatio * 0.48f, 2.5f, randAngle + 90f, -randSpin, ParticleKind.TIRE_SMOKE)
            } else if (isRainy && !airborne && speedKmh > 48f) {
                // Realistic wet tire water mist spray behind rear tires!
                val sprayRad = (0.45f + (speedKmh / 240f).coerceAtMost(0.95f))
                spawnParticle(rlx, rly, 0.30f, -cosH * 6f + j1, -sinH * 6f + j2, 1.3f, sprayRad, 0.72f, randAngle, randSpin, ParticleKind.RAIN_SPRAY)
                spawnParticle(rrx, rry, 0.30f, -cosH * 6f - j1, -sinH * 6f - j2, 1.3f, sprayRad, 0.72f, randAngle + 110f, -randSpin, ParticleKind.RAIN_SPRAY)
            }

            if (isNitroActive) {
                val ex = x - fwdX * (car.lengthMeters * 0.52f) + upX * 0.36f
                val ey = y - fwdY * (car.lengthMeters * 0.52f) + upY * 0.36f
                val ea = max(0.15f, altitudeMeters - fwdAlt * (car.lengthMeters * 0.52f) + upAlt * 0.36f)
                val kind = if (car.isUnlimited) ParticleKind.PLASMA_GAS else ParticleKind.NITRO_FLAME
                val life = if (car.isUnlimited) 2.4f else 0.32f
                spawnParticle(ex, ey, ea, -fwdX * 18f, -fwdY * 18f, -fwdAlt * 18f, 0.72f, life, randAngle, randSpin * 1.4f, kind)
            }

            if (isFlightThrusterActive) {
                val kind = if (car.isUnlimited) ParticleKind.PLASMA_GAS else ParticleKind.COLD_GAS
                val backDist = car.lengthMeters * 0.52f
                val rearBaseX = x - fwdX * backDist + upX * 0.46f
                val rearBaseY = y - fwdY * backDist + upY * 0.46f
                val rearBaseAlt = max(0.18f, altitudeMeters - fwdAlt * backDist + upAlt * 0.46f)

                val sideOff = 0.36f
                spawnParticle(
                    rearBaseX - rightX * sideOff, rearBaseY - rightY * sideOff, max(0.16f, rearBaseAlt - rightAlt * sideOff),
                    -fwdX * 16f + j1, -fwdY * 16f + j2, -fwdAlt * 16f,
                    0.85f, 4.4f, randAngle, randSpin, kind
                )
                spawnParticle(
                    rearBaseX + rightX * sideOff, rearBaseY + rightY * sideOff, max(0.16f, rearBaseAlt + rightAlt * sideOff),
                    -fwdX * 16f - j1, -fwdY * 16f - j2, -fwdAlt * 16f,
                    0.85f, 4.4f, randAngle + 140f, -randSpin, kind
                )

                val bellyX = x - upX * 0.16f + j1 * 0.25f
                val bellyY = y - upY * 0.16f + j2 * 0.25f
                val bellyAlt = max(0.14f, altitudeMeters - upAlt * 0.16f)
                spawnParticle(
                    bellyX, bellyY, bellyAlt,
                    -upX * 15f + vx * 0.15f + j2, -upY * 15f + vy * 0.15f + j1, -upAlt * 15f,
                    1.08f, 4.8f, randAngle + 65f, randSpin * 0.8f, kind
                )
            }
        }

        // Step existing particles with smooth turbulence expansion & swirl rotation
        var i = particles.size - 1
        while (i >= 0) {
            val p = particles[i]
            p.life -= dt
            if (p.life <= 0f) {
                particles.removeAt(i)
            } else {
                p.x += p.vx * dt
                p.y += p.vy * dt
                p.alt = max(0.14f, p.alt + p.vz * dt)
                p.rotDeg = (p.rotDeg + p.rotVel * dt) % 360f
                when (p.kind) {
                    ParticleKind.COLD_GAS, ParticleKind.PLASMA_GAS -> {
                        val damp = (1f - 3.0f * dt).coerceIn(0.70f, 1f)
                        p.vx *= damp
                        p.vy *= damp
                        p.vz *= damp
                        p.radius = (p.radius + dt * 1.18f).coerceAtMost(4.8f)
                    }
                    ParticleKind.TIRE_SMOKE -> {
                        val damp = (1f - 2.2f * dt).coerceIn(0.75f, 1f)
                        p.vx *= damp
                        p.vy *= damp
                        p.vz *= damp
                        p.radius = (p.radius + dt * 1.50f).coerceAtMost(3.8f)
                    }
                    ParticleKind.RAIN_SPRAY -> {
                        p.vz -= 4.5f * dt
                        p.radius = (p.radius + dt * 1.6f).coerceAtMost(2.2f)
                    }
                    else -> Unit
                }
            }
            i--
        }
    }

    private fun spawnCollisionSparks(cx: Float, cy: Float, nx: Float, ny: Float, speed: Float) {
        val count = min(20, (speed * 0.65f).toInt().coerceAtLeast(6))
        for (i in 0 until count) {
            val spread = (i - count * 0.5f) * 0.28f
            val baseAngle = atan2(ny, nx) + spread
            val spd = 6.5f + (i % 4) * 4.8f
            spawnParticle(
                cx, cy, altitudeMeters + 0.45f,
                cos(baseAngle) * spd, sin(baseAngle) * spd, 2.4f,
                0.30f, 0.36f + (i % 3) * 0.08f,
                (i * 41f) % 360f, 90f,
                ParticleKind.SPARK
            )
        }
    }

    private fun addSkid(mark: SkidMark) {
        if (skidMarks.size >= 250) skidMarks.removeFirst()
        skidMarks.addLast(mark)
    }

    private fun spawnParticle(
        x: Float, y: Float, alt: Float, vx: Float, vy: Float, vz: Float,
        radius: Float, maxLife: Float, rotDeg: Float, rotVel: Float, kind: ParticleKind
    ) {
        if (particles.size >= 500) particles.removeAt(0)
        particles.add(Particle(x, y, alt, vx, vy, vz, radius, maxLife, maxLife, rotDeg, rotVel, kind))
    }

    private fun shortestAngleDelta(from: Float, to: Float): Float = normalizeAngle(to - from)

    private fun normalizeAngle(a: Float): Float {
        var r = a
        val twoPi = (2.0 * PI).toFloat()
        while (r > PI) r -= twoPi
        while (r < -PI) r += twoPi
        return r
    }
}
