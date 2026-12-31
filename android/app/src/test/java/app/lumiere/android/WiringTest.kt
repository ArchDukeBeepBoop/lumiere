package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.local.answeredAlone
import app.lumiere.android.widget.ResumeWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was put right between the app's parts, where only a device could show it broken: read from the sources. */
class WiringTest {
    // MARK: rooms

    /** regression: signed out, the widget and the launcher's Play Next row went on showing the account's titles. */
    @Test fun `regression - signing out leaves nothing of the account outside the app`() {
        val out = Sources.body(Sources.main("AppState.kt"), "fun signOut()")
        for (step in listOf("SnapshotCache.clear()", "closeRoom()", "Music.stop()", "ResumeWidget.update(app)", "WatchNext.publish(app, emptyList())", "Idle.leftOff = null")) assertTrue(step, step in out)
    }

    /** regression: the app left with a private title's page or menu open showed it again on coming back, the room shut, as it slid away or until it was closed. */
    @Test fun `regression - what the room showed is off the screen as it shuts`() {
        val shut = Sources.body(Sources.main("AppState.kt"), "fun closeRoom()")
        for (step in listOf("timesShut++", "actionsFor = null", "Notice.clear()")) assertTrue(step, step in shut)
        val shown = Sources.main("App.kt").substringAfter("key(state.timesShut) {\n").substringBefore("\n            }\n")
        for (part in listOf("Shell(state)", "TvActions(state)", "PhoneActions(state)", "Notice.Host()", "Asking(it)")) assertTrue(part, part in shown)
        holds("App.kt", "LocalCardMenu provides { item: Item -> state.actionsFor = item }")
        // Android's own picture of the app, which is what it shows first on the way back.
        holds("App.kt", "LaunchedEffect(open) { if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!open) }")
    }

    /** regression: the token, the PIN and the paired phones' keys went into the device's backup. */
    @Test fun `regression - nothing is backed up`() = assertTrue(Sources.file("main/AndroidManifest.xml").readText().contains("android:allowBackup=\"false\""))

    /** regression: with most of what was watched lately private, Home's rows and the widget were all but empty. */
    @Test fun `regression - Home, search and the widget ask until there is enough for this room`() {
        holds("ui/HomeFeed.kt", "state.enough(24) { server.resume(", "state.enough(24) { server.nextUp(", "state.enough(20) { server.watchedLately(")
        holds("ui/Finder.kt", "state.enough(40) { server.search(")
        holds("widget/ResumeWidget.kt", "enoughOf(WidgetShape.MOST, { it.forOutside(private) })")
    }

    /** regression: people of the private libraries came up in a search outside the room. */
    @Test fun `regression - people are only asked for through the room`() {
        val asking = Sources.kotlin("main").filter { Regex("""\bserver\.people\(""") in it.readText() }.map { it.name }
        assertEquals(listOf("Libraries.kt"), asking)
    }

    @Test fun `the widget says which title, which episode and how much is left`() {
        val minute = 60L * 10_000_000
        val title = Item(id = "e", name = "The Harbour", type = "Episode", seriesName = "Three Winters", parentIndexNumber = 1, indexNumber = 4, runtimeTicks = 45 * minute, positionTicks = 10 * minute)
        assertEquals("Three Winters" to "S1 · E4 · 35 min left", title.heading to ResumeWidget.line(title))
    }

    // MARK: pages

    /** regression: a video of the phone's own went on sounding with the app left or the screen off, and nothing there to stop it. */
    @Test fun `regression - the phone's own video stops when the app is left`() {
        // It plays in the player, whose session stops what may not sound out of sight.
        holds("local/LocalFiles.kt", "return push(Screen.Player(file.uri, null, own = among))")
        holds("player/VideoSession.kt", "event == Lifecycle.Event.ON_STOP && shown == null && !PictureInPicture.inPip) film.player.pause()")
    }

    /** The Mac doesn't have the phone's own videos: asked for one it answers 404, and the player said the title was gone. */
    @Test fun `the Mac is neither asked about the phone's own videos nor told of them`() {
        holds("player/Film.kt", "if (isOwn) return loadOwn()", "!isOwn && Playback.connectionLost(e.errorCode)", "if (isOwn) OwnVideo.keep(this) else reporter.progress()")
        holds("player/MacSubtitles.kt", "get() = !isOwn && item?.streams")
        holds("player/PlayerScreen.kt", "if (!film.isOwn) Ambient.learn(", "film.moment.credits && !film.isOwn }")
        holds("player/Offers.kt", "if (film.isOwn) PhonePicture(next.id) else imageFor(next")
        holds("MainActivity.kt", "is Screen.Player -> top.id.takeIf { top.own.isEmpty() }")
        holds("player/OwnVideo.kt", "film.state.ledger.position(id, ticks, sent = true)")
    }

