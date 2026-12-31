package app.lumiere.android.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Person
import app.lumiere.android.api.Server
import app.lumiere.android.api.personImage
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.ItemCard
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Portrait
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.factsOf
import app.lumiere.android.ui.fileFactsOf
import app.lumiere.android.ui.partOf
import app.lumiere.android.ui.pointable
import app.lumiere.android.ui.wayIn

/** Titles side by side, under the row's [name] where it has one. Episodes are wide and the rest posters, unless [shape] says. [onFocus]: the remote is on this one. */
@Composable
internal fun TitleRow(name: String?, items: List<Item>, server: Server, shape: CardShape? = null, onFocus: (Item) -> Unit = {}, open: (Item) -> Unit) =
    CardRow(name) { first ->
        itemsIndexed(items, key = { _, item -> item.id }) { i, item ->
            Box(if (i == 0) Modifier.wayIn(first) else Modifier) {
                ItemCard(item, server, shape ?: if (item.isEpisode) CardShape.Wide else CardShape.Poster, onFocus) { open(item) }
            }
        }
    }

@Composable
internal fun Cast(people: List<Person>, server: Server, open: (Person) -> Unit) = CardRow(null) { first ->
    // Without keys: one person can be credited twice.
    itemsIndexed(people.take(30)) { i, person -> Box(if (i == 0) Modifier.wayIn(first) else Modifier) { CastMember(person, server) { open(person) } } }
}

@Composable
internal fun CardRow(name: String?, cards: LazyListScope.(WayIn) -> Unit) {
    val first = remember { WayIn() }
    Column(Modifier.padding(top = 16.dp)) {
        name?.let { Text(it, Modifier.padding(start = TvSpace.margin), style = TvType.row) }
        LazyRow(Modifier.entered(first), contentPadding = PaddingValues(TvSpace.margin, 14.dp), horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) { cards(first) }
    }
}

@Composable
private fun CastMember(person: Person, server: Server, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val size = animateFloatAsState(if (on) 1.1f else 1f, label = "cast")
    Column(Modifier.width(120.dp).pointable(onClick = onClick).onFocusChanged { on = it.isFocused }.clickable(null, null, onClick = onClick), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
        Portrait(person.name, person.imageTag?.let { server.personImage(person.id, it) }, Modifier.padding(bottom = 8.dp).size(104.dp)
            .graphicsLayer { scaleX = size.value; scaleY = size.value }.border(3.dp, if (on) Color.White else Color.Transparent, CircleShape))
        Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = if (on) Color.White else Palette.textPrimary)
        Text(partOf(person), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

/** The facts, in columns. It takes the remote whole, so that Down brings it onto the screen. */
@Composable
internal fun Information(item: Item, streams: List<MediaStream>) {
    var on by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = TvSpace.margin, end = TvSpace.margin, top = 18.dp, bottom = 28.dp).onFocusChanged { on = it.isFocused }.focusable()
        .background(if (on) Color.White.copy(alpha = 0.05f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(12.dp), Arrangement.spacedBy(16.dp)) {
        (factsOf(item) + fileFactsOf(streams)).chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                line.forEach { (name, fact) ->
                    Column(Modifier.width(260.dp), Arrangement.spacedBy(3.dp)) {
                        Text(name.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold), color = Palette.textMuted)
                        Text(fact, style = MaterialTheme.typography.bodyMedium, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
