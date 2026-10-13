/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.kit

import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.setProgress

/**
 * Pentas UI kit: the Yasvara M3 Expressive language at compact density, shared by the
 * in-game sidebar and the app. Colours always come from the dynamic scheme.
 */
object Kit {
    val Gap = 6.dp
    val Card = 18.dp
    val Inner = 5.dp
    val Control = 30.dp

    /** Google Sans Flex from the ROM's named family; Roboto where the ROM lacks it. */
    val Sans: FontFamily by lazy {
        val tf = Typeface.create("google-sans-flex", Typeface.NORMAL)
        if (tf == Typeface.DEFAULT) FontFamily.Default else FontFamily(tf)
    }

    /** Numbers: Google Sans Flex at ROND 100 (fully round terminals). */
    val Round: FontFamily by lazy {
        // The font ships in /system on some ROMs and in /product on others.
        val file = listOf("/system/fonts", "/product/fonts")
            .map { File(it, "GoogleSansFlex-Regular.ttf") }.firstOrNull { it.exists() }
        if (file == null) Sans else FontFamily(
            listOf(400, 500, 600, 700).map { w ->
                Font(
                    file, FontWeight(w),
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(w),
                        FontVariation.Setting("ROND", 100f),
                    ),
                )
            }
        )
    }

    val CardShape: Shape = RoundedCornerShape(Card)
    val TagShape: Shape = RoundedCornerShape(6.dp)
    private val ConnectedTopShape: Shape = RoundedCornerShape(Card, Card, Inner, Inner)
    private val ConnectedBottomShape: Shape = RoundedCornerShape(Inner, Inner, Card, Card)
    private val ConnectedMidShape: Shape = RoundedCornerShape(Inner)
    private val FastSpring: SpringSpec<Any> = spring(dampingRatio = 0.6f, stiffness = 800f)
    private val DefaultSpring: SpringSpec<Any> = spring(dampingRatio = 0.8f, stiffness = 380f)

    /** Spring used for every press morph (fast spatial). */
    @Suppress("UNCHECKED_CAST")
    fun <T> fast(): SpringSpec<T> = FastSpring as SpringSpec<T>

    /** Spring for size/position changes (default spatial). */
    @Suppress("UNCHECKED_CAST")
    fun <T> default(): SpringSpec<T> = DefaultSpring as SpringSpec<T>

    /** Corners for item [index] of [count] in a connected vertical group. */
    fun connected(index: Int, count: Int, outer: Dp = Card, inner: Dp = Inner): Shape {
        if (outer == Card && inner == Inner) {
            return when {
                count <= 1 -> CardShape
                index == 0 -> ConnectedTopShape
                index == count - 1 -> ConnectedBottomShape
                else -> ConnectedMidShape
            }
        }
        val top = if (index == 0) outer else inner
        val bottom = if (index == count - 1) outer else inner
        return RoundedCornerShape(top, top, bottom, bottom)
    }
}

private val GapArrangement = Arrangement.spacedBy(Kit.Gap)
private val TightArrangement = Arrangement.spacedBy(2.dp)
private val HeaderArrangement = Arrangement.spacedBy(8.dp)
private val ItemArrangement = Arrangement.spacedBy(10.dp)

private val SectionStyle by lazy { label(10.5.sp, 600) }
private val TagStyle by lazy { label(10.sp, 600) }
private val SplitLabelStyle by lazy { label(14.sp, 650) }
private val SegSelectedStyle by lazy { label(11.5.sp, 650) }
private val SegUnselectedStyle by lazy { label(11.5.sp, 500) }
private val HelpActiveStyle by lazy { num(10.5.sp, 700) }
private val HelpIdleStyle by lazy { num(10.5.sp, 600) }
private val RowLabelStyle by lazy { label(12.5.sp) }
private val RowValueStyle by lazy { num(12.sp, 500) }
private val PageTitleStyle by lazy { label(15.sp, 600) }
private val ListItemTitleSelectedStyle by lazy { label(13.sp, 600) }
private val ListItemTitleStyle by lazy { label(13.sp, 550) }
private val ListItemSubtitleStyle by lazy { label(11.sp) }

fun label(size: TextUnit = 12.sp, weight: Int = 500) = TextStyle(
    fontFamily = Kit.Sans, fontSize = size, fontWeight = FontWeight(weight),
)

