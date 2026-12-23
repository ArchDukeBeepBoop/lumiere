package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import coil.compose.AsyncImage

/** A title by its logo where the Mac has one, else by [name]. An episode goes by its show's. */
@Composable
fun TitleLogo(item: Item, server: Server, modifier: Modifier, width: Int = 600, alignment: Alignment = Alignment.BottomStart,
              name: @Composable () -> Unit) {
    val logo = logoOf(item, server, width)
    if (logo == null) name() else AsyncImage(logo, item.heading, modifier, contentScale = ContentScale.Fit, alignment = alignment)
}

fun logoOf(item: Item, server: Server, width: Int): String? {
    val (of, tag) = if (item.isEpisode) item.seriesId to item.seriesLogoTag else item.id to item.logoTag
    return if (of == null || tag == null) null else server.imageUrl(of, "Logo", tag, width)
}
