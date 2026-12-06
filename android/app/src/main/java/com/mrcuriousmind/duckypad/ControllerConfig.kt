package com.mrcuriousmind.duckypad

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

enum class StickCurve(val id: String, val label: String) {
    LINEAR("linear", "Linear (1:1)"),
    SMOOTH("smooth", "Smooth (Precise center)"),
    AGGRESSIVE("aggressive", "Aggressive (Fast turn)"),
    S_CURVE("scurve", "S-Curve (Pro aim)");

    companion object {
        fun fromId(id: String?): StickCurve =
            entries.firstOrNull { it.id == id } ?: LINEAR
    }
}

enum class StickGate(val id: String, val label: String) {
    CIRCLE("circle", "Circular (Smooth)"),
    OCTAGON("octagon", "Octagon Gate (8-Dir Snap)");

    companion object {
        fun fromId(id: String?): StickGate =
            entries.firstOrNull { it.id == id } ?: CIRCLE
    }
}

enum class DpadStyle(val id: String, val label: String) {
    CROSS("cross", "Classic Cross"),
    DISC("disc", "8-Way Floating Disc");

    companion object {
        fun fromId(id: String?): DpadStyle =
            entries.firstOrNull { it.id == id } ?: CROSS
    }
}

enum class TriggerMode(val id: String, val label: String) {
    DIGITAL("digital", "Tap = Full 100%"),
    ANALOG_SLIDE("analog", "Vertical Slide (0–100%)"),
    TOGGLE("toggle", "Tap to Toggle Hold");

    companion object {
        fun fromId(id: String?): TriggerMode =
            entries.firstOrNull { it.id == id } ?: DIGITAL
    }
}

enum class ButtonStyle(val id: String, val label: String) {
    DOME("dome", "3D Gloss Dome"),
    MODERN("modern", "Matte Tactile"),
    GLASS("glass", "Translucent Glass");

    companion object {
        fun fromId(id: String?): ButtonStyle =
            entries.firstOrNull { it.id == id } ?: DOME
    }
}

enum class LabelDensity(val id: String, val label: String) {
    FULL("full", "Full Labels & Subtitles"),
    COMPACT("compact", "Icons & Keys Only"),
    MINIMAL("minimal", "Minimal Clean");

    companion object {
        fun fromId(id: String?): LabelDensity =
            entries.firstOrNull { it.id == id } ?: FULL
    }
}