fun num(size: TextUnit, weight: Int = 600) = TextStyle(
    fontFamily = Kit.Round,
    fontSize = size,
    fontWeight = FontWeight(weight),
    fontFeatureSettings = "tnum",
)

/**
 * Lightweight GPU-only tactile press-scale feedback using [graphicsLayer].
 * Pass [interactionSource] to share press state with a sibling `clickable`/`combinedClickable`
 * with zero extra pointer nodes, or omit it to track pointer presses non-destructively.
 */
@Composable
fun Modifier.pressScale(
    pressedScale: Float = 0.95f,
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
): Modifier {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = Kit.fast(),
        label = "pressScale",
    )
    val tracker = if (interactionSource == null && enabled) {
        Modifier.pointerInput(src) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                    if (down.changes.any { it.pressed }) {
                        val press = PressInteraction.Press(down.changes.first().position)
                        src.tryEmit(press)
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.none { it.pressed }) {
                                src.tryEmit(PressInteraction.Release(press))
                                break
                            }
                        }
                    }
                }
            }
        }
    } else {
        Modifier
    }
    return this.then(tracker).graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

/** A tonal surface block. [shape] lets callers join blocks into a connected group. */
@Composable
fun Block(
    modifier: Modifier = Modifier,
    shape: Shape = Kit.CardShape,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    padding: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(shape).background(color).padding(padding),
        verticalArrangement = GapArrangement,
        content = content,
    )
}

/** Small primary-coloured heading inside a page. */
@Composable
fun Section(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(start = 4.dp, top = 4.dp),
        style = SectionStyle, color = MaterialTheme.colorScheme.primary,
    )
}

/** Honest scope tag next to a control: when the change takes effect. */
@Composable
fun Tag(text: String, warn: Boolean = false, risk: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        Modifier.clip(Kit.TagShape)
            .background(when { risk -> cs.errorContainer; warn -> cs.tertiaryContainer; else -> cs.surfaceContainerHighest })
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = TagStyle,
        color = when { risk -> cs.onErrorContainer; warn -> cs.onTertiaryContainer; else -> cs.onSurfaceVariant },
    )
}

@Composable
fun Glyph(@DrawableRes icon: Int, tint: Color = Color.Unspecified, size: Dp = 18.dp, desc: String? = null) {
    Icon(
        painterResource(icon), desc, Modifier.size(size),
        tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint,
    )
}

/** Round tonal icon button (header, rail). */
@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    desc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    active: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val radius by animateDpAsState(if (pressed) size / 4 else size / 2, Kit.fast(), label = "r")
    val bg by animateColorAsState(if (active) cs.primary else cs.surfaceContainerHigh, label = "bg")
    Box(
        modifier.size(size).pressScale(0.94f, src).clip(RoundedCornerShape(radius)).background(bg)
            .combinedClickable(
                src,
                null,
                role = Role.Button,
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptics.play(HapticToken.ThumbGrab)
                        cb()
                    }
                },
                onClick = {
                    haptics.play(HapticToken.TapLight)
                    onClick()
                },
            )
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, if (active) cs.onPrimary else cs.onSurface, size * 0.5f) }
}

/** Flat M3 Expressive split button: primary pill + connected secondary icon button. */
@Composable
fun SplitActionButton(
    primaryLabel: String,
    @DrawableRes primaryIcon: Int,
    onPrimary: () -> Unit,
    @DrawableRes secondaryIcon: Int,
    secondaryDesc: String,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val src1 = remember { MutableInteractionSource() }
    val src2 = remember { MutableInteractionSource() }
    val p1 by src1.collectIsPressedAsState()
    val p2 by src2.collectIsPressedAsState()
    val inner1 by animateDpAsState(if (p1) 12.dp else 6.dp, Kit.fast(), label = "sp1")
    val inner2 by animateDpAsState(if (p2) 14.dp else 6.dp, Kit.fast(), label = "sp2")
    val outer = height / 2
    Row(modifier.height(height), horizontalArrangement = TightArrangement) {
        Row(
            Modifier.fillMaxHeight().pressScale(0.96f, src1).clip(RoundedCornerShape(outer, inner1, inner1, outer))
                .background(cs.primary)
                .clickable(src1, null, role = Role.Button) {
                    haptics.play(HapticToken.SuccessCelebration)
                    onPrimary()
                }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = GapArrangement,
        ) {
            Glyph(primaryIcon, cs.onPrimary, 18.dp)
            Text(primaryLabel, style = SplitLabelStyle, color = cs.onPrimary, maxLines = 1)
        }
        Box(
            Modifier.size(height).pressScale(0.94f, src2).clip(RoundedCornerShape(inner2, outer, outer, inner2))
                .background(cs.surfaceContainerHigh)
                .clickable(src2, null, role = Role.Button) {
                    haptics.play(HapticToken.TapLight)
                    onSecondary()
                }
                .semantics { contentDescription = secondaryDesc },
            contentAlignment = Alignment.Center,
        ) {
            Glyph(secondaryIcon, cs.onSurface, 18.dp)
        }
    }
}

