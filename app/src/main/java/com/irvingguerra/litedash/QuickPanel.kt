package com.irvingguerra.litedash

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.Button
import com.irvingguerra.litedash.core.ui.Icon
import com.irvingguerra.litedash.core.ui.IconButton
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.Radius
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.feature.apps.App
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Best-effort expand of Android's notification shade (works on many head units and AOSP builds;
 * silently returns false on devices that restrict the hidden status bar service API).
 */
@SuppressLint("WrongConstant")
internal fun expandNotificationsPanel(context: Context): Boolean = runCatching {
    val service = context.getSystemService("statusbar") ?: return false
    val cls = Class.forName("android.app.StatusBarManager")
    val method = cls.getMethod("expandNotificationsPanel")
    method.invoke(service)
    true
}.getOrDefault(false)

/** Attaches a simple downward swipe detector (used on TopBar so shortcuts are always reachable). */
internal fun Modifier.swipeDown(enabled: Boolean, onSwipeDown: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            val slop = viewConfiguration.touchSlop
            val threshold = 48.dp.toPx()
            var totalX = 0f
            var totalY = 0f
            while (true) {
                val ev = awaitPointerEvent()
                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || ev.changes.size > 1 || change.isConsumed) break
                totalX += change.position.x - change.previousPosition.x
                totalY += change.position.y - change.previousPosition.y
                if (totalY > slop && totalY > abs(totalX) * 1.2f) {
                    change.consume()
                    if (totalY >= threshold) {
                        onSwipeDown()
                        break
                    }
                }
            }
        }
    }

