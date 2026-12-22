/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.touch

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Immutable telemetry snapshot polled from [TouchDebuggerGlView] by the floating HUD. */
data class TouchLabMetrics(
    val liveHz: Int = 0,
    val peakHz: Int = 0,
    val gpuFps: Int = 0,
    val avgDeltaUs: Int = 0,
    val minDtUs: Int = 0,
    val maxDtUs: Int = 0,
    val stallCount: Int = 0,
    val jitterRmsPx: Float = -1f,
    val linearityErrorPx: Float = -1f,
    val edgeCellsHit: Int = 0,
    val edgeCellsTotal: Int = 110,
    val activeFingers: Int = 0,
    val minX: Int = -1,
    val maxX: Int = -1,
    val minY: Int = -1,
    val maxY: Int = -1,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val tapCount: Int = 0,
    val sampleCount: Int = 0,
    val downLatencyUs: Int = -1,
    val peakConcurrentFingers: Int = 0,
    val clawDropCount: Int = 0,
    val clawSwapCount: Int = 0,
    val clawMinFingerHz: Int = 0,
)

/**
 * Pure-GPU OpenGL ES 3.0 [GLSurfaceView] touch tracker (Touch Lab 2.0) running on a dedicated
 * GL thread at locked display VSYNC (`RENDERMODE_CONTINUOUSLY`).
 *
 * - **Zero-allocation, lock-minimal touch ingestion**: `onTouchEvent` writes raw + historical
 *   nanosecond samples directly into pre-allocated primitive ring buffers (`10 slots × 16384 pts`)
 *   with zero object allocations and zero main-thread `invalidate()` calls.
 * - **5–6 draw calls per frame on Adreno GPU**:
 *   1. Full-screen `18×39` sensor grid + `GL_R8` emerald border heatmap (1 draw call).
 *   2. Dashed `60px` keyboard edge guides + live edge reachability bars (1 draw call).
 *   3. Multi-finger anti-aliased glowing ribbon trails via `GL_STREAM_DRAW` VBO (1 draw call).
 *   4. GPU SDF anti-aliased historical sample dots via `GL_POINTS` (1 draw call, toggleable).
 *   5. Active fingertip 3-ring pulsing radial halos via `GL_POINTS` (1 draw call).
 *   6. Active fingertip full-screen hairline crosshairs via `GL_LINES` (1 draw call).
 */
class TouchDebuggerGlView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    companion object {
        private const val TAG = "TouchDebuggerGlView"

        private const val MAX_SLOTS = 10
        private const val RING_CAPACITY = 16384
        private const val MAX_RENDER_POINTS_PER_SLOT = 512
        private const val MIN_SEGMENT_LEN_SQ = 2.25f // skip < 1.5 px sub-pixel segments
        private const val SENSOR_COLS_PORTRAIT = 18
        private const val SENSOR_ROWS_PORTRAIT = 39
        private const val BORDER_CELL_COUNT =
            (SENSOR_COLS_PORTRAIT + SENSOR_ROWS_PORTRAIT) * 2 - 4 // 110
        private const val EDGE_GUIDE_PX = 60f

        private const val JITTER_WINDOW_SAMPLES = 32
        private const val JITTER_MAX_SPAN_PX = 8f
        private const val LINEARITY_MIN_LENGTH_PX = 200f
        private const val STALL_THRESHOLD_US = 12_000

        private const val CLAW_DROP_WINDOW_NS = 80_000_000L
        private const val CLAW_DROP_DIST_SQ = 6400f
        private const val CLAW_SWAP_JUMP_SQ = 14400f
        private const val CLAW_SWAP_MATCH_SQ = 6400f
        private const val CLAW_HZ_WINDOW_NS = 250_000_000L

        // Trail ribbon: capped to most recent 512 pts/slot × 6 verts/segment × 5 floats/vert
        private const val MAX_TRAIL_SEGMENTS = MAX_SLOTS * (MAX_RENDER_POINTS_PER_SLOT - 1)
        private const val TRAIL_FLOATS_PER_VERT = 5
        private const val MAX_TRAIL_VERTS = MAX_TRAIL_SEGMENTS * 6

        // Sample dots: capped to most recent 512 pts/slot × 4 floats/point (x, y, age, slot)
        private const val MAX_DOT_POINTS = MAX_SLOTS * MAX_RENDER_POINTS_PER_SLOT
        private const val DOT_FLOATS_PER_VERT = 4

        // Active halos: 3 floats/point (x, y, slot)
        private const val HALO_FLOATS_PER_VERT = 3

        // Active crosshairs: 4 verts/finger × 3 floats/vert (x, y, slot)
        private const val CROSSHAIR_FLOATS_PER_VERT = 3
        private const val MAX_CROSSHAIR_VERTS = MAX_SLOTS * 4

        // Guides + reachability bars: 7 lines × 2 verts × 7 floats (x, y, r, g, b, a, dashCoord)
        private const val GUIDE_FLOATS_PER_VERT = 7
        private const val MAX_GUIDE_VERTS = 14