/** Flat M3 Expressive floating pill toolbar (horizontal or vertical). */
@Composable
fun FloatingPillBar(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    content: @Composable () -> Unit,
) {
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh
    if (vertical) {
        Column(
            modifier.clip(CircleShape).background(bg).padding(6.dp),
            verticalArrangement = GapArrangement,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    } else {
        Row(
            modifier.clip(CircleShape).background(bg).padding(6.dp),
            horizontalArrangement = GapArrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) { content() }
    }
}

/** Item [index] of [count] in a connected button group: the selected one morphs to a pill. */
@Composable
fun segmentShape(index: Int, count: Int, selected: Boolean, outer: Dp): Shape {
    val r by animateDpAsState(if (selected) outer else 6.dp, Kit.fast(), label = "seg")
    return remember(index, count, selected, outer, r) {
        when {
            selected -> RoundedCornerShape(r)
            index == 0 -> RoundedCornerShape(outer, r, r, outer)
            index == count - 1 -> RoundedCornerShape(r, outer, outer, r)
            else -> RoundedCornerShape(r)
        }
    }
}

/**
 * Connected segmented control (M3E button group). The selected segment morphs to a pill;
 * the rest keep tight inner corners. [enabled] greys single options out without hiding them.
 */
@Composable
fun <T> Segmented(
    options: List<Pair<String, T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true },
    height: Dp = Kit.Control,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val indication = LocalIndication.current
    Row(modifier.fillMaxWidth().height(height), horizontalArrangement = TightArrangement) {
        options.forEachIndexed { i, (text, value) ->
            val on = value == selected
            val ok = enabled(value)
            val src = remember { MutableInteractionSource() }
            val shape = segmentShape(i, options.size, on, height / 2)
            val bg by animateColorAsState(
                if (on) cs.secondaryContainer else cs.surfaceContainerHigh, label = "segbg",
            )
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .pressScale(0.96f, src, enabled = ok && !on)
                    .clip(shape).background(bg)
                    .clickable(src, indication, enabled = ok && !on, role = Role.RadioButton) {
                        haptics.play(HapticToken.ChipSelect)
                        onSelect(value)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (on) SegSelectedStyle else SegUnselectedStyle,
                    color = when {
                        !ok -> cs.onSurface.copy(alpha = 0.38f)
                        on -> cs.onSecondaryContainer
                        else -> cs.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Compact M3E switch: 40×24, thumb grows when on. */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val src = remember { MutableInteractionSource() }
    val xState = animateDpAsState(if (checked) 18.dp else 4.dp, Kit.fast(), label = "tx")
    val d by animateDpAsState(if (checked) 16.dp else 12.dp, Kit.fast(), label = "td")
    val track by animateColorAsState(if (checked) cs.primary else cs.surfaceContainerHighest, label = "tt")
    Box(
        Modifier.size(40.dp, 24.dp).pressScale(0.95f, src, enabled = enabled).clip(CircleShape).background(track)
            .clickable(src, null, enabled = enabled, role = Role.Switch) {
                val next = !checked
                haptics.play(if (next) HapticToken.SwitchOn else HapticToken.SwitchOff)
                onChange(next)
            },
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    translationX = xState.value.toPx()
                    translationY = ((24.dp - d) / 2).toPx()
                }
                .size(d).clip(CircleShape)
                .background(if (checked) cs.onPrimary else cs.outline)
        )
    }
}

/** Compact flat M3E "?" button: quiet outline when idle, solid primary only when active. */
@Composable
fun HelpButton(active: Boolean, onClick: () -> Unit, desc: String = "Preview") {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val src = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (active) cs.primary else Color.Transparent, label = "hbg")
    val fg by animateColorAsState(
        if (active) cs.onPrimary else cs.onSurfaceVariant.copy(alpha = 0.62f),
        label = "hfg",
    )
    val stroke by animateColorAsState(
        if (active) Color.Transparent else cs.outlineVariant.copy(alpha = 0.75f),
        label = "hbd",
    )
    Box(
        Modifier
            .size(19.dp)
            .pressScale(0.92f, src)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, stroke, CircleShape)
            .clickable(src, null, role = Role.Button) {
                haptics.play(if (!active) HapticToken.DrawerExpand else HapticToken.PanelDismiss)
                onClick()
            }
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Text("?", style = if (active) HelpActiveStyle else HelpIdleStyle, color = fg)
    }
}

