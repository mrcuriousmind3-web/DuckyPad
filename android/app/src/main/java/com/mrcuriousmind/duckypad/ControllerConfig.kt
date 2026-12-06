package com.mrcuriousmind.duckypad

import android.content.Context
import org.json.JSONObject

enum class StickCurve(val id: String, val label: String) {
    LINEAR("linear", "Linear (1:1)"),
    SMOOTH("smooth", "Smooth (Precise center)"),
    AGGRESSIVE("aggressive", "Aggressive (Fast turn)");

    companion object {
        fun fromId(id: String?): StickCurve =
            entries.firstOrNull { it.id == id } ?: LINEAR
    }
}

enum class TriggerMode(val id: String, val label: String) {
    DIGITAL("digital", "Tap = Full 100%"),
    ANALOG_SLIDE("analog", "Vertical Slide (0–100%)");

    companion object {
        fun fromId(id: String?): TriggerMode =
            entries.firstOrNull { it.id == id } ?: DIGITAL
    }
}

data class ControlPlacement(
    var x: Float,
    var y: Float,
    var scale: Float = 1f,
    var visible: Boolean = true
) {
    fun copyItem() = ControlPlacement(x, y, scale, visible)
}

data class ControllerSpecs(
    var leftDeadzone: Float = 0.04f,
    var leftSensitivity: Float = 1.0f,
    var leftCurve: StickCurve = StickCurve.LINEAR,
    var leftDynamic: Boolean = false,
    var leftInvertY: Boolean = false,
    var rightDeadzone: Float = 0.04f,
    var rightSensitivity: Float = 1.0f,
    var rightCurve: StickCurve = StickCurve.LINEAR,
    var rightDynamic: Boolean = false,
    var rightInvertY: Boolean = false,
    var dpadSlide: Boolean = true,
    var triggerMode: TriggerMode = TriggerMode.DIGITAL,
    var hapticLevel: Int = 1,
    var rumbleSync: Boolean = true,
    var opacity: Float = 0.96f
)

object ControllerConfigStore {
    private const val PREF_NAME = "duckypad_config_v2"
    private const val KEY_SPECS = "specs_json"
    private const val KEY_PRESET = "active_preset"
    private const val KEY_PROFILE = "active_profile"
    private const val KEY_PLACE_PREFIX = "place_"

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

    val presetTitles = linkedMapOf(
        "standard" to "Standard Dual",
        "classic" to "Classic Retro",
        "fps" to "FPS Claw",
        "racing" to "Racing",
        "slot1" to "Custom Slot 1",
        "slot2" to "Custom Slot 2"
    )

    fun defaultPlacements(preset: String): MutableMap<String, ControlPlacement> {
        val base = linkedMapOf(
            "l2" to ControlPlacement(0.09f, 0.11f, 1.0f, true),
            "l1" to ControlPlacement(0.22f, 0.11f, 1.0f, true),
            "r1" to ControlPlacement(0.78f, 0.11f, 1.0f, true),
            "r2" to ControlPlacement(0.91f, 0.11f, 1.0f, true),
            "leftStick" to ControlPlacement(0.16f, 0.50f, 1.0f, true),
            "dpad" to ControlPlacement(0.35f, 0.68f, 0.96f, true),
            "rightStick" to ControlPlacement(0.65f, 0.68f, 0.94f, true),
            "face" to ControlPlacement(0.84f, 0.50f, 1.0f, true),
            "l3" to ControlPlacement(0.16f, 0.87f, 0.95f, true),
            "r3" to ControlPlacement(0.84f, 0.87f, 0.95f, true),
            "select" to ControlPlacement(0.43f, 0.89f, 0.95f, true),
            "start" to ControlPlacement(0.57f, 0.89f, 0.95f, true)
        )
        when (preset) {
            "classic" -> {
                base["leftStick"] = ControlPlacement(0.35f, 0.72f, 0.85f, false)
                base["rightStick"] = ControlPlacement(0.65f, 0.72f, 0.85f, false)
                base["l3"] = ControlPlacement(0.16f, 0.88f, 0.85f, false)
                base["r3"] = ControlPlacement(0.84f, 0.88f, 0.85f, false)
                base["dpad"] = ControlPlacement(0.19f, 0.55f, 1.24f, true)
                base["face"] = ControlPlacement(0.81f, 0.55f, 1.20f, true)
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
        }
        return base
    }

    fun loadSpecs(context: Context): ControllerSpecs {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SPECS, null) ?: return ControllerSpecs()
        return try {
            val j = JSONObject(raw)
            ControllerSpecs(
                leftDeadzone = j.optDouble("leftDeadzone", 0.04).toFloat().coerceIn(0f, 0.25f),
                leftSensitivity = j.optDouble("leftSensitivity", 1.0).toFloat().coerceIn(0.6f, 1.8f),
                leftCurve = StickCurve.fromId(j.optString("leftCurve", "linear")),
                leftDynamic = j.optBoolean("leftDynamic", false),
                leftInvertY = j.optBoolean("leftInvertY", false),
                rightDeadzone = j.optDouble("rightDeadzone", 0.04).toFloat().coerceIn(0f, 0.25f),
                rightSensitivity = j.optDouble("rightSensitivity", 1.0).toFloat().coerceIn(0.6f, 1.8f),
                rightCurve = StickCurve.fromId(j.optString("rightCurve", "linear")),
                rightDynamic = j.optBoolean("rightDynamic", false),
                rightInvertY = j.optBoolean("rightInvertY", false),
                dpadSlide = j.optBoolean("dpadSlide", true),
                triggerMode = TriggerMode.fromId(j.optString("triggerMode", "digital")),
                hapticLevel = j.optInt("hapticLevel", 1).coerceIn(0, 2),
                rumbleSync = j.optBoolean("rumbleSync", true),
                opacity = j.optDouble("opacity", 0.96).toFloat().coerceIn(0.4f, 1.0f)
            )
        } catch (_: Exception) {
            ControllerSpecs()
        }
    }

    fun saveSpecs(context: Context, specs: ControllerSpecs) {
        val j = JSONObject()
            .put("leftDeadzone", specs.leftDeadzone.toDouble())
            .put("leftSensitivity", specs.leftSensitivity.toDouble())
            .put("leftCurve", specs.leftCurve.id)
            .put("leftDynamic", specs.leftDynamic)
            .put("leftInvertY", specs.leftInvertY)
            .put("rightDeadzone", specs.rightDeadzone.toDouble())
            .put("rightSensitivity", specs.rightSensitivity.toDouble())
            .put("rightCurve", specs.rightCurve.id)
            .put("rightDynamic", specs.rightDynamic)
            .put("rightInvertY", specs.rightInvertY)
            .put("dpadSlide", specs.dpadSlide)
            .put("triggerMode", specs.triggerMode.id)
            .put("hapticLevel", specs.hapticLevel)
            .put("rumbleSync", specs.rumbleSync)
            .put("opacity", specs.opacity.toDouble())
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
                    scale = item.optDouble("s", defaults[key]!!.scale.toDouble()).toFloat().coerceIn(0.6f, 1.6f),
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
}
