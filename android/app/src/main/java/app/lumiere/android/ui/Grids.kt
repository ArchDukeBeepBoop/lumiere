package app.lumiere.android.ui

import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.runtime.Composable

/** The whole width of a grid. */
val wholeLine: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** Something that takes a whole line of a grid. */
fun LazyGridScope.line(key: Any? = null, content: @Composable () -> Unit) = item(key = key, span = wholeLine) { content() }