        /** Expressive M3E neon-pastel palette for pointer slots 0..9 (normalized RGB). */
        private val SLOT_PALETTE_RGB = floatArrayOf(
            92f / 255f, 225f / 255f, 255f / 255f, // 0: Electric Cyan
            95f / 255f, 245f / 255f, 168f / 255f, // 1: Mint Emerald
            255f / 255f, 190f / 255f, 92f / 255f, // 2: Warm Apricot
            255f / 255f, 107f / 255f, 157f / 255f, // 3: Rose Coral
            200f / 255f, 162f / 255f, 255f / 255f, // 4: Lavender
            255f / 255f, 138f / 255f, 101f / 255f, // 5: Tangerine
            77f / 255f, 232f / 255f, 212f / 255f, // 6: Aqua Teal
            255f / 255f, 224f / 255f, 102f / 255f, // 7: Butter Gold
            130f / 255f, 177f / 255f, 255f / 255f, // 8: Periwinkle
            234f / 255f, 128f / 255f, 252f / 255f, // 9: Orchid
        )
    }

    private val density = resources.displayMetrics.density
    private val meter = RateMeter()
    private val dataLock = Any()

    // Per-slot active state (slots 0..9)
    private val slotActive = BooleanArray(MAX_SLOTS)
    private val slotPointerId = IntArray(MAX_SLOTS) { MotionEvent.INVALID_POINTER_ID }
    private val slotX = FloatArray(MAX_SLOTS)
    private val slotY = FloatArray(MAX_SLOTS)

    // Allocation-free ring buffers per slot (10 × 16384)
    private val trailX = Array(MAX_SLOTS) { FloatArray(RING_CAPACITY) }
    private val trailY = Array(MAX_SLOTS) { FloatArray(RING_CAPACITY) }
    private val trailBreak = Array(MAX_SLOTS) { BooleanArray(RING_CAPACITY) }
    private val trailHead = IntArray(MAX_SLOTS)
    private val trailCount = IntArray(MAX_SLOTS)

    // Primary pointer tracking for nanosecond RateMeter & Δt/stall telemetry (UI thread only)
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastPrimaryEventNs = -1L
    private var overallPeakHz = 0
    private var minDtUs = Int.MAX_VALUE
    private var maxDtUs = 0
    private var stallCount = 0
    private var totalSamples = 0
    private var tapCount = 0

    // Real-time touch quality telemetry (UI thread only)
    private var lastJitterRmsPx = -1f
    private var lastLinearityErrorPx = -1f
    private var lastDownLatencyUs = -1

    // Zero-allocation multi-finger claw telemetry (UI thread only)
    private var peakConcurrentFingers = 0
    private var clawDropCount = 0
    private var clawSwapCount = 0
    private var clawMinFingerHz = 0
    private val clawWindowStartNs = LongArray(MAX_SLOTS)
    private val clawWindowSamples = IntArray(MAX_SLOTS)
    private val clawSlotHz = IntArray(MAX_SLOTS)
    private val clawPrevX = FloatArray(MAX_SLOTS)
    private val clawPrevY = FloatArray(MAX_SLOTS)
    private val clawHasPrevPos = BooleanArray(MAX_SLOTS)
    private val clawCurX = FloatArray(MAX_SLOTS)
    private val clawCurY = FloatArray(MAX_SLOTS)
    private val clawCurPresent = BooleanArray(MAX_SLOTS)
    private val clawRecentUpX = FloatArray(MAX_SLOTS)
    private val clawRecentUpY = FloatArray(MAX_SLOTS)
    private val clawRecentUpNs = LongArray(MAX_SLOTS)

    // 18×39 perimeter border-cell coverage (canonical portrait indexing: pr * 18 + pc)
    private val borderCellHit = BooleanArray(SENSOR_COLS_PORTRAIT * SENSOR_ROWS_PORTRAIT)
    private var borderHitCount = 0

    // Edge reachability bounds
    private var hasBounds = false
    private var minX = Float.MAX_VALUE
    private var maxX = -Float.MAX_VALUE
    private var minY = Float.MAX_VALUE
    private var maxY = -Float.MAX_VALUE

    // Dirty version counters for zero-redundancy GL uploads
    @Volatile
    private var trailVersion = 0L

    @Volatile
    private var borderVersion = 0L

    // Live GPU FPS measured on the GL thread
    @Volatile
    private var currentGpuFps = 0

    @Volatile
    var showGrid: Boolean = true

    @Volatile
    var showDots: Boolean = true

    private val renderer = PureGpuRenderer()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    /** Wipes all trails and resets telemetry, edge reachability, and border coverage. */
    fun clear() {
        synchronized(dataLock) {
            for (s in 0 until MAX_SLOTS) {
                trailHead[s] = 0
                trailCount[s] = 0
            }
            borderCellHit.fill(false)
            borderHitCount = 0
            hasBounds = false
            minX = Float.MAX_VALUE
            maxX = -Float.MAX_VALUE
            minY = Float.MAX_VALUE
            maxY = -Float.MAX_VALUE
            trailVersion++
            borderVersion++
        }
        overallPeakHz = 0
        minDtUs = Int.MAX_VALUE
        maxDtUs = 0
        stallCount = 0
        lastPrimaryEventNs = -1L
        lastJitterRmsPx = -1f
        lastLinearityErrorPx = -1f
        lastDownLatencyUs = -1
        peakConcurrentFingers = 0
        clawDropCount = 0
        clawSwapCount = 0
        clawMinFingerHz = 0
        clawWindowStartNs.fill(0L)
        clawWindowSamples.fill(0)
        clawSlotHz.fill(0)
        clawHasPrevPos.fill(false)
        clawCurPresent.fill(false)
        clawRecentUpNs.fill(0L)
        totalSamples = 0
        tapCount = 0
        meter.reset()
        if (activeFingerCount() == 0) {
            meter.stop()
        }
    }

    /**
     * Returns an immutable telemetry snapshot for the throttled 15 Hz Compose HUD poll loop.
     * Invoked on the main thread (same thread as [onTouchEvent]), so telemetry fields require no
     * extra locking; [TouchLabMetrics.gpuFps] is read from the GL thread's volatile counter.
     */
    fun snapshotMetrics(): TouchLabMetrics {
        if (primaryPointerId != MotionEvent.INVALID_POINTER_ID) {
            val pSlot = findSlot(primaryPointerId)
            if (pSlot >= 0) {
                updateStrokeTelemetry(pSlot)
            }
        }
        val active = activeFingerCount()
        val live = if (active > 0) meter.instantHz else 0
        val avgUs = if (meter.meanDeltaMs > 0f) (meter.meanDeltaMs * 1000f).roundToInt() else 0

        return TouchLabMetrics(
            liveHz = live,
            peakHz = max(overallPeakHz, meter.peakHz),
            gpuFps = currentGpuFps,
            avgDeltaUs = avgUs,
            minDtUs = if (minDtUs == Int.MAX_VALUE) 0 else minDtUs,
            maxDtUs = maxDtUs,
            stallCount = stallCount,
            jitterRmsPx = lastJitterRmsPx,
            linearityErrorPx = lastLinearityErrorPx,
            edgeCellsHit = borderHitCount,
            edgeCellsTotal = BORDER_CELL_COUNT,
            activeFingers = active,
            minX = if (hasBounds) minX.roundToInt().coerceAtLeast(0) else -1,
            maxX = if (hasBounds) maxX.roundToInt().coerceAtLeast(0) else -1,
            minY = if (hasBounds) minY.roundToInt().coerceAtLeast(0) else -1,
            maxY = if (hasBounds) maxY.roundToInt().coerceAtLeast(0) else -1,
            widthPx = width,
            heightPx = height,
            tapCount = tapCount,
            sampleCount = totalSamples,
            downLatencyUs = lastDownLatencyUs,
            peakConcurrentFingers = peakConcurrentFingers,
            clawDropCount = clawDropCount,
            clawSwapCount = clawSwapCount,
            clawMinFingerHz = clawMinFingerHz,
        )
    }

    // ── Raw zero-allocation MotionEvent capture (NO invalidate()) ─────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val nowSysNs = System.nanoTime()
                val nowNs = event.eventTimeNanos
                lastDownLatencyUs = ((nowSysNs - nowNs + 500L) / 1_000L)
                    .coerceIn(0L, Int.MAX_VALUE.toLong())
                    .toInt()
                if (event.pointerCount > peakConcurrentFingers) {
                    peakConcurrentFingers = event.pointerCount
                }
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                var downSlot = -1
                synchronized(dataLock) {
                    val slot = allocateSlot(pid)
                    if (slot >= 0) {
                        downSlot = slot
                        slotActive[slot] = true
                        slotPointerId[slot] = pid
                        slotX[slot] = x
                        slotY[slot] = y
                        appendSampleLocked(slot, x, y, strokeBreak = true)
                        recordBoundsLocked(x, y)
                        trailVersion++
                    }
                }
                if (downSlot >= 0) {
                    clawWindowStartNs[downSlot] = nowNs
                    clawWindowSamples[downSlot] = 0
                    clawSlotHz[downSlot] = 0
                    clawPrevX[downSlot] = x
                    clawPrevY[downSlot] = y
                    clawHasPrevPos[downSlot] = true
                }
                primaryPointerId = pid
                meter.reset()
                lastPrimaryEventNs = nowNs
                meter.addSampleNanos(nowNs)
                meter.addDispatchNanos(nowNs)
                meter.updateNanos(nowNs)
                totalSamples++
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val nowSysNs = System.nanoTime()
                val nowNs = event.eventTimeNanos
                lastDownLatencyUs = ((nowSysNs - nowNs + 500L) / 1_000L)
                    .coerceIn(0L, Int.MAX_VALUE.toLong())
                    .toInt()
                if (event.pointerCount > peakConcurrentFingers) {
                    peakConcurrentFingers = event.pointerCount
                }
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (event.pointerCount >= 3 || peakConcurrentFingers >= 4) {
                    for (s in 0 until MAX_SLOTS) {
                        val upNs = clawRecentUpNs[s]
                        if (upNs > 0L && nowNs - upNs in 1L..CLAW_DROP_WINDOW_NS) {
                            val ddx = x - clawRecentUpX[s]
                            val ddy = y - clawRecentUpY[s]
                            if (ddx * ddx + ddy * ddy <= CLAW_DROP_DIST_SQ) {
                                clawDropCount++
                                clawRecentUpNs[s] = 0L
                                break
                            }
                        }
                    }
                }
                var downSlot = -1
                synchronized(dataLock) {
                    val slot = allocateSlot(pid)
                    if (slot >= 0) {
                        downSlot = slot
                        slotActive[slot] = true
                        slotPointerId[slot] = pid
                        slotX[slot] = x
                        slotY[slot] = y
                        appendSampleLocked(slot, x, y, strokeBreak = true)
                        recordBoundsLocked(x, y)
                        trailVersion++
                    }
                }
                if (downSlot >= 0) {
                    clawWindowStartNs[downSlot] = nowNs
                    clawWindowSamples[downSlot] = 0
                    clawSlotHz[downSlot] = 0
                    clawPrevX[downSlot] = x
                    clawPrevY[downSlot] = y
                    clawHasPrevPos[downSlot] = true
                }
                if (primaryPointerId == MotionEvent.INVALID_POINTER_ID) {
                    primaryPointerId = pid
                    meter.reset()
                    lastPrimaryEventNs = nowNs
                    meter.addSampleNanos(nowNs)
                    meter.addDispatchNanos(nowNs)
                    meter.updateNanos(nowNs)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val histSize = event.historySize
                val pointerCount = event.pointerCount
                val nowNs = event.eventTimeNanos
                if (pointerCount > peakConcurrentFingers) {
                    peakConcurrentFingers = pointerCount
                }
                clawCurPresent.fill(false)

                synchronized(dataLock) {
                    for (p in 0 until pointerCount) {
                        val pid = event.getPointerId(p)
                        val slot = findOrAllocateSlot(pid)
                        if (slot < 0) continue
                        for (h in 0 until histSize) {
                            val hx = event.getHistoricalX(p, h)
                            val hy = event.getHistoricalY(p, h)
                            appendSampleLocked(slot, hx, hy, strokeBreak = false)
                            recordBoundsLocked(hx, hy)
                        }
                        val cx = event.getX(p)
                        val cy = event.getY(p)
                        slotActive[slot] = true
                        slotX[slot] = cx
                        slotY[slot] = cy
                        clawCurPresent[slot] = true
                        clawCurX[slot] = cx
                        clawCurY[slot] = cy
                        appendSampleLocked(slot, cx, cy, strokeBreak = false)
                        recordBoundsLocked(cx, cy)
                    }
                    trailVersion++
                }

                // Zero-allocation per-finger claw Hz & ID-swap detection (UI thread)
                val sampleBatch = histSize + 1
                for (s in 0 until MAX_SLOTS) {
                    if (!clawCurPresent[s]) continue
                    val winStart = clawWindowStartNs[s]
                    if (winStart == 0L) {
                        clawWindowStartNs[s] = nowNs
                        clawWindowSamples[s] = sampleBatch
                    } else {
                        clawWindowSamples[s] += sampleBatch
                        val elapsed = nowNs - winStart
                        if (elapsed >= CLAW_HZ_WINDOW_NS) {
                            clawSlotHz[s] = ((clawWindowSamples[s] * 1_000_000_000L + elapsed / 2L) / elapsed).toInt()
                            clawWindowStartNs[s] = nowNs
                            clawWindowSamples[s] = 0
                        }
                    }
                }
                if (pointerCount >= 2) {
                    for (a in 0 until MAX_SLOTS) {
                        if (!clawCurPresent[a] || !clawHasPrevPos[a]) continue
                        val adx = clawCurX[a] - clawPrevX[a]
                        val ady = clawCurY[a] - clawPrevY[a]
                        if (adx * adx + ady * ady <= CLAW_SWAP_JUMP_SQ) continue
                        for (b in a + 1 until MAX_SLOTS) {
                            if (!clawCurPresent[b] || !clawHasPrevPos[b]) continue
                            val bdx = clawCurX[b] - clawPrevX[b]
                            val bdy = clawCurY[b] - clawPrevY[b]
                            if (bdx * bdx + bdy * bdy <= CLAW_SWAP_JUMP_SQ) continue
                            val abx = clawCurX[a] - clawPrevX[b]
                            val aby = clawCurY[a] - clawPrevY[b]
                            val bax = clawCurX[b] - clawPrevX[a]
                            val bay = clawCurY[b] - clawPrevY[a]
                            if (abx * abx + aby * aby <= CLAW_SWAP_MATCH_SQ &&
                                bax * bax + bay * bay <= CLAW_SWAP_MATCH_SQ
                            ) {
                                clawSwapCount++
                            }
                        }
                    }
                }
                var minHz = Int.MAX_VALUE
                for (s in 0 until MAX_SLOTS) {
                    if (!clawCurPresent[s]) continue
                    clawPrevX[s] = clawCurX[s]
                    clawPrevY[s] = clawCurY[s]
                    clawHasPrevPos[s] = true
                    if (pointerCount >= 4) {
                        val h = clawSlotHz[s]
                        if (h in 1 until minHz) minHz = h
                    }
                }
                if (pointerCount >= 4 && minHz < Int.MAX_VALUE) {
                    clawMinFingerHz = minHz
                }

                // Feed nanosecond timestamps once per event timeline (no multi-finger double-count)
                var primaryIdx = if (primaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                    event.findPointerIndex(primaryPointerId)
                } else {
                    -1
                }
                if (primaryIdx < 0 && pointerCount > 0) {
                    primaryPointerId = event.getPointerId(0)
                    primaryIdx = 0
                    meter.reset()
                    lastPrimaryEventNs = -1L
                }
                if (primaryIdx >= 0) {
                    for (h in 0 until histSize) {
                        val hNs = event.getHistoricalEventTimeNanos(h)
                        recordPrimaryDeltaNanos(hNs)
                        meter.addSampleNanos(hNs)
                        totalSamples++
                    }
                    recordPrimaryDeltaNanos(nowNs)
                    meter.addSampleNanos(nowNs)
                    meter.addDispatchNanos(nowNs)
                    meter.updateNanos(nowNs)
                    totalSamples++
                    if (meter.peakHz > overallPeakHz) {
                        overallPeakHz = meter.peakHz
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIdx = event.actionIndex
                val upPid = event.getPointerId(upIdx)
                val ux = event.getX(upIdx)
                val uy = event.getY(upIdx)
                var telemetrySlot = -1
                var liftedSlot = -1
                synchronized(dataLock) {
                    val upSlot = findSlot(upPid)
                    if (upSlot >= 0) {
                        liftedSlot = upSlot
                        appendSampleLocked(upSlot, ux, uy, strokeBreak = false)
                        recordBoundsLocked(ux, uy)
                        if (upPid == primaryPointerId) {
                            telemetrySlot = upSlot
                        }
                        slotActive[upSlot] = false
                        slotPointerId[upSlot] = MotionEvent.INVALID_POINTER_ID
                        trailVersion++
                    }
                }
                if (liftedSlot >= 0) {
                    clawRecentUpX[liftedSlot] = ux
                    clawRecentUpY[liftedSlot] = uy
                    clawRecentUpNs[liftedSlot] = event.eventTimeNanos
                    clawHasPrevPos[liftedSlot] = false
                    clawSlotHz[liftedSlot] = 0
                    clawWindowStartNs[liftedSlot] = 0L
                    clawWindowSamples[liftedSlot] = 0
                }
                if (telemetrySlot >= 0) {
                    updateStrokeTelemetry(telemetrySlot)
                }
                tapCount++
                if (upPid == primaryPointerId) {
                    var nextPid = MotionEvent.INVALID_POINTER_ID
                    for (p in 0 until event.pointerCount) {
                        if (p != upIdx) {
                            nextPid = event.getPointerId(p)
                            break
                        }
                    }
                    primaryPointerId = nextPid
                    if (nextPid == MotionEvent.INVALID_POINTER_ID) {
                        lastPrimaryEventNs = -1L
                        meter.stop()
                    } else {
                        meter.reset()
                        val nowNs = event.eventTimeNanos
                        lastPrimaryEventNs = nowNs
                        meter.addSampleNanos(nowNs)
                        meter.addDispatchNanos(nowNs)
                        meter.updateNanos(nowNs)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                var telemetrySlot = -1
                synchronized(dataLock) {
                    if (action == MotionEvent.ACTION_UP) {
                        val upIdx = event.actionIndex
                        val upPid = event.getPointerId(upIdx)
                        val upSlot = findSlot(upPid)
                        if (upSlot >= 0) {
                            val ux = event.getX(upIdx)
                            val uy = event.getY(upIdx)
                            appendSampleLocked(upSlot, ux, uy, strokeBreak = false)
                            recordBoundsLocked(ux, uy)
                            if (upPid == primaryPointerId) {
                                telemetrySlot = upSlot
                            }
                            trailVersion++
                        }
                    }
                    for (s in 0 until MAX_SLOTS) {
                        slotActive[s] = false
                        slotPointerId[s] = MotionEvent.INVALID_POINTER_ID
                    }
                }
                if (action == MotionEvent.ACTION_UP) {
                    if (telemetrySlot >= 0) {
                        updateStrokeTelemetry(telemetrySlot)
                    }
                    tapCount++
                }
                primaryPointerId = MotionEvent.INVALID_POINTER_ID
                lastPrimaryEventNs = -1L
                clawHasPrevPos.fill(false)
                clawSlotHz.fill(0)
                clawWindowStartNs.fill(0L)
                clawWindowSamples.fill(0)
                meter.stop()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }

            else -> return super.onTouchEvent(event)
        }
    }

    private fun recordPrimaryDeltaNanos(timeNs: Long) {
        val prev = lastPrimaryEventNs
        if (prev >= 0L && timeNs > prev) {
            val dtNs = timeNs - prev
            val dtUs = ((dtNs + 500L) / 1_000L)
                .coerceIn(1L, Int.MAX_VALUE.toLong())
                .toInt()
            if (dtUs < minDtUs) minDtUs = dtUs
            if (dtUs > maxDtUs) maxDtUs = dtUs
            if (dtUs > STALL_THRESHOLD_US) stallCount++
        }
        lastPrimaryEventNs = timeNs
    }

    /**
     * Computes stationary RMS jitter (over the last 32 samples when total displacement < 8 px)
     * and active-stroke linearity error (max perpendicular deviation from start→end chord when
     * chord length > 200 px). Allocation-free, invoked at HUD poll cadence & stroke completion.
     */
    private fun updateStrokeTelemetry(slot: Int) {
        val count = trailCount[slot]
        if (count < 2) return

        val xs = trailX[slot]
        val ys = trailY[slot]
        val breaks = trailBreak[slot]
        val head = trailHead[slot]
        val endIdx = (head - 1 + RING_CAPACITY) % RING_CAPACITY

        var strokeLen = 1
        var startIdx = endIdx
        while (strokeLen < count && !breaks[startIdx]) {
            startIdx = (startIdx - 1 + RING_CAPACITY) % RING_CAPACITY
            strokeLen++
        }

        // 1. Stationary Jitter (RMS px) over last 32 samples if total span < 8 px
        if (strokeLen >= JITTER_WINDOW_SAMPLES) {
            var sMinX = Float.MAX_VALUE
            var sMaxX = -Float.MAX_VALUE
            var sMinY = Float.MAX_VALUE
            var sMaxY = -Float.MAX_VALUE
            var sumX = 0.0
            var sumY = 0.0
            val winStart = (head - JITTER_WINDOW_SAMPLES + RING_CAPACITY) % RING_CAPACITY
            for (i in 0 until JITTER_WINDOW_SAMPLES) {
                val idx = (winStart + i) % RING_CAPACITY
                val x = xs[idx]
                val y = ys[idx]
                if (x < sMinX) sMinX = x
                if (x > sMaxX) sMaxX = x
                if (y < sMinY) sMinY = y
                if (y > sMaxY) sMaxY = y
                sumX += x
                sumY += y
            }
            val span = hypot(sMaxX - sMinX, sMaxY - sMinY)
            if (span < JITTER_MAX_SPAN_PX) {
                val meanX = (sumX / JITTER_WINDOW_SAMPLES).toFloat()
                val meanY = (sumY / JITTER_WINDOW_SAMPLES).toFloat()
                var sumSq = 0.0
                for (i in 0 until JITTER_WINDOW_SAMPLES) {
                    val idx = (winStart + i) % RING_CAPACITY
                    val dx = (xs[idx] - meanX).toDouble()
                    val dy = (ys[idx] - meanY).toDouble()
                    sumSq += dx * dx + dy * dy
                }
                lastJitterRmsPx = sqrt(sumSq / JITTER_WINDOW_SAMPLES).toFloat()
            }
        }

        // 2. Line Linearity Error (max perpendicular deviation px) when chord > 200 px
        val x0 = xs[startIdx]
        val y0 = ys[startIdx]
        val x1 = xs[endIdx]
        val y1 = ys[endIdx]
        val dx = (x1 - x0).toDouble()
        val dy = (y1 - y0).toDouble()
        val chordLen = hypot(dx, dy)
        if (chordLen > LINEARITY_MIN_LENGTH_PX) {
            val invChord = 1.0 / chordLen
            var maxDev = 0.0
            for (i in 0 until strokeLen) {
                val idx = (startIdx + i) % RING_CAPACITY
                val dev = abs(dy * (xs[idx] - x0) - dx * (ys[idx] - y0)) * invChord
                if (dev > maxDev) maxDev = dev
            }
            lastLinearityErrorPx = maxDev.toFloat()
        }
    }

    private fun findSlot(pointerId: Int): Int {
        for (s in 0 until MAX_SLOTS) {
            if (slotActive[s] && slotPointerId[s] == pointerId) return s
        }
        return -1
    }

    private fun allocateSlot(pointerId: Int): Int {
        val existing = findSlot(pointerId)
        if (existing >= 0) return existing
        if (pointerId in 0 until MAX_SLOTS && !slotActive[pointerId]) return pointerId
        for (s in 0 until MAX_SLOTS) {
            if (!slotActive[s]) return s
        }
        return -1
    }

    private fun findOrAllocateSlot(pointerId: Int): Int {
        val existing = findSlot(pointerId)
        if (existing >= 0) return existing
        val slot = allocateSlot(pointerId)
        if (slot >= 0) {
            slotActive[slot] = true
            slotPointerId[slot] = pointerId
        }
        return slot
    }

    private fun appendSampleLocked(slot: Int, x: Float, y: Float, strokeBreak: Boolean) {
        val head = trailHead[slot]
        trailX[slot][head] = x
        trailY[slot][head] = y
        trailBreak[slot][head] = strokeBreak
        trailHead[slot] = (head + 1) % RING_CAPACITY
        if (trailCount[slot] < RING_CAPACITY) {
            trailCount[slot]++
        }
    }

    private fun recordBoundsLocked(x: Float, y: Float) {
        hasBounds = true
        if (x < minX) minX = x
        if (x > maxX) maxX = x
        if (y < minY) minY = y
        if (y > maxY) maxY = y
        recordBorderCellLocked(x, y)
    }

    private fun recordBorderCellLocked(x: Float, y: Float) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val portrait = h >= w
        val cols = if (portrait) SENSOR_COLS_PORTRAIT else SENSOR_ROWS_PORTRAIT
        val rows = if (portrait) SENSOR_ROWS_PORTRAIT else SENSOR_COLS_PORTRAIT
        val c = ((x / w) * cols).toInt().coerceIn(0, cols - 1)
        val r = ((y / h) * rows).toInt().coerceIn(0, rows - 1)
        if (r == 0 || r == rows - 1 || c == 0 || c == cols - 1) {
            val pc = if (portrait) c else r
            val pr = if (portrait) r else c
            val idx = pr * SENSOR_COLS_PORTRAIT + pc
            if (!borderCellHit[idx]) {
                borderCellHit[idx] = true
                borderHitCount++
                borderVersion++
            }
        }
    }

    private fun activeFingerCount(): Int {
        var c = 0
        for (s in 0 until MAX_SLOTS) if (slotActive[s]) c++
        return c
    }

    // ── Pure-GPU OpenGL ES 3.0 Renderer (Dedicated GL Thread) ─────────────

    private inner class PureGpuRenderer : Renderer {

        private var surfaceW = 1f
        private var surfaceH = 1f
        private var maxPointSize = 512f
        private var startTimeNs = 0L

        // GPU FPS rolling 500 ms window
        private var fpsWindowStartNs = 0L
        private var fpsFrameCount = 0

        // Uploaded dirty versions
        private var uploadedTrailVersion = -1L
        private var uploadedBorderVersion = -1L
        private var activeTrailVerts = 0
        private var activeDotPoints = 0

        // GLSL programs
        private var gridProgram = 0
        private var guideProgram = 0
        private var trailProgram = 0
        private var dotProgram = 0
        private var haloProgram = 0
        private var crosshairProgram = 0

        // Uniform locations
        private var uGridRes = -1
        private var uGridShow = -1
        private var uGridBorderTex = -1

        private var uGuideRes = -1
        private var uGuideDashPx = -1

        private var uTrailRes = -1
        private var uTrailPalette = -1

        private var uDotRes = -1
        private var uDotSize = -1
        private var uDotPalette = -1

        private var uHaloRes = -1
        private var uHaloSize = -1
        private var uHaloTime = -1
        private var uHaloPalette = -1

        private var uCrosshairRes = -1
        private var uCrosshairPalette = -1

        // GL objects (VAOs, VBOs, Texture)
        private var quadVao = 0
        private var quadVbo = 0
        private var guideVao = 0
        private var guideVbo = 0
        private var trailVao = 0
        private var trailVbo = 0
        private var dotVao = 0
        private var dotVbo = 0
        private var haloVao = 0
        private var haloVbo = 0
        private var crosshairVao = 0
        private var crosshairVbo = 0
        private var borderTexId = 0

        // Pre-allocated CPU staging arrays + direct native buffers (zero per-frame allocs)
        private val trailStaging = FloatArray(MAX_TRAIL_VERTS * TRAIL_FLOATS_PER_VERT)
        private val trailBuffer: FloatBuffer = allocateDirectFloatBuffer(trailStaging.size)

        private val dotStaging = FloatArray(MAX_DOT_POINTS * DOT_FLOATS_PER_VERT)
        private val dotBuffer: FloatBuffer = allocateDirectFloatBuffer(dotStaging.size)

        private val haloStaging = FloatArray(MAX_SLOTS * HALO_FLOATS_PER_VERT)
        private val haloBuffer: FloatBuffer = allocateDirectFloatBuffer(haloStaging.size)

        private val crosshairStaging = FloatArray(MAX_CROSSHAIR_VERTS * CROSSHAIR_FLOATS_PER_VERT)
        private val crosshairBuffer: FloatBuffer = allocateDirectFloatBuffer(crosshairStaging.size)

        private val guideStaging = FloatArray(MAX_GUIDE_VERTS * GUIDE_FLOATS_PER_VERT)
        private val guideBuffer: FloatBuffer = allocateDirectFloatBuffer(guideStaging.size)

        private val borderTexBytes = ByteArray(SENSOR_COLS_PORTRAIT * SENSOR_ROWS_PORTRAIT)
        private val borderTexBuffer: ByteBuffer = ByteBuffer
            .allocateDirect(borderTexBytes.size)
            .order(ByteOrder.nativeOrder())

        // Zero-alloc per-slot snapshot buffers so dataLock is released before packing & glBufferSubData
        private val snapX = Array(MAX_SLOTS) { FloatArray(MAX_RENDER_POINTS_PER_SLOT) }
        private val snapY = Array(MAX_SLOTS) { FloatArray(MAX_RENDER_POINTS_PER_SLOT) }
        private val snapBreak = Array(MAX_SLOTS) { BooleanArray(MAX_RENDER_POINTS_PER_SLOT) }
        private val snapCount = IntArray(MAX_SLOTS)

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            startTimeNs = System.nanoTime()
            fpsWindowStartNs = startTimeNs
            fpsFrameCount = 0
            uploadedTrailVersion = -1L
            uploadedBorderVersion = -1L

            GLES30.glClearColor(11f / 255f, 14f / 255f, 20f / 255f, 1f)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

            val pointRange = FloatArray(2)
            GLES30.glGetFloatv(GLES30.GL_ALIASED_POINT_SIZE_RANGE, pointRange, 0)
            if (pointRange[1] > 16f) {
                maxPointSize = pointRange[1]
            }

            initPrograms()
            initBuffersAndTextures()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceW = max(1, width).toFloat()
            surfaceH = max(1, height).toFloat()
            GLES30.glViewport(0, 0, max(1, width), max(1, height))
        }

        override fun onDrawFrame(gl: GL10?) {
            val nowNs = System.nanoTime()
            fpsFrameCount++
            val elapsedNs = nowNs - fpsWindowStartNs
            if (elapsedNs >= 500_000_000L) {
                currentGpuFps = ((fpsFrameCount * 1_000_000_000L + elapsedNs / 2L) / elapsedNs).toInt()
                fpsFrameCount = 0
                fpsWindowStartNs = nowNs
            }
            val timeSec = ((nowNs - startTimeNs) * 1e-9).toFloat()

            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            val w = surfaceW
            val h = surfaceH
            val drawGrid = showGrid
            val drawDots = showDots

            // 1. Update 18×39 GL_R8 border heatmap texture only when dirty
            val curBorderVer = borderVersion
            if (curBorderVer != uploadedBorderVersion) {
                synchronized(dataLock) {
                    for (i in borderCellHit.indices) {
                        borderTexBytes[i] = if (borderCellHit[i]) 0xFF.toByte() else 0x00.toByte()
                    }
                }
                borderTexBuffer.clear()
                borderTexBuffer.put(borderTexBytes)
                borderTexBuffer.position(0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, borderTexId)
                GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
                GLES30.glTexSubImage2D(
                    GLES30.GL_TEXTURE_2D,
                    0,
                    0,
                    0,
                    SENSOR_COLS_PORTRAIT,
                    SENSOR_ROWS_PORTRAIT,
                    GLES30.GL_RED,
                    GLES30.GL_UNSIGNED_BYTE,
                    borderTexBuffer,
                )
                uploadedBorderVersion = curBorderVer
            }

            // 2. Pack & upload trail ribbons + sample dots VBOs only when touch rings changed
            val curTrailVer = trailVersion
            if (curTrailVer != uploadedTrailVersion) {
                packAndUploadTrailsAndDots()
                uploadedTrailVersion = curTrailVer
            }

            // 3. Snapshot active pointers & reachability bounds (sub-microsecond lock)
            var activeCount = 0
            var haloFloats = 0
            var crossFloats = 0
            var snapHasBounds = false
            var snapMinX = 0f
            var snapMaxX = 0f
            var snapMinY = 0f
            var snapMaxY = 0f

            synchronized(dataLock) {
                snapHasBounds = hasBounds
                snapMinX = minX
                snapMaxX = maxX
                snapMinY = minY
                snapMaxY = maxY
                for (s in 0 until MAX_SLOTS) {
                    if (!slotActive[s]) continue
                    val px = slotX[s]
                    val py = slotY[s]
                    val sf = s.toFloat()

                    haloStaging[haloFloats++] = px
                    haloStaging[haloFloats++] = py
                    haloStaging[haloFloats++] = sf

                    // Horizontal crosshair line
                    crosshairStaging[crossFloats++] = 0f
                    crosshairStaging[crossFloats++] = py
                    crosshairStaging[crossFloats++] = sf
                    crosshairStaging[crossFloats++] = w
                    crosshairStaging[crossFloats++] = py
                    crosshairStaging[crossFloats++] = sf
                    // Vertical crosshair line
                    crosshairStaging[crossFloats++] = px
                    crosshairStaging[crossFloats++] = 0f
                    crosshairStaging[crossFloats++] = sf
                    crosshairStaging[crossFloats++] = px
                    crosshairStaging[crossFloats++] = h
                    crosshairStaging[crossFloats++] = sf

                    activeCount++
                }
            }

            // ── Draw Call 1: 18×39 Sensor Grid + Emerald Border Heatmap ───
            if (drawGrid) {
                GLES30.glUseProgram(gridProgram)
                GLES30.glUniform2f(uGridRes, w, h)
                GLES30.glUniform1f(uGridShow, 1f)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, borderTexId)
                GLES30.glUniform1i(uGridBorderTex, 0)
                GLES30.glBindVertexArray(quadVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }

            // ── Draw Call 2: 60px Dashed Edge Guides + Reachability Bars ──
            val guideVertCount = buildGuideAndReachVerts(
                w = w,
                h = h,
                hasBounds = snapHasBounds,
                bMinX = snapMinX,
                bMaxX = snapMaxX,
                bMinY = snapMinY,
                bMaxY = snapMaxY,
            )
            if (guideVertCount > 0) {
                val floatCount = guideVertCount * GUIDE_FLOATS_PER_VERT
                guideBuffer.clear()
                guideBuffer.put(guideStaging, 0, floatCount)
                guideBuffer.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, guideVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floatCount * 4, guideBuffer)

                GLES30.glUseProgram(guideProgram)
                GLES30.glUniform2f(uGuideRes, w, h)
                GLES30.glUniform1f(uGuideDashPx, 5f * density)
                GLES30.glLineWidth(max(1f, density))
                GLES30.glBindVertexArray(guideVao)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, guideVertCount)
            }

            // ── Draw Call 3: Multi-Finger Glowing Anti-Aliased Trails ─────
            if (activeTrailVerts > 0) {
                GLES30.glUseProgram(trailProgram)
                GLES30.glUniform2f(uTrailRes, w, h)
                GLES30.glBindVertexArray(trailVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, activeTrailVerts)
            }

            // ── Draw Call 4: GPU SDF Sample Dots (GL_POINTS) ──────────────
            if (drawDots && activeDotPoints > 0) {
                GLES30.glUseProgram(dotProgram)
                GLES30.glUniform2f(uDotRes, w, h)
                GLES30.glUniform1f(uDotSize, (5.2f * density).coerceIn(2f, maxPointSize))
                GLES30.glBindVertexArray(dotVao)
                GLES30.glDrawArrays(GLES30.GL_POINTS, 0, activeDotPoints)
            }

            // ── Draw Call 5 & 6: Active Crosshairs + Pulsing 3-Ring Halos ─
            if (activeCount > 0) {
                // Draw Call 5: Full-screen hairline crosshairs
                crosshairBuffer.clear()
                crosshairBuffer.put(crosshairStaging, 0, crossFloats)
                crosshairBuffer.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, crosshairVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, crossFloats * 4, crosshairBuffer)

                GLES30.glUseProgram(crosshairProgram)
                GLES30.glUniform2f(uCrosshairRes, w, h)
                GLES30.glLineWidth(max(1f, 0.9f * density))
                GLES30.glBindVertexArray(crosshairVao)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, activeCount * 4)

                // Draw Call 6: 3-ring pulsing radial halos + center target core
                haloBuffer.clear()
                haloBuffer.put(haloStaging, 0, haloFloats)
                haloBuffer.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, haloVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, haloFloats * 4, haloBuffer)

                GLES30.glUseProgram(haloProgram)
                GLES30.glUniform2f(uHaloRes, w, h)
                GLES30.glUniform1f(uHaloSize, (88f * density).coerceIn(32f, maxPointSize))
                GLES30.glUniform1f(uHaloTime, timeSec)
                GLES30.glBindVertexArray(haloVao)
                GLES30.glDrawArrays(GLES30.GL_POINTS, 0, activeCount)
            }

            GLES30.glBindVertexArray(0)
        }

        private fun packAndUploadTrailsAndDots() {
            // 1. Brief snapshot of the most recent MAX_RENDER_POINTS_PER_SLOT (512) points/slot
            //    so dataLock is never held during vertex packing or glBufferSubData.
            synchronized(dataLock) {
                for (s in 0 until MAX_SLOTS) {
                    val total = trailCount[s]
                    val count = if (total > MAX_RENDER_POINTS_PER_SLOT) MAX_RENDER_POINTS_PER_SLOT else total
                    snapCount[s] = count
                    if (count == 0) continue

                    val start = (trailHead[s] - count + RING_CAPACITY) % RING_CAPACITY
                    val firstChunk = if (start + count <= RING_CAPACITY) count else RING_CAPACITY - start
                    System.arraycopy(trailX[s], start, snapX[s], 0, firstChunk)
                    System.arraycopy(trailY[s], start, snapY[s], 0, firstChunk)
                    System.arraycopy(trailBreak[s], start, snapBreak[s], 0, firstChunk)
                    val rem = count - firstChunk
                    if (rem > 0) {
                        System.arraycopy(trailX[s], 0, snapX[s], firstChunk, rem)
                        System.arraycopy(trailY[s], 0, snapY[s], firstChunk, rem)
                        System.arraycopy(trailBreak[s], 0, snapBreak[s], firstChunk, rem)
                    }
                }
            }

            // 2. Pack ribbons & sample dots unlocked, skipping < 1.5 px (lenSq < 2.25f) segments
            var tOut = 0
            var dOut = 0
            val halfW = 6.2f * density

            for (s in 0 until MAX_SLOTS) {
                val count = snapCount[s]
                if (count == 0) continue

                val xs = snapX[s]
                val ys = snapY[s]
                val breaks = snapBreak[s]
                val invCount = if (count > 1) 1f / (count - 1).toFloat() else 1f
                val sf = s.toFloat()

                var prevX = 0f
                var prevY = 0f
                var prevAge = 0f
                var hasPrev = false

                for (i in 0 until count) {
                    val x = xs[i]
                    val y = ys[i]
                    val age = i * invCount

                    if (!hasPrev || breaks[i]) {
                        dotStaging[dOut++] = x
                        dotStaging[dOut++] = y
                        dotStaging[dOut++] = age
                        dotStaging[dOut++] = sf
                        prevX = x
                        prevY = y
                        prevAge = age
                        hasPrev = true
                        continue
                    }

                    val dx = x - prevX
                    val dy = y - prevY
                    val lenSq = dx * dx + dy * dy
                    if (lenSq < MIN_SEGMENT_LEN_SQ) {
                        // Skip < 1.5 px sub-pixel segment while keeping anchor at (prevX, prevY)
                        continue
                    }

                    dotStaging[dOut++] = x
                    dotStaging[dOut++] = y
                    dotStaging[dOut++] = age
                    dotStaging[dOut++] = sf

                    val invLen = 1f / sqrt(lenSq)
                    val nx = -dy * invLen * halfW
                    val ny = dx * invLen * halfW

                    // Triangle 1: (p0-n, p0+n, p1-n)
                    trailStaging[tOut++] = prevX - nx
                    trailStaging[tOut++] = prevY - ny
                    trailStaging[tOut++] = -1f
                    trailStaging[tOut++] = prevAge
                    trailStaging[tOut++] = sf

                    trailStaging[tOut++] = prevX + nx
                    trailStaging[tOut++] = prevY + ny
                    trailStaging[tOut++] = 1f
                    trailStaging[tOut++] = prevAge
                    trailStaging[tOut++] = sf

                    trailStaging[tOut++] = x - nx
                    trailStaging[tOut++] = y - ny
                    trailStaging[tOut++] = -1f
                    trailStaging[tOut++] = age
                    trailStaging[tOut++] = sf

                    // Triangle 2: (p0+n, p1+n, p1-n)
                    trailStaging[tOut++] = prevX + nx
                    trailStaging[tOut++] = prevY + ny
                    trailStaging[tOut++] = 1f
                    trailStaging[tOut++] = prevAge
                    trailStaging[tOut++] = sf

                    trailStaging[tOut++] = x + nx
                    trailStaging[tOut++] = y + ny
                    trailStaging[tOut++] = 1f
                    trailStaging[tOut++] = age
                    trailStaging[tOut++] = sf

                    trailStaging[tOut++] = x - nx
                    trailStaging[tOut++] = y - ny
                    trailStaging[tOut++] = -1f
                    trailStaging[tOut++] = age
                    trailStaging[tOut++] = sf

                    prevX = x
                    prevY = y
                    prevAge = age
                }
            }

            // 3. Upload packed VBOs outside dataLock
            activeTrailVerts = tOut / TRAIL_FLOATS_PER_VERT
            if (tOut > 0) {
                trailBuffer.clear()
                trailBuffer.put(trailStaging, 0, tOut)
                trailBuffer.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trailVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, tOut * 4, trailBuffer)
            }

            activeDotPoints = dOut / DOT_FLOATS_PER_VERT
            if (dOut > 0) {
                dotBuffer.clear()
                dotBuffer.put(dotStaging, 0, dOut)
                dotBuffer.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dotVbo)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, dOut * 4, dotBuffer)
            }
        }

        private fun buildGuideAndReachVerts(
            w: Float,
            h: Float,
            hasBounds: Boolean,
            bMinX: Float,
            bMaxX: Float,
            bMinY: Float,
            bMaxY: Float,
        ): Int {
            var o = 0
            // 60px keyboard edge guides (dashed amber hairline: dashCoord >= 0)
            if (w > EDGE_GUIDE_PX * 2f && h > EDGE_GUIDE_PX) {
                val r = 1f
                val g = 196f / 255f
                val b = 86f / 255f
                val a = 112f / 255f
                // Left 60px
                o = putGuideLine(o, EDGE_GUIDE_PX, 0f, EDGE_GUIDE_PX, h, r, g, b, a, 0f, h)
                // Right 60px
                val rx = w - EDGE_GUIDE_PX
                o = putGuideLine(o, rx, 0f, rx, h, r, g, b, a, 0f, h)
                // Bottom 60px
                val by = h - EDGE_GUIDE_PX
                o = putGuideLine(o, 0f, by, w, by, r, g, b, a, 0f, w)
            }

            // Live edge reachability bars (solid: dashCoord = -1)
            if (hasBounds) {
                val cMinX = bMinX.coerceIn(0f, w)
                val cMaxX = bMaxX.coerceIn(0f, w)
                val cMinY = bMinY.coerceIn(0f, h)
                val cMaxY = bMaxY.coerceIn(0f, h)
                val xFull = cMinX <= 1.5f && cMaxX >= w - 2.5f
                val yFull = cMinY <= 1.5f && cMaxY >= h - 2.5f
                val inset = 1.5f * density

                val xr = if (xFull) 16f / 255f else 92f / 255f
                val xg = if (xFull) 232f / 255f else 225f / 255f
                val xb = if (xFull) 138f / 255f else 255f / 255f
                val xa = if (xFull) 225f / 255f else 175f / 255f
                o = putGuideLine(o, cMinX, inset, cMaxX, inset, xr, xg, xb, xa, -1f, -1f)
                o = putGuideLine(o, cMinX, h - inset, cMaxX, h - inset, xr, xg, xb, xa, -1f, -1f)

                val yr = if (yFull) 16f / 255f else 92f / 255f
                val yg = if (yFull) 232f / 255f else 225f / 255f
                val yb = if (yFull) 138f / 255f else 255f / 255f
                val ya = if (yFull) 225f / 255f else 175f / 255f
                o = putGuideLine(o, inset, cMinY, inset, cMaxY, yr, yg, yb, ya, -1f, -1f)
                o = putGuideLine(o, w - inset, cMinY, w - inset, cMaxY, yr, yg, yb, ya, -1f, -1f)
            }

            return o / GUIDE_FLOATS_PER_VERT
        }

        private fun putGuideLine(
            offset: Int,
            x0: Float,
            y0: Float,
            x1: Float,
            y1: Float,
            r: Float,
            g: Float,
            b: Float,
            a: Float,
            d0: Float,
            d1: Float,
        ): Int {
            var o = offset
            guideStaging[o++] = x0
            guideStaging[o++] = y0
            guideStaging[o++] = r
            guideStaging[o++] = g
            guideStaging[o++] = b
            guideStaging[o++] = a
            guideStaging[o++] = d0

            guideStaging[o++] = x1
            guideStaging[o++] = y1
            guideStaging[o++] = r
            guideStaging[o++] = g
            guideStaging[o++] = b
            guideStaging[o++] = a
            guideStaging[o++] = d1
            return o
        }

        private fun initPrograms() {
            gridProgram = buildProgram(GRID_VS, GRID_FS)
            uGridRes = GLES30.glGetUniformLocation(gridProgram, "uResolution")
            uGridShow = GLES30.glGetUniformLocation(gridProgram, "uShowGrid")
            uGridBorderTex = GLES30.glGetUniformLocation(gridProgram, "uBorderTex")

            guideProgram = buildProgram(GUIDE_VS, GUIDE_FS)
            uGuideRes = GLES30.glGetUniformLocation(guideProgram, "uResolution")
            uGuideDashPx = GLES30.glGetUniformLocation(guideProgram, "uDashPx")

            trailProgram = buildProgram(TRAIL_VS, TRAIL_FS)
            uTrailRes = GLES30.glGetUniformLocation(trailProgram, "uResolution")
            uTrailPalette = GLES30.glGetUniformLocation(trailProgram, "uPalette")
            GLES30.glUseProgram(trailProgram)
            GLES30.glUniform3fv(uTrailPalette, MAX_SLOTS, SLOT_PALETTE_RGB, 0)

            dotProgram = buildProgram(DOT_VS, DOT_FS)
            uDotRes = GLES30.glGetUniformLocation(dotProgram, "uResolution")
            uDotSize = GLES30.glGetUniformLocation(dotProgram, "uPointSize")
            uDotPalette = GLES30.glGetUniformLocation(dotProgram, "uPalette")
            GLES30.glUseProgram(dotProgram)
            GLES30.glUniform3fv(uDotPalette, MAX_SLOTS, SLOT_PALETTE_RGB, 0)

            haloProgram = buildProgram(HALO_VS, HALO_FS)
            uHaloRes = GLES30.glGetUniformLocation(haloProgram, "uResolution")
            uHaloSize = GLES30.glGetUniformLocation(haloProgram, "uHaloSize")
            uHaloTime = GLES30.glGetUniformLocation(haloProgram, "uTimeSec")
            uHaloPalette = GLES30.glGetUniformLocation(haloProgram, "uPalette")
            GLES30.glUseProgram(haloProgram)
            GLES30.glUniform3fv(uHaloPalette, MAX_SLOTS, SLOT_PALETTE_RGB, 0)

            crosshairProgram = buildProgram(CROSSHAIR_VS, CROSSHAIR_FS)
            uCrosshairRes = GLES30.glGetUniformLocation(crosshairProgram, "uResolution")
            uCrosshairPalette = GLES30.glGetUniformLocation(crosshairProgram, "uPalette")
            GLES30.glUseProgram(crosshairProgram)
            GLES30.glUniform3fv(uCrosshairPalette, MAX_SLOTS, SLOT_PALETTE_RGB, 0)
        }

        private fun initBuffersAndTextures() {
            val vaos = IntArray(6)
            val vbos = IntArray(6)
            GLES30.glGenVertexArrays(6, vaos, 0)
            GLES30.glGenBuffers(6, vbos, 0)

            quadVao = vaos[0]
            quadVbo = vbos[0]
            guideVao = vaos[1]
            guideVbo = vbos[1]
            trailVao = vaos[2]
            trailVbo = vbos[2]
            dotVao = vaos[3]
            dotVbo = vbos[3]
            haloVao = vaos[4]
            haloVbo = vbos[4]
            crosshairVao = vaos[5]
            crosshairVbo = vbos[5]

            // 1. Static full-screen quad VBO for Grid + Border Heatmap
            val quadVerts = floatArrayOf(
                -1f, -1f,
                1f, -1f,
                -1f, 1f,
                1f, 1f,
            )
            val quadBuf = allocateDirectFloatBuffer(quadVerts.size).apply {
                put(quadVerts)
                position(0)
            }
            GLES30.glBindVertexArray(quadVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadVerts.size * 4, quadBuf, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)

            // 2. Dynamic VBO for 60px Guides + Reachability Bars
            GLES30.glBindVertexArray(guideVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, guideVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                guideStaging.size * 4,
                null,
                GLES30.GL_STREAM_DRAW,
            )
            val gStride = GUIDE_FLOATS_PER_VERT * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, gStride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, gStride, 8)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, gStride, 24)

            // 3. Dynamic VBO for Multi-Finger Glowing Trails
            GLES30.glBindVertexArray(trailVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trailVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                trailStaging.size * 4,
                null,
                GLES30.GL_STREAM_DRAW,
            )
            val tStride = TRAIL_FLOATS_PER_VERT * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, tStride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, tStride, 8)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, tStride, 12)
            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, tStride, 16)

            // 4. Dynamic VBO for SDF Sample Dots
            GLES30.glBindVertexArray(dotVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dotVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                dotStaging.size * 4,
                null,
                GLES30.GL_STREAM_DRAW,
            )
            val dStride = DOT_FLOATS_PER_VERT * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, dStride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, dStride, 8)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, dStride, 12)

            // 5. Dynamic VBO for Active Fingertip Halos
            GLES30.glBindVertexArray(haloVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, haloVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                haloStaging.size * 4,
                null,
                GLES30.GL_STREAM_DRAW,
            )
            val hStride = HALO_FLOATS_PER_VERT * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, hStride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, hStride, 8)

            // 6. Dynamic VBO for Active Crosshairs
            GLES30.glBindVertexArray(crosshairVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, crosshairVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                crosshairStaging.size * 4,
                null,
                GLES30.GL_STREAM_DRAW,
            )
            val cStride = CROSSHAIR_FLOATS_PER_VERT * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, cStride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, cStride, 8)

            GLES30.glBindVertexArray(0)

            // 18×39 GL_R8 texture for perimeter border-cell emerald heatmap
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            borderTexId = tex[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, borderTexId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            borderTexBuffer.clear()
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_R8,
                SENSOR_COLS_PORTRAIT,
                SENSOR_ROWS_PORTRAIT,
                0,
                GLES30.GL_RED,
                GLES30.GL_UNSIGNED_BYTE,
                borderTexBuffer,
            )
        }

        private fun allocateDirectFloatBuffer(size: Int): FloatBuffer = ByteBuffer
            .allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private fun buildProgram(vsSource: String, fsSource: String): Int {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e(TAG, "Program link failed: ${GLES30.glGetProgramInfoLog(program)}")
            }
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return program
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e(TAG, "Shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}")
            }
            return shader
        }
    }
}

