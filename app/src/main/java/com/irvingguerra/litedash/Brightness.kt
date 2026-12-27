package com.irvingguerra.litedash

import android.app.Activity
import android.content.Context
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.Icon
import com.irvingguerra.litedash.core.ui.IconButton
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.Segmented
import com.irvingguerra.litedash.core.ui.Typography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Snapshot of the last brightness configuration LiteDash actively applied. */
internal data class AppliedBrightness(
    val enabled: Boolean,
    val allApps: Boolean,
    val systemWritable: Boolean,
    val level: Int,
)

/**
 * Tracks the last applied brightness configuration and any temporary manual override made from
 * the Quick Panel so returning to LiteDash does not clobber the user's chosen brightness.
 */
internal object BrightnessState {
    @Volatile var lastApplied: AppliedBrightness? = null
    @Volatile var manualWindowPercent: Int? = null
}

/**
 * Returns true only when LiteDash should actively write system brightness.
 * Avoids re-overwriting manual/head-unit brightness changes on every onResume() revision tick.
 */
internal fun shouldWriteSystemBrightness(
    desired: AppliedBrightness,
    previous: AppliedBrightness?,
): Boolean {
    if (!desired.enabled || !desired.allApps || !desired.systemWritable) return false
    return previous != desired
}

/** Converts a 1..100 percent to Android's 1..255 screen brightness scale. */
internal fun percentToSystemBrightness(percent: Int): Int =
    (percent.coerceIn(MIN_BRIGHTNESS, 100) * 255 / 100).coerceIn(1, 255)

/** Converts Android's 0..255 screen brightness value to 1..100 percent. */
internal fun systemBrightnessToPercent(raw: Int): Int =
    (raw.coerceIn(1, 255) * 100f / 255f).roundToInt().coerceIn(MIN_BRIGHTNESS, 100)

internal const val MIN_BRIGHTNESS = 1
internal const val BRIGHTNESS_BUTTON_STEP = 5

/**
 * Brillo de día y de noche: [night] es el mismo que decide el tema (hora del sol, sensor de
 * luz o faros, según "¿Cuándo es de noche?"). Only applies when the day/night state or setting
 * actually changes, so returning to LiteDash never overrides manual brightness adjustments.
 */
@Composable
fun ApplyBrightness(prefs: Preferences, night: Boolean, revision: Int) {
    val activity = LocalActivity.current ?: return
    val level = (if (night) prefs.nightBrightness else prefs.dayBrightness).coerceIn(MIN_BRIGHTNESS, 100)
    // Si los faros se aprendieron por el brillo de la pantalla, el del sistema no se toca: LiteDash apagaría su propia señal.
    val signal = brightnessIsTheSignal(prefs.lightsKey, prefs.lightsOnValue)
    val canWrite = remember(revision, prefs.brightnessAllApps) { Settings.System.canWrite(activity) }
    val enabled = prefs.brightnessBySun
    val allApps = prefs.brightnessAllApps
    val system = enabled && allApps && !signal && canWrite
    LaunchedEffect(enabled, level, allApps, signal, canWrite) {
        val desired = AppliedBrightness(enabled = enabled, allApps = allApps, systemWritable = system, level = level)
        val previous = BrightnessState.lastApplied
        // When day/night or settings change, clear any temporary window override from Quick Panel.
        if (previous != null && previous != desired) {
            BrightnessState.manualWindowPercent = null
        }
        val windowLevel = when {
            BrightnessState.manualWindowPercent != null && !system -> BrightnessState.manualWindowPercent
            enabled && !system -> level
            else -> null
        }
        windowBrightness(activity, windowLevel)
        val shouldWrite = shouldWriteSystemBrightness(desired, previous)
        val shouldRestore = !system && previous?.systemWritable == true
        withContext(Dispatchers.IO) {
            // Con dos inicios abiertos, uno a la vez: si no, el segundo guardaba el brillo de LiteDash como "el original".
            synchronized(SystemBrightnessLock) {
                when {
                    shouldWrite -> {
                        if (setSystemBrightness(activity, prefs, level)) {
                            BrightnessState.lastApplied = desired
                        }
                    }
                    shouldRestore || (!system && prefs.brightnessOriginal != null) -> {
                        restoreSystemBrightness(activity, prefs)
                        BrightnessState.lastApplied = desired
                    }
                    else -> {
                        BrightnessState.lastApplied = desired
                    }
                }
            }
        }
    }
}

