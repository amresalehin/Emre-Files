package com.amresalehin.emregallery.core.ui
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.channels.Channel
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect

import androidx.compose.animation.core.*
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** A precomputed fast-scroll anchor in the LazyColumn/LazyGrid absolute item index space. */
@Immutable
data class FastScrollSection(
    val itemIndex: Int,
    val label: String,
    val groupKey: Long? = null
)

internal const val GALLERY_FLING_BOOST_START_VELOCITY = 900f
internal const val GALLERY_FLING_BOOST_FULL_VELOCITY = 2_800f
internal const val GALLERY_FLING_MAX_MULTIPLIER = 1.45f
internal const val GALLERY_FLING_MAX_ABS_VELOCITY = 22_000f

internal fun computeGalleryFlingVelocity(
    initialVelocity: Float,
    density: Float = 3f
): Float {
    if (!initialVelocity.isFinite()) return 0f
    val densityScale = (if (density.isFinite() && density > 0f) density else 3f) / 3f
    val startVelocity = GALLERY_FLING_BOOST_START_VELOCITY * densityScale
    val fullVelocity = GALLERY_FLING_BOOST_FULL_VELOCITY * densityScale
    val maxVelocity = GALLERY_FLING_MAX_ABS_VELOCITY * densityScale
    val absVelocity = abs(initialVelocity)
    if (absVelocity <= startVelocity) return initialVelocity
    val progress = (
        (absVelocity - startVelocity) /
            (fullVelocity - startVelocity).coerceAtLeast(1f)
        ).coerceIn(0f, 1f)
    val multiplier = 1f + (GALLERY_FLING_MAX_MULTIPLIER - 1f) * progress
    val boosted = (absVelocity * multiplier).coerceAtMost(maxVelocity)
    return if (initialVelocity < 0f) -boosted else boosted
}

@Composable
internal fun rememberGalleryFlingBehavior(): FlingBehavior {
    val decaySpec = rememberSplineBasedDecay<Float>()
    val density = LocalDensity.current.density
    return remember(decaySpec, density) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                val targetVelocity = computeGalleryFlingVelocity(initialVelocity, density)
                if (abs(targetVelocity) <= 1f) return initialVelocity
                var velocityLeft = targetVelocity
                var lastValue = 0f
                val animationState = AnimationState(
                    initialValue = 0f,
                    initialVelocity = targetVelocity
                )
                animationState.animateDecay(decaySpec) {
                    val delta = value - lastValue
                    val consumed = scrollBy(delta)
                    lastValue = value
                    velocityLeft = this.velocity
                    if (abs(delta - consumed) > 0.5f) cancelAnimation()
                }
                return velocityLeft
            }
        }
    }
}

/**
 * Tracks a scrollable container's scroll state and reports busy/idle to
 * [UiResponsivenessCoordinator] so background disk writes and indexers yield
 * cleanly during active scrolling across every screen in the app.
 */
@Composable
internal fun ObserveScrollBusy(
    tag: String,
    isScrollInProgress: () -> Boolean
) {
    LaunchedEffect(tag) {
        snapshotFlow { isScrollInProgress() }
            .distinctUntilChanged()
            .collect { busy ->
                UiResponsivenessCoordinator.setUiBusy(tag, busy)
            }
    }
    DisposableEffect(tag) {
        onDispose {
            UiResponsivenessCoordinator.setUiBusy(tag, false)
        }
    }
}

/**
 * Rolling RAM thumbnail prefetcher for any media screen, warming up to [prefetchCount]
 * upcoming thumbnails ahead of the viewport in 4-item parallel batches while skipping
 * cold uncached files so visible tiles never contend with speculative decoding.
 */

internal data class FastScrollbarMetrics(
    val thumbTopPx: Float = 0f,
    val thumbHeightPx: Float = 0f,
    val canScroll: Boolean = false
)

internal const val FAST_SCROLLBAR_THUMB_HEIGHT_DP = 56f
internal const val FAST_SCROLLBAR_THUMB_WIDTH_DP = 5f

/** Places the thumb symmetrically around the scrollbar rail centerline. */
internal fun calculateFastScrollbarThumbLeftPx(
    thumbCenterPx: Float,
    thumbWidthPx: Float
): Float = thumbCenterPx - thumbWidthPx.coerceAtLeast(0f) / 2f

/** Maps thumb displacement to continuous content-pixel displacement during a drag. */
internal fun calculateFastScrollbarDragScrollOffsetPx(
    thumbTopPx: Float,
    dragStartThumbTopPx: Float,
    maxThumbTravelPx: Float,
    estimatedScrollRangePx: Float
): Float {
    if (
        !thumbTopPx.isFinite() ||
        !dragStartThumbTopPx.isFinite() ||
        !maxThumbTravelPx.isFinite() ||
        maxThumbTravelPx <= 0f ||
        !estimatedScrollRangePx.isFinite() ||
        estimatedScrollRangePx <= 0f
    ) {
        return 0f
    }
    return ((thumbTopPx - dragStartThumbTopPx) / maxThumbTravelPx) * estimatedScrollRangePx
}

internal data class FastScrollbarDragTarget(
    val itemIndex: Int = 0,
    val scrollOffsetPx: Int = 0
)

/**
 * Maps a thumb top position on the track directly to a continuous (itemIndex, scrollOffsetPx)
 * target so fast scrolling jumps in O(1) via scrollToItem() without walking intermediate items.
 */
internal fun calculateFastScrollbarDragTarget(
    thumbTopPx: Float,
    maxThumbTravelPx: Float,
    maxIndex: Float,
    itemSizePx: Float,
    maxValidIndex: Int,
    columns: Int = 1
): FastScrollbarDragTarget {
    if (
        !thumbTopPx.isFinite() ||
        !maxThumbTravelPx.isFinite() ||
        maxThumbTravelPx <= 0f ||
        !maxIndex.isFinite() ||
        maxIndex <= 0f ||
        !itemSizePx.isFinite() ||
        itemSizePx <= 0f ||
        maxValidIndex <= 0
    ) {
        return FastScrollbarDragTarget()
    }
    val safeColumns = columns.coerceAtLeast(1)
    val fraction = (thumbTopPx / maxThumbTravelPx).coerceIn(0f, 1f)
    val continuousIndex = fraction * maxIndex
    val continuousRow = continuousIndex / safeColumns
    val rowIndex = continuousRow.toInt().coerceAtLeast(0)
    val itemIndex = (rowIndex * safeColumns).coerceIn(0, maxValidIndex)
    val rowFraction = (continuousRow - rowIndex).coerceIn(0f, 1f)
    val rowHeightPx = itemSizePx * safeColumns
    val scrollOffsetPx = (rowFraction * rowHeightPx).roundToInt().coerceAtLeast(0)
    return FastScrollbarDragTarget(
        itemIndex = itemIndex,
        scrollOffsetPx = scrollOffsetPx
    )
}

/**
 * Returns the fixed 56 dp thumb height in pixels, capped to the available track.
 * Content size affects thumb travel, never its visual length.
 */
