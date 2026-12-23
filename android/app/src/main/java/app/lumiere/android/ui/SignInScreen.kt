package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.api.Discovery
import app.lumiere.android.api.FoundServer
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.inWords
import app.lumiere.android.api.needsFirstAccount
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONException

/** Finding the Mac and signing in to it. It is looked for as the page opens, and its address can be typed too. */
@Composable
fun SignInScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null while they are looked for.
    var found by remember { mutableStateOf<List<FoundServer>?>(null) }
    var address by remember { mutableStateOf(state.lastServer.orEmpty()) }
    var user by remember { mutableStateOf(state.lastUser.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var needsAccount by remember { mutableStateOf(false) }
    val userField = remember { FocusRequester() }
    LaunchedEffect(address) {
        delay(500)
        needsAccount = address.isNotBlank() && tryTo { Server(normalise(address), state.deviceId).needsFirstAccount() }.getOrDefault(false)
    }
    LaunchedEffect(Unit) {
        found = Discovery.find(context).also { if (it.size == 1 && address.isBlank()) address = it.first().address }
    }

    // Never greyed out: it says what is missing instead, and goes there.
    fun signIn() {
        message = when {
            needsAccount -> "Make your account on the Mac first, then sign in with it here."
            address.isBlank() -> "Type the server's address first."
            user.isBlank() -> { runCatching { userField.requestFocus() }; "Type your user name first." }
            else -> null
        }
        if (message != null || busy) return
        busy = true
        scope.launch {
            val server = Server(normalise(address), state.deviceId)
            tryTo { server.signIn(user.trim(), password) }.onSuccess { state.signedIn(it, server) }.onFailure { message = whyNotSignedIn(it, server.baseUrl) }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Palette.canvas).safeDrawingPadding(), Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp)) {
            Text("Lumiere", style = MaterialTheme.typography.headlineLarge)
            Text(when {
                found == null -> "Looking for your server on this network…"
                found!!.isEmpty() -> "No server answered. Type its address below. The Mac shows it in Lumiere's Settings, under Server Schedule."
                else -> "Found on this network:"
            }, style = MaterialTheme.typography.bodyMedium)
            found.orEmpty().forEach { server ->
                LButton({ address = server.address }, Modifier.fillMaxWidth(), primary = false) {
                    Column {
                        Text(server.name)
                        Text(server.address, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            LField(address, { address = it }, label = "Server address", keys = KeyboardType.Uri)
            LField(user, { user = it }, Modifier.fillMaxWidth().focusRequester(userField), label = "User name")
            LField(password, { password = it }, label = "Password", keys = KeyboardType.Password, done = ::signIn)
            // The server lets only its own Mac make the first account: otherwise anyone on the Wi-Fi could claim it.
            if (needsAccount) Text("This server is new. Open Lumiere on the Mac that runs it and make your account there, then sign in here with it.",
                style = MaterialTheme.typography.bodyMedium)
            message?.let {
                Text(it, Modifier.background(Palette.surface, RoundedCornerShape(8.dp)).padding(12.dp), Palette.danger, style = MaterialTheme.typography.bodyMedium)
            }
            LButton(::signIn, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(if (busy) "Signing in…" else "Sign In") }
        }
    }
}

/** Why signing in to the server at [url] failed, and what to look at. */
internal fun whyNotSignedIn(e: Throwable, url: String): String = when (e) {
    is ServerError, is JSONException -> e.inWords()
    is IllegalArgumentException -> "That isn't an address. One looks like 192.168.60.5:8098."
    else -> "Couldn't reach $url. Check that \"Share on my home network\" is on in Lumiere's Settings on the Mac, and that this device is on the same Wi-Fi."
}

/** "192.168.60.5" as "http://192.168.60.5:8098": the scheme and the port are left off when it is typed. */
fun normalise(raw: String): String {
    var url = raw.trim().trimEnd('/')
    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
    if (!url.substringAfter("://").contains(":")) url += ":8098"
    return url
}