private object SystemBrightnessLock

/** Reads the current effective screen brightness as 1..100%. */
internal fun readCurrentBrightnessPercent(context: Context, activity: Activity?): Int {
    val windowValue = activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    if (windowValue >= 0f) return (windowValue * 100f).roundToInt().coerceIn(MIN_BRIGHTNESS, 100)
    BrightnessState.manualWindowPercent?.let { return it }
    val raw = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 200)
    }.getOrDefault(200)
    return systemBrightnessToPercent(raw)
}

/** True if Android automatic/adaptive brightness is currently enabled. */
internal fun isSystemAutoBrightness(context: Context): Boolean = runCatching {
    Settings.System.getInt(
        context.contentResolver,
        Settings.System.SCREEN_BRIGHTNESS_MODE,
        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
    ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
}.getOrDefault(false)

/**
 * Applies a user-initiated brightness adjustment (from the swipe-down Quick Panel) without
 * letting ApplyBrightness overwrite it on resume.
 */
internal fun applyQuickBrightness(activity: Activity?, context: Context, prefs: Preferences, percent: Int) {
    val clamped = percent.coerceIn(MIN_BRIGHTNESS, 100)
    val signal = brightnessIsTheSignal(prefs.lightsKey, prefs.lightsOnValue)
    val canWrite = Settings.System.canWrite(context) && !signal
    if (canWrite) {
        BrightnessState.manualWindowPercent = null
        activity?.let { windowBrightness(it, null) }
        synchronized(SystemBrightnessLock) {
            if (writeBrightness(context, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, percentToSystemBrightness(clamped))) {
                BrightnessState.lastApplied = AppliedBrightness(
                    enabled = prefs.brightnessBySun,
                    allApps = prefs.brightnessAllApps,
                    systemWritable = prefs.brightnessBySun && prefs.brightnessAllApps && !signal,
                    level = clamped,
                )
            }
        }
    } else {
        BrightnessState.manualWindowPercent = clamped
        activity?.let { windowBrightness(it, clamped) }
    }
}

/** Hands brightness control back to Android system/auto brightness. */
internal fun resetQuickBrightness(activity: Activity?, context: Context, prefs: Preferences) {
    BrightnessState.manualWindowPercent = null
    activity?.let { windowBrightness(it, null) }
    if (Settings.System.canWrite(context) && !brightnessIsTheSignal(prefs.lightsKey, prefs.lightsOnValue)) {
        runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            )
        }
    }
    BrightnessState.lastApplied = BrightnessState.lastApplied?.copy(level = -1)
}

/** Cambia el brillo del sistema; la primera vez guarda el que tenía el usuario. */
private fun setSystemBrightness(context: Context, prefs: Preferences, percent: Int): Boolean {
    val r = context.contentResolver
    if (prefs.brightnessOriginal == null) {
        // Sin valor guardado en la pantalla: manual y a todo (lo de fábrica de Android).
        prefs.brightnessOriginal = Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) to
            Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS, 255)
    }
    return writeBrightness(context, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, percentToSystemBrightness(percent))
}

/** Regresa el brillo del sistema como estaba antes de LiteDash (automático incluido). */
private fun restoreSystemBrightness(context: Context, prefs: Preferences) {
    val (mode, level) = prefs.brightnessOriginal ?: return
    if (!Settings.System.canWrite(context)) return
    if (writeBrightness(context, mode, level)) prefs.brightnessOriginal = null
}

