package app.lumiere.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.pageOf
import java.time.LocalDate
import kotlin.random.Random

/** Home as this room may see it now. The phone and the TV each draw it their own way. */
@Immutable
internal class HomePage(val spotlight: List<Item>, val rows: List<HomeRow>, val news: String?)

@Immutable
internal data class HomeRow(val key: String, val title: String, val look: Look, val cards: List<HomeCard>, val more: Screen? = null,
                            /** What kind of row it is, over its name, and a sentence under it. */
                            val label: String? = null, val note: String? = null) {
    /** [UpNext]: what is under way or comes next. [Cards]: each title as its library's own card. [Sheets] and [Frames] are the private room's. */
    enum class Look { UpNext, Cards, Sheets, Frames, Wide, Poster, Ranked, Picture }
}

/** [item] is the title on it. A library or a genre has none, only a title of its own for a [picture]. */
@Immutable
internal class HomeCard(val key: String, val name: String, val item: Item?, val picture: Item? = item, val caption: String? = null,
                        /** What is in a collection. */
                        val holds: List<Item> = emptyList(), val to: () -> Screen)

/**
 * What each form makes of Home: [order], the rows by their keys in `TvRows`; [most] of them, or all; whether the spotlight
 * [leadsWithResume]; and where a title goes.
 */
internal class HomePlan(val order: List<String>, val oneUpNext: Boolean, val most: Int = 0, val leadsWithResume: Boolean = false,
                        val shelves: Shelves = Shelves(), val today: LocalDate = LocalDate.now(), val play: (Item) -> Screen, val open: (Item) -> Screen)

/** What was [asked] of the Mac, made into a page by [plan]. Made anew as soon as the settings or what has been watched change. */
@Composable
internal fun homePage(state: AppState, asked: HomeTitles, plan: () -> HomePlan): HomePage {
    val extras = homeExtras(state, asked)
    val seed = kept("seed") { Random.nextInt() }
    val page by remember(asked, extras) { derivedStateOf {
        val titles = asked.shownIn(state)
        val now = plan()
        val spotlight = (titles.resume.take(if (now.leadsWithResume) 1 else 0) + spotlightOf(titles, seed)).distinctBy { it.id }
        val more = extras.shownIn(state)
        val news = HomeNews.line(HomeNews.newEpisodes(titles.nextUp, titles.latest.flatMap { it.second }), more.franchise?.item?.name)
        HomePage(spotlight, homeRows(titles, more, spotlight, now), news)
    } }
    return page
}

/** Those still to be watched: one marked as watched goes at once, before the Mac answers. */
private fun AppState.toWatch(items: List<Item>): List<Item> = wanted(items).filter { it.id !in justWatched }.map(settings::unspoiled)

internal fun HomeTitles.shownIn(state: AppState): HomeTitles = copy(
    libraries = state.visibleViews(libraries), resume = state.toWatch(resume), nextUp = state.toWatch(nextUp), watched = state.wanted(watched),
    listed = state.toWatch(listed).filter { it.id in state.settings.watchlist },
    latest = latest.filter { !state.hides(it.first.id) }.map { (library, new) -> library to state.wanted(new).map(state.settings::unspoiled) })

private fun HomeExtras.shownIn(state: AppState): HomeExtras = copy(
    topFilms = state.wanted(topFilms), topSeries = state.wanted(topSeries), topAnime = state.wanted(topAnime), finish = state.toWatch(finish),
    genres = genres.map { if (it.picture == null || state.hides(it.picture.libraryId)) it.copy(picture = null) else it },
    pictures = pictures.filterKeys { !state.hides(it) },
    because = because.filter { !state.hides(it.first.libraryId) }.map { (seen, like) -> seen to state.wanted(like) },
    collections = collections.filter { (it, held) -> state.wanted(listOf(it)).isNotEmpty() && held.none { state.hides(it.libraryId) } }, pinned = pinned.filter { (_, held) -> held.none { state.hides(it.libraryId) } },
    franchise = franchise?.takeIf { state.toWatch(listOf(it.item)).isNotEmpty() })