    /** regression: every album of the phone's own was left for the top of the list, however far down it had been. */
    @Test fun `regression - an album of the phone's own is left for where it was opened`() {
        val page = Sources.main("local/LocalLibrary.kt")
        assertTrue(page.indexOf("val grid = rememberLazyGridState()") in 0..<page.indexOf("opened?.let {"))
        assertTrue("Modifier.fillMaxSize().pageGround(), grid," in page)
    }

    /** regression: reopened after the system had closed it, the app went back to the first title it was ever opened for. */
    @Test fun `regression - opened again it is where it was left`() =
        holds("MainActivity.kt", "if (savedInstanceState == null) openFrom(intent) else if (!inRoom) restoreLast()", ".putString(\"lastTitle\", if (state.roomOpen) null else id)")

    /** regression: left by the phone's own Home button, the app was come back to still asking "Leave Lumiere?". */
    @Test fun `regression - the app has stopped asking whether to leave once it is left`() =
        assertTrue("state.confirmExit = false" in Sources.body(Sources.main("MainActivity.kt"), "override fun appLeft()"))

    /** regression: Favourites, Collections or Downloaded chosen from the library's shelf left the remote on the shelf, which covered the page. */
    @Test fun `regression - what is chosen from the shelf takes the remote`() {
        holds("tv/TvLibrary.kt", "onChoose(s.key); chose = true }", "delay(100); if (chose && open) putAway()")
        holds("downloads/DownloadsScreen.kt", "StartOn(first)")
    }

    /** regression: Down at the foot of the library's shelf went on into the page behind it, and past an album's last song to Shuffle. */
    @Test fun `regression - Up and Down stop at the ends of a column beside something`() {
        holds("ui/Steer.kt", "exit = { if (it == FocusDirection.Up || it == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }")
        holds("tv/TvLibrary.kt", "        .leftSideways()\n        .onPreviewKeyEvent")
        holds("music/AlbumScreen.kt", "LazyColumn(Modifier.fillMaxSize().leftSideways()")
    }

    /** regression: the player told the Mac by itself as well, past the reporter that counts a watching once. */
    @Test fun `regression - only the reporter says that a film was watched`() {
        holds("player/PlayerScreen.kt", "if (film.moment.watched) film.watched()")
        holds("player/Film.kt", "reporter.stopped(finished = moment.watched)")
        for (file in Sources.kotlin("main").filter { it.parentFile?.name == "player" && it.name != "Reporter.kt" })
            assertFalse(file.name, "setPlayed(" in file.readText())
    }

    /** regression: a subtitle the Mac had just found never showed on a saved copy, and one left from a removed download stayed. */
    @Test fun `regression - a saved copy gets its subtitle files, and they go with it`() {
        holds("player/Film.kt", "state.downloads.beside.fetch(server, found)", "Playback.load(player, server, found, start, saved, state.downloads.beside)")
        holds("player/MacSubtitles.kt", "state.downloads.beside.forget(it)")
        holds("downloads/Downloads.kt", "f.name.startsWith(\"\${download.id}.\")"); holds("downloads/Saving.kt", "downloads.beside.fetchAll(server, item)")
    }

    /** regression: the episodes kept ready were never let go. Only those nobody asked for may go by themselves. */
    @Test fun `regression - only episodes kept by themselves go by themselves`() =
        holds("player/NextEpisode.kt", "downloads.all.filter { it.kept && it.id != item.id", "saver.save(e.id, kept = true)")

    /** regression: the sample of the subtitles had sizes of its own, a quarter smaller than they are over a film on a TV. */
    @Test fun `regression - the sample is as large as the subtitles will be`() {
        holds("player/SubtitleStyle.kt", "setFractionalTextSize(tall(prefs.subtitleSize, prefs.subtitleStyle))", "(screen * tall(size, look) * scale).toSp()")
        holds("player/Controls.kt", "PrefNames.SIZES.at(prefs.subtitleSize), PrefNames.LOOKS.at(prefs.subtitleStyle)")
    }

