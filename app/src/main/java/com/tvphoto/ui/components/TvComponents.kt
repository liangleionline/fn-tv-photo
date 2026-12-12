package com.tvphoto.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The focusable building block for the whole UI.
 *
 * `Modifier.clickable` already makes a node focusable and maps D-pad centre and
 * Enter onto `onClick`, so this only adds the visual response to focus. The node
 * is scaled rather than merely outlined because on a TV, viewed from across a
 * room, size reads far better than a thin border.
 *
 * [onFocus] is off by default, and only for the places where the thing a cursor lands on is
 * itself the choice — the settings sub-menu, whose pane swaps as the cursor moves. Everywhere
 * else a card is a thing to press, so gaining focus must not act.
 */
@Composable
fun FocusableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.05f,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    focusedContainerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    onFocus: (() -> Unit)? = null,
    /**
     * What holding OK does, or null when holding it means nothing here.
     *
     * Held, not tapped: the press has to last [LONG_PRESS_MILLIS] without the remote
     * repeating, which is why this reads the key events rather than using
     * `combinedClickable` — that one only knows about touches, and a television has none.
     */
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }

    // The hold timer. `longPressed` is what stops the release from also counting as a tap:
    // the dialog that a long press opens is dismissed with the same OK, and without this
    // the release that closes it would sign in from behind the dialog.
    val scope = rememberCoroutineScope()
    var hold by remember { mutableStateOf<Job?>(null) }
    var longPressed by remember { mutableStateOf(false) }

    val longPressKeys = onLongClick?.let { handler ->
        Modifier.onPreviewKeyEvent { event ->
            if (event.key != Key.DirectionCenter && event.key != Key.Enter) return@onPreviewKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> {
                    // A new press always starts clean, which is also what heals a flag left
                    // set by a release that landed in a dialog instead of here.
                    longPressed = false
                    if (hold == null) {
                        hold = scope.launch {
                            delay(LONG_PRESS_MILLIS)
                            longPressed = true
                            handler()
                        }
                    }
                    false
                }

                KeyEventType.KeyUp -> {
                    hold?.cancel()
                    hold = null
                    if (longPressed) {
                        longPressed = false
                        true // consumed: this was the end of a hold, not a tap
                    } else {
                        false
                    }
                }

                else -> false
            }
        }
    } ?: Modifier

    // Animated rather than snapped: on a slow TV the jump from one size to another in
    // a single frame reads as the UI skipping, and a short tween also covers the frame
    // the item spends being laid out for the first time. The value is read inside
    // `graphicsLayer`, so the animation moves a draw-time scale and does not recompose
    // or re-lay-out the card - or the row of cards around it - on every frame.
    val scale = animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = tween(FOCUS_SCALE_MILLIS, easing = FastOutSlowInEasing),
        label = "focus-scale",
    )

    // Two boxes, and the split is the whole point.
    //
    // The outer one is the focus target and the click target: it is exactly the space the
    // card has been given, no more. The inner one carries the scale, the fill and the
    // border, so what grows is *paint* and never the bounds anyone else measures.
    //
    // It used to be one box, scaled — and that made the list shake. Compose scrolls a lazy
    // container to bring the focused child into view, and the rectangle it brings into view
    // is the child's bounds **after** its layers are applied: a card at 1.05 is six dp wider
    // and taller than its slot, so every left/right press asked the grid to scroll by the
    // couple of pixels that the scale was sticking out by. At the top of the list that
    // request lands on a container that cannot scroll up and is simply clamped; once the
    // first row has gone off screen there is room to move, so the row nudged, the nudge
    // changed which edge was sticking out, and the next frame nudged back — a 震动 of two
    // or three pixels that follows the focus around. With the scale inside, no such request
    // is ever made: the focused node's bounds are the slot it already fits in.
    Box(
        modifier = modifier
            .then(longPressKeys)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus?.invoke()
            }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(shape)
                .background(if (focused) focusedContainerColor else containerColor)
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.border,
                    shape = shape,
                ),
            content = content,
        )
    }
}

/** How long a card takes to grow into focus. Short enough to still feel immediate. */
private const val FOCUS_SCALE_MILLIS = 140

/**
 * How long OK has to be held before it counts as a long press.
 *
 * Long enough that a normal press of a sticky remote key is not read as a hold, short
 * enough that nobody sits there wondering whether it took.
 */
private const val LONG_PRESS_MILLIS = 650L

/** Centred status text used for loading, empty and error states. */
@Composable
fun StatusMessage(
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            action?.invoke()
        }
    }
}

/** Retry affordance paired with [StatusMessage] on failure. */
@Composable
fun RetryButton(modifier: Modifier = Modifier, onClick: () -> Unit) {    FocusableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(com.tvphoto.R.string.retry),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
        )
    }
}

/** Small pill used for counts, media kinds and playback hints. */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xCC000000))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}

/**
 * Prefixes a protocol-level detail with a localised heading.
 *
 * The data layer reports failures in technical, locale-neutral terms so it does not
 * have to carry a `Context`; this is where they become user-facing.
 */
@Composable
fun localizedError(detail: String): String =
    stringResource(com.tvphoto.R.string.error_prefix) + " · " + detail

/** Title plus optional trailing caption, used at the top of each content pane. */@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}