/** The rows with something in them. [spotlight]'s titles are left out of what is new. */
internal fun homeRows(titles: HomeTitles, extras: HomeExtras, spotlight: List<Item>, plan: HomePlan): List<HomeRow> {
    fun row(key: String, title: String, look: HomeRow.Look, items: List<Item>, to: (Item) -> Screen = plan.open) =
        HomeRow(key, title, look, items.distinctBy { it.id }.map { HomeCard(it.id, it.heading, it) { to(it) } })
    fun rows(key: String): List<HomeRow> = when (key) {
        "continue" -> if (plan.oneUpNext) listOf(row(key, "Up Next", HomeRow.Look.UpNext,
            (titles.resume + titles.listed + titles.nextUp + extras.finish).distinctBy { it.seriesId ?: it.id }, plan.play))
        else listOf(row(key, "Continue Watching", HomeRow.Look.UpNext, titles.resume, plan.play), row("listed", "Up Next", HomeRow.Look.UpNext, titles.listed, plan.play))
        "nextup" -> if (plan.oneUpNext) emptyList() else listOf(row(key, "Next Up", HomeRow.Look.UpNext, HomeOnce.nextUp(titles.nextUp, titles.resume), plan.play))
        "finish" -> if (plan.oneUpNext) emptyList() else listOf(row(key, "Finish the Season", if (plan.shelves.varied) HomeRow.Look.Poster else HomeRow.Look.UpNext, extras.finish, plan.play))
        "series" -> listOf(row(key, "Continue the Series", if (plan.shelves.varied) HomeRow.Look.Poster else HomeRow.Look.Wide, titles.nextUp.filter { it.startsSeason }))
        "franchise" -> extras.franchise?.let { listOf(row(key, "Continue ${it.collection}", HomeRow.Look.Wide, listOf(it.item))) }.orEmpty()
        "pinned" -> extras.pinned.map { (collection, held) -> row("pinned ${collection.id}", collection.name, HomeRow.Look.Poster, held) }
        "libraries" -> listOf(HomeRow(key, "Libraries", HomeRow.Look.Picture, titles.libraries.map { HomeCard(it.id, it.name, null, extras.pictures[it.id]) { pageOf(it) } }))
        "recent" -> titles.latest.map { (library, new) ->
            HomeRow("recent ${library.id}", "New in ${library.name}", HomeRow.Look.Poster, byShow(HomeOnce.recent(new, spotlight), plan.open), pageOf(library))
        }
        "because" -> extras.because.map { (seen, like) -> row("because ${seen.id}", "Because You Watched ${seen.heading}", HomeRow.Look.Poster, like) }
        "topfilms" -> listOf(row(key, "Top 10 Films", HomeRow.Look.Ranked, extras.topFilms))
        "topseries" -> listOf(row(key, "Top 10 Series", HomeRow.Look.Ranked, extras.topSeries))
        "topanime" -> listOf(row(key, "Top 10 Anime", HomeRow.Look.Ranked, extras.topAnime))
        "genres" -> listOf(HomeRow(key, "Genres", HomeRow.Look.Picture, extras.genres.map { HomeCard(it.name, it.name, null, it.picture) { Screen.Genre(it.name) } }))
        "collections" -> listOf(HomeRow(key, "Collections", HomeRow.Look.Cards, extras.collections.map { (it, held) -> HomeCard(it.id, it.name, it, holds = held) { plan.open(it) } }, Screen.Collections))
        "watched" -> listOf(row(key, "Watched Lately", HomeRow.Look.Wide, titles.watched))
        else -> emptyList()
    }
    val all = plan.order.flatMap(::rows).filter { it.cards.isNotEmpty() }.distinctBy { it.key }
    val new = titles.latest.flatMap { it.second }.filter { it.isEpisode }.map { it.id }.toSet()
    return shaped(if (plan.most > 0) all.take(plan.most) else all, plan.shelves).map { it.copy(note = note(it, new, plan)) }
}

/** The note under [row]'s name. None in the private room. */
private fun note(row: HomeRow, new: Set<String>, plan: HomePlan): String? {
    if (!plan.shelves.notes || plan.shelves.inRoom) return null
    val items = row.cards.mapNotNull { it.item }
    return when (row.key.substringBefore(' ')) {
        "continue" -> CuratorNote.resume(items, plan.today)
        "nextup" -> CuratorNote.nextUp(items, new)
        "recent" -> CuratorNote.arrivals(items, plan.today)
        else -> null
    }
}

/** New episodes of one show as one card, which opens the show. */
private fun byShow(new: List<Item>, open: (Item) -> Screen): List<HomeCard> =
    new.groupBy { if (it.isEpisode) it.seriesId ?: it.id else it.id }.values.map { same ->
        val first = same.first()
        val show = first.seriesId?.takeIf { first.isEpisode }
        val news = if (!first.isEpisode) null else if (same.size == 1) "New episode" else "${same.size} new episodes"
        HomeCard(first.id, first.heading, first, caption = news) {
            if (show != null) Screen.Detail(show) else open(first)
        }
    }

/** Six new titles for the top of Home, those with a logo first. [seed] keeps the choice the same until Home is left. */
internal fun spotlightOf(titles: HomeTitles, seed: Int): List<Item> {
    val pictured = titles.latest.flatMap { it.second }.distinctBy { it.id }.filter { it.backdropTag != null }
    return pictured.filter { !it.isEpisode }.ifEmpty { pictured }.sortedWith(compareBy({ it.logoTag == null }, { "${it.id}$seed".hashCode() })).take(6)
}
