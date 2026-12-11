/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.yasvara.pentas.overlay.capture.GameScreenshotUtil
import org.yasvara.pentas.overlay.capture.ScreenshotUtil
import org.yasvara.pentas.overlay.handle.HandleQuickAction
import org.yasvara.pentas.overlay.handle.HandleTelemetry
import org.yasvara.pentas.overlay.handle.HandleVisual
import org.yasvara.pentas.overlay.handle.rememberHandleConfig
import org.yasvara.pentas.overlay.theme.OverlayAnchor
import org.yasvara.pentas.overlay.ui.Panel
import org.yasvara.pentas.overlay.ui.Rail
import org.yasvara.pentas.session.SidebarMode
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.PentasHaptics
import org.yasvara.pentas.ui.tuning.KelirCompare
import org.yasvara.pentas.ui.tuning.LocalTunerPreview
import org.yasvara.pentas.ui.tuning.TunerPreviewCard
import org.yasvara.pentas.overlay.capture.HideFromCapture
import org.yasvara.pentas.device.DeviceSupport
import org.yasvara.pentas.device.Ledger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The in-game sidebar's two windows: the edge handle (20 customizable styles), always there
 * during a session, and the themed panel window (side-edge or bottom-cockpit), added while open.
 */
@Singleton
class Sidebar @Inject constructor(
    @ApplicationContext private val context: Context,
    private val overlay: Overlay,
    private val ledger: Ledger,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val state = overlay.state
    private val settings = overlay.settings
    private val haptics = PentasHaptics.get(context)

    private val handleParams = overlayParams()
    private val panelParams = overlayParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        gravity = Gravity.CENTER,
    ).apply { flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH }

    private var handle: ComposeView? = null
    private var panel: ComposeView? = null
    private var scope: CoroutineScope? = null
    private var snapAnimator: ValueAnimator? = null

    private val onLeft = mutableStateOf(false)
    private val idle = mutableStateOf(false)
    private val handlePressed = mutableStateOf(false)
    private val handleFloating = mutableStateOf(false)
    private val closing = mutableStateOf(false)
    private var ignoreOutsideUntilMs = 0L
    private var mode = SidebarMode.MODE_NONE
    private var pkg: String? = null

    private val goIdle = Runnable { idle.value = true }
    private val forceRemove = Runnable { removePanel() }

    fun start(packageName: String, sessionMode: Int) {
        removePanel()
        snapAnimator?.cancel(); snapAnimator = null
        scope?.cancel(); scope = null
        pkg = packageName
        mode = sessionMode
        state.reset()
        onLeft.value = settings.x < 0
        handleParams.y = settings.y.coerceIn(0, maxHandleY())
        dock()
        if (handle == null) handle = overlayView(context, settings) { Handle() }.also {
            it.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        handle?.let { h -> if (h.isAttachedToWindow) wm.updateViewLayout(h, handleParams) else runCatching { wm.addView(h, handleParams) } }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { s ->
            s.launch { snapshotFlow { settings.stayAwakeState.value }.collect(::keepScreenOn) }
            s.launch { snapshotFlow { settings.lockBottomGestureState.value }.collect(::applyGestureLock) }
        }
        scheduleIdle()
        GameScreenshotUtil.registerOverlay(hide = { setVisible(false) }, show = { setVisible(true) })
    }

    fun modeChanged(sessionMode: Int) {
        mode = sessionMode
        state.home()
        applyGestureLock(settings.lockBottomGesture)
    }

    fun end() {
        snapAnimator?.cancel(); snapAnimator = null
        removePanel()
        handle?.let { runCatching { wm.removeViewImmediate(it) } }
        handle = null
        scope?.cancel(); scope = null
        main.removeCallbacksAndMessages(null)
        applyGestureLock(false)
        pkg = null
        mode = SidebarMode.MODE_NONE
    }

    fun onConfigurationChanged() {
        snapAnimator?.cancel(); snapAnimator = null
        removePanel()
        handleFloating.value = false
        handlePressed.value = false
        handleParams.y = handleParams.y.coerceIn(0, maxHandleY())
        dock()
        handle?.let { runCatching { wm.updateViewLayout(it, handleParams) } }
        overlay.widgets.onConfigurationChanged()
    }

    private fun screenWidth() = wm.maximumWindowMetrics.bounds.width()
    private fun screenHeight() = wm.maximumWindowMetrics.bounds.height()
    private fun handleWidthPx() = handle?.width?.takeIf { it > 0 } ?: (48 * context.resources.displayMetrics.density).roundToInt()
    private fun handleHeightPx() = handle?.height?.takeIf { it > 0 } ?: (84 * context.resources.displayMetrics.density).roundToInt()
    private fun maxHandleX() = (screenWidth() - handleWidthPx()).coerceAtLeast(0)
    private fun maxHandleY() = (screenHeight() - handleHeightPx()).coerceAtLeast(0)

    private fun dock() {
        handleParams.gravity = Gravity.TOP or if (onLeft.value) Gravity.START else Gravity.END
        handleParams.x = 0
    }

    private fun beginFloating() {
        snapAnimator?.cancel(); snapAnimator = null
        if (handleParams.gravity != (Gravity.TOP or Gravity.START)) {
            handleParams.x = if (onLeft.value) 0 else maxHandleX()
            handleParams.gravity = Gravity.TOP or Gravity.START
        }
        handleFloating.value = true
    }

    private fun snapToNearestEdge(onDocked: () -> Unit) {
        val maxX = maxHandleX()
        val startX = handleParams.x.coerceIn(0, maxX)
        val snapLeft = startX + handleWidthPx() / 2 < screenWidth() / 2
        val targetX = if (snapLeft) 0 else maxX
        onLeft.value = snapLeft
        settings.x = if (snapLeft) -1 else 1
        settings.y = handleParams.y.coerceIn(0, maxHandleY())

        snapAnimator?.cancel()
        if (startX == targetX) {
            handleFloating.value = false
            dock()
            handle?.let { runCatching { wm.updateViewLayout(it, handleParams) } }
            onDocked()
            return
        }
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = SNAP_MS
            interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { anim ->
                handleParams.x = anim.animatedValue as Int
                handle?.let { if (it.isAttachedToWindow) runCatching { wm.updateViewLayout(it, handleParams) } }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    handleFloating.value = false
                    dock()
                    handle?.let { if (it.isAttachedToWindow) runCatching { wm.updateViewLayout(it, handleParams) } }
                    onDocked()
                }
            })
            start()
        }
    }

    private fun keepScreenOn(on: Boolean) {
        val f = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        handleParams.flags = if (on) handleParams.flags or f else handleParams.flags and f.inv()
        handle?.let { if (it.isAttachedToWindow) runCatching { wm.updateViewLayout(it, handleParams) } }
    }

    private fun scheduleIdle() {
        idle.value = false
        main.removeCallbacks(goIdle)
        val delayMs = settings.handleAutoHideSec * 1000L
        if (delayMs > 0L) main.postDelayed(goIdle, delayMs)
    }

    private fun runQuickAction(action: HandleQuickAction) {
        when (action) {
            HandleQuickAction.NONE -> Unit
            HandleQuickAction.SCREENSHOT -> ScreenshotUtil.takeScreenshot(context)
            HandleQuickAction.TOGGLE_BYPASS -> {
                val cr = context.contentResolver
                val cur = Settings.System.getIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, 0, UserHandle.USER_CURRENT)
                val next = if (cur != ThermalNodes.BYPASS_MODE_OFF) ThermalNodes.BYPASS_MODE_OFF else ThermalNodes.BYPASS_MODE_FORCE
                Settings.System.putIntForUser(cr, ThermalProfiles.KEY_BYPASS_CHARGING, next, UserHandle.USER_CURRENT)
            }
            HandleQuickAction.NEXT_THERMAL -> {
                val game = pkg ?: return
                val cycle = listOfNotNull(
                    ThermalProfiles.PROFILE_AUTO,
                    ThermalProfiles.PROFILE_BATTERY_SAVER.takeIf { DeviceSupport.powerSave },
                    3,
                    ThermalProfiles.PROFILE_PERFORMANCE,
                )
                val cur = ThermalProfiles.canonicalIndex(overlay.perApp.thermalProfile(game))
                val next = cycle[(cycle.indexOf(cur) + 1).mod(cycle.size)]
                overlay.perApp.setThermalProfile(game, next)
                state.profile.intValue = next
            }
        }
    }

    /** Save game-bar edits as the same preference used by the app settings screen. */
    fun setGestureLock(locked: Boolean) {
        settings.lockBottomGesture = locked
        applyGestureLock(locked)
    }

    /**
     * `ax_gaming_gesture_lock` is the platform switch DisplayPolicy reads to block the home swipe.
     * Session teardown clears it without changing the saved preference.
     */
    private fun applyGestureLock(locked: Boolean) {
        val enabled = locked && pkg != null && mode == SidebarMode.MODE_GAME
        state.gestureLock.value = enabled
        // Journaled: DisplayPolicy applies the lock everywhere, so a dead session must not leave it.
        runCatching {
            ledger.edit { if (enabled) hold(GESTURE_LOCK, "1", session = true, orig = "0") else reset(GESTURE_LOCK, "0") }
        }
    }

    private fun setVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        handle?.visibility = if (visible && panel != null) View.GONE else v
        panel?.visibility = v
        overlay.widgets.setVisible(visible)
    }

    // ── handle (20 customizable styles) ─────────────────────────────────

    @Composable
    private fun Handle() {
        val pentasHaptics = LocalPentasHaptics.current
        val density = LocalDensity.current
        val left by onLeft
        val isIdle by idle
        val pressed by handlePressed
        val floating by handleFloating
        val config = rememberHandleConfig(settings)
        val snap by overlay.bus.snapshot.collectAsState()
        val fpsList by overlay.fps.realFpsHistory.collectAsState()
        val telemetry = HandleTelemetry(
            fps = (fpsList.lastOrNull() ?: 60f).roundToInt(),
            tempC = snap.cpuTempC,
            batteryPct = snap.batteryCapacity,
        )

        val tapSlopPx = with(density) { 10.dp.toPx() }
        val openSwipePx = with(density) { 22.dp.toPx() }
        val floatTriggerPx = with(density) { 16.dp.toPx() }
        val quickSwipePx = with(density) { 28.dp.toPx() }

        Box(
            Modifier
                .size(48.dp, 84.dp)
                .pointerInput(config.swipeUpAction, config.swipeDownAction, config.hapticsEnabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = down.uptimeMillis
                        val startLeft = onLeft.value
                        var totalX = 0f
                        var totalY = 0f
                        var isFloating = false
                        var handled = false
                        var tensionStage = 0
                        handlePressed.value = true
                        scheduleIdle()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                handlePressed.value = false
                                when {
                                    isFloating -> snapToNearestEdge {
                                        if (config.hapticsEnabled) pentasHaptics.play(HapticToken.EdgeSnap)
                                        scheduleIdle()
                                    }
                                    !handled && abs(totalX) < tapSlopPx && abs(totalY) < tapSlopPx -> {
                                        if (config.hapticsEnabled) pentasHaptics.play(HapticToken.HandlePullOpen)
                                        showPanel()
                                    }
                                    else -> scheduleIdle()
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (delta.x != 0f || delta.y != 0f) {
                                change.consume()
                                totalX += delta.x
                                totalY += delta.y
                                val inward = if (startLeft) totalX else -totalX
                                val heldMs = change.uptimeMillis - downTime

                                if (!isFloating && !handled) {
                                    // Progressive elastic slingshot tension ticks before opening panel
                                    if (config.hapticsEnabled && abs(totalY) < openSwipePx) {
                                        if (tensionStage < 1 && inward >= openSwipePx * 0.42f) {
                                            tensionStage = 1
                                            pentasHaptics.play(HapticToken.SliderStep(0.35f))
                                        } else if (tensionStage < 2 && inward >= openSwipePx * 0.78f) {
                                            tensionStage = 2
                                            pentasHaptics.play(HapticToken.SliderStep(0.75f))
                                        }
                                    }
                                    // Quick deliberate inward swipe opens the panel effortlessly.
                                    if (inward >= openSwipePx && abs(totalY) < openSwipePx && heldMs < 240L) {
                                        handled = true
                                        handlePressed.value = false
                                        if (config.hapticsEnabled) pentasHaptics.play(HapticToken.HandlePullOpen)
                                        showPanel()
                                        continue
                                    }
                                    // Quick vertical flick triggers optional swipe-up / swipe-down action.
                                    if (heldMs < 200L && abs(totalY) >= quickSwipePx && abs(totalX) < tapSlopPx) {
                                        val act = if (totalY < 0f) config.swipeUpAction else config.swipeDownAction
                                        if (act != HandleQuickAction.NONE) {
                                            handled = true
                                            handlePressed.value = false
                                            if (config.hapticsEnabled) pentasHaptics.play(HapticToken.SuccessCelebration)
                                            runQuickAction(act)
                                            continue
                                        }
                                    }
                                    // Hold-and-drag detaches into smooth floating reposition mode.
                                    if (abs(totalY) >= floatTriggerPx || (heldMs >= 220L && abs(totalX) + abs(totalY) >= tapSlopPx)) {
                                        isFloating = true
                                        beginFloating()
                                        if (config.hapticsEnabled) pentasHaptics.play(HapticToken.ThumbGrab)
                                    }
                                }

                                if (isFloating) {
                                    handleParams.x = (handleParams.x + delta.x.roundToInt()).coerceIn(0, maxHandleX())
                                    handleParams.y = (handleParams.y + delta.y.roundToInt()).coerceIn(0, maxHandleY())
                                    handle?.let { runCatching { wm.updateViewLayout(it, handleParams) } }
                                }
                            }
                        }
                    }
                },
            contentAlignment = when {
                floating -> Alignment.Center
                left -> Alignment.CenterStart
                else -> Alignment.CenterEnd
            },
        ) {
            HandleVisual(
                style = config.style,
                onLeft = left,
                isIdle = isIdle,
                pressed = pressed,
                floating = floating,
                config = config,
                telemetry = telemetry,
            )
        }
    }

    // ── panel (multi-theme with SIDE_EDGE & BOTTOM_CENTER anchor) ───────

    private fun showPanel() {
        if (panel != null) return
        closing.value = false
        overlay.brightness.start()
        overlay.fps.start()
        overlay.bus.start()
        overlay.media.start()
        overlay.record.connect()
        state.home()
        val v = overlayView(context, settings) {
            CompositionLocalProvider(
                LocalOverlay provides overlay,
                LocalTunerPreview provides state.tunerPreview,
            ) { PanelWindow() }
        }
        ignoreOutsideUntilMs = SystemClock.uptimeMillis() + 350L
        v.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE &&
                SystemClock.uptimeMillis() >= ignoreOutsideUntilMs &&
                !state.comparing.value &&
                !overlay.widgets.editing.value
            ) close()
            false
        }
        panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
        panelParams.height = WindowManager.LayoutParams.MATCH_PARENT
        panelParams.gravity = Gravity.CENTER
        panelParams.x = 0
        panelParams.y = 0
        val blur = if (settings.enableWindowBlur) 32 else 0
        panelParams.flags = panelParams.flags or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (blur > 0) {
            panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            panelParams.blurBehindRadius = blur
        } else {
            panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            panelParams.blurBehindRadius = 0
        }
        runCatching {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            wm.addView(v, panelParams)
            panel = v
            overlay.widgets.panelOpen.value = true
            handle?.visibility = View.GONE
        }.onFailure {
            overlay.widgets.panelOpen.value = false
            releasePanelSources()
        }
        main.removeCallbacks(goIdle)
    }

    /** Animates the panel out; the delayed removal covers a frame clock that never ticks. */
    fun close() {
        if (panel == null) return
        if (!closing.value && settings.handleHaptics) {
            haptics.play(HapticToken.PanelDismiss)
        }
        closing.value = true
        main.removeCallbacks(forceRemove)
        main.postDelayed(forceRemove, CLOSE_TIMEOUT_MS)
    }

    private fun removePanel() {
        main.removeCallbacks(forceRemove)
        val v = panel ?: return
        panel = null
        runCatching { wm.removeViewImmediate(v) }
        releasePanelSources()
        state.keyboard.value = false
        state.reset()
        overlay.widgets.editing.value = false
        overlay.widgets.panelOpen.value = false
        if (mode != SidebarMode.MODE_GAME) Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        if (pkg != null) { handle?.visibility = View.VISIBLE; scheduleIdle() }
    }

    private fun releasePanelSources() {
        overlay.brightness.dispose()
        overlay.fps.dispose()
        overlay.bus.stop()
        overlay.media.stop()
        overlay.record.disconnect()
    }

    private fun updatePanelLayout(focusable: Boolean, editWidgets: Boolean, bottomCockpit: Boolean, left: Boolean) {
        val v = panel ?: return
        val nf = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val wo = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val density = context.resources.displayMetrics.density
        panelParams.flags = if (focusable) panelParams.flags and nf.inv() else panelParams.flags or nf
        when {
            editWidgets -> {
                panelParams.width = WindowManager.LayoutParams.WRAP_CONTENT
                panelParams.height = WindowManager.LayoutParams.WRAP_CONTENT
                panelParams.gravity = Gravity.CENTER_VERTICAL or if (left) Gravity.START else Gravity.END
                panelParams.x = 0
                panelParams.y = 0
                panelParams.flags = panelParams.flags and wo.inv()
            }

            else -> {
                panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
                panelParams.height = WindowManager.LayoutParams.MATCH_PARENT
                panelParams.gravity = Gravity.CENTER
                panelParams.x = 0
                panelParams.y = 0
                panelParams.flags = panelParams.flags or wo
            }
        }
        runCatching { wm.updateViewLayout(v, panelParams) }
    }

    @Composable
    private fun PanelWindow() {
        HideFromCapture()
        val left by onLeft
        val shut by closing
        val keyboard by state.keyboard
        val comparing by state.comparing
        val editing by overlay.widgets.editing
        val page by state.page
        val metric by state.metric
        val np by overlay.media.now
        val activeThemeId by settings.themeIdState
        val activeTheme = remember(activeThemeId) { overlay.themes.find(activeThemeId) }
        val isBottomCockpit = activeTheme.anchor == OverlayAnchor.BOTTOM_CENTER && page == Page.HOME

        LaunchedEffect(activeThemeId) {
            ignoreOutsideUntilMs = SystemClock.uptimeMillis() + 350L
            closing.value = false
        }
        val compactForEdit = editing && !comparing
        val blurEnabled by settings.enableWindowBlurState
        LaunchedEffect(keyboard, compactForEdit, isBottomCockpit, left, blurEnabled) {
            val radius = if (blurEnabled) 32 else 0
            if (radius > 0) {
                panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                panelParams.blurBehindRadius = radius
            } else {
                panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                panelParams.blurBehindRadius = 0
            }
            updatePanelLayout(keyboard, compactForEdit, isBottomCockpit, left)
        }
        val slide = remember { Animatable(1f) }
        LaunchedEffect(shut) {
            if (shut) {
                slide.animateTo(1f, spring(dampingRatio = 1f, stiffness = 1600f))
                main.post { removePanel() }
            } else {
                slide.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 380f))
            }
        }
        val game = pkg
        if (comparing && game != null) {
            KelirCompare(game, onBack = { state.comparing.value = false }, onDone = { close() })
            return
        }

        val cfg = LocalConfiguration.current
        val isLand = cfg.screenWidthDp > cfg.screenHeightDp
        val maxScreenH = (cfg.screenHeightDp - 16).coerceAtLeast(260)
        val compactHome = activeTheme.id == "yasvara" && page == Page.HOME && metric == null && mode == SidebarMode.MODE_GAME && np == null
        val oemPreferredH = if (page == Page.HOME) activeTheme.preferredHeightDp(isLand) else null
        val desiredHeightDp = oemPreferredH ?: if (compactHome) COMPACT_HOME_DP else FULL_PANEL_DP
        val targetHeight = maxScreenH.coerceAtMost(desiredHeightDp).dp
        val height by animateDpAsState(targetHeight, Kit.default(), label = "panelH")

        val containerMod = if (isBottomCockpit) {
            if (isLand) {
                Modifier
                    .graphicsLayer {
                        translationY = slide.value * 64.dp.toPx()
                        alpha = 1f - slide.value
                    }
                    .pointerInput(Unit) { detectTapGestures { } }
            } else {
                Modifier
                    .graphicsLayer {
                        translationX = slide.value * 120.dp.toPx() * if (left) -1 else 1
                        alpha = 1f - slide.value
                    }
                    .pointerInput(Unit) { detectTapGestures { } }
            }
        } else {
            Modifier
                .padding(horizontal = 8.dp)
                .height(height)
                .graphicsLayer {
                    translationX = slide.value * 120.dp.toPx() * if (left) -1 else 1
                    alpha = 1f - slide.value
                }
                .pointerInput(Unit) { detectTapGestures { } }
        }

        @Composable
        fun ThemeContent() {
            if (page == Page.HOME) {
                activeTheme.Render(mode = mode, onLeft = left, close = ::close)
            } else {
                // Shared Pentas sub-pages (Tuner, Widgets, Battery, Wi-Fi, BT, Record, Edit, Apps)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (left) {
                        Rail(::close)
                        Panel(mode)
                        if (isLand && page == Page.TUNER) {
                            TunerPreviewCard(state.tunerPreview, Modifier.width(308.dp))
                        }
                    } else {
                        if (isLand && page == Page.TUNER) {
                            TunerPreviewCard(state.tunerPreview, Modifier.width(308.dp))
                        }
                        Panel(mode)
                        Rail(::close)
                    }
                }
            }
        }

        if (compactForEdit) {
            Box(containerMod) { ThemeContent() }
        } else {
            val scrimMod = if (isBottomCockpit) {
                val scrimAlpha = (1f - slide.value).coerceIn(0f, 1f)
                Modifier.drawBehind {
                    val dark = androidx.compose.ui.graphics.Color(0xB3000000).copy(alpha = 0.70f * scrimAlpha)
                    val clear = androidx.compose.ui.graphics.Color.Transparent
                    val brush = when {
                        isLand -> androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to clear,
                            0.42f to clear,
                            0.78f to dark,
                            1f to dark,
                        )
                        left -> androidx.compose.ui.graphics.Brush.horizontalGradient(
                            0f to dark,
                            0.36f to dark,
                            0.78f to clear,
                            1f to clear,
                        )
                        else -> androidx.compose.ui.graphics.Brush.horizontalGradient(
                            0f to clear,
                            0.22f to clear,
                            0.64f to dark,
                            1f to dark,
                        )
                    }
                    drawRect(brush)
                }
            } else {
                Modifier
            }
            Box(
                Modifier.fillMaxSize().then(scrimMod).pointerInput(Unit) {
                    detectTapGestures {
                        if (SystemClock.uptimeMillis() >= ignoreOutsideUntilMs) close()
                    }
                },
            ) {
                val align = when {
                    isBottomCockpit && isLand -> Alignment.BottomCenter
                    left -> Alignment.CenterStart
                    else -> Alignment.CenterEnd
                }
                Box(Modifier.align(align).then(containerMod)) { ThemeContent() }
                if (!isLand && page == Page.TUNER && state.tunerPreview.active != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .pointerInput(Unit) { detectTapGestures { } },
                    ) {
                        TunerPreviewCard(state.tunerPreview, Modifier.width(320.dp))
                    }
                }
            }
        }
    }

    companion object {
        /** PenguinOS DisplayPolicy's gesture lock (Settings.Secure int). */
        const val KEY_GESTURE_LOCK = "ax_gaming_gesture_lock"
        val GESTURE_LOCK = Ledger.Target.SecureSetting(KEY_GESTURE_LOCK, "0")
        private const val CLOSE_TIMEOUT_MS = 500L
        private const val SNAP_MS = 240L
        private const val FULL_PANEL_DP = 388
        private const val COMPACT_HOME_DP = 330
    }
}