internal fun calculateFixedFastScrollbarThumbHeightPx(
    viewportHeightPx: Float,
    density: Float
): Float {
    if (
        !viewportHeightPx.isFinite() ||
        viewportHeightPx <= 0f ||
        !density.isFinite() ||
        density <= 0f
    ) {
        return 0f
    }
    return (FAST_SCROLLBAR_THUMB_HEIGHT_DP * density).coerceAtMost(viewportHeightPx)
}

/** Converts the grid's cell-based LazyGrid index into an estimated pixel scroll position. */
internal fun gridFastScrollbarPositionPx(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    gridColumns: Int,
    estimatedRowHeightPx: Float
): Float {
    val columns = gridColumns.coerceAtLeast(1)
    val rowIndex = firstVisibleItemIndex.coerceAtLeast(0) / columns
    return rowIndex * estimatedRowHeightPx.coerceAtLeast(1f) +
        firstVisibleItemScrollOffset.coerceAtLeast(0)
}

/**
 * Layout values used to calculate the scrollbar's static geometry. Deliberately excludes
 * scrollOffset: that value changes for every pixel and must not invalidate marker geometry.
 */
private data class FastScrollbarLayoutSnapshot(
    val totalItemsCount: Int,
    val visibleItemsCount: Int,
    val firstVisibleItemSizePx: Int,
    val canScroll: Boolean
)

internal data class FastScrollbarGeometry(
    val totalItemsCount: Int = 0,
    val visibleItemsCount: Int = 0,
    val thumbHeightPx: Float = 0f,
    val maxThumbTravelPx: Float = 0f,
    val maxIndex: Float = 1f,
    val firstVisibleItemSizePx: Float = 1f,
    val canScroll: Boolean = false
)

/** Rebuilt only when the list's item window or viewport dimensions change. */
private fun calculateFastScrollbarGeometry(
    snapshot: FastScrollbarLayoutSnapshot,
    viewportHeightPx: Float,
    density: Float
): FastScrollbarGeometry {
    if (
        snapshot.totalItemsCount <= 0 ||
        snapshot.visibleItemsCount <= 0 ||
        viewportHeightPx <= 0f
    ) {
        return FastScrollbarGeometry(
            totalItemsCount = snapshot.totalItemsCount,
            visibleItemsCount = snapshot.visibleItemsCount,
            canScroll = snapshot.canScroll
        )
    }

    // Keep the draggable thumb visually consistent; only its available travel changes.
    val thumbHeight = calculateFixedFastScrollbarThumbHeightPx(
        viewportHeightPx = viewportHeightPx,
        density = density
    )

    return FastScrollbarGeometry(
        totalItemsCount = snapshot.totalItemsCount,
        visibleItemsCount = snapshot.visibleItemsCount,
        thumbHeightPx = thumbHeight,
        maxThumbTravelPx = (viewportHeightPx - thumbHeight).coerceAtLeast(1f),
        maxIndex = (snapshot.totalItemsCount - snapshot.visibleItemsCount)
            .coerceAtLeast(1).toFloat(),
        firstVisibleItemSizePx = snapshot.firstVisibleItemSizePx.coerceAtLeast(1).toFloat(),
        canScroll = snapshot.canScroll
    )
}

/**
 * The continuous scroll offset is the only per-frame input. All list-size and thumb geometry
 * calculations are cached in FastScrollbarGeometry and refreshed at item/layout boundaries.
 */
internal fun fastScrollbarMetrics(
    geometry: FastScrollbarGeometry,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    currentFirstVisibleItemSizePx: Float = geometry.firstVisibleItemSizePx,
    columns: Int = 1
): FastScrollbarMetrics {
    if (!geometry.canScroll || geometry.totalItemsCount <= 0) return FastScrollbarMetrics()

    val safeColumns = columns.coerceAtLeast(1)
    val subRowFraction = (
        firstVisibleItemScrollOffset.toFloat() / currentFirstVisibleItemSizePx.coerceAtLeast(1f)
    ).coerceIn(0f, 1f)
    // In multi-column grids, firstVisibleItemIndex advances by `columns` per row while
    // firstVisibleItemScrollOffset spans one full row height.
    val continuousIndex = firstVisibleItemIndex.toFloat() + subRowFraction * safeColumns
    val scrollFraction = (continuousIndex / geometry.maxIndex).coerceIn(0f, 1f)

    return FastScrollbarMetrics(
        thumbTopPx = geometry.maxThumbTravelPx * scrollFraction,
        thumbHeightPx = geometry.thumbHeightPx,
        canScroll = true
    )
}

internal fun fastScrollbarSectionMarkerFraction(
    sectionItemIndex: Int,
    totalItemsCount: Int
): Float {
    val denominator = (totalItemsCount - 1).coerceAtLeast(1).toFloat()
    return (sectionItemIndex.toFloat() / denominator).coerceIn(0f, 1f)
}

// Ignore tiny touch/scroll nudges. Two list-item boundaries are a useful
// threshold for meaningful movement without delaying the pill through a long fling.
internal const val NORMAL_SCROLL_DATE_PILL_REVEAL_ITEM_DELTA = 2

internal fun hasReachedNormalScrollDatePillThreshold(
    startingItemIndex: Int,
    currentItemIndex: Int
): Boolean = abs(currentItemIndex - startingItemIndex) >= NORMAL_SCROLL_DATE_PILL_REVEAL_ITEM_DELTA

/** Keep group markers legible on long timelines without drawing an excessive number of dots. */
internal fun shouldDrawFastScrollMarker(
    index: Int,
    markerCount: Int,
    sectionItemIndex: Int,
    activeItemIndex: Int?,
    maxMarkers: Int = 48
): Boolean {
    if (markerCount <= 0 || maxMarkers <= 0 || index !in 0 until markerCount) return false
    val stride = ((markerCount + maxMarkers - 1) / maxMarkers).coerceAtLeast(1)
    return index % stride == 0 || sectionItemIndex == activeItemIndex
}

/** Build marker geometry only when section/layout geometry changes, not on every scroll pixel. */
private fun buildFastScrollbarMarkerPath(
    sections: List<FastScrollSection>,
    geometry: FastScrollbarGeometry,
    markerCenterX: Float,
    markerRadius: Float
): Path = Path().apply {
    if (!geometry.canScroll || geometry.totalItemsCount <= 0 || geometry.visibleItemsCount <= 0) {
        return@apply
    }

    sections.forEachIndexed { index, section ->
        if (
            shouldDrawFastScrollMarker(
                index = index,
                markerCount = sections.size,
                sectionItemIndex = section.itemIndex,
                activeItemIndex = null
            ) &&
            section.itemIndex in 0 until geometry.totalItemsCount
        ) {
            val markerTop = fastScrollbarSectionMarkerFraction(
                sectionItemIndex = section.itemIndex,
                totalItemsCount = geometry.totalItemsCount
            ) * geometry.maxThumbTravelPx
            val markerY = (
                markerTop + geometry.thumbHeightPx / 2f
            ).coerceIn(0f, geometry.maxThumbTravelPx + geometry.thumbHeightPx)
            addOval(
                Rect(
                    left = markerCenterX - markerRadius,
                    top = markerY - markerRadius,
                    right = markerCenterX + markerRadius,
                    bottom = markerY + markerRadius
                )
            )
        }
    }
}

