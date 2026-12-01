package com.example.data

import androidx.compose.ui.graphics.Color

enum class CarBodyStyle {
    SPORT_COUPE,
    SUPERCAR,
    EXECUTIVE_SEDAN,
    LUXURY_SUV,
    CYBER_EV,
    TESLA_ROADSTER_SPACEX,
    HYPERION_UNLIMITED
}

enum class EngineSoundProfile {
    TURBO_I6,
    V10_EXOTIC,
    V8_MUSCLE,
    HEAVY_V8,
    ELECTRIC_WHINE
}

enum class DrivetrainType {
    RWD,      // Rear-wheel drive: agile turn-in, throttle oversteer & dramatic drifts
    AWD,      // All-wheel drive: laser launch grip, stable high-speed cornering
    EV_QUAD   // Quad-motor torque-vectoring: instant zero-lag launch & razor precision
}

data class CarSpec(
    val id: String,
    val name: String,
    val subtitle: String,
    val bodyStyle: CarBodyStyle,
    val soundProfile: EngineSoundProfile,
    val drivetrain: DrivetrainType,
    val lengthMeters: Float,
    val widthMeters: Float,
    val maxSpeedKmh: Float,             // Ground speed limit (ignored when isUnlimited = true or Tesla in flight)
    val acceleration: Float,            // m/s^2 peak low-gear launch thrust
    val brakeDecel: Float,              // m/s^2 braking deceleration
    val gripLateral: Float,             // base tire lateral grip
    val driftGrip: Float,               // lateral grip when sliding / handbrake
    val turnRate: Float,                // rad/s base steering responsiveness
    val offroadRetention: Float,        // 0..1 speed retention on park grass
    val massKg: Float,
    val suspensionStiffness: Float,     // 0.5 (soft SUV roll) .. 1.6 (track stiff)
    val downforceCoef: Float,           // aerodynamic grip increase at high speed
    val oversteerBias: Float,           // 0.0 (planted) .. 1.0 (lively tail-out RWD)
    val dragCoef: Float,                // aerodynamic drag shaping realistic top-end taper
    val defaultPaintIndex: Int,
    val hasFlightThrusters: Boolean = false,
    val canBreakLimitInFlight: Boolean = false,
    val isUnlimited: Boolean = false,   // Infinite flight, infinite nitro, no speed/altitude limit!
    // Normalized 0..1 UI stats
    val statSpeed: Float,
    val statAccel: Float,
    val statDrift: Float,
    val statWeight: Float
)

data class PaintFinish(
    val name: String,
    val primaryColor: Color,
    val highlightColor: Color,
    val darkShade: Color
)

object CarCatalog {
    val paints: List<PaintFinish> = listOf(
        PaintFinish("Обсидиан", Color(0xFF141923), Color(0xFF475569), Color(0xFF07090E)),
        PaintFinish("Жемчуг", Color(0xFFE6ECF5), Color(0xFFFFFFFF), Color(0xFF94A3B8)),
        PaintFinish("Алый трек", Color(0xFFC81D2E), Color(0xFFFF6B7A), Color(0xFF6B0B16)),
        PaintFinish("Ночной кобальт", Color(0xFF1A46C4), Color(0xFF60A5FA), Color(0xFF0B2168)),
        PaintFinish("Изумруд", Color(0xFF047857), Color(0xFF34D399), Color(0xFF053B2C)),
        PaintFinish("Закатный оранж", Color(0xFFDF5008), Color(0xFFFB923C), Color(0xFF70260B)),
        PaintFinish("Титан", Color(0xFF5A677B), Color(0xFFCBD5E1), Color(0xFF283242)),
        PaintFinish("Кибер-жёлтый", Color(0xFFE5A805), Color(0xFFFDE047), Color(0xFF7A4808))
    )

