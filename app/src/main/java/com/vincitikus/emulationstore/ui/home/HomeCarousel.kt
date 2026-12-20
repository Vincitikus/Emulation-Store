package com.vincitikus.emulationstore.ui.home

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.library.LibrarySystem
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SystemIcon
import com.vincitikus.emulationstore.ui.components.rememberSystemLogo
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.components.systemBarHeight
import com.vincitikus.emulationstore.ui.components.colorBorder
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Space kept free above the system bar for the button hints. */
private val HintsSpace = 30.dp

/** How many times the cards repeat, so the row can be turned endlessly in both directions. */
private const val Laps = 2000

/**
 * The home screen as a carousel: one large card in the middle with its neighbours smaller, dimmer
 * and turned away at both sides. The whole row is one focus stop; left and right turn it by one
 * card and wrap around, confirm opens the card in the middle. Swiping and tapping work as well.
 */
@Composable
internal fun HomeCarousel(systems: List<LibrarySystem>, total: Int, onOpenSystem: (String) -> Unit, onOpenLibrary: () -> Unit) {
    // Card 0 is the whole library, the consoles follow.
    val count = systems.size + 1
    val endless = count > 1
    val pager = rememberPagerState(initialPage = if (endless) count * (Laps / 2) else 0) { if (endless) count * Laps else 1 }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var confirmDown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun systemAt(page: Int): LibrarySystem? = systems.getOrNull(page.mod(count) - 1)
    fun open(page: Int) {
        val system = systemAt(page)
        if (system == null) onOpenLibrary() else onOpenSystem(system.slug)
    }
    fun turn(by: Int) {
        val target = (pager.targetPage + by).coerceIn(0, pager.pageCount - 1)
        scope.launch { pager.animateScrollToPage(target) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The row fills the screen, so nothing cuts a card's glow off; only the cards stay clear of the hints.
        val below = systemBarHeight() + HintsSpace
        val cardHeight = ((maxHeight - below - 10.dp) * 0.96f).coerceIn(180.dp, 520.dp)
        val cardWidth = (cardHeight * 1.5f).coerceAtMost(maxWidth * 0.66f)
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(start = (maxWidth - cardWidth) / 2, end = (maxWidth - cardWidth) / 2, top = 10.dp, bottom = below),
            beyondViewportPageCount = 1,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize()
                .focusRequester(focus)
                .onFocusChanged { hasFocus = it.isFocused }
                .onKeyEvent { event ->
                    val down = event.type == KeyEventType.KeyDown
                    when (event.key) {
                        Key.DirectionLeft -> { if (down) turn(-1); true }
                        Key.DirectionRight -> { if (down) turn(1); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // Only a press that started here counts, not the end of one from another screen.
                            if (down) confirmDown = true
                            else if (confirmDown) { confirmDown = false; open(pager.currentPage) }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) { page ->
            val system = systemAt(page)
            val title = system?.name ?: str(R.string.library)
            CarouselCard(
                pager, page, focused = hasFocus,
                modifier = Modifier.size(cardWidth, cardHeight)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        onClick(title) { open(page); true }
                    }
                    .pointerInput(page) {
                        detectTapGestures {
                            runCatching { focus.requestFocus() }
                            if (page == pager.currentPage) open(page) else scope.launch { pager.animateScrollToPage(page) }
                        }
                    },
                color = system?.let { systemLook(it.slug, it.name).color } ?: Neon.Magenta,
                ownColors = system != null,
            ) {
                if (system == null) AllGamesFace(title, gamesCount(total), cardHeight)
                else SystemFace(system, cardHeight)
            }
        }
    }
}

/** One card, sized and lit by how far it is from the middle of the row. */
@Composable
private fun CarouselCard(
    pager: PagerState,
    page: Int,
    focused: Boolean,
    modifier: Modifier,
    color: Color,
    /** A console's card is lit in its own colour; the All Games card keeps the app's two colours. */
    ownColors: Boolean,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val centred = page == pager.currentPage
    // The nearer a card is to the middle, the higher it sits in the stack.
    val depth = 1f - ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
    Box(
        modifier
            .zIndex(depth)
            .graphicsLayer {
                // 0 in the middle, -1 one card to the right, +1 one card to the left.
                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                val away = offset.absoluteValue
                val scale = lerp(1f, 0.8f, away)
                scaleX = scale
                scaleY = scale
                alpha = lerp(1f, 0.42f, away)
                rotationY = offset * 14f
                // Pulled in under the middle card, so the neighbours overlap it a little.
                translationX = offset * size.width * 0.2f
                cameraDistance = 14f * density
            }
            .then(
                if (centred) Modifier.shadow(
                    if (focused) 26.dp else 10.dp, shape,
                    ambientColor = if (ownColors) color else Neon.Cyan, spotColor = if (ownColors) color else Neon.Magenta,
                ) else Modifier,
            )
            .clip(shape)
            .background(Neon.Panel)
            .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.3f), Color.Transparent)))
            .then(
                if (centred && focused) Modifier.border(2.5.dp, if (ownColors) colorBorder(color, lit = true) else Neon.Stripe, shape)
                else Modifier.border(1.dp, colorBorder(color, lit = false), shape),
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The texts under a card's picture: its name (left out when the logo already says it), details and the number of games. */
@Composable
private fun CardTexts(title: String?, detail: String?, games: String, color: Color) {
    if (title != null) Text(
        title, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 14.dp),
    )
    if (detail != null) Text(
        detail, color = Neon.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = if (title == null) 16.dp else 2.dp),
    )
    Pill(games, color, Modifier.padding(top = 10.dp))
}

