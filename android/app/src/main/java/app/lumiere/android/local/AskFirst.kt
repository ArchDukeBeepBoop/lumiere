package app.lumiere.android.local

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.IosButton
import app.lumiere.android.ui.IosType
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.ON_DEVICE
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.WhileSeen

/** Whether Android lets Lumiere list one kind of file. [refused]: it no longer asks anyone, and says no by itself. */
internal class Leave(val given: Boolean, val refused: Boolean, val ask: () -> Unit)

/** After a first no Android would have it explained ([before] or [after] the question), so a no with neither came from nobody. */
internal fun answeredAlone(given: Boolean, before: Boolean, after: Boolean): Boolean = !given && !before && !after

@Composable
internal fun leaveFor(permission: String): Leave {
    val activity = checkNotNull(LocalActivity.current)
    fun now() = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var given by remember { mutableStateOf(now()) }
    var refused by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf(false) }
    // It may have been changed in Android's settings meanwhile.
    WhileSeen { given = now() }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        given = it
        refused = answeredAlone(it, before, activity.shouldShowRequestPermissionRationale(permission))
    }
    return Leave(given, refused) {
        before = activity.shouldShowRequestPermissionRationale(permission)
        question.launch(permission)
    }
}

/** In place of the videos or the [music] until they may be listed. */
@Composable
internal fun AskFirst(music: Boolean, leave: Leave, onChoose: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(if (music) Icons.Default.MusicNote else Icons.Default.Movie, null, tint = Palette.textMuted, modifier = Modifier.size(54.dp))
        Text(if (music) "Your Music" else "Your Videos", style = IosType.title, color = Palette.textPrimary)
        Text(if (leave.refused) "Android won't ask again. Allow it in Android's settings, under Permissions."
            else "Let Lumiere list the ${if (music) "music" else "videos"} ${ON_DEVICE.lowercase()}. Nothing is sent to the Mac.",
            style = IosType.body, color = Palette.textSecondary, textAlign = TextAlign.Center)
        if (leave.refused) IosButton("Open Settings", { openSettings(context) }, Modifier.fillMaxWidth())
        else IosButton("Allow Access", leave.ask, Modifier.fillMaxWidth())
        IosButton("Choose a File Instead", onChoose, Modifier.fillMaxWidth(), primary = false)
    }
}

private fun openSettings(context: Context) {
    val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(page) }.onFailure { Notice.failed("Allow it in Android's settings, under Apps, Lumiere, Permissions") }
}