    val cars: List<CarSpec> = listOf(
        CarSpec(
            id = "apex_gtr",
            name = "Apex GT-R",
            subtitle = "Спорткупе RWD • Точный баланс, живой дрифт и турбо I6",
            bodyStyle = CarBodyStyle.SPORT_COUPE,
            soundProfile = EngineSoundProfile.TURBO_I6,
            drivetrain = DrivetrainType.RWD,
            lengthMeters = 4.65f,
            widthMeters = 2.02f,
            maxSpeedKmh = 318f,
            acceleration = 16.8f,
            brakeDecel = 31f,
            gripLateral = 7.8f,
            driftGrip = 1.95f,
            turnRate = 2.82f,
            offroadRetention = 0.70f,
            massKg = 1520f,
            suspensionStiffness = 1.15f,
            downforceCoef = 0.38f,
            oversteerBias = 0.68f,
            dragCoef = 0.30f,
            defaultPaintIndex = 6,
            statSpeed = 0.78f,
            statAccel = 0.76f,
            statDrift = 0.96f,
            statWeight = 0.68f
        ),
        CarSpec(
            id = "tesla_roadster_spacex",
            name = "Tesla Roadster SpaceX",
            subtitle = "SpaceX COPV • 408 км/ч на трассе, в полёте пробивает лимит!",
            bodyStyle = CarBodyStyle.TESLA_ROADSTER_SPACEX,
            soundProfile = EngineSoundProfile.ELECTRIC_WHINE,
            drivetrain = DrivetrainType.EV_QUAD,
            lengthMeters = 4.72f,
            widthMeters = 2.08f,
            maxSpeedKmh = 408f,
            acceleration = 26.5f,
            brakeDecel = 39f,
            gripLateral = 9.8f,
            driftGrip = 2.45f,
            turnRate = 3.05f,
            offroadRetention = 0.76f,
            massKg = 1480f,
            suspensionStiffness = 1.38f,
            downforceCoef = 0.62f,
            oversteerBias = 0.35f,
            dragCoef = 0.24f,
            defaultPaintIndex = 2,
            hasFlightThrusters = true,
            canBreakLimitInFlight = true,
            isUnlimited = false,
            statSpeed = 0.94f,
            statAccel = 0.96f,
            statDrift = 0.86f,
            statWeight = 0.64f
        ),
        CarSpec(
            id = "hyperion_unlimited",
            name = "Hyperion X-∞",
            subtitle = "Прототип ∞ • 0–1000 за 2с • Бесконечный полёт и нитро",
            bodyStyle = CarBodyStyle.HYPERION_UNLIMITED,
            soundProfile = EngineSoundProfile.ELECTRIC_WHINE,
            drivetrain = DrivetrainType.EV_QUAD,
            lengthMeters = 4.94f,
            widthMeters = 2.18f,
            maxSpeedKmh = 9999f,        // Unlimited!
            acceleration = 140.0f,      // ~0 to 1000 km/h (277.8 m/s) in ~2.0 seconds!
            brakeDecel = 92f,           // Active plasma air-brakes + carbon-ceramic discs
            gripLateral = 13.5f,
            driftGrip = 3.20f,
            turnRate = 3.30f,
            offroadRetention = 1.00f,
            massKg = 1240f,
            suspensionStiffness = 1.65f,
            downforceCoef = 1.25f,
            oversteerBias = 0.22f,
            dragCoef = 0.02f,
            defaultPaintIndex = 0,
            hasFlightThrusters = true,
            canBreakLimitInFlight = true,
            isUnlimited = true,
            statSpeed = 1.00f,
            statAccel = 1.00f,
            statDrift = 0.95f,
            statWeight = 0.95f
        ),
        CarSpec(
            id = "valkyrie_v10",
            name = "Valkyrie V10",
            subtitle = "Суперкар AWD • Высокооборотный V10 и трековый прижим",
            bodyStyle = CarBodyStyle.SUPERCAR,
            soundProfile = EngineSoundProfile.V10_EXOTIC,
            drivetrain = DrivetrainType.AWD,
            lengthMeters = 4.78f,
            widthMeters = 2.14f,
            maxSpeedKmh = 356f,
            acceleration = 21.8f,
            brakeDecel = 36f,
            gripLateral = 9.4f,
            driftGrip = 2.55f,
            turnRate = 2.98f,
            offroadRetention = 0.58f,
            massKg = 1360f,
            suspensionStiffness = 1.48f,
            downforceCoef = 0.78f,
            oversteerBias = 0.42f,
            dragCoef = 0.28f,
            defaultPaintIndex = 5,
            statSpeed = 0.88f,
            statAccel = 0.87f,
            statDrift = 0.82f,
            statWeight = 0.56f
        ),
        CarSpec(
            id = "urban_m5",
            name = "Urban M5",
            subtitle = "Бизнес-седан RWD • Тяжёлый битурбо V8 и плавный снос",
            bodyStyle = CarBodyStyle.EXECUTIVE_SEDAN,
            soundProfile = EngineSoundProfile.V8_MUSCLE,
            drivetrain = DrivetrainType.RWD,
            lengthMeters = 4.95f,
            widthMeters = 2.06f,
            maxSpeedKmh = 285f,
            acceleration = 15.6f,
            brakeDecel = 27.5f,
            gripLateral = 7.1f,
            driftGrip = 1.78f,
            turnRate = 2.52f,
            offroadRetention = 0.76f,
            massKg = 1860f,
            suspensionStiffness = 0.86f,
            downforceCoef = 0.24f,
            oversteerBias = 0.74f,
            dragCoef = 0.33f,
            defaultPaintIndex = 3,
            statSpeed = 0.72f,
            statAccel = 0.70f,
            statDrift = 0.90f,
            statWeight = 0.82f
        ),
        CarSpec(
            id = "titan_g",
            name = "Titan G-Class",
            subtitle = "Внедорожник AWD • Мягкая подвеска, крены и полный привод",
            bodyStyle = CarBodyStyle.LUXURY_SUV,
            soundProfile = EngineSoundProfile.HEAVY_V8,
            drivetrain = DrivetrainType.AWD,
            lengthMeters = 5.08f,
            widthMeters = 2.24f,
            maxSpeedKmh = 236f,
            acceleration = 13.4f,
            brakeDecel = 23.5f,
            gripLateral = 6.1f,
            driftGrip = 2.45f,
            turnRate = 2.22f,
            offroadRetention = 0.98f,
            massKg = 2520f,
            suspensionStiffness = 0.56f,
            downforceCoef = 0.10f,
            oversteerBias = 0.28f,
            dragCoef = 0.44f,
            defaultPaintIndex = 0,
            statSpeed = 0.60f,
            statAccel = 0.58f,
            statDrift = 0.60f,
            statWeight = 1.00f
        ),
        CarSpec(
            id = "volt_cyber",
            name = "Volt Cyber",
            subtitle = "Электрокар EV • Мгновенная тяга с нуля и низкий центр масс",
            bodyStyle = CarBodyStyle.CYBER_EV,
            soundProfile = EngineSoundProfile.ELECTRIC_WHINE,
            drivetrain = DrivetrainType.EV_QUAD,
            lengthMeters = 4.82f,
            widthMeters = 2.10f,
            maxSpeedKmh = 298f,
            acceleration = 20.6f,
            brakeDecel = 33.5f,
            gripLateral = 8.6f,
            driftGrip = 2.30f,
            turnRate = 2.86f,
            offroadRetention = 0.80f,
            massKg = 1940f,
            suspensionStiffness = 1.12f,
            downforceCoef = 0.34f,
            oversteerBias = 0.30f,
            dragCoef = 0.25f,
            defaultPaintIndex = 1,
            statSpeed = 0.76f,
            statAccel = 0.88f,
            statDrift = 0.78f,
            statWeight = 0.86f
        )
    )

    fun byId(id: String): CarSpec = cars.firstOrNull { it.id == id } ?: cars.first()

    fun paintAt(index: Int): PaintFinish = paints[index.coerceIn(0, paints.lastIndex)]
}
