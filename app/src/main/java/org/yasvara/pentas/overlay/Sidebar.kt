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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.yasvara.pentas.overlay.capture.GameScreenshotUtil
import org.yasvara.pentas.overlay.capture.ScreenshotUtil
import org.yasvara.pentas.overlay.handle.HandleQuickAction
import org.yasvara.pentas.overlay.handle.HandleTelemetry
import org.yasvara.pentas.overlay.handle.HandleVisual
import org.yasvara.pentas.overlay.handle.rememberHandleConfig
import org.yasvara.pentas.overlay.theme.OverlayAnchor
import org.yasvara.pentas.session.SidebarMode
import org.yasvara.pentas.thermal.ThermalNodes
import org.yasvara.pentas.thermal.ThermalProfiles
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.PentasHaptics
import org.yasvara.pentas.ui.tuning.KelirCompare
import org.yasvara.pentas.ui.tuning.LocalTunerPreview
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
    /** [org.yasvara.pentas.overlay.monitor.WidgetOverlay.attachments] when [panel] was added. */
    private var widgetsBelowPanel = 0
    private var scope: CoroutineScope? = null
    private var sourcesJob: kotlinx.coroutines.Job? = null
    private val sourcesLock = Any()
    private var sourcesOn = false
    private var snapAnimator: ValueAnimator? = null

    private data class PanelLayoutKey(
        val focusable: Boolean,
        val editWidgets: Boolean,
        val left: Boolean,
        val blurRadius: Int,
        val touchable: Boolean,
    )
    private var lastLayoutKey: PanelLayoutKey? = null

    private val onLeft = mutableStateOf(false)
    private val idle = mutableStateOf(false)
    private val handlePressed = mutableStateOf(false)
    private val handleFloating = mutableStateOf(false)
    private val panelOpen = mutableStateOf(false)
    private val closing = mutableStateOf(false)
    private var ignoreOutsideUntilMs = 0L
    private var mode = SidebarMode.MODE_NONE
    private var pkg: String? = null

    private val goIdle = Runnable { idle.value = true }
    private val forceRemove = Runnable { hidePanel() }
    private val prewarmPanel = Runnable {
        if (pkg != null && panel == null && !panelOpen.value) {
            ensurePanelAttached(visible = false)
        }
    }

    fun start(packageName: String, sessionMode: Int) {
        destroyPanel()
        snapAnimator?.cancel(); snapAnimator = null
        scope?.cancel(); scope = null
        main.removeCallbacks(prewarmPanel)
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
            // So the first opening has its apps too.
            s.launch { overlay.shortcuts.loadRail(sessionMode, packageName) }
        }
        scheduleIdle()
        main.postDelayed(prewarmPanel, PREWARM_DELAY_MS)
        GameScreenshotUtil.registerOverlay(hide = { setVisible(false) }, show = { setVisible(true) })
    }

    fun modeChanged(sessionMode: Int) {
        mode = sessionMode
        state.home()
        applyGestureLock(settings.lockBottomGesture)
    }

    fun end() {
        snapAnimator?.cancel(); snapAnimator = null
        main.removeCallbacksAndMessages(null)
        destroyPanel()
        handle?.let { runCatching { wm.removeViewImmediate(it) } }
        handle = null
        scope?.cancel(); scope = null
        applyGestureLock(false)
        pkg = null
        mode = SidebarMode.MODE_NONE
    }

    fun onConfigurationChanged() {
        snapAnimator?.cancel(); snapAnimator = null
        main.removeCallbacks(prewarmPanel)
        destroyPanel()
        handleFloating.value = false
        handlePressed.value = false
        handleParams.y = handleParams.y.coerceIn(0, maxHandleY())
        dock()
        handle?.let { runCatching { wm.updateViewLayout(it, handleParams) } }
        overlay.widgets.onConfigurationChanged()
        if (pkg != null) main.postDelayed(prewarmPanel, PREWARM_DELAY_MS)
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
        handle?.visibility = if (visible && panelOpen.value) View.GONE else v
        panel?.visibility = if (visible && panelOpen.value) View.VISIBLE else View.GONE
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
        val telemetry = if (config.style.category == "Telemetry") {
            val snap by overlay.bus.snapshot.collectAsState()
            val fpsList by overlay.fps.realFpsHistory.collectAsState()
            HandleTelemetry(
                fps = (fpsList.lastOrNull() ?: 60f).roundToInt(),
                tempC = snap.cpuTempC,
                batteryPct = snap.batteryCapacity,
            )
        } else {
            DEFAULT_HANDLE_TELEMETRY
        }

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

    private fun ensurePanelAttached(visible: Boolean): ComposeView? {
        val existing = panel
        val v = existing ?: overlayView(context, settings) {
            CompositionLocalProvider(
                LocalOverlay provides overlay,
                LocalTunerPreview provides state.tunerPreview,
            ) { PanelWindow() }
        }.also { created ->
            created.setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_OUTSIDE &&
                    panelOpen.value &&
                    SystemClock.uptimeMillis() >= ignoreOutsideUntilMs &&
                    !state.comparing.value &&
                    !overlay.widgets.editing.value
                ) close()
                false
            }
        }
        val blur = if (visible && settings.enableWindowBlur) 32 else 0
        applyPanelParams(
            focusable = false,
            editWidgets = false,
            left = onLeft.value,
            blurRadius = blur,
            touchable = visible,
        )
        v.visibility = if (visible) View.VISIBLE else View.GONE
        return runCatching {
            if (existing == null || !v.isAttachedToWindow) {
                wm.addView(v, panelParams)
                panel = v
                widgetsBelowPanel = overlay.widgets.attachments
            } else {
                wm.updateViewLayout(v, panelParams)
            }
            v
        }.getOrNull()
    }

    private fun applyPanelParams(
        focusable: Boolean,
        editWidgets: Boolean,
        left: Boolean,
        blurRadius: Int,
        touchable: Boolean,
    ): Boolean {
        val key = PanelLayoutKey(focusable, editWidgets, left, blurRadius, touchable)
        if (lastLayoutKey == key) return false
        lastLayoutKey = key
        val nf = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val nt = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val wo = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val bb = WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        panelParams.flags = if (focusable) panelParams.flags and nf.inv() else panelParams.flags or nf
        panelParams.flags = if (touchable) panelParams.flags and nt.inv() else panelParams.flags or nt
        if (blurRadius > 0 && touchable) {
            panelParams.flags = panelParams.flags or bb
            panelParams.blurBehindRadius = blurRadius
        } else {
            panelParams.flags = panelParams.flags and bb.inv()
            panelParams.blurBehindRadius = 0
        }
        if (editWidgets) {
            panelParams.width = WindowManager.LayoutParams.WRAP_CONTENT
            panelParams.height = WindowManager.LayoutParams.WRAP_CONTENT
            panelParams.gravity = Gravity.CENTER_VERTICAL or if (left) Gravity.START else Gravity.END
            panelParams.x = 0
            panelParams.y = 0
            panelParams.flags = panelParams.flags and wo.inv()
        } else {
            panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
            panelParams.height = WindowManager.LayoutParams.MATCH_PARENT
            panelParams.gravity = Gravity.CENTER
            panelParams.x = 0
            panelParams.y = 0
            panelParams.flags = if (touchable) panelParams.flags or wo else panelParams.flags and wo.inv()
        }
        return true
    }

    private fun showPanel() {
        if (panelOpen.value) return
        main.removeCallbacks(prewarmPanel)
        main.removeCallbacks(forceRemove)
        main.removeCallbacks(goIdle)
        closing.value = false
        state.home()
        ignoreOutsideUntilMs = SystemClock.uptimeMillis() + 350L
        panelOpen.value = true
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val attached = ensurePanelAttached(visible = true)
        if (attached == null) {
            panelOpen.value = false
            overlay.widgets.panelOpen.value = false
            return
        }
        overlay.widgets.panelOpen.value = true
        handle?.visibility = View.GONE
        // Start all Binder/sysfs/media/recorder sources off the Main Thread so frame 0 of the
        // opening spring animation never stalls on IPC.
        sourcesJob?.cancel()
        sourcesJob = scope?.launch(Dispatchers.IO) { startPanelSources() }
    }

    /** Animates the panel out; the delayed removal covers a frame clock that never ticks. */
    fun close() {
        if (!panelOpen.value) return
        if (!closing.value && settings.handleHaptics) {
            haptics.play(HapticToken.PanelDismiss)
        }
        closing.value = true
        main.removeCallbacks(forceRemove)
        main.postDelayed(forceRemove, CLOSE_TIMEOUT_MS)
    }

    /** Hides the panel while keeping the ComposeView warm (View.GONE drops the BLAST surface). */
    private fun hidePanel() {
        main.removeCallbacks(forceRemove)
        sourcesJob?.cancel(); sourcesJob = null
        val wasOpen = panelOpen.value
        panelOpen.value = false
        closing.value = false
        panel?.let { v ->
            v.visibility = View.GONE
            if (v.isAttachedToWindow && applyPanelParams(
                    focusable = false,
                    editWidgets = false,
                    left = onLeft.value,
                    blurRadius = 0,
                    touchable = false,
                )
            ) {
                runCatching { wm.updateViewLayout(v, panelParams) }
            }
        }
        if (wasOpen) {
            scope?.launch(Dispatchers.IO) { releasePanelSources() }
        }
        state.keyboard.value = false
        state.reset()
        overlay.widgets.editing.value = false
        overlay.widgets.panelOpen.value = false
        if (mode != SidebarMode.MODE_GAME) Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        if (pkg != null) { handle?.visibility = View.VISIBLE; scheduleIdle() }
        // A widget turned on meanwhile is above the panel now: add the panel again, on top.
        if (panel != null && overlay.widgets.attachments != widgetsBelowPanel) {
            destroyPanel()
            if (pkg != null) main.postDelayed(prewarmPanel, PREWARM_DELAY_MS)
        }
    }

    /** Tears down the panel ComposeView completely on session end or configuration change. */
    private fun destroyPanel() {
        main.removeCallbacks(forceRemove)
        sourcesJob?.cancel(); sourcesJob = null
        panelOpen.value = false
        closing.value = false
        val v = panel
        panel = null
        lastLayoutKey = null
        if (v != null) {
            runCatching { wm.removeViewImmediate(v) }
        }
        releasePanelSources()
        state.keyboard.value = false
        state.reset()
        overlay.widgets.editing.value = false
        overlay.widgets.panelOpen.value = false
        if (mode != SidebarMode.MODE_GAME) Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        if (pkg != null) { handle?.visibility = View.VISIBLE; scheduleIdle() }
    }

    /**
     * The panel's sources are counted: the widgets and stats recording share them. Starting and
     * releasing run on IO threads in any order, so each start is paired with exactly one release.
     */
    private fun CoroutineScope.startPanelSources() {
        synchronized(sourcesLock) {
            // Canceled: the panel closed before this ran, and there will be nothing to release.
            if (sourcesOn || !isActive) return
            sourcesOn = true
            overlay.bus.start()
            overlay.fps.start()
            overlay.brightness.start()
            overlay.media.start()
            overlay.record.connect()
        }
    }

    private fun releasePanelSources() {
        synchronized(sourcesLock) {
            if (!sourcesOn) return
            sourcesOn = false
            overlay.brightness.dispose()
            overlay.fps.dispose()
            overlay.bus.stop()
            overlay.media.stop()
            overlay.record.disconnect()
        }
    }

    private fun updatePanelLayout(focusable: Boolean, editWidgets: Boolean, blurRadius: Int, left: Boolean) {
        val v = panel ?: return
        if (!panelOpen.value || !v.isAttachedToWindow) return
        if (applyPanelParams(focusable, editWidgets, left, blurRadius, touchable = true)) {
            runCatching { wm.updateViewLayout(v, panelParams) }
        }
    }

    @Composable
    private fun PanelWindow() {
        HideFromCapture()
        val open by panelOpen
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
        LaunchedEffect(open, page) {
            if (open && page == Page.WIDGETS) {
                // Defer WindowManager drag-hitbox activation until after the 200ms page slide
                // finishes so Frame 1 of opening On-screen widgets never stalls on Binder IPC.
                delay(220)
                overlay.widgets.editing.value = true
            } else {
                overlay.widgets.editing.value = false
            }
        }
        val compactForEdit = editing && !comparing
        val blurEnabled by settings.enableWindowBlurState
        LaunchedEffect(open, keyboard, compactForEdit, isBottomCockpit, left, blurEnabled) {
            if (!open) return@LaunchedEffect
            val radius = if (blurEnabled && !compactForEdit) 32 else 0
            updatePanelLayout(keyboard, compactForEdit, radius, left)
        }
        val slide = remember { Animatable(1f) }
        LaunchedEffect(open, shut) {
            when {
                !open -> slide.snapTo(1f)
                shut -> {
                    slide.animateTo(1f, PanelCloseSpring)
                    main.post { hidePanel() }
                }
                else -> {
                    slide.snapTo(1f)
                    slide.animateTo(0f, PanelOpenSpring)
                }
            }
        }
        // The window stays warm between openings, its content doesn't: composed while hidden, the
        // tiles, cards and animations would keep polling and drawing through the whole game.
        if (!open) return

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

        PanelChrome(
            isBottomCockpit = isBottomCockpit,
            isLand = isLand,
            onLeft = left,
            compactForEdit = compactForEdit,
            panelHeight = height,
            slideProgress = { slide.value },
            showPortraitTunerPreview = !isLand && page == Page.TUNER && state.tunerPreview.active != null,
            tunerPreview = state.tunerPreview,
            onOutsideTap = {
                if (SystemClock.uptimeMillis() >= ignoreOutsideUntilMs) close()
            },
        ) {
            if (page == Page.HOME) {
                activeTheme.Render(mode = mode, onLeft = left, close = ::close)
            } else {
                PanelSubpageContent(
                    mode = mode,
                    onLeft = left,
                    isLand = isLand,
                    page = page,
                    tunerPreview = state.tunerPreview,
                    onClose = ::close,
                )
            }
        }
    }

    companion object {
        /** PenguinOS DisplayPolicy's gesture lock (Settings.Secure int). */
        const val KEY_GESTURE_LOCK = "ax_gaming_gesture_lock"
        val GESTURE_LOCK = Ledger.Target.SecureSetting(KEY_GESTURE_LOCK, "0")
        private const val CLOSE_TIMEOUT_MS = 500L
        private const val SNAP_MS = 240L
        private const val PREWARM_DELAY_MS = 1200L
        private const val FULL_PANEL_DP = 388
        private const val COMPACT_HOME_DP = 330
        private val DEFAULT_HANDLE_TELEMETRY = HandleTelemetry()
    }
}