// ── Pure-GPU GLSL ES 3.00 Shaders ────────────────────────────────────────────

private const val GRID_VS = """#version 300 es
layout(location = 0) in vec2 aNdc;
void main() {
    gl_Position = vec4(aNdc, 0.0, 1.0);
}
"""

private const val GRID_FS = """#version 300 es
precision highp float;
uniform vec2 uResolution;
uniform float uShowGrid;
uniform sampler2D uBorderTex;
out vec4 fragColor;

void main() {
    if (uShowGrid < 0.5) discard;
    vec2 px = vec2(gl_FragCoord.x, uResolution.y - gl_FragCoord.y);
    bool portrait = uResolution.y >= uResolution.x;
    float cols = portrait ? 18.0 : 39.0;
    float rows = portrait ? 39.0 : 18.0;
    vec2 cellSize = uResolution / vec2(cols, rows);
    vec2 cellF = px / cellSize;
    vec2 cellIdx = clamp(floor(cellF), vec2(0.0), vec2(cols - 1.0, rows - 1.0));
    vec2 localPx = fract(cellF) * cellSize;

    vec4 outCol = vec4(0.0);

    // Emerald perimeter border-cell heatmap from 18x39 GL_R8 texture
    bool isBorder = (cellIdx.x < 0.5 || cellIdx.x > cols - 1.5 ||
                     cellIdx.y < 0.5 || cellIdx.y > rows - 1.5);
    if (isBorder) {
        vec2 pIdx = portrait ? cellIdx : vec2(cellIdx.y, cellIdx.x);
        float hit = texelFetch(uBorderTex, ivec2(pIdx), 0).r;
        if (hit > 0.5) {
            outCol = vec4(16.0 / 255.0, 232.0 / 255.0, 138.0 / 255.0, 0.26);
            float distEdge = min(
                min(localPx.x, cellSize.x - localPx.x),
                min(localPx.y, cellSize.y - localPx.y)
            );
            if (distEdge < 1.25) {
                outCol = vec4(74.0 / 255.0, 248.0 / 255.0, 172.0 / 255.0, 0.52);
            }
        }
    }

    // Crisp 18x39 minor & major grid lines
    float lineX = (cellIdx.x > 0.5 && localPx.x < 1.0) ? 1.0 : 0.0;
    float lineY = (cellIdx.y > 0.5 && localPx.y < 1.0) ? 1.0 : 0.0;
    if (lineX > 0.5 || lineY > 0.5) {
        bool majorX = (lineX > 0.5) && (mod(cellIdx.x, 6.0) < 0.5);
        bool majorY = (lineY > 0.5) && (mod(cellIdx.y, 5.0) < 0.5);
        vec4 gridCol = (majorX || majorY)
            ? vec4(148.0 / 255.0, 196.0 / 255.0, 1.0, 0.21)
            : vec4(226.0 / 255.0, 238.0 / 255.0, 1.0, 0.088);
        outCol.rgb = mix(outCol.rgb, gridCol.rgb, gridCol.a);
        outCol.a = max(outCol.a, gridCol.a);
    }

    if (outCol.a <= 0.004) discard;
    fragColor = outCol;
}
"""

