package app.lumiere.android.ui.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.QuestGround
import app.lumiere.android.ui.RoomTheme
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pressScale

/** A title on its side, as its library's own card. [members]: what is in a collection. [news]: said in place of its facts. [blank]: with nothing written on it. */
@Composable
internal fun StyledCard(item: Item, style: CardStyle, server: Server, width: Dp, members: List<Item> = emptyList(), news: String? = null, blank: Boolean = false,
                        onFocus: () -> Unit = {}, onClick: () -> Unit) {
    var chosen by remember { mutableStateOf(false) }
    val prefs = Prefs.of(LocalContext.current)
    val face = Face(item, server, posterColour(item, server), words = !blank && namesShown(prefs, chosen), rated = prefs.ratingsOnCards, members, news)
    Box(Modifier.width(width).onFocusChanged { chosen = it.hasFocus }.semantics(mergeDescendants = true) { contentDescription = listOf(face.title, face.facts).joinToString(", ") }
        .then(if (LocalFormFactor.current.isTv) Modifier else Modifier.pressScale())
        .focusCard({ onFocus(); QuestGround.point(item) }, onClick, shapeOf(style), LocalCardMenu.current?.let { menu -> { menu(item) } })) {
        // Read out as its name and its facts, not as everything printed on it.
        Box(Modifier.clearAndSetSemantics {}) {
            Drawn(width) {
                when (style) {
                    CardStyle.Volume -> VolumeCard(face)
                    CardStyle.Cel -> CelCard(face)
                    CardStyle.Tape -> TapeCard(face)
                    CardStyle.Unit -> UnitCard(face)
                    CardStyle.Box -> BoxSetCard(face)
                    CardStyle.Ticket, CardStyle.Poster -> TicketCard(face)
                }
            }
        }
    }
}

private val ticket = TicketShape(136f / 432f)

private fun shapeOf(style: CardStyle): Shape = when (style) {
    CardStyle.Ticket, CardStyle.Poster -> ticket
    CardStyle.Unit -> Chamfer
    CardStyle.Tape -> RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    else -> printedCorner
}

/** Whether a card may show its title's name: in the private room perhaps only while it is [chosen]. */
internal fun namesShown(prefs: Prefs, chosen: Boolean): Boolean = !RoomTheme.inside || !prefs.roomHidesNames || chosen