/** One settings row: label (+ optional tag/help/value) and a trailing control. */
@Composable
fun SettingRow(
    text: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    tag: (@Composable () -> Unit)? = null,
    helpActive: Boolean = false,
    onHelp: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = GapArrangement,
    ) {
        Text(text, style = RowLabelStyle, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        tag?.invoke()
        onHelp?.let { HelpButton(helpActive, it, "$text preview") }
        Spacer(Modifier.weight(1f))
        value?.let { Text(it, style = RowValueStyle, color = cs.onSurfaceVariant) }
        trailing()
    }
}

@Composable
fun SwitchRow(
    text: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    tag: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    helpActive: Boolean = false,
    onHelp: (() -> Unit)? = null,
) = SettingRow(text, tag = tag, helpActive = helpActive, onHelp = onHelp) { Toggle(checked, onChange, enabled) }

/**
 * M3E slider: a thick active track, a bar handle, and a gap before the inactive track.
 * [steps] snaps to discrete stops; [onCommit] fires once on release.
 */
@Composable
fun Slider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onCommit: (Float) -> Unit = {},
    height: Dp = 24.dp,
    @DrawableRes icon: Int = 0,
    marker: Float? = null,
    description: String? = null,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val activeColor = if (enabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.38f)
    val haptics = LocalPentasHaptics.current
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    var drag by remember { mutableFloatStateOf(Float.NaN) }
    var lastBucket by remember { mutableIntStateOf(-1) }
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f)
    val maxBucket = if (steps > 0) steps + 1 else 20

    fun snap(f: Float): Float {
        val v = range.start + f.coerceIn(0f, 1f) * span
        if (steps <= 0) return v
        val step = span / (steps + 1)
        return range.start + ((v - range.start) / step).roundToInt() * step
    }

    fun bucketFor(snapped: Float): Int {
        val norm = ((snapped - range.start) / span).coerceIn(0f, 1f)
        return (norm * maxBucket).roundToInt()
    }

    BoxWithConstraints(
        modifier.fillMaxWidth().height(height)
            .progressSemantics(value, range, steps)
            .semantics {
                if (!enabled) disabled()
                description?.let { contentDescription = it }
                setProgress { requested ->
                    val next = snap((requested - range.start) / span)
                    if (!enabled || next == value) false else {
                        change(next)
                        commit(next)
                        true
                    }
                }
            }
            .pointerInput(range, steps, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o ->
                    val rawF = (o.x / size.width).coerceIn(0f, 1f)
                    val v = snap(rawF)
                    val normF = ((v - range.start) / span).coerceIn(0f, 1f)
                    val b = bucketFor(v)
                    if (b == 0 || b == maxBucket) {
                        haptics.play(HapticToken.BoundaryLimit)
                    } else {
                        haptics.play(HapticToken.SliderStep(normF))
                    }
                    change(v)
                    commit(v)
                }
            }
            .pointerInput(range, steps, enabled) {
                if (!enabled) return@pointerInput
                var moved = false
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        if (size.width <= 0) return@detectHorizontalDragGestures
                        drag = (o.x / size.width).coerceIn(0f, 1f)
                        lastBucket = bucketFor(snap(drag))
                        moved = false
                        haptics.play(HapticToken.ThumbGrab)
                    },
                    onDragEnd = {
                        if (moved && !drag.isNaN()) commit(snap(drag))
                        drag = Float.NaN
                        lastBucket = -1
                        moved = false
                    },
                    onDragCancel = { drag = Float.NaN; lastBucket = -1; moved = false },
                ) { c, dragAmount ->
                    if (size.width <= 0 || drag.isNaN()) return@detectHorizontalDragGestures
                    moved = true
                    drag = (drag + dragAmount / size.width).coerceIn(0f, 1f)
                    val snapped = snap(drag)
                    val b = bucketFor(snapped)
                    if (b != lastBucket) {
                        lastBucket = b
                        val normF = ((snapped - range.start) / span).coerceIn(0f, 1f)
                        val hitMarker = marker != null && abs(snapped - marker) <= (span / (maxBucket * 2f))
                        when {
                            b == 0 || b == maxBucket -> haptics.play(HapticToken.BoundaryLimit)
                            hitMarker -> haptics.play(HapticToken.EdgeSnap)
                            else -> haptics.play(HapticToken.SliderStep(normF))
                        }
                    }
                    change(snapped)
                    c.consume()
                }
            },
    ) {
        val f = ((value - range.start) / span).coerceIn(0f, 1f)
        val w = maxWidth
        val track = height * 2 / 3
        val handleX = (w - 3.dp) * f
        val r = track / 2
        val leftTrackShape = remember(r) { RoundedCornerShape(r, 3.dp, 3.dp, r) }
        val rightTrackShape = remember(r) { RoundedCornerShape(3.dp, r, r, 3.dp) }
        Box(
            Modifier.offset(y = (height - track) / 2).width((handleX - 4.dp).coerceAtLeast(0.dp)).height(track)
                .clip(leftTrackShape).background(activeColor),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (icon != 0 && handleX > 30.dp) {
                Box(Modifier.padding(start = 6.dp)) { Glyph(icon, cs.onPrimary, 14.dp) }
            }
        }
        Box(Modifier.offset(x = handleX).size(3.dp, height).clip(CircleShape).background(activeColor))
        Box(
            Modifier.offset(x = handleX + 7.dp, y = (height - track) / 2)
                .width((w - handleX - 7.dp).coerceAtLeast(0.dp)).height(track)
                .clip(rightTrackShape).background(cs.surfaceContainerHighest),
        )
        marker?.let { m ->
            val mf = ((m - range.start) / span).coerceIn(0f, 1f)
            Box(
                Modifier.offset(x = (w - 4.dp) * mf, y = height / 2 - 2.dp).size(4.dp)
                    .clip(CircleShape).background(cs.tertiary)
            )
        }
    }
}

