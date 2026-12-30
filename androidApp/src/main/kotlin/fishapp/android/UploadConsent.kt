package fishapp.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * Photos leave the phone, so the user has to agree first (Google Play "prominent disclosure and consent",
 * docs/privacy-policy.md). Raise the number in KEY when the disclosure changes, so everyone is asked again.
 */
object UploadConsent {
    private const val KEY = "upload_consent_v1"

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun isGiven(context: Context): Boolean = prefs(context).getBoolean(KEY, false)
    fun give(context: Context) = prefs(context).edit().putBoolean(KEY, true).apply()
    fun withdraw(context: Context) = prefs(context).edit().remove(KEY).apply()
}

/** Only the agree button counts as consent; back or a tap outside means no. */
@Composable
fun UploadConsentDialog(onAgree: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.consent_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.consent_what))
                Text(stringResource(R.string.consent_who))
                Text(stringResource(R.string.consent_more))
            }
        },
        confirmButton = { TextButton(onClick = onAgree) { Text(stringResource(R.string.consent_agree)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.consent_decline)) } },
    )
}
