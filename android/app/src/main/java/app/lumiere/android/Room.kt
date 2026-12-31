package app.lumiere.android

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * The private room's door: the device's own lock, by finger, face or its PIN. It keeps the libraries off a screen that other
 * people can see. It is not encryption, and Settings says so.
 */
object Room {
    const val CONFIRM_REQUEST = 7401
    private var pending: ((Boolean) -> Unit)? = null

    private fun keyguard(context: Context) = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

    /** Whether the device has a lock to ask for. A projector has none. */
    fun hasLock(context: Context): Boolean = keyguard(context).isDeviceSecure

    fun unlock(activity: Activity, onResult: (Boolean) -> Unit) {
        val keyguard = keyguard(activity)
        if (!keyguard.isDeviceSecure) return onResult(true)
        when {
            Build.VERSION.SDK_INT >= 30 -> prompt(activity, onResult) {
                setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            }
            Build.VERSION.SDK_INT == 29 -> prompt(activity, onResult) {
                @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
            }
            else -> {
                @Suppress("DEPRECATION")
                val intent = keyguard.createConfirmDeviceCredentialIntent("Private room", null)
                    ?: return onResult(true)
                pending = onResult
                @Suppress("DEPRECATION") activity.startActivityForResult(intent, CONFIRM_REQUEST)
            }
        }
    }

    /** From the activity's onActivityResult, where Android is older than 10. */
    fun confirmed(ok: Boolean) {
        pending?.invoke(ok)
        pending = null
    }

    @RequiresApi(29)
    private fun prompt(activity: Activity, onResult: (Boolean) -> Unit, allow: BiometricPrompt.Builder.() -> Unit) {
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle("Private room")
            .setSubtitle("Unlock to show your private libraries")
            .apply(allow)
            .build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(code: Int, message: CharSequence) = onResult(false)
            })
    }
}

/** What the room's door asks with on this device. */
@Composable
fun roomDoor(p: Prefs): String {
    val context = LocalContext.current
    return doorInWords(remember { Room.hasLock(context) }, p.devicePin.isNotEmpty())
}

/** With neither, the room opens to anybody whatever the switch says, so the line beside the switch does say it. */
internal fun doorInWords(hasLock: Boolean, hasPin: Boolean): String = when {
    hasLock -> "With this device's own lock."
    hasPin -> "With the PIN you set for this device."
    else -> "This device has no lock and no PIN is set, so it opens without asking."
}

/** Into the private room, past the device's lock or the app's own PIN, or out of it. [then]: once in. */
fun AppState.toggleRoom(activity: Activity, then: () -> Unit = {}) {
    fun open() { openRoom(); then() }
    when {
        roomOpen -> closeRoom()
        !settings.roomRequiresUnlock -> open()
        settings.devicePin.isNotEmpty() && !Room.hasLock(activity) -> guarded { open() }
        else -> Room.unlock(activity) { ok -> if (ok) open() }
    }
}