/** Two-handle slider over [0, count); the handle nearest the touch moves. */
@Composable
fun RangeSlider(
    low: Int,
    high: Int,
    count: Int,
    onChange: (Int, Int) -> Unit,
    onCommit: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    marker: Int? = null,
    height: Dp = 24.dp,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val lo by rememberUpdatedState(low)
    val hi by rememberUpdatedState(high)
    val last = (count - 1).coerceAtLeast(1)
    var dragLow by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(Float.NaN) }
    var prevA by remember { mutableIntStateOf(low) }
    var prevB by remember { mutableIntStateOf(high) }
    fun index(f: Float) = (f.coerceIn(0f, 1f) * last).roundToInt()
    fun move(i: Int): Pair<Int, Int> = if (dragLow) i.coerceAtMost(hi) to hi else lo to i.coerceAtLeast(lo)
    fun pickLow(f: Float): Boolean {
        val i = f * last
        return if (lo == hi) i < lo else abs(i - lo) < abs(i - hi)
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(height)
            .pointerInput(count) {
                detectTapGestures { o ->
                    val f = (o.x / size.width).coerceIn(0f, 1f)
                    dragLow = pickLow(f)
                    val (a, b) = move(index(f))
                    val activeIdx = if (dragLow) a else b
                    if (activeIdx == 0 || activeIdx == last) {
                        haptics.play(HapticToken.BoundaryLimit)
                    } else {
                        haptics.play(HapticToken.SliderStep(activeIdx.toFloat() / last))
                    }
                    change(a, b)
                    commit(a, b)
                }
            }
            .pointerInput(count) {
                var moved = false
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        if (size.width <= 0) return@detectHorizontalDragGestures
                        drag = (o.x / size.width).coerceIn(0f, 1f)
                        dragLow = pickLow(drag)
                        prevA = lo
                        prevB = hi
                        moved = false
                        haptics.play(HapticToken.ThumbGrab)
                    },
                    onDragEnd = {
                        if (moved && !drag.isNaN()) {
                            val (a, b) = move(index(drag))
                            commit(a, b)
                        }
                        drag = Float.NaN
                        moved = false
                    },
                    onDragCancel = { drag = Float.NaN; moved = false },
                ) { c, dragAmount ->
                    if (size.width <= 0 || drag.isNaN()) return@detectHorizontalDragGestures
                    moved = true
                    drag = (drag + dragAmount / size.width).coerceIn(0f, 1f)
                    val (a, b) = move(index(drag))
                    if (a != prevA || b != prevB) {
                        prevA = a
                        prevB = b
                        val activeIdx = if (dragLow) a else b
                        when {
                            activeIdx == 0 || activeIdx == last || a == b -> haptics.play(HapticToken.BoundaryLimit)
                            marker != null && activeIdx == marker -> haptics.play(HapticToken.EdgeSnap)
                            else -> haptics.play(HapticToken.SliderStep(activeIdx.toFloat() / last))
                        }
                    }
                    change(a, b)
                    c.consume()
                }
            },
    ) {
        val w = maxWidth - 3.dp
        val track = height * 2 / 3
        val r = track / 2
        val leftTrackShape = remember(r) { RoundedCornerShape(r, 3.dp, 3.dp, r) }
        val rightTrackShape = remember(r) { RoundedCornerShape(3.dp, r, r, 3.dp) }
        val midTrackShape = remember { RoundedCornerShape(3.dp) }
        val x0 = w * (low.toFloat() / last)
        val x1 = w * (high.toFloat() / last)
        val y = (height - track) / 2
        if (x0 > 7.dp) Box(
            Modifier.offset(y = y).width(x0 - 4.dp).height(track)
                .clip(leftTrackShape).background(cs.surfaceContainerHighest),
        )
        val start = if (x0 > 7.dp) x0 + 7.dp else 0.dp
        Box(
            Modifier.offset(x = start, y = y).width((x1 - 4.dp - start).coerceAtLeast(0.dp)).height(track)
                .clip(if (x0 > 7.dp) midTrackShape else leftTrackShape)
                .background(cs.primary),
        )
        Box(Modifier.offset(x = x0).size(3.dp, height).clip(CircleShape).background(cs.primary))
        Box(Modifier.offset(x = x1).size(3.dp, height).clip(CircleShape).background(cs.primary))
        Box(
            Modifier.offset(x = x1 + 7.dp, y = y).width((w - x1 - 4.dp).coerceAtLeast(0.dp)).height(track)
                .clip(rightTrackShape).background(cs.surfaceContainerHighest),
        )
        marker?.let { m ->
            Box(
                Modifier.offset(x = w * (m.toFloat() / last), y = height / 2 - 2.dp).size(4.dp)
                    .clip(CircleShape).background(cs.tertiary)
            )
        }
    }
}

