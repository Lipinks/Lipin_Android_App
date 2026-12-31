package com.example.helloworld

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Space at the sides of every page. */
val SCREEN_SIDE = 16.dp

// ---------------------------------------------------------------- page frame

/**
 * A page: a header that stays put, and everything else under it. [floating] sits on top of the
 * content at the bottom, for the page's main button. With [saveShowing] and the keyboard open the
 * content ends above the button, so it never covers what you're typing.
 */
@Composable
fun PageFrame(
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    saveShowing: Boolean = false,
    floating: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        header()
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            val covered = if (saveShowing && isTyping()) SAVE_BAR_HEIGHT else 0.dp
            Box(Modifier.fillMaxSize().padding(bottom = covered)) {
                CompositionLocalProvider(LocalCovered provides covered) { content() }
            }
            floating()
        }
    }
}

/** How much of the page the save button takes while you type; a text box scrolls clear of it. */
val LocalCovered = compositionLocalOf { 0.dp }

/** Whether the on-screen keyboard is open. */
@Composable
fun isTyping(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    // Only recomposes when the keyboard opens or closes, not on every step of its slide.
    val typing by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return typing
}

/** The top of a page: its name, its buttons, and optionally more [below]. */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    below: @Composable ColumnScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = if (leading != null) 6.dp else 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (leading != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            actions()
        }
        below()
    }
}

/** A quiet icon button for headers. */
@Composable
fun HeaderButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(
            icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(22.dp),
        )
    }
}

/** Reloads from the sheet; turns into a small spinner while it does. */
@Composable
fun RefreshButton(refreshing: Boolean, onRefresh: () -> Unit, enabled: Boolean = true, label: String = "Reload from sheet") {
    if (refreshing) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    } else {
        HeaderButton(Icons.Default.Refresh, label, onRefresh, enabled)
    }
}

private val DAY_NAME = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val DAY_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
private val SHORT_DAY_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/**
 * The header of a page about one day: tap the day to pick a date, swipe it or use the arrows for
 * the day before or after.
 */
@Composable
fun DayHeader(
    date: LocalDate,
    enabled: Boolean,
    refreshing: Boolean,
    onPickDate: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRefresh: () -> Unit,
    prefix: String = "",
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val canGoBack = enabled && date.isAfter(SheetConfig.FIRST_DAY)
    val canGoForward = enabled && date.isBefore(SheetConfig.LAST_DAY)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .swipeSideways(
                            enabled = enabled,
                            onPrevious = { if (canGoBack) onPrevious() },
                            onNext = { if (canGoForward) onNext() },
                        )
                        .clip(TILE_SHAPE)
                        .clickable(enabled = enabled, onClickLabel = "Pick a date", onClick = onPickDate)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = date.format(DAY_NAME),
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = prefix + date.format(if (prefix.isEmpty()) DAY_DATE else SHORT_DAY_DATE),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            HeaderButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day", onPrevious, canGoBack)
            HeaderButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day", onNext, canGoForward)
            RefreshButton(refreshing, onRefresh, enabled)
            OthersButton()
        }
        below()
    }
}

/**
 * Lets part of a header slide away while you scroll down and come back as soon as you scroll up.
 * It only changes the layout, so nothing on the page is rebuilt while you scroll.
 */
class HeaderCollapse {
    private var hidden by mutableFloatStateOf(0f)
    private var height = 0f

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val before = hidden
            hidden = (hidden - available.y).coerceIn(0f, height)
            return Offset(0f, before - hidden)
        }
    }

    fun show() { hidden = 0f }

    val modifier: Modifier = Modifier
        .clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            height = placeable.height.toFloat()
            val shift = hidden.coerceAtMost(height).roundToInt()
            layout(placeable.width, placeable.height - shift) { placeable.place(0, -shift) }
        }
        .graphicsLayer { alpha = if (height == 0f) 1f else 1f - hidden / height }
}

// ---------------------------------------------------------------- cards

/** A plain card. Every group of things on a page sits on one. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    padding: PaddingValues = PaddingValues(16.dp),
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CARD_SHAPE,
        color = color,
        contentColor = contentColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** A card with an emoji and a title, and optionally something at the right end. */
@Composable
fun Section(
    emoji: String,
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EmojiBadge(emoji)
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (trailing != null) trailing()
        }
        content()
    }
}

/** An emoji on a soft rounded square. */
@Composable
fun EmojiBadge(emoji: String, color: Color = MaterialTheme.colorScheme.surfaceVariant, size: Dp = 34.dp) {
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(emoji, fontSize = (size.value * 0.5f).sp, lineHeight = (size.value * 0.62f).sp)
    }
}

