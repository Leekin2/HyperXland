package io.github.leekin2.xhyperisland.xposed.reply

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Resolves the surface material for [ReplyBox] from the user's expanded-island material setting
 * without adding any new preference.
 *
 * - Default (no custom blur/glass on the expanded island) -> exact solid black (`0xFF000000`).
 * - Custom glass/blur on the expanded island -> safe Android 12+ window background blur
 *   (of the card itself, see `ReplyBox.applyCardBlur`) paired with a dark scrim that guarantees WCAG 2.1 contrast
 *   >= 4.5:1 even over a pure `#FFFFFF` moving background.
 * - Unsupported device, cross-window blur disabled, Power Saver on, or Reduce Transparency on ->
 *   translucent/solid dark fallback with `blurRadiusPx = 0` and no continuous screen capture.
 */
data class ReplyGlassStyle(
    val mode: Mode,
    val blurRadiusPx: Int,
    val cardBgArgb: Int,
    val cardStrokeArgb: Int,
    val inputBgArgb: Int,
    val inputStrokeArgb: Int,
    val chipBgArgb: Int,
    val chipPressedBgArgb: Int,
    val chipDisabledBgArgb: Int,
    val chipStrokeArgb: Int,
    val titleColor: Int,
    val messageColor: Int,
    val inputTextColor: Int,
    val inputHintColor: Int,
    val chipTextColor: Int,
    val sendActiveBg: Int,
    val sendDisabledBg: Int,
    val sourceSnapshot: ExpandMaterialSnapshot = ExpandMaterialSnapshot(),
) {
    enum class Mode {
        SOLID_BLACK,
        WINDOW_BLUR,
        FALLBACK_TRANSLUCENT,
    }

    /** The same look for a place without blur: opaque enough that nothing behind it can be read. */
    fun withoutBlur(): ReplyGlassStyle = if (mode != Mode.WINDOW_BLUR) this else copy(
        mode = Mode.FALLBACK_TRANSLUCENT,
        blurRadiusPx = 0,
        cardBgArgb = (NO_BLUR_ALPHA shl 24) or (cardBgArgb and 0xFFFFFF),
    )

    data class ExpandMaterialSnapshot(
        val type: String = TYPE_DEFAULT,
        val blurPercent: Int = 35,
        val blendRgb: Int = 0x101216,
        val blendOpacityPercent: Int = 0,
        val darkerPercent: Int = 14,
    ) {
        val isCustomGlass: Boolean get() = type in CUSTOM_TYPES
    }

    data class Environment(
        val apiLevel: Int,
        val crossWindowBlurEnabled: Boolean,
        val powerSaveMode: Boolean,
        val reduceTransparency: Boolean,
    ) {
        val canUseWindowBlur: Boolean
            get() = apiLevel >= 31 &&
                crossWindowBlurEnabled &&
                !powerSaveMode &&
                !reduceTransparency
    }

    companion object {
        const val TYPE_DEFAULT = "default"
        private val CUSTOM_TYPES = setOf("gaussian", "highlight_glass", "liquid_glass", "soft_glass")

        private const val KEY_MATERIAL_BIG = "pref_island_material_big_config"
        private const val KEY_MATERIAL_EXPAND = "pref_island_material_expand_config"
        private const val KEY_MATERIAL_EXPAND_FOLLOW_BIG = "pref_island_material_expand_follow_big"
        private const val KEY_LEGACY_BLUR_EXPAND_ENABLED = "pref_island_blur_expand_enabled"
        private const val KEY_LEGACY_BLUR_EXPAND_RADIUS = "pref_island_blur_expand_radius"
        private const val KEY_LEGACY_BLUR_EXPAND_COLOR = "pref_island_blur_expand_color"

        // Solid black defaults (bit-identical to pre-glass ReplyBox).
        const val SOLID_CARD_BG = 0xFF000000.toInt()
        const val SOLID_CARD_STROKE = 0x29FFFFFF
        const val SOLID_INPUT_BG = 0xFF1C1C1E.toInt()
        const val SOLID_INPUT_STROKE = 0x22FFFFFF
        const val SOLID_CHIP_BG = 0xFF1F1F22.toInt()
        const val SOLID_CHIP_PRESSED_BG = 0xFF333338.toInt()
        const val SOLID_CHIP_DISABLED_BG = 0xFF161618.toInt()
        const val SOLID_CHIP_STROKE = 0x33FFFFFF
        const val SOLID_TITLE = 0xFFFFFFFF.toInt()
        const val SOLID_MESSAGE = 0xCCF5F5F7.toInt()
        const val SOLID_INPUT_TEXT = 0xFFFFFFFF.toInt()
        const val SOLID_INPUT_HINT = 0x8AFFFFFF.toInt()
        const val SOLID_CHIP_TEXT = 0xFFF5F5F7.toInt()
        const val SOLID_SEND_ACTIVE = 0xFF0D84FF.toInt()
        const val SOLID_SEND_DISABLED = 0xFF2C3440.toInt()

        // High-contrast glass text/control colors (verified >= 4.5:1 over white + dark backgrounds).
        const val GLASS_MESSAGE = 0xFFF2F2F7.toInt()
        const val GLASS_INPUT_HINT = 0xB8FFFFFF.toInt()
        const val GLASS_CARD_STROKE = 0x47FFFFFF
        const val GLASS_INPUT_STROKE = 0x38FFFFFF
        const val GLASS_CHIP_STROKE = 0x42FFFFFF
        const val GLASS_SEND_ACTIVE = 0xFF0A6EE0.toInt()

        const val MIN_WCAG_CONTRAST = 4.5
        const val NO_BLUR_ALPHA = 244

        fun solidBlack(): ReplyGlassStyle = ReplyGlassStyle(
            mode = Mode.SOLID_BLACK,
            blurRadiusPx = 0,
            cardBgArgb = SOLID_CARD_BG,
            cardStrokeArgb = SOLID_CARD_STROKE,
            inputBgArgb = SOLID_INPUT_BG,
            inputStrokeArgb = SOLID_INPUT_STROKE,
            chipBgArgb = SOLID_CHIP_BG,
            chipPressedBgArgb = SOLID_CHIP_PRESSED_BG,
            chipDisabledBgArgb = SOLID_CHIP_DISABLED_BG,
            chipStrokeArgb = SOLID_CHIP_STROKE,
            titleColor = SOLID_TITLE,
            messageColor = SOLID_MESSAGE,
            inputTextColor = SOLID_INPUT_TEXT,
            inputHintColor = SOLID_INPUT_HINT,
            chipTextColor = SOLID_CHIP_TEXT,
            sendActiveBg = SOLID_SEND_ACTIVE,
            sendDisabledBg = SOLID_SEND_DISABLED,
        )

        fun resolve(
            snapshot: ExpandMaterialSnapshot,
            env: Environment,
        ): ReplyGlassStyle {
            if (!snapshot.isCustomGlass) return solidBlack()

            // Dark neutral glass tint gently influenced by user's blend color while keeping luminance low.
            val baseR = blendDarkChannel((snapshot.blendRgb shr 16) and 0xFF, 16)
            val baseG = blendDarkChannel((snapshot.blendRgb shr 8) and 0xFF, 18)
            val baseB = blendDarkChannel(snapshot.blendRgb and 0xFF, 24)

            val useBlur = env.canUseWindowBlur
            val mode = if (useBlur) Mode.WINDOW_BLUR else Mode.FALLBACK_TRANSLUCENT
            val blurPx = if (useBlur) {
                val norm = snapshot.blurPercent.coerceIn(20, 100) / 100f
                (22f + norm * 34f).roundToInt().coerceIn(24, 56)
            } else {
                0
            }

            // Start from translucent glass (~76% alpha with blur, ~92% alpha in fallback) and enforce
            // WCAG 2.1 contrast >= 4.5:1 for title, message, input, and chips even over pure #FFFFFF.
            val desiredAlpha = if (useBlur) {
                (186 + (snapshot.darkerPercent.coerceIn(0, 100) * 0.35f).roundToInt()).coerceIn(186, 224)
            } else {
                NO_BLUR_ALPHA
            }
            val safeCardBg = ensureContrastOverWhite(
                baseR = baseR,
                baseG = baseG,
                baseB = baseB,
                initialAlpha = desiredAlpha,
                foregroundColors = intArrayOf(SOLID_TITLE, GLASS_MESSAGE),
                minRatio = MIN_WCAG_CONTRAST,
            )
            val safeInputBg = ensureContrastOverWhite(
                baseR = (baseR + 10).coerceAtMost(36),
                baseG = (baseG + 10).coerceAtMost(38),
                baseB = (baseB + 14).coerceAtMost(44),
                initialAlpha = if (useBlur) 204 else 238,
                foregroundColors = intArrayOf(SOLID_INPUT_TEXT),
                minRatio = MIN_WCAG_CONTRAST,
            )
            val safeChipBg = ensureContrastOverWhite(
                baseR = (baseR + 14).coerceAtMost(42),
                baseG = (baseG + 14).coerceAtMost(44),
                baseB = (baseB + 18).coerceAtMost(50),
                initialAlpha = if (useBlur) 210 else 240,
                foregroundColors = intArrayOf(SOLID_CHIP_TEXT),
                minRatio = MIN_WCAG_CONTRAST,
            )
            val safeChipPressed = argb(
                ((safeChipBg ushr 24) + 18).coerceAtMost(250),
                ((baseR + 30).coerceAtMost(58)),
                ((baseG + 30).coerceAtMost(60)),
                ((baseB + 36).coerceAtMost(68)),
            )
            val safeChipDisabled = argb(
                ((safeChipBg ushr 24) - 20).coerceAtLeast(170),
                baseR,
                baseG,
                baseB,
            )

            return ReplyGlassStyle(
                mode = mode,
                blurRadiusPx = blurPx,
                cardBgArgb = safeCardBg,
                cardStrokeArgb = GLASS_CARD_STROKE,
                inputBgArgb = safeInputBg,
                inputStrokeArgb = GLASS_INPUT_STROKE,
                chipBgArgb = safeChipBg,
                chipPressedBgArgb = safeChipPressed,
                chipDisabledBgArgb = safeChipDisabled,
                chipStrokeArgb = GLASS_CHIP_STROKE,
                titleColor = SOLID_TITLE,
                messageColor = GLASS_MESSAGE,
                inputTextColor = SOLID_INPUT_TEXT,
                inputHintColor = GLASS_INPUT_HINT,
                chipTextColor = SOLID_CHIP_TEXT,
                sendActiveBg = GLASS_SEND_ACTIVE,
                sendDisabledBg = SOLID_SEND_DISABLED,
                sourceSnapshot = snapshot,
            )
        }

        fun resolveFromConfigManager(context: Context): ReplyGlassStyle {
            val snapshot = readSnapshot(
                contains = ConfigManager::contains,
                getString = { key -> ConfigManager.getString(key, "") },
                getBoolean = ConfigManager::getBoolean,
                getInt = ConfigManager::getInt,
            )
            return resolve(snapshot, readEnvironment(context))
        }

        fun resolveFromAppPrefs(context: Context, prefs: FlutterPrefsRepository): ReplyGlassStyle {
            val snapshot = readSnapshot(
                contains = prefs::contains,
                getString = { key -> prefs.getString(key, "") },
                getBoolean = prefs::getBoolean,
                getInt = { key, def -> prefs.getLong(key, def.toLong()).toInt() },
            )
            return resolve(snapshot, readEnvironment(context))
        }

        internal fun readSnapshot(
            contains: (String) -> Boolean,
            getString: (String) -> String,
            getBoolean: (String, Boolean) -> Boolean,
            getInt: (String, Int) -> Int,
        ): ExpandMaterialSnapshot {
            if (contains(KEY_MATERIAL_BIG) || contains(KEY_MATERIAL_EXPAND)) {
                val followBig = getBoolean(KEY_MATERIAL_EXPAND_FOLLOW_BIG, true)
                val raw = if (followBig) getString(KEY_MATERIAL_BIG) else getString(KEY_MATERIAL_EXPAND)
                return parseMaterialJson(raw)
            }
            if (getBoolean(KEY_LEGACY_BLUR_EXPAND_ENABLED, false)) {
                return ExpandMaterialSnapshot(
                    type = "gaussian",
                    blurPercent = getInt(KEY_LEGACY_BLUR_EXPAND_RADIUS, 80).coerceIn(0, 100),
                    blendRgb = parseHexRgb(getString(KEY_LEGACY_BLUR_EXPAND_COLOR), 0x101216),
                    blendOpacityPercent = 18,
                    darkerPercent = 14,
                )
            }
            return ExpandMaterialSnapshot()
        }

        internal fun parseMaterialJson(raw: String): ExpandMaterialSnapshot {
            if (raw.isBlank()) return ExpandMaterialSnapshot()
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return ExpandMaterialSnapshot()
            val type = json.optString("type", TYPE_DEFAULT).trim()
            return ExpandMaterialSnapshot(
                type = type,
                blurPercent = json.optInt("blur", 35).coerceIn(0, 100),
                blendRgb = parseHexRgb(json.optString("blendColor", "#101216"), 0x101216),
                blendOpacityPercent = json.optInt("blendOpacity", 0).coerceIn(0, 100),
                darkerPercent = json.optInt("darker", 14).coerceIn(0, 100),
            )
        }

        fun readEnvironment(context: Context): Environment {
            val api = Build.VERSION.SDK_INT
            val blurEnabled = if (api >= 31) {
                runCatching {
                    context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
                }.getOrDefault(false)
            } else {
                false
            }
            val powerSave = runCatching {
                context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            }.getOrDefault(false)
            val reduceTransparency = isReduceTransparencyEnabled(context)
            return Environment(
                apiLevel = api,
                crossWindowBlurEnabled = blurEnabled,
                powerSaveMode = powerSave,
                reduceTransparency = reduceTransparency,
            )
        }

        private fun isReduceTransparencyEnabled(context: Context): Boolean {
            val cr = context.contentResolver ?: return false
            val keys = arrayOf(
                "accessibility_reduce_transparency",
                "reduce_transparency",
            )
            for (key in keys) {
                val g = runCatching { Settings.Global.getInt(cr, key, 0) }.getOrDefault(0)
                if (g != 0) return true
                val s = runCatching { Settings.Secure.getInt(cr, key, 0) }.getOrDefault(0)
                if (s != 0) return true
            }
            return false
        }

        internal fun parseHexRgb(raw: String, fallback: Int): Int {
            val s = raw.trim().removePrefix("#")
            if (s.length == 6) {
                return s.toIntOrNull(16) ?: fallback
            }
            if (s.length == 8) {
                val full = s.toLongOrNull(16) ?: return fallback
                return (full and 0xFFFFFFL).toInt()
            }
            return fallback
        }

        private fun blendDarkChannel(userChannel: Int, neutral: Int): Int =
            ((neutral * 0.85f) + (userChannel.coerceIn(0, 255) * 0.15f)).roundToInt().coerceIn(8, 52)

        private fun ensureContrastOverWhite(
            baseR: Int,
            baseG: Int,
            baseB: Int,
            initialAlpha: Int,
            foregroundColors: IntArray,
            minRatio: Double,
        ): Int {
            var alpha = initialAlpha.coerceIn(0, 255)
            while (alpha < 255) {
                val candidate = argb(alpha, baseR, baseG, baseB)
                val overWhite = compositeOver(candidate, 0xFFFFFFFF.toInt())
                if (foregroundColors.all { fg -> contrastRatio(compositeOver(fg, overWhite), overWhite) >= minRatio }) {
                    return candidate
                }
                alpha = (alpha + 4).coerceAtMost(255)
            }
            return argb(255, baseR, baseG, baseB)
        }

        /** Composites translucent [fgArgb] over opaque [bgArgb]. */
        fun compositeOver(fgArgb: Int, bgArgb: Int): Int {
            val a = ((fgArgb ushr 24) and 0xFF) / 255.0
            val fr = (fgArgb shr 16) and 0xFF
            val fg = (fgArgb shr 8) and 0xFF
            val fb = fgArgb and 0xFF
            val br = (bgArgb shr 16) and 0xFF
            val bg = (bgArgb shr 8) and 0xFF
            val bb = bgArgb and 0xFF
            val r = (fr * a + br * (1.0 - a)).roundToInt().coerceIn(0, 255)
            val g = (fg * a + bg * (1.0 - a)).roundToInt().coerceIn(0, 255)
            val b = (fb * a + bb * (1.0 - a)).roundToInt().coerceIn(0, 255)
            return argb(255, r, g, b)
        }

        /** WCAG 2.1 contrast ratio between two opaque RGB colors (1.0 .. 21.0). */
        fun contrastRatio(opaqueA: Int, opaqueB: Int): Double {
            val l1 = relativeLuminance(opaqueA)
            val l2 = relativeLuminance(opaqueB)
            val lighter = maxOf(l1, l2)
            val darker = minOf(l1, l2)
            return (lighter + 0.05) / (darker + 0.05)
        }

        private fun relativeLuminance(rgb: Int): Double {
            fun linear(channel: Int): Double {
                val s = channel / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            val r = linear((rgb shr 16) and 0xFF)
            val g = linear((rgb shr 8) and 0xFF)
            val b = linear(rgb and 0xFF)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
            ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}