    /** regression: while the next episode loaded, its title stood in the middle and at the foot of a TV's screen at once. */
    @Test fun `regression - the TV's transport waits for the picture`() =
        holds("player/Controls.kt", "AnimatedVisibility(transport.up && (film.seen || !film.waiting),")

    /** regression: with music playing, the song's card on the TV's Home lay over the name of the title in the spotlight. */
    @Test fun `regression - the song on Home stands across from the title's name`() {
        val spotlight = Sources.main("ui/TvSpotlight.kt")
        assertTrue("if (song != null) Box(Modifier.align(Alignment.TopEnd)" in spotlight)
        assertTrue("the remote comes back to Play from there", "KEYCODE_DPAD_DOWN -> on == Spot.Song && runCatching { play.requestFocus() }" in spotlight)
    }

    /** regression: Down from the story in Edit Details landed on Cancel: a plain row that is no group is never asked where it is entered. */
    @Test fun `regression - a plain row that says where it is entered is a group`() {
        val plain = Regex("""(?<!Lazy)\b(Row|Column|Box)\(Modifier[^\n]*\.entered\(""")
        val rows = Sources.kotlin("main").flatMap { file -> file.readLines().filter { plain in it }.map { file.name to it } }
        assertTrue("there are some", rows.isNotEmpty())
        assertEquals(emptyList<Pair<String, String>>(), rows.filter { ".focusGroup()" !in it.second })
    }

    /** regression: a moved row of Home left the remote behind, on the row that took its place. */
    @Test fun `regression - a row of Home that is moved keeps the remote`() =
        assertEquals(2, Regex("""key\(row\) \{""").findAll(Sources.main("settings/HomeOrder.kt")).count())

    /** regression: Home's cards and what fetches them ahead asked for two sizes, so each picture came twice. */
    @Test fun `regression - a picture is fetched ahead at the size it is drawn`() {
        holds("ui/TvHome.kt", "cardPicture(it, server, row.look.shape, form)")
        holds("ui/Cards.kt", "Cover(cardPicture(item, server, shape, form)")
    }

    /** regression: a genre stopped at 300 titles and Favourites at 60. */
    @Test fun `regression - a genre and Favourites go on to their end`() {
        holds("ui/GenreScreen.kt", "{ start, count ->")
        holds("ui/Browse.kt", "ReadOn(pages, grid)")
    }

    /** regression: a title's picture, which moves at half the page's speed, showed below its own fade as the page was scrolled. */
    @Test fun `regression - a title's picture stays inside its place`() = holds("ui/DetailScreen.kt", ".height(heroHeight(PICTURE)).clipToBounds()")

    /** regression: the app went on moving on a phone whose owner has turned animations off. */
    @Test fun `regression - the device's own Remove Animations is followed`() = holds("App.kt", "!ValueAnimator.areAnimatorsEnabled()")

    // MARK: the player

    /** regression: on the TV the time over the playhead landed on the title, and the title was lost over a bright picture. */
    @Test fun `regression - the title steps aside while scrubbing, and has a shade behind it`() =
        holds("player/TransportBar.kt", "alpha(if (transport.scrubbing != null) 0f else 1f)", ".padding(bottom = lift).background(")

    /** regression: the strip of episodes opened over the Play button. */
    @Test fun `regression - the phone's strip of episodes takes the controls' place`() = holds("player/Controls.kt", "shows && film.over != Over.Episodes")

    /** regression: on a phone alerts were drawn with the TV's buttons, which hear no finger. */
    @Test fun `regression - a finger can answer every question`() {
        holds("ui/Alert.kt", "if (LocalFormFactor.current.isTv) TvAlertCard(title, detail, answers) else PhoneAlertCard(title, detail, answers)")
        val phone = Sources.main("ui/Alert.kt").substringAfter("fun PhoneAlertCard(").substringBefore("\n}\n")
        assertTrue("LButton(" in phone && "TvPill(" !in phone)
    }

    /** regression: stopped from the TV's quick settings, the music left an empty panel open. */
    @Test fun `regression - Stop closes the panel it is on`() = holds("tv/QuickToggles.kt", "Music.stop(); state.quickToggles = false")

    @Test fun `Up Next emptied by mistake can be had back`() {
        val clear = Sources.main("Acts.kt").substringAfter("fun AppState.clearUpNext()").substringBefore("\n}\n")
        assertTrue("val before = settings.watchlist" in clear && "settings.watchlist = before" in clear)
    }

