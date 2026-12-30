package fishapp.android

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val PRIVACY_URL = "https://github.com/e4903180/fishing-app/blob/main/docs/privacy-policy.md"
private const val SOURCE_URL = "https://github.com/e4903180/fishing-app"

/** Version, privacy policy, data sources and third-party licences. */
class AboutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        useLightSystemBars()
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val libraries = readLibraries(this)
        val licences = listOf("fishing-app-MIT.txt", "Apache-2.0.txt").map { name ->
            assets.open("licenses/$name").bufferedReader().use { it.readText() }
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { AboutScreen(version, libraries, licences) }
            }
        }
    }
}

/** The app only has a light theme, so keep dark status bar icons when the phone is in dark mode. */
fun ComponentActivity.useLightSystemBars() = enableEdgeToEdge(
    statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
    navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
)

/** One line per library, from the report the licensee Gradle plugin bundles at build time. */
private fun readLibraries(context: Context): List<String> {
    val report = context.assets.open("app/cash/licensee/artifacts.json").bufferedReader().use { it.readText() }
    return Json.parseToJsonElement(report).jsonArray.map { it.jsonObject }.map { a ->
        fun text(key: String) = a[key]?.jsonPrimitive?.content.orEmpty()
        val licence = a["spdxLicenses"]?.jsonArray.orEmpty()
            .joinToString { it.jsonObject["identifier"]?.jsonPrimitive?.content.orEmpty() }
        "${text("groupId")}:${text("artifactId")} ${text("version")}（$licence）"
    }
}

@Composable
private fun AboutScreen(version: String, libraries: List<String>, licences: List<String>) {
    val context = LocalContext.current
    var consent by remember { mutableStateOf(UploadConsent.isGiven(context)) }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        item {
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            Text("${stringResource(R.string.app_name)} $version")
        }
        section(R.string.about_privacy)
        item {
            Text(stringResource(R.string.consent_what))
            Text(stringResource(R.string.consent_who))
            TextButton(onClick = { open(PRIVACY_URL) }) { Text(stringResource(R.string.about_privacy_link)) }
            if (consent) {
                TextButton(onClick = { UploadConsent.withdraw(context); consent = false }) {
                    Text(stringResource(R.string.about_withdraw))
                }
            }
        }
        section(R.string.about_data)
        item { Text(stringResource(R.string.about_data_text)) }
        section(R.string.about_libraries)
        item { TextButton(onClick = { open(SOURCE_URL) }) { Text(stringResource(R.string.about_source_link)) } }
        items(libraries) { Text(it, style = MaterialTheme.typography.bodySmall) }
        items(licences) {
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun LazyListScope.section(title: Int) = item {
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
}