/** Escribe modo y nivel del brillo del sistema; false si Android quitó el permiso entre la revisión y la escritura. */
private fun writeBrightness(context: Context, mode: Int, level: Int): Boolean = try {
    val r = context.contentResolver
    // El nivel antes que el modo: al regresar a automático, el nivel manual del usuario ya quedó.
    Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, level)
    Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
    true
} catch (e: SecurityException) {
    Log.w("LiteDash", "Sin permiso para el brillo del sistema", e)
    false
}

private fun windowBrightness(activity: Activity, percent: Int?) {
    val window = activity.window
    window.attributes = window.attributes.apply {
        screenBrightness = percent?.let { (it.coerceIn(MIN_BRIGHTNESS, 100)) / 100f } ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
}

// Algunas pantallas de auto no traen esa página de Ajustes: entonces no pasa nada (queda en el registro).
internal fun requestWriteSettings(context: Context) {
    openSystemScreen(context, appSettingsIntent(context, Settings.ACTION_MANAGE_WRITE_SETTINGS))
}

/** Ajustes → Inicio y apariencia → Brillo: encender, cuánto de día y de noche, y en todas las apps. */
@Composable
fun BrightnessSettings(prefs: Preferences, revision: Int) {
    val c = LocalColors.current
    val context = LocalContext.current
    Segmented(
        listOf(false to stringResource(R.string.brightness_system), true to stringResource(R.string.brightness_sun)),
        prefs.brightnessBySun,
        { prefs.brightnessBySun = it },
    )
    if (!prefs.brightnessBySun) return
    Level(Icons.sun, stringResource(R.string.brightness_day), prefs.dayBrightness) { prefs.dayBrightness = it }
    Level(Icons.moon, stringResource(R.string.brightness_night), prefs.nightBrightness) { prefs.nightBrightness = it }
    // Se vuelve a revisar al regresar de la pantalla del permiso.
    val canWrite = remember(revision, prefs.brightnessAllApps) { Settings.System.canWrite(context) }
    Segmented(
        listOf(false to stringResource(R.string.brightness_only_litedash), true to stringResource(R.string.brightness_all_apps)),
        prefs.brightnessAllApps,
        { all ->
            prefs.brightnessAllApps = all
            if (all && !Settings.System.canWrite(context)) requestWriteSettings(context)
        },
    )
    // Como en el resto de Ajustes: la ayuda va debajo de su selector.
    Label(stringResource(R.string.brightness_all_apps_help), Typography.small, c.textMuted)
    if (prefs.brightnessAllApps && !canWrite) {
        Label(stringResource(R.string.brightness_permission), Typography.small, c.danger)
    }
}

@Composable
private fun Level(icon: ImageVector, title: String, value: Int, set: (Int) -> Unit) {
    val c = LocalColors.current
    var preview by remember(value) { mutableIntStateOf(value.coerceIn(MIN_BRIGHTNESS, 100)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, c.accent, 22.dp)
            Label(title, Typography.body, modifier = Modifier.widthIn(min = 70.dp))
            IconButton(Icons.minus, { set((value - BRIGHTNESS_BUTTON_STEP).coerceAtLeast(MIN_BRIGHTNESS)) }, background = c.surfaceHigh)
            Label(stringResource(R.string.brightness_level, preview), Typography.title, modifier = Modifier.widthIn(min = 72.dp))
            IconButton(Icons.plus, { set((value + BRIGHTNESS_BUTTON_STEP).coerceAtMost(100)) }, background = c.surfaceHigh)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LevelSlider(
                value = (preview - MIN_BRIGHTNESS) / (100f - MIN_BRIGHTNESS),
                onPreview = { f -> preview = (MIN_BRIGHTNESS + f * (100 - MIN_BRIGHTNESS)).roundToInt().coerceIn(MIN_BRIGHTNESS, 100) },
                onChange = { f ->
                    val v = (MIN_BRIGHTNESS + f * (100 - MIN_BRIGHTNESS)).roundToInt().coerceIn(MIN_BRIGHTNESS, 100)
                    preview = v
                    set(v)
                },
            )
        }
    }
}
