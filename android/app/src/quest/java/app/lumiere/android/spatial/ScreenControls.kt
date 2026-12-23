package app.lumiere.android.spatial

/**
 * The bar's Seat and Size for the screen now up. A 180° or 360° film has neither. A screen on your wall has a TV's
 * sizes and no seat. A place with a screen of its own fixes both, but for the cinema's rows.
 */
internal fun screenControls(place: ScreenPlace, sphere: Boolean, remake: () -> Unit): FilmBar.Screen? {
    if (sphere) return null
    val drawn = place.where.drawn != null
    val tv = place.mountHere != null
    return FilmBar.Screen(
        seats = place.where.rows?.map { it.label } ?: TheaterGeometry.SEAT_NAMES.takeIf { !drawn && !tv }, seat = place.seat,
        sizes = (if (tv) TvMode.NAMES else ScreenPlace.SIZE_NAMES).takeIf { !drawn }, size = if (tv) place.tvSize else place.size,
        setSeat = { place.seat = it; remake() }, setSize = { if (tv) place.tvSize = it else place.size = it; remake() },
        recline = place.recline, setRecline = { place.recline = it; remake() },
    )
}