enum class ControllerTheme(
    val id: String,
    val title: String,
    val bgTop: Int,
    val bgBottom: Int,
    val chassisFill: Int,
    val chassisRim: Int,
    val controlTop: Int,
    val controlBottom: Int,
    val accent: Int,
    val accentGlow: Int,
    val secondaryAccent: Int,
    val ink: Int,
    val muted: Int
) {
    MIDNIGHT_DUCK(
        id = "duck",
        title = "Midnight Duck",
        bgTop = Color.rgb(20, 34, 60),
        bgBottom = Color.rgb(8, 13, 24),
        chassisFill = Color.rgb(16, 27, 47),
        chassisRim = Color.rgb(54, 77, 114),
        controlTop = Color.rgb(46, 69, 106),
        controlBottom = Color.rgb(22, 37, 63),
        accent = Color.rgb(255, 214, 83),
        accentGlow = Color.rgb(255, 168, 56),
        secondaryAccent = Color.rgb(114, 230, 164),
        ink = Color.rgb(245, 248, 255),
        muted = Color.rgb(151, 169, 198)
    ),
    PLAYSTATION_NEON(
        id = "ps_neon",
        title = "PlayStation Neon",
        bgTop = Color.rgb(14, 24, 52),
        bgBottom = Color.rgb(7, 10, 20),
        chassisFill = Color.rgb(13, 18, 34),
        chassisRim = Color.rgb(58, 118, 224),
        controlTop = Color.rgb(34, 48, 82),
        controlBottom = Color.rgb(16, 23, 44),
        accent = Color.rgb(77, 163, 255),
        accentGlow = Color.rgb(122, 194, 255),
        secondaryAccent = Color.rgb(176, 128, 255),
        ink = Color.rgb(242, 247, 255),
        muted = Color.rgb(146, 168, 212)
    ),
    XBOX_EMERALD(
        id = "xbox_emerald",
        title = "Xbox Emerald",
        bgTop = Color.rgb(16, 36, 28),
        bgBottom = Color.rgb(8, 15, 13),
        chassisFill = Color.rgb(14, 26, 22),
        chassisRim = Color.rgb(66, 150, 104),
        controlTop = Color.rgb(36, 62, 50),
        controlBottom = Color.rgb(18, 33, 27),
        accent = Color.rgb(92, 224, 142),
        accentGlow = Color.rgb(152, 245, 182),
        secondaryAccent = Color.rgb(255, 214, 83),
        ink = Color.rgb(242, 255, 247),
        muted = Color.rgb(148, 188, 166)
    ),
    RETRO_FAMICOM(
        id = "retro_snes",
        title = "Retro Console",
        bgTop = Color.rgb(38, 28, 44),
        bgBottom = Color.rgb(16, 12, 21),
        chassisFill = Color.rgb(31, 25, 38),
        chassisRim = Color.rgb(128, 96, 146),
        controlTop = Color.rgb(72, 60, 86),
        controlBottom = Color.rgb(42, 34, 52),
        accent = Color.rgb(240, 108, 132),
        accentGlow = Color.rgb(255, 162, 178),
        secondaryAccent = Color.rgb(174, 148, 245),
        ink = Color.rgb(252, 246, 255),
        muted = Color.rgb(184, 166, 198)
    ),
    CYBER_VAPOR(
        id = "cyber",
        title = "Cyber Vapor",
        bgTop = Color.rgb(30, 16, 56),
        bgBottom = Color.rgb(10, 7, 22),
        chassisFill = Color.rgb(21, 13, 40),
        chassisRim = Color.rgb(75, 224, 245),
        controlTop = Color.rgb(52, 32, 88),
        controlBottom = Color.rgb(26, 16, 48),
        accent = Color.rgb(75, 240, 255),
        accentGlow = Color.rgb(255, 95, 183),
        secondaryAccent = Color.rgb(255, 95, 183),
        ink = Color.rgb(246, 252, 255),
        muted = Color.rgb(174, 162, 214)
    );

    companion object {
        fun fromId(id: String?): ControllerTheme =
            entries.firstOrNull { it.id == id } ?: MIDNIGHT_DUCK
    }
}

data class ControlPlacement(
    var x: Float,
    var y: Float,
    var scale: Float = 1f,
    var visible: Boolean = true
)

data class RecentHost(
    val name: String,
    val address: String,
    val platform: String,
    val mode: String
)

data class ControllerSpecs(
    var theme: ControllerTheme = ControllerTheme.MIDNIGHT_DUCK,
    var buttonStyle: ButtonStyle = ButtonStyle.DOME,
    var labelDensity: LabelDensity = LabelDensity.FULL,
    var showChassis: Boolean = true,
    var compactHud: Boolean = false,
    var leftDeadzone: Float = 0.04f,
    var leftOuterThreshold: Float = 0.96f,
    var leftSensitivity: Float = 1.0f,
    var leftCurve: StickCurve = StickCurve.LINEAR,
    var leftGate: StickGate = StickGate.CIRCLE,
    var leftDynamic: Boolean = false,
    var leftInvertX: Boolean = false,
    var leftInvertY: Boolean = false,
    var rightDeadzone: Float = 0.04f,
    var rightOuterThreshold: Float = 0.96f,
    var rightSensitivity: Float = 1.0f,
    var rightCurve: StickCurve = StickCurve.LINEAR,
    var rightGate: StickGate = StickGate.CIRCLE,
    var rightDynamic: Boolean = false,
    var rightInvertX: Boolean = false,
    var rightInvertY: Boolean = false,
    var dpadStyle: DpadStyle = DpadStyle.CROSS,
    var dpadSlide: Boolean = true,
    var dpadDiagonalBias: Float = 0.28f,
    var faceSpread: Float = 1.0f,
    var triggerMode: TriggerMode = TriggerMode.DIGITAL,
    var turboEnabled: Boolean = false,
    var turboRateHz: Int = 12,
    var turboControls: MutableSet<String> = mutableSetOf("a", "x"),
    var hapticLevel: Int = 1,
    var rumbleSync: Boolean = true,
    var rumbleIntensity: Float = 1.0f,
    var opacity: Float = 0.96f,
    var keepScreenOn: Boolean = true
) {
    fun deepCopy(): ControllerSpecs = copy(turboControls = turboControls.toMutableSet())
}

