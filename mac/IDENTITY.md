# Lumiere — identity plan

**The projectionist's look, the curator's voice.** Lumiere looks like the room
where films are shown, and speaks like the person who chose them. This plan says
exactly what changes, token by token and surface by surface, and in what order.
Nothing here is built yet. It replaces the "Apple TV + Squarespace" direction
in `DESIGN_REVIEW.md`, whose diagnosis still stands: the app has no point of view.

---

## 1. The idea in three sentences

- **The look is the cinema.** A dark room, one warm light thrown at the screen, a
  printed programme in your hand. The artwork is the screen and everything else
  is the room around it, quiet and dark.
- **The voice is the curator.** One person who knows your library and tells you
  something true about it in a short sentence. Never a slogan, never a
  recommendation engine. If nothing is true today, it says nothing.
- **One signature moment.** Opening a title dims the house lights. It is the only
  new motion in the app.

What it is *not*: film grain, sprocket holes, reels, tickets, popcorn or any
kitsch. The cinema is in the light, the type and the rhythm, never in props.

---

## 2. Colour

The default look ("Standard") changes. Paper, Black, Liquid Glass and the room
keep their own maps and are retuned only where noted.

### The room (dark)

The current dark is navy (`0x13162A`). Navy is a screen; a cinema is warm black.

| Token | Now | New | Why |
|---|---|---|---|
| `canvas` | `13162A` | `121110` | the room: warm black, not blue |
| `chrome` | `191C33` | `181715` | sidebar, one step up |
| `surface` | `21253F` | `211F1C` | panels |
| `surfaceRaised` | `2D3150` | `2C2925` | raised panels, menus |
| `border` | `343957` | `3A3631` | |
| `borderStrong` | `484D6E` | `4F4A43` | |
| `textPrimary` | `F3F4FA` | `F4F1EC` | the screen's white, slightly warm |
| `textSecondary` | `ADB0C6` | `B4ADA3` | |
| `textMuted` | `8A8EA8` | `8C857B` | |
| `textDisabled` | `585C78` | `5A554E` | |

### The programme (light)

Light mode is the printed programme you hold, not a cream page: white paper,
black ink.

| Token | Now | New |
|---|---|---|
| `canvas` | `FFFFFF` | `FFFFFF` (unchanged) |
| `chrome` | `F2F2F4` | `F4F3F1` |
| `surface` | `F5F5F7` | `F6F5F3` |
| `textPrimary` | `1D1D1F` | `1A1917` |
| `textSecondary` | `5C5C63` | `5E5A54` |
| `textMuted` | `86868C` | `716C65` |

### The lamp (accent)

One warm accent, the colour of a projector lamp. It replaces indigo as the
**default** accent. Indigo stays as a choice in Settings › Look › Accent
("Indigo") for anyone who prefers it.

| Token | Light | Dark |
|---|---|---|
| `accent` (Lamp) | `A65A12` | `F0B25C` |
| `accentMuted` | `F6E3CC` | `3D2D19` |
| `onAccent` | `FFFFFF` | `121110` |

Rules for the lamp:
- It is spent only on what is *lit*: the selected sidebar row, the play button's
  ring, the curator's notes (§4), progress bars and focus rings. Never a fill
  behind text blocks, never a gradient.
- Two lamps on one screen is the limit. If a third wants it, one of them is
  wrong.
- `unwatched` (orange `F08A2E`) is too close to the lamp. It moves to the
  screen's white with a lamp outline (`textPrimary` count on `accentMuted`), so
  "new" still reads without a second orange.
- Contrast: `A65A12` on white is 5.1:1 and `F0B25C` on `121110` is 10.1:1, both
  AA for body text. Today's light `textMuted` (`86868C`, 3.6:1 on white) fails
  AA, which is why the new one is darker (`716C65`, 5.2:1 on white, 4.7:1 on panels). Checked by a test (§9).

### The other looks

- **Black** keeps true black, and its neutral greys go warm by the same amount
  (`111113` → `121110` for panels, etc.).
- **Paper** is unchanged: it is already the programme, in its own way.
- **The private room** keeps its own palette. Its own accent stays, not the lamp:
  the room is a different room.
- **Accent themes** (gold, blue, …) still win over the lamp, as they do now.

---

## 3. Type