/** How much of a section is filled in: a blue tick when it's all there, or how many are left. */
@Composable
fun LeftToFill(left: Int) {
    if (left == 0) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.lipin.done),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Check, contentDescription = "All filled in", tint = MaterialTheme.lipin.onDone, modifier = Modifier.size(14.dp))
        }
    } else {
        Text(
            text = "$left left",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Something went wrong or there's nothing here: what happened, and what to do about it. */
@Composable
fun MessageCard(
    emoji: String,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmojiBadge(emoji, MaterialTheme.colorScheme.surfaceContainerHighest, size = 72.dp)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        FilledTonalButton(onClick = onAction) { Text(actionLabel) }
    }
}

/** Shown above older data when it couldn't be refreshed. */
@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = TILE_SHAPE,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = "Couldn't refresh, showing earlier data. $message",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(14.dp),
        )
    }
}

/** A row with a switch: an emoji, what it does, and the switch. */
@Composable
fun SwitchRow(
    emoji: String,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        shape = CARD_SHAPE,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            EmojiBadge(emoji)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

// ---------------------------------------------------------------- picking

/** A light tap you can feel, for choices that change something. */
@Composable
fun rememberTick(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        {
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.TEXT_HANDLE_MOVE
                else HapticFeedbackConstants.CLOCK_TICK
            )
        }
    }
}

/**
 * A chip to pick. It's exactly as wide picked as not, so picking one never moves the chips after
 * it. [showBox] adds a tick circle, for lists where you can pick several.
 */
@Composable
fun AppChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showBox: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceVariant, label = "chip")
    val ink by animateColorAsState(if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant, label = "chip text")
    val tick = rememberTick()
    // Chips are 40dp high with 8dp between rows, so each still has 48dp to tap.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            selected = selected,
            onClick = {
                tick()
                onClick()
            },
            shape = CHIP_SHAPE,
            color = fill,
            contentColor = ink,
            border = BorderStroke(1.5.dp, if (selected) colors.primary else Color.Transparent),
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier.height(40.dp).padding(start = if (showBox) 10.dp else 14.dp, end = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showBox) {
                    TickCircle(selected)
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** An empty circle that fills with a tick. */
@Composable
fun TickCircle(checked: Boolean, size: Dp = 18.dp) {
    val colors = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "tick")
    Box(
        modifier = Modifier.size(size).drawBehind {
            drawCircle(colors.outline, radius = this.size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            if (scale > 0f) drawCircle(colors.primary, radius = this.size.minDimension / 2 * scale.coerceAtMost(1.1f))
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.Check,
            contentDescription = null,
            tint = colors.onPrimary,
            modifier = Modifier.size(size * 0.72f).graphicsLayer { scaleX = scale; scaleY = scale; alpha = scale.coerceIn(0f, 1f) },
        )
    }
}

/** Two or more views of the same thing in one control; the highlight slides to the one you pick. */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val position by animateFloatAsState(index.toFloat(), spring(stiffness = Spring.StiffnessMediumLow), label = "segment")
    val tick = rememberTick()
    val dark = MaterialTheme.lipin.isDark
    BoxWithConstraints(
        modifier
            .height(40.dp)
            .clip(CHIP_SHAPE)
            .background(if (dark) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(3.dp),
    ) {
        val width = maxWidth / options.size
        Box(
            Modifier
                .offset(x = width * position)
                .width(width)
                .fillMaxHeight()
                .clip(RoundedCornerShape(9.dp))
                .background(if (dark) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.surface),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            options.forEachIndexed { i, (value, label) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .selectable(selected = i == index, role = Role.Tab) {
                            tick()
                            onSelect(value)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (i == index) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * A year's months in one row, under a page's name. [allLabel] adds the whole year in front
 * (null as the month). The chosen month is kept in view. With [otherYears], the two ends lead to
 * the years the app has before and after [year]: last December, and next January.
 */
@Composable
fun MonthStrip(
    selected: YearMonth?,
    onSelect: (YearMonth?) -> Unit,
    allLabel: String? = null,
    year: Int = selected?.year ?: SheetConfig.thisYear,
    otherYears: Boolean = allLabel == null,
) {
    val before = (year - 1).takeIf { otherYears && it >= SheetConfig.FIRST_YEAR }
    val after = (year + 1).takeIf { otherYears && it <= SheetConfig.thisYear }
    val months = remember(allLabel, year) { (if (allLabel != null) listOf<YearMonth?>(null) else emptyList()) + (1..12).map { YearMonth.of(year, it) } }
    val index = months.indexOf(selected).coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (index - 2).coerceAtLeast(0))
    LaunchedEffect(index) { list.animateScrollToItem((index - 2).coerceAtLeast(0)) }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = SCREEN_SIDE),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).selectableGroup(),
    ) {
        if (before != null) item(key = "before") { YearStep("‹ $before", "Go to $before") { onSelect(YearMonth.of(before, 12)) } }
        items(months, key = { it?.monthValue ?: 0 }) { month ->
            val chosen = month == selected
            val colors = MaterialTheme.colorScheme
            val fill by animateColorAsState(if (chosen) colors.primary else colors.primary.copy(alpha = 0f), label = "month")
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CHIP_SHAPE)
                    .background(fill)
                    .selectable(selected = chosen, role = Role.Tab) { onSelect(month) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = month?.month?.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) ?: allLabel.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (after != null) item(key = "after") { YearStep("$after ›", "Go to $after") { onSelect(YearMonth.of(after, 1)) } }
    }
}

/** At an end of the months: opens the year next to this one. */
@Composable
private fun YearStep(text: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(CHIP_SHAPE)
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

// ---------------------------------------------------------------- numbers

/** One number with what it is under it. */
@Composable
fun Stat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    valueColor: Color = Color.Unspecified,
    align: Alignment.Horizontal = Alignment.Start,
) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = align) {
        if (emoji != null) {
            Text(emoji, fontSize = 18.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(4.dp))
        }
        Text(value, style = MaterialTheme.typography.titleLarge, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (align == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start,
        )
    }
}

/**
 * How far a day has got: one piece for each entry it tracks, filling from teal to indigo, all blue
 * when nothing is missing.
 */
@Composable
fun EntryBar(filled: Int, total: Int, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(filled.toFloat(), spring(stiffness = Spring.StiffnessLow), label = "entries")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val done = MaterialTheme.lipin.done
    val complete = filled >= total
    Canvas(modifier.height(7.dp)) {
        if (total <= 0) return@Canvas
        val gap = 3.dp.toPx()
        val width = (size.width - gap * (total - 1)) / total
        val radius = CornerRadius(size.height / 2)
        val brush = if (complete) Brush.linearGradient(listOf(done, done)) else Brush.linearGradient(HeroGradient, Offset.Zero, Offset(size.width, 0f))
        repeat(total) { i ->
            val x = i * (width + gap)
            drawRoundRect(track, Offset(x, 0f), Size(width, size.height), radius)
            val part = (shown - i).coerceIn(0f, 1f)
            if (part > 0f) drawRoundRect(brush, Offset(x, 0f), Size(width * part, size.height), radius)
        }
    }
}

/** A thin bar for a share of something. */
@Composable
fun ShareLine(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(450), label = "share")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        drawRoundRect(color, size = Size((size.width * shown).coerceAtLeast(size.height), size.height), cornerRadius = radius)
    }
}