object ControllerConfigStore {
    private const val PREF_NAME = "duckypad_config_v3"
    private const val KEY_SPECS = "specs_json"
    private const val KEY_PRESET = "active_preset"
    private const val KEY_PROFILE = "active_profile"
    private const val KEY_PLACE_PREFIX = "place_"
    private const val KEY_RECENT_HOSTS = "recent_hosts"
    private const val KEY_PLAYER_SLOT = "preferred_player_slot"
    private const val KEY_DEVICE_ID = "device_id"

    val controlTitles = linkedMapOf(
        "l2" to "L2 Trigger",
        "l1" to "L1 Bumper",
        "r1" to "R1 Bumper",
        "r2" to "R2 Trigger",
        "leftStick" to "Left Stick",
        "dpad" to "D-Pad",
        "rightStick" to "Right Stick",
        "face" to "Face Buttons",
        "l3" to "L3 Click",
        "r3" to "R3 Click",
        "select" to "Select",
        "start" to "Start"
    )

    val symmetricPair = mapOf(
        "l2" to "r2", "r2" to "l2",
        "l1" to "r1", "r1" to "l1",
        "leftStick" to "face", "face" to "leftStick",
        "dpad" to "rightStick", "rightStick" to "dpad",
        "l3" to "r3", "r3" to "l3",
        "select" to "start", "start" to "select"
    )

    val presetTitles = linkedMapOf(
        "standard" to "Standard Dual",
        "tablet" to "Tablet Wide",
        "classic" to "Classic Retro",
        "fps" to "FPS Claw",
        "racing" to "Racing",
        "fighting" to "Fighting",
        "slot1" to "Custom 1",
        "slot2" to "Custom 2",
        "slot3" to "Custom 3"
    )

