package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.NextIn
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.pillTint

/** "Next in" a series of films or a franchise: the title that follows this one, on a card under the page's top. */
@Composable
internal fun NextInCard(next: NextIn, server: Server, modifier: Modifier, onOpen: () -> Unit) {
    TvPill(onOpen, modifier.widthIn(max = 440.dp), selected = true, shape = RoundedCornerShape(18.dp), focusedScale = 1.03f) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(imageFor(next.item, server, CardShape.Poster, 160), null, Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Palette.surface))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Next in ${next.collection}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TvType.meta.copy(color = pillTint(Palette.accent)))
                Text(next.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TvType.row.copy(color = Color.Unspecified))
                Text(listOfNotNull(next.item.year?.toString(), if (next.item.isSeries) "Series" else "Film").joinToString(" · "),
                    style = TvType.meta.copy(color = Color.Unspecified))
            }
        }
    }
}