/** Page header inside the sidebar or a sheet: back, title, optional trailing actions. */
@Composable
fun PageHeader(
    title: String,
    onBack: () -> Unit,
    @DrawableRes back: Int,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = HeaderArrangement,
    ) {
        RoundButton(back, "Back", onBack)
        Text(title, style = PageTitleStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** Generic list item used by the detail pages (Bluetooth, Wi-Fi, apps). */
@Composable
fun ListItem(
    title: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val interactionModifier = if (onClick != null) {
        val src = remember { MutableInteractionSource() }
        val indication = LocalIndication.current
        Modifier
            .pressScale(0.985f, src)
            .clip(shape)
            .background(if (selected) cs.secondaryContainer else cs.surfaceContainer)
            .clickable(src, indication) {
                haptics.play(HapticToken.TapLight)
                onClick()
            }
    } else {
        Modifier
            .clip(shape)
            .background(if (selected) cs.secondaryContainer else cs.surfaceContainer)
    }
    Row(
        modifier.fillMaxWidth()
            .then(interactionModifier)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = ItemArrangement,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                title, style = if (selected) ListItemTitleSelectedStyle else ListItemTitleStyle, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) cs.onSecondaryContainer else cs.onSurface,
            )
            subtitle?.let {
                Text(it, style = ListItemSubtitleStyle, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}