    fun defaultPlacements(preset: String): MutableMap<String, ControlPlacement> {
        val base = linkedMapOf(
            "l2" to ControlPlacement(0.09f, 0.11f, 1.0f, true),
            "l1" to ControlPlacement(0.22f, 0.11f, 1.0f, true),
            "r1" to ControlPlacement(0.78f, 0.11f, 1.0f, true),
            "r2" to ControlPlacement(0.91f, 0.11f, 1.0f, true),
            "leftStick" to ControlPlacement(0.15f, 0.49f, 1.02f, true),
            "dpad" to ControlPlacement(0.34f, 0.67f, 0.96f, true),
            "rightStick" to ControlPlacement(0.66f, 0.67f, 0.94f, true),
            "face" to ControlPlacement(0.85f, 0.49f, 1.02f, true),
            "l3" to ControlPlacement(0.15f, 0.87f, 0.95f, true),
            "r3" to ControlPlacement(0.85f, 0.87f, 0.95f, true),
            "select" to ControlPlacement(0.43f, 0.89f, 0.95f, true),
            "start" to ControlPlacement(0.57f, 0.89f, 0.95f, true)
        )
        when (preset) {
            "tablet" -> {
                base["l2"] = ControlPlacement(0.08f, 0.10f, 0.96f, true)
                base["l1"] = ControlPlacement(0.19f, 0.10f, 0.96f, true)
                base["r1"] = ControlPlacement(0.81f, 0.10f, 0.96f, true)
                base["r2"] = ControlPlacement(0.92f, 0.10f, 0.96f, true)
                base["leftStick"] = ControlPlacement(0.12f, 0.48f, 0.94f, true)
                base["dpad"] = ControlPlacement(0.28f, 0.67f, 0.92f, true)
                base["rightStick"] = ControlPlacement(0.72f, 0.67f, 0.90f, true)
                base["face"] = ControlPlacement(0.88f, 0.48f, 0.94f, true)
                base["l3"] = ControlPlacement(0.12f, 0.86f, 0.90f, true)
                base["r3"] = ControlPlacement(0.88f, 0.86f, 0.90f, true)
            }
            "classic" -> {
                base["leftStick"] = ControlPlacement(0.35f, 0.72f, 0.85f, false)
                base["rightStick"] = ControlPlacement(0.65f, 0.72f, 0.85f, false)
                base["l3"] = ControlPlacement(0.16f, 0.88f, 0.85f, false)
                base["r3"] = ControlPlacement(0.84f, 0.88f, 0.85f, false)
                base["dpad"] = ControlPlacement(0.19f, 0.54f, 1.24f, true)
                base["face"] = ControlPlacement(0.81f, 0.54f, 1.20f, true)
                base["select"] = ControlPlacement(0.42f, 0.87f, 1.0f, true)
                base["start"] = ControlPlacement(0.58f, 0.87f, 1.0f, true)
            }
            "fps" -> {
                base["l2"] = ControlPlacement(0.09f, 0.14f, 1.12f, true)
                base["l1"] = ControlPlacement(0.22f, 0.14f, 1.05f, true)
                base["r1"] = ControlPlacement(0.78f, 0.14f, 1.05f, true)
                base["r2"] = ControlPlacement(0.91f, 0.14f, 1.12f, true)
                base["leftStick"] = ControlPlacement(0.16f, 0.54f, 1.12f, true)
                base["dpad"] = ControlPlacement(0.34f, 0.74f, 0.84f, true)
                base["rightStick"] = ControlPlacement(0.67f, 0.58f, 1.14f, true)
                base["face"] = ControlPlacement(0.86f, 0.50f, 0.95f, true)
                base["select"] = ControlPlacement(0.44f, 0.13f, 0.88f, true)
                base["start"] = ControlPlacement(0.56f, 0.13f, 0.88f, true)
            }
            "racing" -> {
                base["l2"] = ControlPlacement(0.11f, 0.16f, 1.28f, true)
                base["l1"] = ControlPlacement(0.26f, 0.13f, 0.95f, true)
                base["r1"] = ControlPlacement(0.74f, 0.13f, 0.95f, true)
                base["r2"] = ControlPlacement(0.89f, 0.16f, 1.28f, true)
                base["leftStick"] = ControlPlacement(0.19f, 0.57f, 1.24f, true)
                base["dpad"] = ControlPlacement(0.36f, 0.74f, 0.80f, false)
                base["rightStick"] = ControlPlacement(0.64f, 0.74f, 0.80f, false)
                base["face"] = ControlPlacement(0.83f, 0.57f, 1.16f, true)
                base["l3"] = ControlPlacement(0.16f, 0.88f, 0.80f, false)
                base["r3"] = ControlPlacement(0.84f, 0.88f, 0.80f, false)
            }
            "fighting" -> {
                base["leftStick"] = ControlPlacement(0.34f, 0.74f, 0.85f, false)
                base["rightStick"] = ControlPlacement(0.64f, 0.74f, 0.85f, false)
                base["l3"] = ControlPlacement(0.15f, 0.88f, 0.80f, false)
                base["r3"] = ControlPlacement(0.85f, 0.88f, 0.80f, false)
                base["dpad"] = ControlPlacement(0.18f, 0.55f, 1.28f, true)
                base["face"] = ControlPlacement(0.74f, 0.56f, 1.18f, true)
                base["r1"] = ControlPlacement(0.90f, 0.37f, 1.12f, true)
                base["r2"] = ControlPlacement(0.90f, 0.62f, 1.12f, true)
                base["l1"] = ControlPlacement(0.10f, 0.14f, 1.0f, true)
                base["l2"] = ControlPlacement(0.24f, 0.14f, 1.0f, true)
                base["select"] = ControlPlacement(0.43f, 0.12f, 0.90f, true)
                base["start"] = ControlPlacement(0.57f, 0.12f, 0.90f, true)
            }
        }
        return base
    }