System fonts only. No download, no bundled font, no new dependency. macOS 15
gives SF Pro in condensed and compressed widths, New York (serif), and SF Mono.

| Role | Face | Use |
|---|---|---|
| **Marquee** | SF Pro, `.compressed`, heavy, uppercase, tracking +1.5% | the title on the hero and the detail page, and nowhere else |
| **Programme** | SF Pro, `.condensed`, semibold, uppercase, tracking +8%, 11 pt | shelf eyebrows, metadata labels ("1984 · 2 H 11 M · R"), section labels in Settings |
| **Voice** | New York, regular italic | every curator sentence (§4), and only those |
| **Body** | SF Pro, as now | everything else: card titles, synopses, controls |
| **Timecode** | SF Mono, as now | the player, runtimes in lists |

Type scale (pt), on top of `Theme.TypeScale`:

| Token | Size | Notes |
|---|---|---|
| `marqueeHero` | 64 | hero title, two lines at most |
| `marqueeDetail` | 52 | replaces `detailTitle` (46 heavy) |
| `shelfHeader` | 22 | sentence case, SF Pro bold, as now |
| `programmeLabel` | 11 | the uppercase eyebrow |
| `voice` | 15 | curator sentences, 17 under the hero |

Rules:
- The marquee face is for the one title the page is about. A shelf of compressed
  uppercase card titles would be a shouting wall.
- A title too long for two lines of marquee steps down to `marqueeDetail`, then
  to sentence case. It never truncates mid-word.
- A title whose artwork already carries its logo shows the logo (the existing
  logo path), not the marquee.

---

## 4. The curator's voice

### How it speaks

- **True, specific, short.** One sentence, at most 70 characters, built only
  from your own data. Counts and names, not adjectives.
- **First-hand.** "You have seen every Satoshi Kon but *Millennium Actress*." —
  not "Recommended for you".
- **Quiet when it has nothing.** No filler sentence. Most shelves on most days
  have no note, and that is correct.
- **Never sells.** No exclamation marks, no "Don't miss", no "Trending", no
  emoji.
- **Never in the private room.** The room has no voice; its notes are off and
  cannot be switched on. The voice names titles, and nothing outside the room
  should know what is in it.

### Where it speaks

Every note is a `CuratorNote` built by a pure function in LumiereKit, from data
the app already has. A note that cannot be proven from the cache is not written.

| Surface | Example | Source |
|---|---|---|
| Under the hero (replaces the news line) | *Two new episodes of Frieren since Sunday.* | `newEpisodeIds`, dates |
| | *Rated 10, and you have never opened it.* | `SpotlightReason.bestUnseen` (exists) |
| | *You stopped 12 minutes before the end, in March.* | `SpotlightReason.nearlyDone` |
| Shelf notes, beside the header | *Four of these finish their season this week.* | Finish the Season, air dates |
| | *Mostly from 1990s Japan.* | when ≥60% of a shelf shares a decade and country |
| Detail page, under the marquee | *The third of five Ghibli films you own; you've seen two.* | franchise / collection |
| | *You watched this twice, last in 2024.* | play count, last played |
| Collection page | *Rumiko Takahashi: seven series, 512 episodes, 40 of them watched.* | the women creators rows (exists) |
| Empty and finished states | *Nothing left in Next Up. You are caught up on all 38 shows.* | counts |

A sentence is never generated by a model. Each kind is a template with a test,
so every sentence the app can say is listed in code and readable in one file.

### Copy in the rest of the app

The voice italic is reserved for notes, but the rules apply everywhere:
- Name things the way a person does: *Continue Watching*, not *Resume items*.
- Errors say what happened and what to do, in one line, no apology:
  *The server is not answering. Lumiere is showing what it has.*
- Captions in Settings say what the switch does and what its default is, never
  why the code works the way it does. Several captions now read like commit
  messages; they get a pass (§8, phase 4).

---

## 5. Layout: the programme

Home reads like a printed programme: tonight's feature, then what is showing,
with clear rhythm.

- **The hero is "Tonight".** A programme eyebrow (`TONIGHT`), the marquee title,
  one curator note, two buttons (Play in the lamp, More Info quiet). The
  backdrop's bottom scrim goes from the current grey to the room's own `canvas`,
  so the picture *becomes* the room instead of sitting on it.