// ---------------------------------------------------------------- loading and saving

/** Grey card shapes with a slow shine, in the layout of what's coming. */
@Composable
fun LoadingCards(modifier: Modifier = Modifier, heights: List<Dp> = listOf(170.dp, 150.dp, 230.dp, 180.dp)) {
    val shine by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Reverse),
        label = "shine",
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .padding(horizontal = SCREEN_SIDE, vertical = 12.dp)
            .semantics { contentDescription = "Loading" },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val bone = MaterialTheme.colorScheme.surfaceVariant
        heights.forEach { height ->
            AppCard(Modifier.heightIn(max = height).height(height)) {
                Row(Modifier.graphicsLayer { alpha = shine }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(bone))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.width(120.dp).height(14.dp).clip(CircleShape).background(bone))
                }
                Box(Modifier.graphicsLayer { alpha = shine }.fillMaxWidth().weight(1f).clip(TILE_SHAPE).background(bone))
            }
        }
    }
}

internal val SAVE_BAR_HEIGHT = 78.dp

/** The page's main button, sliding up from the bottom when there's something to save. */
@Composable
fun BoxScope.SaveBar(visible: Boolean, saving: Boolean, text: String, onSave: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        SaveButton(saving, text, onSave, Modifier.padding(horizontal = SCREEN_SIDE, vertical = 12.dp), elevated = true)
    }
}

/** A full-width button that shows when it's working. */
@Composable
fun SaveButton(saving: Boolean, text: String, onSave: () -> Unit, modifier: Modifier = Modifier, elevated: Boolean = false) {
    val tick = rememberTick()
    Button(
        onClick = {
            if (!saving) {
                tick()
                onSave()
            }
        },
        shape = RoundedCornerShape(18.dp),
        elevation = if (elevated) ButtonDefaults.buttonElevation(defaultElevation = 6.dp, pressedElevation = 2.dp) else null,
        modifier = modifier.fillMaxWidth().height(54.dp),
    ) {
        if (saving) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(10.dp))
            Text("Saving…", style = MaterialTheme.typography.titleMedium)
        } else {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** A hairline between rows in a card. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) = HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outlineVariant)

/** A short note in a quiet colour. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** A number drawn small on a coloured dot, for the bottom bar. */
@Composable
fun CountDot(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.heightIn(min = 16.dp).clip(CircleShape).background(MaterialTheme.lipin.pending).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$count",
            fontSize = 10.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (MaterialTheme.lipin.isDark) Color(0xFF241800) else Color.White,
        )
    }
}

/** Reaches [padding] past both sides of its card's padding: for lists that run to the edge, or rows with a background. */
fun Modifier.reachSides(padding: Dp): Modifier = layout { measurable, constraints ->
    val extra = padding.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}