    fun loadSpecs(context: Context): ControllerSpecs {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SPECS, null)
            ?: context.getSharedPreferences("duckypad_config_v2", Context.MODE_PRIVATE).getString(KEY_SPECS, null)
            ?: return ControllerSpecs()
        return try {
            val j = JSONObject(raw)
            val turboSet = mutableSetOf<String>()
            val turboArr = j.optJSONArray("turboControls")
            if (turboArr != null) {
                for (i in 0 until turboArr.length()) {
                    turboSet.add(turboArr.optString(i))
                }
            } else {
                turboSet.addAll(listOf("a", "x"))
            }
            ControllerSpecs(
                theme = ControllerTheme.fromId(j.optString("theme", "duck")),
                buttonStyle = ButtonStyle.fromId(j.optString("buttonStyle", "dome")),
                labelDensity = LabelDensity.fromId(j.optString("labelDensity", "full")),
                showChassis = j.optBoolean("showChassis", true),
                compactHud = j.optBoolean("compactHud", false),
                leftDeadzone = j.optDouble("leftDeadzone", 0.04).toFloat().coerceIn(0f, 0.30f),
                leftOuterThreshold = j.optDouble("leftOuterThreshold", 0.96).toFloat().coerceIn(0.65f, 1.0f),
                leftSensitivity = j.optDouble("leftSensitivity", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                leftCurve = StickCurve.fromId(j.optString("leftCurve", "linear")),
                leftGate = StickGate.fromId(j.optString("leftGate", "circle")),
                leftDynamic = j.optBoolean("leftDynamic", false),
                leftInvertX = j.optBoolean("leftInvertX", false),
                leftInvertY = j.optBoolean("leftInvertY", false),
                rightDeadzone = j.optDouble("rightDeadzone", 0.04).toFloat().coerceIn(0f, 0.30f),
                rightOuterThreshold = j.optDouble("rightOuterThreshold", 0.96).toFloat().coerceIn(0.65f, 1.0f),
                rightSensitivity = j.optDouble("rightSensitivity", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                rightCurve = StickCurve.fromId(j.optString("rightCurve", "linear")),
                rightGate = StickGate.fromId(j.optString("rightGate", "circle")),
                rightDynamic = j.optBoolean("rightDynamic", false),
                rightInvertX = j.optBoolean("rightInvertX", false),
                rightInvertY = j.optBoolean("rightInvertY", false),
                dpadStyle = DpadStyle.fromId(j.optString("dpadStyle", "cross")),
                dpadSlide = j.optBoolean("dpadSlide", true),
                dpadDiagonalBias = j.optDouble("dpadDiagonalBias", 0.28).toFloat().coerceIn(0.15f, 0.45f),
                faceSpread = j.optDouble("faceSpread", 1.0).toFloat().coerceIn(0.75f, 1.35f),
                triggerMode = TriggerMode.fromId(j.optString("triggerMode", "digital")),
                turboEnabled = j.optBoolean("turboEnabled", false),
                turboRateHz = j.optInt("turboRateHz", 12).coerceIn(4, 25),
                turboControls = turboSet,
                hapticLevel = j.optInt("hapticLevel", 1).coerceIn(0, 3),
                rumbleSync = j.optBoolean("rumbleSync", true),
                rumbleIntensity = j.optDouble("rumbleIntensity", 1.0).toFloat().coerceIn(0.4f, 1.5f),
                opacity = j.optDouble("opacity", 0.96).toFloat().coerceIn(0.35f, 1.0f),
                keepScreenOn = j.optBoolean("keepScreenOn", true)
            )
        } catch (_: Exception) {
            ControllerSpecs()
        }
    }

    fun saveSpecs(context: Context, specs: ControllerSpecs) {
        val turboArr = JSONArray()
        specs.turboControls.forEach { turboArr.put(it) }
        val j = JSONObject()
            .put("theme", specs.theme.id)
            .put("buttonStyle", specs.buttonStyle.id)
            .put("labelDensity", specs.labelDensity.id)
            .put("showChassis", specs.showChassis)
            .put("compactHud", specs.compactHud)
            .put("leftDeadzone", specs.leftDeadzone.toDouble())
            .put("leftOuterThreshold", specs.leftOuterThreshold.toDouble())
            .put("leftSensitivity", specs.leftSensitivity.toDouble())
            .put("leftCurve", specs.leftCurve.id)
            .put("leftGate", specs.leftGate.id)
            .put("leftDynamic", specs.leftDynamic)
            .put("leftInvertX", specs.leftInvertX)
            .put("leftInvertY", specs.leftInvertY)
            .put("rightDeadzone", specs.rightDeadzone.toDouble())
            .put("rightOuterThreshold", specs.rightOuterThreshold.toDouble())
            .put("rightSensitivity", specs.rightSensitivity.toDouble())
            .put("rightCurve", specs.rightCurve.id)
            .put("rightGate", specs.rightGate.id)
            .put("rightDynamic", specs.rightDynamic)
            .put("rightInvertX", specs.rightInvertX)
            .put("rightInvertY", specs.rightInvertY)
            .put("dpadStyle", specs.dpadStyle.id)
            .put("dpadSlide", specs.dpadSlide)
            .put("dpadDiagonalBias", specs.dpadDiagonalBias.toDouble())
            .put("faceSpread", specs.faceSpread.toDouble())
            .put("triggerMode", specs.triggerMode.id)
            .put("turboEnabled", specs.turboEnabled)
            .put("turboRateHz", specs.turboRateHz)
            .put("turboControls", turboArr)
            .put("hapticLevel", specs.hapticLevel)
            .put("rumbleSync", specs.rumbleSync)
            .put("rumbleIntensity", specs.rumbleIntensity.toDouble())
            .put("opacity", specs.opacity.toDouble())
            .put("keepScreenOn", specs.keepScreenOn)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_SPECS, j.toString()).apply()
    }

