package app.lumiere.android.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Version
import app.lumiere.android.act
import app.lumiere.android.api.SignIn
import app.lumiere.android.api.endSignIn
import app.lumiere.android.api.signIns
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Question
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.answer
import java.time.Duration
import java.time.Instant

/** Every device signed in to this account, each with a way to end it. This one's is the Sign Out below. */
@Composable
internal fun SignIns(state: AppState) {
    val list = answer("sign-ins") { state.server?.signIns().orEmpty() }
    list.problem?.let { Unanswered(it, again = list::again) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        list.value?.forEach { one ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(one.device.ifBlank { one.client }, style = MaterialTheme.typography.bodyLarge)
                    Text(lineOf(one, Instant.now()), style = MaterialTheme.typography.labelMedium)
                    if (one.updateWaits) Text(if (one.current) "An update is waiting, under This Device." else "An update is waiting. Open Software Update on it.",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (!one.current) LButton({ state.question = Question("Sign out ${one.device.ifBlank { "this device" }}?", "It will need your password to come back.", "Sign Out") {
                    state.act { state.server?.endSignIn(one.id); Notice.show("Signed out"); list.again() }
                } }, primary = false) { Text("Sign Out") }
            }
        }
    }
}

/** "Lumiere 1.7.0, built 29 December 2026, up to date, used 3 days ago". The server notes the day of a use, not the minute. */
internal fun lineOf(one: SignIn, now: Instant): String {
    if (one.current) return "This device, Lumiere ${Version.installed}"
    val runs = Version.said(one.version, one.built).ifEmpty { "Version not known" } + if (one.newest) ", up to date" else ""
    val days = one.lastSeen?.let { runCatching { Duration.between(Instant.parse(it), now).toDays() }.getOrNull() } ?: return runs
    return "$runs, used " + when { days < 1 -> "today"; days == 1L -> "yesterday"; else -> "$days days ago" }
}
