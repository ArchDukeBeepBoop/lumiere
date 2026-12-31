package app.lumiere.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One answer to a question. */
class AlertButton(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** Something to be sure of before it is done. [isLoss]: it takes something away, so its button is red. [no]: turned down, by Back too. */
class Question(val title: String, val detail: String?, val button: String, val isLoss: Boolean = true, val no: () -> Unit = {}, val yes: () -> Unit)

/** Asks it over whatever is on screen. */
@Composable
fun Asking(question: Question, done: () -> Unit) {
    val no = { done(); question.no() }
    BackHandler(onBack = no)
    AlertOver(question.title, question.detail, listOf(AlertButton(question.button, question.isLoss) { done(); question.yes() }, AlertButton("Cancel", onClick = no)))
}

/** An alert over the whole screen. The last answer is the safe one, where the remote starts. [below]: more to choose from, under the card. */
@Composable
fun AlertOver(title: String, detail: String?, answers: List<AlertButton>, dim: Float = 0.5f, below: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxSize().takesTaps().background(Color.Black.copy(alpha = dim)).holdsRemote()) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (LocalFormFactor.current.isTv) TvAlertCard(title, detail, answers) else PhoneAlertCard(title, detail, answers)
        }
        below?.invoke()
    }
}

@Composable
private fun PhoneAlertCard(title: String, detail: String?, answers: List<AlertButton>) {
    Column(Modifier.padding(24.dp).widthIn(max = 420.dp).frosted(22).padding(22.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text(title, style = IosType.headline, color = Palette.textPrimary, textAlign = TextAlign.Center)
        detail?.let { Text(it, style = IosType.body, color = Palette.textSecondary, textAlign = TextAlign.Center) }
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
            answers.forEachIndexed { i, answer ->
                LButton(answer.onClick, primary = i == answers.lastIndex) { Text(answer.label, color = if (answer.destructive) Palette.danger else Color.Unspecified) }
            }
        }
    }
}

/** For a remote: the answers one under another, the last with the remote on it. What it stands in keeps the remote from the page behind. */
@Composable
fun TvAlertCard(title: String, message: String?, buttons: List<AlertButton>) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    Column(Modifier.width(460.dp).frosted(22).padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.textSecondary, textAlign = TextAlign.Center) }
        Box(Modifier.padding(top = 8.dp))
        buttons.forEachIndexed { i, b ->
            TvPill(b.onClick, Modifier.fillMaxWidth().then(if (i == buttons.lastIndex) Modifier.focusRequester(first) else Modifier),
                selected = true, tint = if (b.destructive) Palette.danger else Palette.textPrimary, shape = RoundedCornerShape(14.dp)) {
                Text(b.label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
    }
}