    fun loadActivePreset(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PRESET, "standard") ?: "standard"

    fun saveActivePreset(context: Context, preset: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PRESET, preset).apply()
    }

    fun loadProfile(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROFILE, "pc") ?: "pc"

    fun saveProfile(context: Context, profile: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PROFILE, profile).apply()
    }

    fun loadPlacements(context: Context, preset: String): MutableMap<String, ControlPlacement> {
        val defaults = defaultPlacements(preset)
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PLACE_PREFIX + preset, null) ?: return defaults
        return try {
            val j = JSONObject(raw)
            for (key in defaults.keys) {
                val item = j.optJSONObject(key) ?: continue
                defaults[key] = ControlPlacement(
                    x = item.optDouble("x", defaults[key]!!.x.toDouble()).toFloat().coerceIn(0.05f, 0.95f),
                    y = item.optDouble("y", defaults[key]!!.y.toDouble()).toFloat().coerceIn(0.06f, 0.94f),
                    scale = item.optDouble("s", defaults[key]!!.scale.toDouble()).toFloat().coerceIn(0.6f, 1.65f),
                    visible = item.optBoolean("v", defaults[key]!!.visible)
                )
            }
            defaults
        } catch (_: Exception) {
            defaults
        }
    }

    fun savePlacements(context: Context, preset: String, map: Map<String, ControlPlacement>) {
        val root = JSONObject()
        for ((key, item) in map) {
            root.put(
                key,
                JSONObject()
                    .put("x", item.x.toDouble())
                    .put("y", item.y.toDouble())
                    .put("s", item.scale.toDouble())
                    .put("v", item.visible)
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PLACE_PREFIX + preset, root.toString()).apply()
    }

    fun resetPlacements(context: Context, preset: String): MutableMap<String, ControlPlacement> {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_PLACE_PREFIX + preset).apply()
        return defaultPlacements(preset)
    }

    fun loadRecentHosts(context: Context): List<RecentHost> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECENT_HOSTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val addr = o.optString("address")
                    if (addr.isBlank()) continue
                    add(
                        RecentHost(
                            name = o.optString("name", addr),
                            address = addr,
                            platform = o.optString("platform", "windows"),
                            mode = o.optString("mode", "wifi")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordRecentHost(context: Context, host: RecentHost) {
        val updated = (listOf(host) + loadRecentHosts(context)
            .filterNot { it.address == host.address && it.mode == host.mode })
            .take(3)
        val arr = JSONArray()
        updated.forEach {
            arr.put(
                JSONObject()
                    .put("name", it.name)
                    .put("address", it.address)
                    .put("platform", it.platform)
                    .put("mode", it.mode)
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_RECENT_HOSTS, arr.toString()).apply()
    }

    fun loadPreferredSlot(context: Context): Int =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PLAYER_SLOT, 0).coerceIn(0, 2)

    fun savePreferredSlot(context: Context, slot: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_PLAYER_SLOT, slot.coerceIn(0, 2)).apply()
    }

    fun getOrCreateDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }
}