    /** regression: one light swipe deleted a film that had taken an hour to come, for good. */
    @Test fun `regression - a download removed by mistake can be had back`() {
        assertEquals("only what failed or was watched goes for good", listOf("Downloads.kt", "NextEpisode.kt", "ShowKeeper.kt"), Sources.kotlin("main").filter { "downloads.remove(" in it.readText() }.map { it.name }.sorted())
        holds("downloads/Downloads.kt", "{ gone.forEach { downloads.putBack(it.id) } }", "find(item.id) != null || putBack(item.id)", "val shown = state.shownDownloads()")
    }

    @Test fun `the main places have the same names everywhere`() {
        val tabs = Sources.main("Tabs.kt").substringAfter("fun tabs(").substringBefore("\n}\n")
        assertEquals(listOf("Home", "Library", "Search", "Music", "Settings"), Regex("""\b[Tt]ab\("(\w+)"""").findAll(tabs).map { it.groupValues[1] }.toList())
        holds("Tabs.kt", "else listOfNotNull(home, library, music, search, settings)")
        for (bar in listOf("PhoneTabBar(tabs", "QuestTabBar(state, tabs", "TvMenu(state, tabs")) holds("Shell.kt", bar)
    }

    /** regression: voice search was never offered: since Android 11 an app has to say which others it looks for. */
    @Test fun `regression - the app may look for what hears speech`() = assertTrue(Sources.file("main/AndroidManifest.xml").readText().contains("android.speech.action.RECOGNIZE_SPEECH"))

    /** regression: at night the page grew darker, but the phone's tabs and every menu over the page stayed as bright as by day. */
    @Test fun `regression - the night dims the whole window, and never a film`() {
        val app = Sources.main("App.kt")
        assertTrue(app.contains("if (Night.on && !state.top.fillsTheScreen) Box(Modifier.fillMaxSize().background(Palette.atNight))"))
        for (over in listOf("Shell(state)", "TvActions(state)", "QuickToggles(state)", "Notice.Host()", "ExitDialog(", "PinPad(", "Asking(it)"))
            assertTrue("$over is drawn after the night's shade", app.indexOf(over) < app.indexOf("Palette.atNight"))
        assertFalse(Sources.main("Shell.kt").contains("Night"))
    }

    /** regression: Android 9 has no lock screen to show through its fingerprint prompt, and opening the room closed the app. */
    @Test fun `regression - Android 9 opens the private room by its own lock screen`() {
        holds("Room.kt", "Build.VERSION.SDK_INT == 29 -> prompt(", "@RequiresApi(29)", "createConfirmDeviceCredentialIntent(")
    }

    /**
     * regression: taking back "Mark as Watched" on a show told the Mac to unmark the whole of it, and it forgot every episode,
     * those seen long before too. A season, and "up to here", could not be taken back at all.
     */
    @Test fun `regression - taking a mark back touches only what it had changed`() {
        holds("Acts.kt", "items.flatMap { partsOf(it) }.filter { it.played != watched }", "undo = changed?.let { were -> { act { were.forEach { ledger.putBack(server, it) }")
        val marking = Sources.kotlin("main").filter { Regex("""\.setPlayed\(""") in it.readText() }.map { it.name }.toSet()
        assertEquals("nothing marks but through it", setOf("Acts.kt", "WatchLedger.kt", "Reporter.kt", "Listening.kt"), marking)
    }

    /** regression: marked, starred or taken off a list from its own menu, a card in a library stayed as it was until the page was opened again. */
    @Test fun `regression - whatever is on the screen is asked for again once something in it was changed`() {
        holds("App.kt", "LocalChanges provides state.changes")
        holds("ui/Answer.kt", "WhileSeen(answer, answer.asks, LocalChanges.current, *whenever)")
        holds("ui/Pages.kt", "WhileSeen(pages, pages.asks, LocalChanges.current)")
        holds("ui/Cards.kt", "ledger?.apply(item) ?: item", "WatchedMark(now,")
    }

    /** regression: at a film's end the posters under the question lay over its Done, out of the remote's reach, with the bar and its times showing through. */
    @Test fun `regression - a film's end is one question with a row under it`() {
        holds("player/Offers.kt", ".entered(first).focusGroup()", "takeUnless { Theater.enabled }", "data object Ended : Question",
            "data class Resume(val at: Double) : Question", "data class StillWatching(val next: Item) : Question")
        holds("player/Transport.kt", "(visible || scrubbing != null) && !film.questioned")
        holds("player/Controls.kt", "film.over != Over.Episodes && !film.questioned")
        val alert = Sources.main("ui/Alert.kt")
        assertTrue("the remote goes between the card and the row", Sources.body(alert, "AlertOver").contains(".holdsRemote()"))
        assertFalse(Sources.body(alert, "TvAlertCard").contains("holdsRemote"))
    }

    /** regression: the last picture had shrunk into its corner for the credits, and stayed there behind the question. */
    @Test fun `regression - Still watching stands on black`() =
        assertTrue(Sources.main("player/Offers.kt").substringAfter("is Over.StillWatching ->").substringBefore("Over.Ended ->").contains("dim = 1f"))

    /** regression: the menu opened before Home had come in lost the remote to Home's Play button, and stood there open without it. */
    @Test fun `regression - a page that comes in late leaves the remote to the menu open over it`() {
        holds("ui/Place.kt", "enter = { if (OnPage.covered) FocusRequester.Cancel", ".yieldsTheRemote().focusGroup()")
        val shell = Sources.main("Shell.kt")
        assertTrue(shell.contains("val covered = state.quickToggles || state.tvMenuOpen"))
    }

    /** regression: the TV's library page holds Favourites, Collections and Playlists, which kept their titles under one name: Collections showed the favourites. */
    @Test fun `regression - what a page keeps for one of its lists is not another's`() {
        holds("ui/Browse.kt", "kept(\"\$title \$asked ")
        listOf("tv/TvLibrary.kt", "tv/TvLibraryGrid.kt", "tv/TvFolders.kt", "ui/LibraryShelf.kt").forEach { path ->
            val names = Regex("(?:kept|answer)\\(\"([^\"]*)\"").findAll(Sources.main(path)).map { it.groupValues[1] }.toList()
            assertTrue("$path keeps nothing by name", names.isNotEmpty())
            assertEquals("$path: named without the library it is of", emptyList<String>(), names.filter { "$" !in it && it != "at" })
        }
    }

    /** regression: a black strip stood at the edge of the screensaver's picture at the start of each pass. */
    @Test fun `regression - the screensaver's picture is never moved further than it is enlarged`() =
        holds("ui/Screensaver.kt", "drift(1f + 2 * ACROSS, 1.15f,", "drift(-ACROSS, ACROSS,")

    /** regression: "Downloaded" opened a page called "Downloads", and the same disk was "10 GB" in Settings and "10.4 GB" there. */
    @Test fun `regression - a page has the name of the row that opens it, and sizes are said one way`() {
        holds("ui/PhoneLibrary.kt", "KeptList(\"Downloaded\"")
        holds("downloads/PhoneDownloads.kt", "IosLargeTitle(\"Downloaded\")", "IosCollapsedTitle(list, \"Downloaded\")")
        holds("downloads/DownloadsScreen.kt", "Text(\"Downloaded\", ")
        val said = Sources.kotlin("main").filter { "GB\".format" in it.readText() || "GB free" in it.readText() }.map { it.name }
        assertEquals("a size written by hand; use sizeInWords", listOf("Words.kt"), said)
    }

    /** regression: refusing the music hid the videos too, and once Android stopped asking, "Allow Access" did nothing. */
    @Test fun `regression - the device's own videos and music are asked for one by one, and a no from nobody leads to the settings`() {
        holds("local/LocalLibrary.kt", "leaveFor(MediaLibrary.VIDEOS)", "leaveFor(MediaLibrary.MUSIC)", "if (!leave.given) line { AskFirst(music, leave, ")
        holds("local/AskFirst.kt", "if (leave.refused) IosButton(\"Open Settings\"", "WhileSeen { given = now() }")
        assertTrue("no longer asked", answeredAlone(given = false, before = false, after = false))
        assertFalse("a first no", answeredAlone(given = false, before = false, after = true))
        assertFalse("a second no, just given", answeredAlone(given = false, before = true, after = false))
        assertFalse("a yes", answeredAlone(given = true, before = false, after = false))
    }

    /** regression: one key pressed over the phone's own video, and a pale film lay on the picture until it was closed. */
    @Test fun `regression - nothing is laid over a video whose view has the keys`() {
        val views = Sources.kotlin("main").filter { "PlayerView(context)" in it.readText() }
        assertTrue("where the player's own view is used", views.isNotEmpty())
        views.forEach { assertTrue(it.name, "defaultFocusHighlightEnabled = false" in it.readText()) }
    }
}