private fun findActiveFastScrollSection(
    sections: List<FastScrollSection>,
    firstVisibleItemIndex: Int
): FastScrollSection? {
    if (sections.isEmpty()) return null
    var low = 0
    var high = sections.lastIndex
    var candidate = -1
    while (low <= high) {
        val middle = (low + high) ushr 1
        if (sections[middle].itemIndex <= firstVisibleItemIndex) {
            candidate = middle
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return if (candidate >= 0) sections[candidate] else sections.firstOrNull()
}


@Composable
internal fun HomeFastScrollbar(
    listState: androidx.compose.foundation.lazy.LazyListState,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    thumbColor: Color,
    sections: List<FastScrollSection> = emptyList(),
    previewSections: List<FastScrollSection> = sections
) {
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var scrollbarVisible by remember { mutableStateOf(false) }
    var normalScrollPillVisible by remember(listState) { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current


    // Show the scrollbar immediately when scrolling starts. Keep it visible
    // through short fling gaps, then hide it after the existing idle delay.
    LaunchedEffect(dragging, listState) {
        if (dragging) {
            scrollbarVisible = true
            return@LaunchedEffect
        }
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling) {
                    scrollbarVisible = true
                } else {
                    delay(650)
                    if (!dragging && !listState.isScrollInProgress) {
                        scrollbarVisible = false
                    }
                }
            }
    }

    // Show the current grouping pill during fast-scroll drag and once normal scrolling
    // moves past the reveal threshold, hiding cleanly after scroll settles.
    LaunchedEffect(dragging, listState) {
        if (dragging) {
            normalScrollPillVisible = true
            return@LaunchedEffect
        }
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling) {
                    if (!normalScrollPillVisible) {
                        val startIndex = listState.firstVisibleItemIndex
                        snapshotFlow { listState.firstVisibleItemIndex }
                            .first { currentIndex ->
                                hasReachedNormalScrollDatePillThreshold(startIndex, currentIndex)
                            }
                        normalScrollPillVisible = true
                    }
                } else {
                    delay(650)
                    if (!dragging && !listState.isScrollInProgress) {
                        normalScrollPillVisible = false
                    }
                }
            }
    }

    val scrollbarAlpha by animateFloatAsState(
        targetValue = if (scrollbarVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (scrollbarVisible) 0 else 180),
        label = "fast scrollbar visibility"
    )
    // The large highlighted dot belongs to the active Group by section.
    // The pill independently follows the active media row's selected sort value.
    val activeGroupSectionState = remember(listState, sections) {
        derivedStateOf {
            findActiveFastScrollSection(sections, listState.firstVisibleItemIndex)
        }
    }
    val activeSortPreviewSectionState = remember(listState, previewSections) {
        derivedStateOf {
            findActiveFastScrollSection(previewSections, listState.firstVisibleItemIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topContentPadding, bottom = bottomContentPadding)
    ) {
        // The interaction rail remains narrow, but the floating section label is a
        // sibling in this full-width parent so it can measure to the width of its text.
        var viewportHeightPx by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size -> viewportHeightPx = size.height.toFloat() }
        ) {
            // Only discrete layout values feed this geometry cache. Scroll-offset changes are
            // kept out of composition and consumed as a scalar by the drawing callback.
            var scrollbarGeometry by remember(listState) {
                mutableStateOf(FastScrollbarGeometry())
            }
            val currentScrollbarGeometry by rememberUpdatedState(scrollbarGeometry)
            LaunchedEffect(listState, viewportHeightPx, density.density) {
                // Visible-item count and first-row height can fluctuate as partially clipped
                // variable-height rows cross the viewport. Do not feed those pixel-by-pixel
                // layout changes, or top/bottom edge transitions, back into thumb dimensions.
                // Re-measure only when the backing LazyColumn item count changes.
                snapshotFlow {
                    val layout = listState.layoutInfo
                    layout.totalItemsCount to layout.visibleItemsInfo.isNotEmpty()
                }.distinctUntilChanged().collect {
                    val layout = listState.layoutInfo
                    val visible = layout.visibleItemsInfo
                    val snapshot = FastScrollbarLayoutSnapshot(
                        totalItemsCount = layout.totalItemsCount,
                        visibleItemsCount = visible.size,
                        firstVisibleItemSizePx = visible.firstOrNull()?.size ?: 1,
                        canScroll = listState.canScrollBackward || listState.canScrollForward
                    )
                    scrollbarGeometry = calculateFastScrollbarGeometry(
                        snapshot = snapshot,
                        viewportHeightPx = viewportHeightPx,
                        density = density.density
                    )
                }
            }

            // Do not recalculate/redraw thumb geometry for every one-pixel scroll delta.
            // Conflate raw LazyList positions and calculate only once per display frame. This
            // adapts to 60/90/120 Hz displays while leaving the LazyColumn frame-synchronous.
            val scrollbarMetricsState = remember(listState) {
                mutableStateOf(FastScrollbarMetrics())
            }
            // Synchronous draw/layer-phase thumb position while dragging so the thumb
            // tracks finger movement 1:1 without waiting for LazyListState round-trips.
            val dragThumbTopState = remember(listState) {
                mutableFloatStateOf(Float.NaN)
            }
            val dragTargetItemIndexState = remember(listState) {
                mutableIntStateOf(-1)
            }
            val currentDragging by rememberUpdatedState(dragging)
            LaunchedEffect(listState) {
                // Geometry and scroll position share one frame-coalesced stream. Updating
                // cached layout geometry no longer cancels/restarts the scroll collector,
                // which previously caused a one-frame thumb reset at row boundaries.
                snapshotFlow {
                    Triple(
                        scrollbarGeometry,
                        listState.firstVisibleItemIndex,
                        listState.firstVisibleItemScrollOffset
                    )
                }.conflate().collect { (geometry, index, offset) ->
                    if (currentDragging) return@collect
                    withFrameNanos { }
                    if (currentDragging) return@collect
                    val liveFirstItemSize = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull()
                        ?.size
                        ?.takeIf { it > 0 }
                        ?.toFloat()
                        ?: geometry.firstVisibleItemSizePx
                    scrollbarMetricsState.value = fastScrollbarMetrics(
                        geometry = geometry,
                        firstVisibleItemIndex = index,
                        firstVisibleItemScrollOffset = offset,
                        currentFirstVisibleItemSizePx = liveFirstItemSize
                    )
                }
            }

            val thumbCenterX = remember(density) { with(density) { 44.dp.toPx() } }
            val markerRadiusPx = remember(density) { with(density) { 1.6.dp.toPx() } }
            val activeMarkerRadiusPx = remember(density) { with(density) { 2.25.dp.toPx() } }
            val markerPath = remember(
                sections,
                scrollbarGeometry.totalItemsCount,
                scrollbarGeometry.maxIndex,
                scrollbarGeometry.thumbHeightPx,
                scrollbarGeometry.maxThumbTravelPx,
                scrollbarGeometry.canScroll,
                thumbCenterX,
                markerRadiusPx
            ) {
                buildFastScrollbarMarkerPath(
                    sections = sections,
                    geometry = scrollbarGeometry,
                    markerCenterX = thumbCenterX,
                    markerRadius = markerRadiusPx
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(48.dp)
            ) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = scrollbarAlpha }
                ) {
                    val geometry = scrollbarGeometry
                    val metrics = scrollbarMetricsState.value
                    if (!metrics.canScroll || geometry.totalItemsCount <= 0) return@Canvas

                    // Group dots stay on the scrollbar's centerline; the active group is
                    // emphasized separately. Neither indicator affects thumb drag behavior.
                    drawPath(markerPath, thumbColor.copy(alpha = 0.58f))
                    val activeGroup = activeGroupSectionState.value
                    if (
                        activeGroup != null &&
                        activeGroup.itemIndex in 0 until geometry.totalItemsCount
                    ) {
                        val activeMarkerTop = fastScrollbarSectionMarkerFraction(
                            sectionItemIndex = activeGroup.itemIndex,
                            totalItemsCount = geometry.totalItemsCount
                        ) * geometry.maxThumbTravelPx
                        val activeMarkerY = (
                            activeMarkerTop + geometry.thumbHeightPx / 2f
                        ).coerceIn(0f, size.height)
                        drawCircle(
                            color = thumbColor.copy(alpha = 0.98f),
                            radius = activeMarkerRadiusPx,
                            center = Offset(thumbCenterX, activeMarkerY)
                        )
                    }

                    val thumbHeight = metrics.thumbHeightPx.coerceAtMost(size.height)
                    val thumbWidth = FAST_SCROLLBAR_THUMB_WIDTH_DP.dp.toPx()
                    val liveDragTop = dragThumbTopState.floatValue
                    val effectiveThumbTop = if (!liveDragTop.isNaN()) liveDragTop else metrics.thumbTopPx
                    val thumbTop = effectiveThumbTop.coerceIn(0f, size.height - thumbHeight)
                    drawRoundRect(
                        color = thumbColor.copy(alpha = if (dragging) 1f else 0.92f),
                        topLeft = Offset(calculateFastScrollbarThumbLeftPx(thumbCenterX, thumbWidth), thumbTop),
                        size = androidx.compose.ui.geometry.Size(thumbWidth, thumbHeight),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbWidth / 2f)
                    )
                }

                // This is the only pointer-input node: its hitbox follows the thumb,
                // not the full-height rail. Empty rail space remains transparent to touches.
                // Read thumbHeightPx from scrollbarGeometry (layout-boundary state) instead of
                // per-frame scrollbarMetricsState so scrolling never recomposes this Box.
                val thumbHeightDp = remember(scrollbarGeometry.thumbHeightPx, density) {
                    with(density) { scrollbarGeometry.thumbHeightPx.coerceAtLeast(0f).toDp() }
                }
                val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)
                val currentScrollbarVisible by rememberUpdatedState(scrollbarVisible)
                val thumbCoordinatesRef = remember(listState) {
                    java.util.concurrent.atomic.AtomicReference<LayoutCoordinates?>(null)
                }
                // Only compose the pointer-input hit box while the scrollbar is visible so
                // hidden thumbs never intercept sibling touches on underlying gallery tiles.
                if (scrollbarVisible && scrollbarGeometry.canScroll && thumbHeightDp > 0.dp) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .graphicsLayer {
                            val liveDragTop = dragThumbTopState.floatValue
                            translationY = if (!liveDragTop.isNaN()) {
                                liveDragTop
                            } else {
                                scrollbarMetricsState.value.thumbTopPx
                            }
                        }
                        .width(48.dp)
                        .height(thumbHeightDp)
                        .onGloballyPositioned { thumbCoordinatesRef.set(it) }
                        .pointerInput(listState) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!currentScrollbarVisible && !dragging) {
                                    return@awaitEachGesture
                                }
                                val initialMetrics = scrollbarMetricsState.value
                                if (!initialMetrics.canScroll || initialMetrics.thumbHeightPx <= 0f) {
                                    return@awaitEachGesture
                                }

                                // Capture the finger's window-space Y at touch-down. Because
                                // localToWindow() uses the exact same committed graphicsLayer
                                // matrix that produced change.position, the layer translation
                                // cancels out and never drifts when frames are busy.
                                val grabOffsetPx = down.position.y
                                val downWindowY = thumbCoordinatesRef.get()
                                    ?.takeIf { it.isAttached }
                                    ?.localToWindow(down.position)
                                    ?.y
                                val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                    change.consume()
                                }

                                if (dragStart != null) {
                                    dragging = true
                                    val dragStartThumbTop = initialMetrics.thumbTopPx
                                    var currentThumbTop = dragStartThumbTop

                                    // Jump directly via scrollToItem(index, offsetPx) in O(1)
                                    // instead of scrollBy(), which walks and measures every
                                    // skipped row on the main thread during fast drags.
                                    val scrollTargets = Channel<FastScrollbarDragTarget>(Channel.CONFLATED)
                                    val scrollJob = scope.launch {
                                        var lastTarget: FastScrollbarDragTarget? = null
                                        for (target in scrollTargets) {
                                            if (target != lastTarget) {
                                                lastTarget = target
                                                listState.scrollToItem(target.itemIndex, target.scrollOffsetPx)
                                            }
                                        }
                                    }

                                    fun updateDragPosition(position: Offset) {
                                        val geometry = currentScrollbarGeometry
                                        val totalItems = geometry.totalItemsCount
                                        val visibleCount = geometry.visibleItemsCount
                                        val trackHeight = currentViewportHeightPx
                                        if (
                                            totalItems > visibleCount &&
                                            visibleCount > 0 &&
                                            trackHeight > 0f
                                        ) {
                                            val thumbHeight = geometry.thumbHeightPx
                                                .coerceAtMost(trackHeight).coerceAtLeast(1f)
                                            val maxThumbTravel =
                                                (trackHeight - thumbHeight).coerceAtLeast(1f)

                                            val currentWindowY = thumbCoordinatesRef.get()
                                                ?.takeIf { it.isAttached }
                                                ?.localToWindow(position)
                                                ?.y
                                            val desiredThumbTop = if (downWindowY != null && currentWindowY != null) {
                                                (dragStartThumbTop + (currentWindowY - downWindowY))
                                                    .coerceIn(0f, maxThumbTravel)
                                            } else {
                                                val pointerYInTrack = currentThumbTop + position.y
                                                (pointerYInTrack - grabOffsetPx)
                                                    .coerceIn(0f, maxThumbTravel)
                                            }
                                            currentThumbTop = desiredThumbTop
                                            dragThumbTopState.floatValue = desiredThumbTop

                                            val target = calculateFastScrollbarDragTarget(
                                                thumbTopPx = desiredThumbTop,
                                                maxThumbTravelPx = maxThumbTravel,
                                                maxIndex = geometry.maxIndex,
                                                itemSizePx = geometry.firstVisibleItemSizePx,
                                                maxValidIndex = (totalItems - 1).coerceAtLeast(0)
                                            )
                                            dragTargetItemIndexState.intValue = target.itemIndex
                                            scrollTargets.trySend(target)
                                        }
                                    }

                                    var deferScrollCleanup = false
                                    try {
                                        // Apply the touch-slop displacement immediately so the
                                        // thumb snaps right under the finger on drag start.
                                        updateDragPosition(dragStart.position)

                                        verticalDrag(down.id) { change ->
                                            change.consume()
                                            updateDragPosition(change.position)
                                        }

                                        scrollTargets.close()
                                        deferScrollCleanup = true
                                        scope.launch {
                                            // Let the worker drain the final finger-position target before
                                            // restoring the thumb to its LazyList-derived position.
                                            scrollJob.join()
                                            val settledGeometry = currentScrollbarGeometry
                                            scrollbarMetricsState.value = fastScrollbarMetrics(
                                                settledGeometry,
                                                listState.firstVisibleItemIndex,
                                                listState.firstVisibleItemScrollOffset
                                            )
                                            dragging = false
                                            dragThumbTopState.floatValue = Float.NaN
                                            dragTargetItemIndexState.intValue = -1
                                        }
                                    } finally {
                                        if (!deferScrollCleanup) {
                                            scrollTargets.close()
                                            scrollJob.cancel()
                                            dragging = false
                                            dragThumbTopState.floatValue = Float.NaN
                                            dragTargetItemIndexState.intValue = -1
                                        }
                                    }
                                }
                            }
                        }
                ) {
                }
                }
            }
            val liveGroupSectionProvider: () -> FastScrollSection? = {
                val dragIdx = dragTargetItemIndexState.intValue
                if (dragging && dragIdx >= 0) {
                    findActiveFastScrollSection(sections, dragIdx)
                } else {
                    activeGroupSectionState.value
                }
            }
            val livePreviewSectionProvider: () -> FastScrollSection? = {
                val dragIdx = dragTargetItemIndexState.intValue
                if (dragging && dragIdx >= 0) {
                    findActiveFastScrollSection(previewSections, dragIdx)
                        ?: findActiveFastScrollSection(sections, dragIdx)
                } else {
                    activeSortPreviewSectionState.value ?: activeGroupSectionState.value
                }
            }
            if (dragging && scrollbarGeometry.canScroll && sections.isNotEmpty()) {
                FastScrollbarMilestoneLabels(
                    sections = sections,
                    geometry = scrollbarGeometry,
                    activeSectionProvider = liveGroupSectionProvider,
                    viewportHeightPx = viewportHeightPx
                )
            }
            FastScrollbarPreviewPill(
                visible = dragging || normalScrollPillVisible,
                isFastScrollDragging = dragging,
                canScroll = scrollbarGeometry.canScroll,
                activeSectionProvider = livePreviewSectionProvider,
                scrollbarMetricsState = scrollbarMetricsState,
                dragThumbTopState = dragThumbTopState,
                viewportHeightPx = viewportHeightPx,
                pillAlphaProvider = { if (dragging) 1f else scrollbarAlpha }
            )
        }
    }
}


