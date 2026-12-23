package app.lumiere.android.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A phone asking to pair: the code it must send, large enough to read from the sofa. */
@Composable
internal fun PairingCode() {
    val code = RemoteHost.code ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.padding(36.dp).background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(18.dp)).padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text("Pair your phone", color = Color.White.copy(alpha = 0.75f))
            Text(code.toCharArray().joinToString("  "), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
            Text("Enter this code in Lumiere on your phone", color = Color.White.copy(alpha = 0.6f))
        }
    }
}