private const val GUIDE_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in float aDashCoord;
uniform vec2 uResolution;
out vec4 vColor;
out float vDashCoord;

void main() {
    vec2 ndc = (aPos / uResolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    vColor = aColor;
    vDashCoord = aDashCoord;
}
"""

private const val GUIDE_FS = """#version 300 es
precision mediump float;
uniform float uDashPx;
in vec4 vColor;
in float vDashCoord;
out vec4 fragColor;

void main() {
    if (vDashCoord >= 0.0) {
        float phase = mod(vDashCoord, uDashPx * 2.0);
        if (phase > uDashPx) discard;
    }
    fragColor = vColor;
}
"""

private const val TRAIL_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in float aEdgeDist;
layout(location = 2) in float aAge;
layout(location = 3) in float aSlot;
uniform vec2 uResolution;
uniform vec3 uPalette[10];
out float vEdgeDist;
out float vAge;
out vec3 vColor;

void main() {
    vec2 ndc = (aPos / uResolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    vEdgeDist = aEdgeDist;
    vAge = aAge;
    int idx = clamp(int(aSlot + 0.5), 0, 9);
    vColor = uPalette[idx];
}
"""

private const val TRAIL_FS = """#version 300 es
precision mediump float;
in float vEdgeDist;
in float vAge;
in vec3 vColor;
out vec4 fragColor;

void main() {
    float d = abs(vEdgeDist);
    float core = 1.0 - smoothstep(0.20, 0.36, d);
    float glow = exp(-d * d * 4.2) * 0.40;
    float ageFade = mix(0.24, 1.0, vAge * vAge);
    float alpha = clamp(core * 0.90 + glow, 0.0, 1.0) * ageFade;
    if (alpha <= 0.005) discard;
    vec3 col = mix(vColor, vec3(1.0), core * 0.22);
    fragColor = vec4(col, alpha);
}
"""

private const val DOT_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in float aAge;
layout(location = 2) in float aSlot;
uniform vec2 uResolution;
uniform float uPointSize;
uniform vec3 uPalette[10];
out float vAge;
out vec3 vColor;

void main() {
    vec2 ndc = (aPos / uResolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    gl_PointSize = uPointSize;
    vAge = aAge;
    int idx = clamp(int(aSlot + 0.5), 0, 9);
    vColor = uPalette[idx];
}
"""

private const val DOT_FS = """#version 300 es
precision mediump float;
in float vAge;
in vec3 vColor;
out vec4 fragColor;

void main() {
    float r = length(gl_PointCoord - vec2(0.5)) * 2.0;
    float alpha = (1.0 - smoothstep(0.66, 1.0, r)) * mix(0.35, 1.0, vAge);
    if (alpha <= 0.005) discard;
    fragColor = vec4(mix(vColor, vec3(1.0), 0.18), alpha);
}
"""

private const val HALO_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in float aSlot;
uniform vec2 uResolution;
uniform float uHaloSize;
uniform vec3 uPalette[10];
out vec3 vColor;

void main() {
    vec2 ndc = (aPos / uResolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    gl_PointSize = uHaloSize;
    int idx = clamp(int(aSlot + 0.5), 0, 9);
    vColor = uPalette[idx];
}
"""

private const val HALO_FS = """#version 300 es
precision highp float;
uniform float uTimeSec;
in vec3 vColor;
out vec4 fragColor;

void main() {
    vec2 p = (gl_PointCoord - vec2(0.5)) * 2.0;
    float r = length(p);
    if (r > 1.0) discard;

    float pulse = 0.04 * sin(uTimeSec * 5.2);

    // 3-ring pulsing radial halo + soft volumetric fill + luminous core
    float softFill = exp(-r * r * 3.8) * 0.24;
    float ringOuter = (1.0 - smoothstep(0.012, 0.042, abs(r - (0.86 + pulse)))) * 0.55;
    float ringMain  = (1.0 - smoothstep(0.018, 0.048, abs(r - 0.56))) * 0.96;
    float ringInner = (1.0 - smoothstep(0.012, 0.038, abs(r - (0.32 - pulse * 0.6)))) * 0.62;
    float coreDot   = 1.0 - smoothstep(0.08, 0.13, r);

    // Crisp micro-reticle ticks inside target ring
    float tickMask = step(0.16, r) * (1.0 - step(0.50, r));
    float tickX = (1.0 - smoothstep(0.012, 0.028, abs(p.y))) * tickMask * 0.45;
    float tickY = (1.0 - smoothstep(0.012, 0.028, abs(p.x))) * tickMask * 0.45;

    float alpha = clamp(softFill + ringOuter + ringMain + ringInner + coreDot + max(tickX, tickY), 0.0, 1.0);
    if (alpha <= 0.005) discard;

    vec3 col = mix(vColor, vec3(1.0), clamp(coreDot * 0.72 + ringMain * 0.15, 0.0, 1.0));
    fragColor = vec4(col, alpha);
}
"""

private const val CROSSHAIR_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in float aSlot;
uniform vec2 uResolution;
uniform vec3 uPalette[10];
out vec3 vColor;

void main() {
    vec2 ndc = (aPos / uResolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
    int idx = clamp(int(aSlot + 0.5), 0, 9);
    vColor = uPalette[idx];
}
"""

private const val CROSSHAIR_FS = """#version 300 es
precision mediump float;
in vec3 vColor;
out vec4 fragColor;

void main() {
    fragColor = vec4(vColor, 0.40);
}
"""