/**
 * [androidx.compose.foundation.ScrollState] counterpart to [HomeFastScrollbar] for vertically
 * scrollable [Column] and text containers. Reuses the exact same thumb width, fixed thumb height,
 * idle fade timing, and draggable thumb hitbox.
 */
@Composable
internal fun HomeFastScrollStateScrollbar(
    scrollState: androidx.compose.foundation.ScrollState,
    topContentPadding: Dp = 0.dp,
    bottomContentPadding: Dp = 0.dp,
    thumbColor: Color
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var dragging by remember(scrollState) { mutableStateOf(false) }
    var scrollbarVisible by remember(scrollState) { mutableStateOf(false) }
    var viewportHeightPx by remember(scrollState) { mutableFloatStateOf(0f) }
    val dragThumbTopState = remember(scrollState) { mutableFloatStateOf(Float.NaN) }

    LaunchedEffect(dragging, scrollState) {
        if (dragging) {
            scrollbarVisible = true
            return@LaunchedEffect
        }
        snapshotFlow { scrollState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling) {
                    scrollbarVisible = true
                } else {
                    delay(650)
                    if (!dragging && !scrollState.isScrollInProgress) {
                        scrollbarVisible = false
                    }
                }
            }
    }

    val scrollbarAlpha by animateFloatAsState(
        targetValue = if (scrollbarVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (scrollbarVisible) 0 else 180),
        label = "fast scrollstate scrollbar visibility"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topContentPadding, bottom = bottomContentPadding)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size -> viewportHeightPx = size.height.toFloat() }
        ) {
            val maxScroll = scrollState.maxValue
            val canScroll = maxScroll > 0 && maxScroll < Int.MAX_VALUE && viewportHeightPx > 0f
            val thumbHeightPx = if (canScroll) {
                calculateFixedFastScrollbarThumbHeightPx(viewportHeightPx, density.density)
                    .coerceAtMost(viewportHeightPx)
            } else {
                0f
            }
            val maxThumbTravel = (viewportHeightPx - thumbHeightPx).coerceAtLeast(1f)
            val thumbCenterX = remember(density) { with(density) { 32.dp.toPx() } }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(36.dp)
            ) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = scrollbarAlpha }
                ) {
                    val liveMax = scrollState.maxValue
                    if (liveMax <= 0 || liveMax == Int.MAX_VALUE || thumbHeightPx <= 0f) return@Canvas
                    val thumbHeight = thumbHeightPx.coerceAtMost(size.height)
                    val travel = (size.height - thumbHeight).coerceAtLeast(1f)
                    val fraction = (scrollState.value.toFloat() / liveMax.toFloat()).coerceIn(0f, 1f)
                    val liveDragTop = dragThumbTopState.floatValue
                    val effectiveThumbTop = if (!liveDragTop.isNaN()) liveDragTop else (fraction * travel)
                    val thumbTop = effectiveThumbTop.coerceIn(0f, size.height - thumbHeight)
                    val thumbWidth = FAST_SCROLLBAR_THUMB_WIDTH_DP.dp.toPx()
                    drawRoundRect(
                        color = thumbColor.copy(alpha = if (dragging) 1f else 0.92f),
                        topLeft = Offset(calculateFastScrollbarThumbLeftPx(thumbCenterX, thumbWidth), thumbTop),
                        size = androidx.compose.ui.geometry.Size(thumbWidth, thumbHeight),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbWidth / 2f)
                    )
                }

                val thumbHeightDp = remember(thumbHeightPx, density) {
                    with(density) { thumbHeightPx.coerceAtLeast(0f).toDp() }
                }
                val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)
                val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)
                val currentScrollbarVisible by rememberUpdatedState(scrollbarVisible)
                val thumbCoordinatesRef = remember(scrollState) {
                    java.util.concurrent.atomic.AtomicReference<LayoutCoordinates?>(null)
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            val liveMax = scrollState.maxValue
                            val liveDragTop = dragThumbTopState.floatValue
                            translationY = if (!liveDragTop.isNaN()) {
                                liveDragTop
                            } else if (liveMax > 0 && liveMax < Int.MAX_VALUE) {
                                ((scrollState.value.toFloat() / liveMax.toFloat()).coerceIn(0f, 1f)) * maxThumbTravel
                            } else {
                                0f
                            }
                        }
                        .fillMaxWidth()
                        .height(thumbHeightDp)
                        .onGloballyPositioned { thumbCoordinatesRef.set(it) }
                        .pointerInput(scrollState) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!currentScrollbarVisible && !dragging) {
                                    return@awaitEachGesture
                                }
                                val initialMax = scrollState.maxValue
                                val trackHeight = currentViewportHeightPx
                                val thumbHeight = currentThumbHeightPx.coerceAtMost(trackHeight)
                                if (initialMax <= 0 || initialMax == Int.MAX_VALUE || thumbHeight <= 0f) {
                                    return@awaitEachGesture
                                }

                                val grabOffsetPx = down.position.y
                                val downWindowY = thumbCoordinatesRef.get()
                                    ?.takeIf { it.isAttached }
                                    ?.localToWindow(down.position)
                                    ?.y
                                val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                    change.consume()
                                }

                                if (dragStart != null) {
                                    dragging = true
                                    val initialTravel = (trackHeight - thumbHeight).coerceAtLeast(1f)
                                    val dragStartThumbTop = (
                                        (scrollState.value.toFloat() / initialMax.toFloat()).coerceIn(0f, 1f) * initialTravel
                                    )
                                    var currentThumbTop = dragStartThumbTop

                                    val scrollTargets = Channel<Int>(Channel.CONFLATED)
                                    val scrollJob = scope.launch {
                                        var lastTarget = -1
                                        for (target in scrollTargets) {
                                            if (target != lastTarget) {
                                                lastTarget = target
                                                scrollState.scrollTo(target)
                                            }
                                        }
                                    }

                                    fun updateDragPosition(position: Offset) {
                                        val liveMax = scrollState.maxValue
                                        val liveTrackHeight = currentViewportHeightPx
                                        if (liveMax <= 0 || liveMax == Int.MAX_VALUE || liveTrackHeight <= 0f) return
                                        val liveThumbHeight = currentThumbHeightPx.coerceAtMost(liveTrackHeight).coerceAtLeast(1f)
                                        val liveTravel = (liveTrackHeight - liveThumbHeight).coerceAtLeast(1f)

                                        val currentWindowY = thumbCoordinatesRef.get()
                                            ?.takeIf { it.isAttached }
                                            ?.localToWindow(position)
                                            ?.y
                                        val desiredThumbTop = if (downWindowY != null && currentWindowY != null) {
                                            (dragStartThumbTop + (currentWindowY - downWindowY))
                                                .coerceIn(0f, liveTravel)
                                        } else {
                                            val pointerYInTrack = currentThumbTop + position.y
                                            (pointerYInTrack - grabOffsetPx).coerceIn(0f, liveTravel)
                                        }
                                        currentThumbTop = desiredThumbTop
                                        dragThumbTopState.floatValue = desiredThumbTop
                                        val targetScrollPx = ((desiredThumbTop / liveTravel) * liveMax)
                                            .roundToInt()
                                            .coerceIn(0, liveMax)
                                        scrollTargets.trySend(targetScrollPx)
                                    }

                                    var deferScrollCleanup = false
                                    try {
                                        updateDragPosition(dragStart.position)
                                        verticalDrag(down.id) { change ->
                                            change.consume()
                                            updateDragPosition(change.position)
                                        }
                                        scrollTargets.close()
                                        deferScrollCleanup = true
                                        scope.launch {
                                            scrollJob.join()
                                            dragging = false
                                            dragThumbTopState.floatValue = Float.NaN
                                        }
                                    } finally {
                                        if (!deferScrollCleanup) {
                                            scrollTargets.close()
                                            scrollJob.cancel()
                                            dragging = false
                                            dragThumbTopState.floatValue = Float.NaN
                                        }
                                    }
                                }
                            }
                        }
                )
            }
        }
    }
}