/** A game: where it stands on its shelf, how big it is, its colour and how far it leans. */
private class ShelfGame(val x: Float, val width: Float, val height: Float, val color: Color, val lean: Float = 0f)

private val TopShelf = listOf(
    ShelfGame(0.07f, 0.07f, 0.80f, Neon.Cyan), ShelfGame(0.15f, 0.09f, 0.92f, Neon.Magenta), ShelfGame(0.25f, 0.06f, 0.72f, Neon.Violet),
    ShelfGame(0.32f, 0.08f, 0.86f, Color(0xFFFFC857)), ShelfGame(0.41f, 0.07f, 0.78f, Neon.Cyan), ShelfGame(0.52f, 0.08f, 0.84f, Neon.Magenta, lean = 14f),
    ShelfGame(0.66f, 0.09f, 0.90f, Neon.Violet), ShelfGame(0.76f, 0.07f, 0.74f, Neon.Cyan), ShelfGame(0.84f, 0.08f, 0.88f, Neon.Magenta),
)
private val BottomShelf = listOf(
    ShelfGame(0.07f, 0.09f, 0.88f, Neon.Magenta), ShelfGame(0.17f, 0.07f, 0.76f, Neon.Cyan), ShelfGame(0.25f, 0.08f, 0.92f, Neon.Violet),
    ShelfGame(0.37f, 0.08f, 0.82f, Neon.Cyan, lean = -12f), ShelfGame(0.49f, 0.07f, 0.74f, Color(0xFFFFC857)), ShelfGame(0.57f, 0.09f, 0.90f, Neon.Magenta),
    ShelfGame(0.67f, 0.06f, 0.70f, Neon.Cyan), ShelfGame(0.74f, 0.08f, 0.86f, Neon.Violet), ShelfGame(0.83f, 0.09f, 0.80f, Color(0xFFFFC857)),
)

/** The picture on the All Games card: two shelves full of game cases. */
@Composable
private fun GameShelf(modifier: Modifier) {
    Canvas(modifier) {
        val board = size.height * 0.045f
        val rowHeight = size.height / 2
        listOf(TopShelf, BottomShelf).forEachIndexed { row, games ->
            val floor = rowHeight * (row + 1) - board
            games.forEach { game ->
                val w = game.width * size.width
                val h = game.height * (rowHeight - board * 1.6f)
                val left = game.x * size.width
                rotate(game.lean, pivot = Offset(left + w / 2, floor)) {
                    drawRoundRect(game.color.copy(alpha = 0.9f), Offset(left, floor - h), Size(w, h), CornerRadius(w * 0.18f))
                    // The label band across each spine.
                    drawRoundRect(Color.White.copy(alpha = 0.55f), Offset(left + w * 0.22f, floor - h * 0.82f), Size(w * 0.56f, h * 0.2f), CornerRadius(w * 0.1f))
                }
            }
            drawRoundRect(Neon.Text.copy(alpha = 0.85f), Offset(0f, floor), Size(size.width, board), CornerRadius(board / 2))
        }
    }
}

@Composable
private fun AllGamesFace(title: String, games: String, cardHeight: Dp) {
    val art = cardHeight * 0.46f
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GameShelf(Modifier.size(art * 1.5f, art))
        CardTexts(title, null, games, Neon.Magenta)
    }
}

@Composable
private fun SystemFace(system: LibrarySystem, cardHeight: Dp) {
    val look = systemLook(system.slug, system.name)
    val logo = rememberSystemLogo(look, system.slug)
    val art = cardHeight * 0.5f
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (logo != 0) Box(Modifier.height(art).fillMaxWidth(0.88f), contentAlignment = Alignment.Center) {
            // The logo in the console's colour, blurred, glows behind the white one.
            Image(
                painterResource(logo), null, colorFilter = ColorFilter.tint(look.color), contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().blur(18.dp, BlurredEdgeTreatment.Unbounded),
            )
            Image(
                painterResource(logo), null, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.94f)),
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxHeight().fillMaxWidth(),
            )
        } else SystemIcon(look, system.slug, art)
        CardTexts(
            system.name.takeIf { logo == 0 },
            listOfNotNull(system.info?.maker, system.info?.year?.toString()).joinToString(" · ").ifEmpty { null },
            gamesCount(system.count),
            look.color,
        )
    }
}
