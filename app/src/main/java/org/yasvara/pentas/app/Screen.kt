/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.banner.BannerSource
import org.yasvara.pentas.data.banner.GameBannerRepository
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.label

private val ScreenSpacing = Arrangement.spacedBy(8.dp)
private val ScreenTitleStyle by lazy { label(34.sp, 560) }
private val BannerFadeSpec = tween<Float>(durationMillis = 220)

/** App screen scaffold: back, large title, actions, scrolling content on pure background. */
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(cs.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = ScreenSpacing,
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = ScreenSpacing,
        ) {
            onBack?.let { RoundButton(R.drawable.sym_arrow_back, "Back", it, size = 40.dp) }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(title, style = ScreenTitleStyle, color = cs.onSurface, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        content()
        Spacer(Modifier.height(24.dp))
    }
}

/** A navigation row inside a connected group. */
@Composable
fun NavRow(icon: ImageVector, title: String, value: String?, index: Int, count: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = remember(index, count) { Kit.connected(index, count, 24.dp, 6.dp) }
    ListItem(
        title = title, subtitle = value, shape = shape,
        modifier = Modifier.height(64.dp),
        leading = { Icon(icon, null, tint = cs.primary) },
        trailing = { Icon(org.yasvara.pentas.ui.kit.Sym.KeyboardArrowRight, null, tint = cs.onSurfaceVariant) },
        onClick = onClick,
    )
}

/**
 * Shared banner loader with synchronous RAM peek (zero-flicker across orientation morphs)
 * and off-main-thread decode/fetch via [GameBannerRepository] + [BannerBitmapCache].
 */
@Composable
fun rememberGameBanner(
    pkg: String,
    banners: GameBannerRepository,
    bitmaps: BannerBitmapCache,
    settings: AppSettings,
    reqW: Int,
): ImageBitmap? {
    val autoFetch = settings.bannerAutoFetch
    val sourceKey = settings.bannerSource
    val initial = remember(pkg, reqW) {
        banners.peekCachedPath(pkg)?.let { bitmaps.peekImageBitmap(it, reqW) }
    }
    val bmp by produceState(initial, pkg, reqW, autoFetch, sourceKey) {
        val resolved = withContext(Dispatchers.IO) {
            val cached = banners.getCached(pkg)?.localPath
            val path = cached ?: if (autoFetch) {
                banners.getOrFetch(pkg, BannerSource.fromKey(sourceKey))?.localPath
            } else null
            path?.let { bitmaps.getImageBitmap(it, reqW) }
        }
        if (resolved != null || value == null) value = resolved
    }
    return bmp
}

/**
 * Universal 16:9 / 2:1 game banner renderer.
 * Displays the crisp Play Store banner when cached; otherwise renders a flat M3 Expressive
 * atmospheric backdrop derived from a softly blurred app icon + tonal scrim + sharp emblem,
 * eliminating empty placeholder boxes across portrait, landscape, and game detail views.
 */
@Composable
fun GameBannerArt(
    banner: ImageBitmap?,
    icon: ImageBitmap?,
    modifier: Modifier = Modifier,
    showFallbackEmblem: Boolean = true,
    emblemSize: Dp = 44.dp,
) {
    val cs = MaterialTheme.colorScheme
    val outerEmblemShape = remember(emblemSize) { RoundedCornerShape(emblemSize * 0.34f) }
    val innerEmblemShape = remember(emblemSize) { RoundedCornerShape(emblemSize * 0.24f) }
    Box(
        modifier = modifier.background(cs.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = banner, animationSpec = BannerFadeSpec, label = "bannerFade") { currentBanner ->
            if (currentBanner != null) {
                Image(
                    bitmap = currentBanner,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    icon?.let {
                        Image(
                            bitmap = it,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().blur(26.dp).alpha(0.36f),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Box(Modifier.fillMaxSize().background(cs.surfaceContainerHighest.copy(alpha = 0.44f)))
                    if (showFallbackEmblem) {
                        Box(
                            Modifier
                                .size(emblemSize + 14.dp)
                                .clip(outerEmblemShape)
                                .background(cs.surfaceContainer.copy(alpha = 0.92f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            icon?.let {
                                Image(
                                    bitmap = it,
                                    contentDescription = null,
                                    modifier = Modifier.size(emblemSize).clip(innerEmblemShape),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