/**
 * Grid counterpart to [HomeFastScrollbar]. It reuses the same thumb geometry and
 * idle visibility policy while accounting for multiple cells in each visible row.
 */
@Composable
internal fun HomeFastGridScrollbar(
    gridState: LazyGridState,
    thumbColor: Color,
    sections: List<FastScrollSection> = emptyList(),
    previewSections: List<FastScrollSection> = sections
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var dragging by remember(gridState) { mutableStateOf(false) }
    var scrollbarVisible by remember(gridState) { mutableStateOf(false) }
    var viewportHeightPx by remember(gridState) { mutableFloatStateOf(0f) }

    LaunchedEffect(gridState, dragging) {
        if (dragging) {
            scrollbarVisible = true
            return@LaunchedEffect
        }
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling) {
                    scrollbarVisible = true
                } else {
                    delay(650)
                    if (!dragging && !gridState.isScrollInProgress) {
                        scrollbarVisible = false
                    }
                }
            }
    }

    var scrollbarGeometry by remember(gridState) {
        mutableStateOf(FastScrollbarGeometry())
    }
    var estimatedGridColumns by remember(gridState) { mutableIntStateOf(1) }
    val currentScrollbarGeometry by rememberUpdatedState(scrollbarGeometry)

    LaunchedEffect(gridState, viewportHeightPx, density.density) {
        // Re-measure only when the backing grid item count or initial visibility changes,
        // avoiding per-frame geometry churn and recompositions while scrolling.
        snapshotFlow {
            val layout = gridState.layoutInfo
            layout.totalItemsCount to layout.visibleItemsInfo.isNotEmpty()
        }.distinctUntilChanged().collect {
            val layout = gridState.layoutInfo
            val visible = layout.visibleItemsInfo
            var maxRowCount = 0
            var currentRowY = Int.MIN_VALUE
            var currentRowCount = 0
            for (i in visible.indices) {
                val itemY = visible[i].offset.y
                if (itemY == currentRowY) {
                    currentRowCount++
                } else {
                    if (currentRowCount > maxRowCount) maxRowCount = currentRowCount
                    currentRowY = itemY
                    currentRowCount = 1
                }
            }
            if (currentRowCount > maxRowCount) maxRowCount = currentRowCount
            val estimatedColumns = maxRowCount.coerceIn(1, 6)
            val snapshot = FastScrollbarLayoutSnapshot(
                totalItemsCount = layout.totalItemsCount,
                visibleItemsCount = visible.size,
                // Store the full row height so fastScrollbarMetrics scales
                // firstVisibleItemScrollOffset across the full row without early saturation.
                firstVisibleItemSizePx = (visible.firstOrNull()?.size?.height ?: 1).coerceAtLeast(1),
                canScroll = gridState.canScrollBackward || gridState.canScrollForward
            )
            estimatedGridColumns = estimatedColumns
            scrollbarGeometry = calculateFastScrollbarGeometry(
                snapshot = snapshot,
                viewportHeightPx = viewportHeightPx,
                density = density.density
            )
        }
    }

    val scrollbarMetricsState = remember(gridState) {
        mutableStateOf(FastScrollbarMetrics())
    }
    val dragThumbTopState = remember(gridState) { mutableFloatStateOf(Float.NaN) }
    val currentGridDragging by rememberUpdatedState(dragging)
    LaunchedEffect(gridState) {
        snapshotFlow {
            Triple(
                scrollbarGeometry,
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset
            )
        }.conflate().collect { (geometry, index, offset) ->
            if (currentGridDragging) return@collect
            withFrameNanos { }
            if (currentGridDragging) return@collect
            scrollbarMetricsState.value = fastScrollbarMetrics(
                geometry = geometry,
                firstVisibleItemIndex = index,
                firstVisibleItemScrollOffset = offset,
                columns = estimatedGridColumns
            )
        }
    }

    val scrollbarAlpha by animateFloatAsState(
        targetValue = if (scrollbarVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (scrollbarVisible) 0 else 180),
        label = "grid fast scrollbar visibility"
    )
    val activeGroupSection by remember(gridState, sections) {
        derivedStateOf {
            findActiveFastScrollSection(sections, gridState.firstVisibleItemIndex)
        }
    }
    val activePreviewSection by remember(gridState, previewSections) {
        derivedStateOf {
            findActiveFastScrollSection(previewSections, gridState.firstVisibleItemIndex)
        }
    }
    val thumbCenterX = remember(density) { with(density) { 32.dp.toPx() } }
    val markerRadiusPx = remember(density) { with(density) { 1.6.dp.toPx() } }
    val activeMarkerRadiusPx = remember(density) { with(density) { 2.25.dp.toPx() } }
    val markerPath = remember(
        sections,
        scrollbarGeometry.totalItemsCount,
        scrollbarGeometry.maxIndex,
        scrollbarGeometry.thumbHeightPx,
        scrollbarGeometry.maxThumbTravelPx,
        scrollbarGeometry.canScroll,
        thumbCenterX,
        markerRadiusPx
    ) {
        buildFastScrollbarMarkerPath(
            sections = sections,
            geometry = scrollbarGeometry,
            markerCenterX = thumbCenterX,
            markerRadius = markerRadiusPx
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeightPx = it.height.toFloat() }
    ) {
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(36.dp)
                .graphicsLayer { alpha = scrollbarAlpha }
        ) {
            val geometry = scrollbarGeometry
            val metrics = scrollbarMetricsState.value
            if (!metrics.canScroll || geometry.totalItemsCount <= 0) return@Canvas

            drawPath(markerPath, thumbColor.copy(alpha = 0.58f))
            val activeGroup = activeGroupSection
            if (
                activeGroup != null &&
                activeGroup.itemIndex in 0 until geometry.totalItemsCount
            ) {
                val activeMarkerTop = fastScrollbarSectionMarkerFraction(
                    sectionItemIndex = activeGroup.itemIndex,
                    totalItemsCount = geometry.totalItemsCount
                ) * geometry.maxThumbTravelPx
                val activeMarkerY = (
                    activeMarkerTop + geometry.thumbHeightPx / 2f
                ).coerceIn(0f, size.height)
                drawCircle(
                    color = thumbColor.copy(alpha = 0.98f),
                    radius = activeMarkerRadiusPx,
                    center = Offset(thumbCenterX, activeMarkerY)
                )
            }

            val thumbHeight = metrics.thumbHeightPx.coerceAtMost(size.height)
            val thumbWidth = FAST_SCROLLBAR_THUMB_WIDTH_DP.dp.toPx()
            val liveDragTop = dragThumbTopState.floatValue
            val thumbTop = (if (!liveDragTop.isNaN()) liveDragTop else metrics.thumbTopPx)
                .coerceIn(0f, (size.height - thumbHeight).coerceAtLeast(0f))
            drawRoundRect(
                color = thumbColor.copy(alpha = if (dragging) 1f else 0.92f),
                topLeft = Offset(calculateFastScrollbarThumbLeftPx(thumbCenterX, thumbWidth), thumbTop),
                size = androidx.compose.ui.geometry.Size(thumbWidth, thumbHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbWidth / 2f)
            )
        }

        val thumbHeightDp = remember(scrollbarGeometry.thumbHeightPx, density) {
            with(density) { scrollbarGeometry.thumbHeightPx.coerceAtLeast(0f).toDp() }
        }
        val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)
        val currentEstimatedGridColumns by rememberUpdatedState(estimatedGridColumns)
        val thumbCoordinatesRef = remember(gridState) {
            java.util.concurrent.atomic.AtomicReference<LayoutCoordinates?>(null)
        }
        if (scrollbarVisible && scrollbarGeometry.canScroll && thumbHeightDp > 0.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .graphicsLayer {
                        val liveDragTop = dragThumbTopState.floatValue
                        translationY = if (!liveDragTop.isNaN()) {
                            liveDragTop
                        } else {
                            scrollbarMetricsState.value.thumbTopPx
                        }
                        alpha = scrollbarAlpha
                    }
                    .width(36.dp)
                    .height(thumbHeightDp)
                    .onGloballyPositioned { thumbCoordinatesRef.set(it) }
                    .pointerInput(gridState) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val initialMetrics = scrollbarMetricsState.value
                            if (!initialMetrics.canScroll || initialMetrics.thumbHeightPx <= 0f) {
                                return@awaitEachGesture
                            }
                            val grabOffsetPx = down.position.y
                            val downWindowY = thumbCoordinatesRef.get()
                                ?.takeIf { it.isAttached }
                                ?.localToWindow(down.position)
                                ?.y
                            val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                change.consume()
                            }
                            if (dragStart != null) {
                                dragging = true
                                val dragStartThumbTop = initialMetrics.thumbTopPx
                                var currentThumbTop = dragStartThumbTop

                                // Jump directly via scrollToItem(index, offsetPx) in O(1)
                                // instead of scrollBy(), which walks and measures every
                                // skipped row on the main thread during fast drags.
                                val scrollTargets = Channel<FastScrollbarDragTarget>(Channel.CONFLATED)
                                val scrollJob = scope.launch {
                                    var lastTarget: FastScrollbarDragTarget? = null
                                    for (target in scrollTargets) {
                                        if (target != lastTarget) {
                                            lastTarget = target
                                            gridState.scrollToItem(target.itemIndex, target.scrollOffsetPx)
                                        }
                                    }
                                }

                                fun updateDragPosition(position: Offset) {
                                    val geometry = currentScrollbarGeometry
                                    val trackHeight = currentViewportHeightPx
                                    if (
                                        geometry.totalItemsCount > geometry.visibleItemsCount &&
                                        geometry.visibleItemsCount > 0 &&
                                        trackHeight > 0f
                                    ) {
                                        val thumbHeight = geometry.thumbHeightPx
                                            .coerceAtMost(trackHeight).coerceAtLeast(1f)
                                        val maxThumbTravel =
                                            (trackHeight - thumbHeight).coerceAtLeast(1f)
                                        val currentWindowY = thumbCoordinatesRef.get()
                                            ?.takeIf { it.isAttached }
                                            ?.localToWindow(position)
                                            ?.y
                                        val desiredThumbTop = if (downWindowY != null && currentWindowY != null) {
                                            (dragStartThumbTop + (currentWindowY - downWindowY))
                                                .coerceIn(0f, maxThumbTravel)
                                        } else {
                                            val pointerYInTrack = currentThumbTop + position.y
                                            (pointerYInTrack - grabOffsetPx)
                                                .coerceIn(0f, maxThumbTravel)
                                        }
                                        currentThumbTop = desiredThumbTop
                                        dragThumbTopState.floatValue = desiredThumbTop

                                        val target = calculateFastScrollbarDragTarget(
                                            thumbTopPx = desiredThumbTop,
                                            maxThumbTravelPx = maxThumbTravel,
                                            maxIndex = geometry.maxIndex,
                                            itemSizePx = (geometry.firstVisibleItemSizePx / currentEstimatedGridColumns.coerceAtLeast(1)).coerceAtLeast(1f),
                                            maxValidIndex = (geometry.totalItemsCount - 1).coerceAtLeast(0),
                                            columns = currentEstimatedGridColumns
                                        )
                                        scrollTargets.trySend(target)
                                    }
                                }

                                var deferScrollCleanup = false
                                try {
                                    updateDragPosition(dragStart.position)

                                    verticalDrag(down.id) { change ->
                                        change.consume()
                                        updateDragPosition(change.position)
                                    }

                                    // Drain the final finger-position target outside the restricted
                                    // pointer-gesture coroutine before restoring the thumb metrics.
                                    scrollTargets.close()
                                    deferScrollCleanup = true
                                    scope.launch {
                                        scrollJob.join()
                                        scrollbarMetricsState.value = fastScrollbarMetrics(
                                            geometry = currentScrollbarGeometry,
                                            firstVisibleItemIndex = gridState.firstVisibleItemIndex,
                                            firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset,
                                            columns = currentEstimatedGridColumns
                                        )
                                        dragging = false
                                        dragThumbTopState.floatValue = Float.NaN
                                    }
                                } finally {
                                    if (!deferScrollCleanup) {
                                        scrollTargets.close()
                                        scrollJob.cancel()
                                        dragging = false
                                        dragThumbTopState.floatValue = Float.NaN
                                    }
                                }
                            }
                        }
                    }
            ) {
                // Keep the hit target wider than the visible 5 dp thumb.
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(5.dp)
                        .fillMaxHeight()
                        .background(thumbColor.copy(alpha = 0.001f), RoundedCornerShape(3.dp))
                )
            }
        }

        FastScrollbarPreviewPill(
            visible = dragging || scrollbarVisible,
            isFastScrollDragging = dragging,
            canScroll = scrollbarGeometry.canScroll,
            activeSectionProvider = { activePreviewSection ?: activeGroupSection },
            scrollbarMetricsState = scrollbarMetricsState,
            dragThumbTopState = dragThumbTopState,
            viewportHeightPx = viewportHeightPx,
            pillAlphaProvider = { scrollbarAlpha }
        )
    }
}