- **Shelves get eyebrows.** Each shelf has a small programme label above its
  header that says what kind of row it is: `NOW SHOWING` (Continue Watching),
  `NEXT` (Up Next), `NEW ARRIVALS` (Recently Added / Latest), `BECAUSE`,
  `THE COLLECTION` (pinned collections), `RANKED` (Top 10). The header stays
  sentence case below it, with the shelf note (if any) on the same line,
  right-aligned, in voice italic.
- **Rhythm.** The wide/poster alternation shipped in 657956c stays and becomes
  part of the programme: no two wide rows touch, and Top 10 is always a poster
  row.
- **Spacing** unchanged (`shelfGap` 40, `shelfInset` 40). The programme reads
  through type, not more whitespace.
- **Detail page.** The marquee, a programme line of facts (year, runtime,
  rating, resolution and audio as small caps rather than coloured badges), the
  curator note, then the synopsis. The coloured video/audio/stream badges go
  quiet: one neutral style, so the lamp is not fighting three other colours.

---

## 6. Motion: house lights

Exactly one new motion. The current "nothing in either look animates" rule
holds for everything else.

**Opening a title** (detail page or Play):
1. The sidebar, toolbar and other shelves dim to 0% over `Motion.houseLights`
   (0.45 s, ease-in-out).
2. The backdrop holds at full brightness, so the room goes dark around the
   screen.
3. For Play, the picture then fades in from black (0.25 s) as the film starts.

**Closing** reverses it, faster (0.30 s): the house lights come up.

- Respects **Reduce Motion**: a 0.15 s crossfade instead.
- A Settings toggle (*Dim the room when a film starts*, on), per room.
- Cost: one opacity change on existing views, no offscreen render, no blur. Must
  measure 0 % idle CPU afterward, as the looks do now.

---

## 7. What stays exactly as it is

- The player chrome (always black, by rule), the menus, keyboard shortcuts.
- Paper, Black (except the warm greys), Liquid Glass, Frosted.
- Every Settings option and its default, except the new accent default.
- Classic and Hero layouts: both get the programme treatment through the same
  shared pieces, not two copies.

---

## 8. Phases

Each phase ships alone, through the gate and ship-all, with a screenshot in
light, dark and Black before it is called done.

1. **Tokens.** Room and programme palettes, the lamp, the type roles. Nothing
   else changes, so every screen is re-checked in one pass. Re-measure
   `measure-memory.sh browsing`.
2. **The voice.** `CuratorNote` in LumiereKit, its templates and tests; the hero
   note replaces the news line; shelf notes; never in the room.
3. **The programme.** Hero "Tonight", shelf eyebrows, the scrim into the room,
   detail page marquee and fact line, the quiet badges.
4. **Words.** One pass over every user-facing string: errors, empty states,
   Settings captions. Listed in one diff so it can be read as copy.
5. **House lights.** The one motion, its Reduce Motion path, its toggle,
   measured.

Phases 1 and 2 can be reviewed on screen in a day each; 3 is the largest.

---

## 9. Guards

- **Contrast test:** every text token against every surface it sits on, in
  Standard, Paper and Black, light and dark, at least 4.5:1.
- **Lamp budget:** a source scan fails if `Palette.accent` is used as a
  background fill outside the allowed list (selected row, play ring, focus).
- **Voice is pure:** `CuratorNote` has no I/O; each template has a test from a
  real data shape, including the one where it must say nothing.
- **Voice never names private titles:** a test that every note is nil while the
  room is open (joins `SessionGuardTests`).
- **Marquee is for one title:** a scan that `Theme.Font.marquee*` appears only
  in the hero and detail title views.
- **Theme is still law:** no hex outside `Theme*.swift`, as now.

---

## 10. Decisions (2026-12-19)

Chosen by the user after the mock-ups:

1. **The lamp is the default accent.** Indigo stays a choice in Settings › Look.
2. **Warm black replaces navy** as the default dark. Navy stays as a theme
   choice ("Navy"), as every preference is a setting.
3. **Shelf labels stay** (`NOW SHOWING`, `NEXT`, …), with the curator notes.

**Phase 5 as built (2026-12-20):** the sidebar dims to 18%, not 0% — a sidebar
you cannot see is a way back you cannot find — and pointing at it brings it up
at once. `HouseLights.dimLevel` is the one number to change. Measured after:
124 MB peak browsing (budget 180), no drift, idle CPU 0%.
