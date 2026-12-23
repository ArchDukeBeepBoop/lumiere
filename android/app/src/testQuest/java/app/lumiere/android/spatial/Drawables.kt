package app.lumiere.android.spatial

import app.lumiere.android.R
import app.lumiere.android.Sources
import java.io.File

/** A picture the Quest app carries (res/drawable-nodpi), by its resource id. */
internal fun drawableFile(id: Int): File {
    val name = R.drawable::class.java.fields.first { it.getInt(null) == id }.name
    return Sources.file("quest/res/drawable-nodpi/$name.jpg")
}