/**
 * Staggered-grid counterpart to [HomeFastGridScrollbar] for True Mosaic mode.
 */

@Composable
private fun BoxScope.FastScrollbarMilestoneLabels(
    sections: List<FastScrollSection>,
    geometry: FastScrollbarGeometry,
    activeSectionProvider: () -> FastScrollSection?,
    viewportHeightPx: Float
) {
    if (sections.isEmpty() || !geometry.canScroll || geometry.totalItemsCount <= 0 || viewportHeightPx <= 0f) return
    val density = LocalDensity.current
    val minSpacingPx = with(density) { 44.dp.toPx() }
    val labelHeightPx = with(density) { 24.dp.toPx() }

    val milestones = remember(sections, geometry.totalItemsCount, geometry.maxIndex, geometry.thumbHeightPx, geometry.maxThumbTravelPx, viewportHeightPx, minSpacingPx) {
        val placed = ArrayList<Pair<FastScrollSection, Float>>()
        var lastY = -minSpacingPx
        for (section in sections) {
            if (section.label.isBlank() || section.itemIndex !in 0 until geometry.totalItemsCount) continue
            val markerTop = fastScrollbarSectionMarkerFraction(section.itemIndex, geometry.totalItemsCount) * geometry.maxThumbTravelPx
            val markerY = (markerTop + geometry.thumbHeightPx / 2f).coerceIn(labelHeightPx / 2f, (viewportHeightPx - labelHeightPx / 2f).coerceAtLeast(labelHeightPx / 2f))
            if (markerY - lastY >= minSpacingPx) {
                placed.add(section to markerY)
                lastY = markerY
            }
        }
        placed
    }
    val activeLabel = activeSectionProvider()?.label

    milestones.forEach { (section, markerY) ->
        val isActive = section.label == activeLabel
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .widthIn(max = 128.dp)
                .graphicsLayer {
                    translationX = -38.dp.toPx()
                    translationY = (markerY - labelHeightPx / 2f).coerceIn(0f, (viewportHeightPx - labelHeightPx).coerceAtLeast(0f))
                    alpha = if (isActive) 0f else 0.88f
                },
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ) {
            Text(
                text = section.label,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BoxScope.FastScrollbarPreviewPill(
    visible: Boolean,
    isFastScrollDragging: Boolean,
    canScroll: Boolean,
    activeSectionProvider: () -> FastScrollSection?,
    scrollbarMetricsState: State<FastScrollbarMetrics>,
    dragThumbTopState: FloatState,
    viewportHeightPx: Float,
    pillAlphaProvider: () -> Float
) {
    if (!visible || !canScroll) return
    val previewSection = activeSectionProvider() ?: return
    if (previewSection.label.isBlank()) return
    Surface(
        modifier = Modifier
            .align(if (isFastScrollDragging) Alignment.TopEnd else Alignment.TopCenter)
            .widthIn(min = 112.dp, max = 184.dp)
            .heightIn(min = 42.dp)
            .graphicsLayer {
                if (isFastScrollDragging) {
                    val metrics = scrollbarMetricsState.value
                    val liveDragTop = dragThumbTopState.floatValue
                    val effectiveThumbTop = if (!liveDragTop.isNaN()) {
                        liveDragTop
                    } else {
                        metrics.thumbTopPx
                    }
                    val bubbleHeightPx = 42.dp.toPx()
                    val bubbleTopPx = (
                        effectiveThumbTop + metrics.thumbHeightPx / 2f - bubbleHeightPx / 2f
                    ).coerceIn(0f, (viewportHeightPx - bubbleHeightPx).coerceAtLeast(0f))
                    translationX = -44.dp.toPx()
                    translationY = bubbleTopPx
                } else {
                    translationX = 0f
                    translationY = 8.dp.toPx()
                }
                alpha = pillAlphaProvider()
            },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 4.dp
    ) {
        Text(
            text = previewSection.label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 15.sp,
                lineHeight = 20.sp
            ),
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}


/**
 * Shared geometry for the real mosaic and its loading placeholders.
 * Keeping these calculations in one place prevents the skeleton from drifting away from
 * the actual cells as aspect-ratio rules or row constraints evolve.
 */