/**
 * Pull-down Quick Panel overlay: keeps the map/home visible behind a dimmed backdrop while giving
 * one-tap access to brightness, volume, 360° camera / DVR (if installed), connectivity settings,
 * screen off, app drawer, and LiteDash settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickPanelOverlay(
    d: Dependencies,
    apps: List<App>,
    revision: Int,
    onDrawer: () -> Unit,
    onSettings: () -> Unit,
    onScreenOff: () -> Unit,
    onUpdates: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    val c = LocalColors.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val maxVol = remember { (audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1) }

    var brightness by remember(revision) { mutableIntStateOf(readCurrentBrightnessPercent(context, activity)) }
    var canWrite by remember(revision) { mutableStateOf(Settings.System.canWrite(context)) }
    var autoBright by remember(revision) { mutableStateOf(isSystemAutoBrightness(context)) }
    var volume by remember { mutableIntStateOf(audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0) }
    LaunchedEffect(revision) {
        volume = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: volume
    }

    val aroundApp = remember(apps) {
        val pkg = CameraProbe.aroundApp(apps.mapTo(HashSet()) { it.pkg })
        apps.firstOrNull { it.pkg == pkg }
    }
    val dvrApp = remember(apps) {
        val pkg = CameraProbe.dvrApp(apps.mapTo(HashSet()) { it.pkg })
        apps.firstOrNull { it.pkg == pkg }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
    ) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .shadow(18.dp, RoundedCornerShape(Radius.card))
                .clip(RoundedCornerShape(Radius.card))
                .background(c.surface.copy(alpha = 0.96f))
                .border(1.dp, c.line, RoundedCornerShape(Radius.card))
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.quick_panel_title), Typography.title, modifier = Modifier.weight(1f))
                if (!canWrite) {
                    Button(
                        stringResource(R.string.quick_brightness_permission),
                        { requestWriteSettings(context) },
                    )
                }
                Box(Modifier.width(8.dp))
                IconButton(Icons.close, onClose, size = 44.dp, background = c.surfaceHigh)
            }

            // Brightness slider + Auto reset.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.sun, c.accent, 22.dp)
                    Label(stringResource(R.string.brightness), Typography.body, modifier = Modifier.weight(1f))
                    Label(stringResource(R.string.brightness_level, brightness), Typography.subtitle)
                    Button(
                        stringResource(R.string.quick_auto),
                        {
                            resetQuickBrightness(activity, context, d.prefs)
                            autoBright = isSystemAutoBrightness(context)
                            brightness = readCurrentBrightnessPercent(context, activity)
                        },
                        primary = autoBright,
                    )
                }
                LevelSlider(
                    value = (brightness - MIN_BRIGHTNESS) / (100f - MIN_BRIGHTNESS),
                    onPreview = { f ->
                        val v = (MIN_BRIGHTNESS + f * (100 - MIN_BRIGHTNESS)).roundToInt().coerceIn(MIN_BRIGHTNESS, 100)
                        brightness = v
                        autoBright = false
                        applyQuickBrightness(activity, context, d.prefs, v)
                    },
                    onChange = { f ->
                        val v = (MIN_BRIGHTNESS + f * (100 - MIN_BRIGHTNESS)).roundToInt().coerceIn(MIN_BRIGHTNESS, 100)
                        brightness = v
                        autoBright = false
                        canWrite = Settings.System.canWrite(context)
                        applyQuickBrightness(activity, context, d.prefs, v)
                    },
                )
            }

            // Volume slider + Mute button.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (volume == 0) Icons.mute else Icons.volume, c.accent, 22.dp)
                    Label(stringResource(R.string.bar_item_volume), Typography.body, modifier = Modifier.weight(1f))
                    Label("$volume / $maxVol", Typography.subtitle)
                    IconButton(
                        Icons.mute,
                        {
                            SystemVolume.adjust(context, AudioManager.ADJUST_TOGGLE_MUTE, ui = true)
                            volume = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: volume
                        },
                        size = 44.dp,
                        background = if (volume == 0) c.accent else c.surfaceHigh,
                        color = if (volume == 0) c.onPrimary else c.text,
                    )
                }
                LevelSlider(
                    value = volume.toFloat() / maxVol,
                    onPreview = { f ->
                        val target = (f * maxVol).roundToInt().coerceIn(0, maxVol)
                        volume = target
                        SystemVolume.set(context, target)
                    },
                    onChange = { f ->
                        val target = (f * maxVol).roundToInt().coerceIn(0, maxVol)
                        volume = target
                        SystemVolume.set(context, target)
                    },
                )
            }

            // One-tap car & system shortcuts.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (aroundApp != null) {
                    QuickChip(Icons.recenter, stringResource(R.string.quick_360_camera), highlight = true) {
                        d.apps.open(context, aroundApp)
                        onClose()
                    }
                }
                if (dvrApp != null) {
                    QuickChip(Icons.image, stringResource(R.string.quick_dvr)) {
                        d.apps.open(context, dvrApp)
                        onClose()
                    }
                }
                QuickChip(Icons.wifi, stringResource(R.string.sys_wifi)) {
                    openSystemScreen(context, Intent(Settings.ACTION_WIFI_SETTINGS))
                    onClose()
                }
                QuickChip(Icons.bluetooth, stringResource(R.string.sys_bluetooth)) {
                    openSystemScreen(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    onClose()
                }
                QuickChip(Icons.sun, stringResource(R.string.sys_display)) {
                    openSystemScreen(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    onClose()
                }
                QuickChip(Icons.volume, stringResource(R.string.sys_sound)) {
                    openSystemScreen(context, Intent(Settings.ACTION_SOUND_SETTINGS))
                    onClose()
                }
                QuickChip(Icons.bell, stringResource(R.string.quick_notifications)) {
                    expandNotificationsPanel(context)
                    onClose()
                }
                QuickChip(Icons.apps, stringResource(R.string.apps)) {
                    onClose()
                    onDrawer()
                }
                QuickChip(Icons.settings, stringResource(R.string.bar_item_settings)) {
                    onClose()
                    onSettings()
                }
                if (onUpdates != null) {
                    QuickChip(Icons.info, stringResource(R.string.quick_update)) {
                        onClose()
                        onUpdates()
                    }
                }
                QuickChip(Icons.info, stringResource(R.string.sys_all)) {
                    openSystemScreen(context, Intent(Settings.ACTION_SETTINGS))
                    onClose()
                }
                QuickChip(if (c.dark) Icons.sun else Icons.moon, stringResource(if (c.dark) R.string.quick_light else R.string.quick_dark)) {
                    d.prefs.theme = if (c.dark) ThemeMode.LIGHT else ThemeMode.DARK
                }
                QuickChip(Icons.moon, stringResource(R.string.bar_item_screen_off)) {
                    onClose()
                    onScreenOff()
                }
            }

            // Bottom grab handle — tap to close.
            Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .width(48.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(c.line)
                        .clickable { onClose() },
                )
            }
        }
    }
}

@Composable
private fun QuickChip(
    icon: ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalColors.current
    val bg = if (highlight) c.accent else c.surfaceHigh
    val fg = if (highlight) c.onPrimary else c.text
    Row(
        Modifier
            .clip(RoundedCornerShape(Radius.card))
            .background(bg)
            .border(1.dp, if (highlight) c.accent else c.line, RoundedCornerShape(Radius.card))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, fg, 20.dp)
        Label(label, Typography.small, fg, maxLines = 1)
    }
}
