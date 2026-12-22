package app.lumiere.android.spatial

import app.lumiere.android.R
import java.io.File

/** A picture the Quest app carries (res/drawable-nodpi), by its resource id, whether the tests run from the module or the project. */
internal fun drawableFile(id: Int): File {
    val name = R.drawable::class.java.fields.first { it.getInt(null) == id }.name
    return listOf("src/quest/res/drawable-nodpi", "app/src/quest/res/drawable-nodpi").map { File(it, "$name.jpg") }.first { it.exists() }
}
