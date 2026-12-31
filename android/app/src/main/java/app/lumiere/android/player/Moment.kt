package app.lumiere.android.player

import app.lumiere.android.api.Item
import app.lumiere.android.api.Segment
import app.lumiere.android.api.WATCHED_AT

/** What one moment of a title has to offer. Pure, as [endingOf] is, so that both are tested. */
internal data class Moment(
    /** The intro, recap or credits it is in, as the server marked them. */
    val part: Segment? = null,
    /** Near enough the end to offer what follows. */
    val credits: Boolean = false,
    /** Far enough to count as watched. */
    val watched: Boolean = false,
) {
    companion object {
        private val PARTS = setOf("Intro", "Recap", "Outro")
        private const val CREDITS_SECONDS = 25.0

        fun at(position: Double, duration: Double, segments: List<Segment>): Moment {
            val part = segments.firstOrNull { it.type in PARTS && position >= it.startSeconds && position < it.endSeconds - 1 }
            if (duration <= 0) return Moment(part)
            // A clip shorter than the credits are taken to be would be in them from its first second.
            val credits = part?.type == "Outro" || duration - position < minOf(CREDITS_SECONDS, duration / 10)
            return Moment(part, credits, credits || position / duration > WATCHED_AT)
        }
    }
}

/** "Skip Intro", "Skip Recap", "Skip Credits". */
internal val Segment.skipLabel: String get() = "Skip " + if (type == "Outro") "Credits" else type

/** How long an offer waits before it is taken by itself. Null: until it is asked for. */
internal fun secondsFor(offer: Offer?, isTv: Boolean, playsNext: Boolean, skipsByItself: Boolean): Int? = when (offer) {
    is Offer.Next -> 10.takeIf { playsNext }
    is Offer.Skip -> 6.takeIf { isTv && skipsByItself && offer.part.type == "Intro" }
    Offer.Again, null -> null
}

/** [next], where a card may offer it over the picture. A home video has no credits to talk over, so one just ends unless Settings asks for the card. */
internal fun carded(next: Item?, isClip: Boolean, offersAfterClips: Boolean): Item? = next.takeIf { !isClip || offersAfterClips }

/** The subtitles that the captions button turns on: those last shown, or the fullest there are. */
internal fun captionsOf(labels: List<String>, last: String?): String? = labels.firstOrNull { it == last } ?: SubtitlePick.full(labels) { it }

/** What happens when a title ends by itself. */
internal sealed interface Ending {
    data object Leave : Ending
    /** A film on a TV: Watch Again, or Done. */
    data object Choose : Ending
    data class Play(val next: Item) : Ending
    /** Is anyone still there to see [next]? */
    data class Ask(val next: Item) : Ending
}

private const val LONG_RUN_MS = 3 * 3_600_000L

/** [inARow] episodes, over [runningMs], have played by themselves before this one. [askAfter] is the setting, 0 for never. */
internal fun endingOf(next: Item?, filmOnTv: Boolean, sleeping: Boolean, inARow: Int, askAfter: Int, runningMs: Long): Ending = when {
    sleeping -> Ending.Leave
    next == null -> if (filmOnTv) Ending.Choose else Ending.Leave
    askAfter > 0 && (inARow + 1 >= askAfter || runningMs > LONG_RUN_MS) -> Ending.Ask(next)
    else -> Ending.Play(next)
}

/** How often a lost stream is asked for again: four times without getting further, so that a file that keeps failing says so. */
internal class Retries {
    private var failedAt = -1.0
    private var tried = 0

    fun again(seconds: Double): Boolean {
        if (seconds > failedAt + 1) tried = 0
        failedAt = seconds
        return ++tried <= 4
    }
}
