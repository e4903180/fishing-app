package fishapp.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import fishapp.core.LengthResult
import fishapp.core.measure.ScaleProblem
import fishapp.core.measure.ScaleSource
import fishapp.core.species.SpeciesDecision
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: CatchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        useLightSystemBars()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { CatchScreen(viewModel) }
            }
        }
    }
}

@Composable
private fun CatchScreen(vm: CatchViewModel) {
    val context = LocalContext.current
    // Saved: Android often stops this activity while the camera app is open, and the photo must not be lost.
    var pendingCapture by rememberSaveable { mutableStateOf<Uri?>(null) }
    var afterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }

    /** Runs [action] now, or after the user agrees to the photo upload. */
    fun withConsent(action: () -> Unit) {
        if (UploadConsent.isGiven(context)) action() else afterConsent = action
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::analyze) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) pendingCapture?.let(vm::analyze) }

    afterConsent?.let { action ->
        UploadConsentDialog(
            onAgree = { UploadConsent.give(context); afterConsent = null; action() },
            onDismiss = { afterConsent = null },
        )
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("漁獲辨識", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { context.startActivity(Intent(context, AboutActivity::class.java)) }) {
                Text(stringResource(R.string.about_title))
            }
        }
        OutlinedButton(onClick = { context.startActivity(Intent(context, SpotActivity::class.java)) }) { Text("北部釣點") }
        OutlinedTextField(
            value = vm.backendUrl,
            onValueChange = { vm.backendUrl = it },
            label = { Text("後端網址") },
            singleLine = true,
            // Autocorrect turned "http" into "https" on Android 8.
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                withConsent {
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val file = File(dir, "catch-${System.currentTimeMillis()}.jpg")
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".photos", file)
                    pendingCapture = uri
                    try {
                        take.launch(uri)
                    } catch (e: ActivityNotFoundException) {
                        vm.fail("這支手機沒有可以用的相機 App，請改從相簿選照片。")
                    }
                }
            }) { Text("拍照") }
            Button(onClick = {
                withConsent { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }) {
                Text("從相簿選")
            }
        }
        vm.preview?.let {
            Image(it, contentDescription = "漁獲照片", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp))
        }
        when (val s = vm.state) {
            UiState.Idle -> Text("拍一張漁獲照片。在魚旁邊放參考卡或量魚尺，才能估算體長和重量。")
            UiState.Analyzing -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("辨識中…")
            }
            is UiState.Failed -> {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                if (s.canRetry) OutlinedButton(onClick = vm::retry) { Text("用同一張照片再試一次") }
            }
            is UiState.Done -> ResultView(s, vm::choose)
        }
    }
}

@Composable
private fun ResultView(s: UiState.Done, onChoose: (String) -> Unit) {
    fun label(name: String) = s.commonNames[name]?.let { "$it（$name）" } ?: name
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val sp = s.result.species) {
            is SpeciesDecision.Confident -> Text("魚種：${label(sp.species)}", style = MaterialTheme.typography.titleMedium)
            is SpeciesDecision.Ambiguous -> {
                Text("不太確定是哪一種，請選一個：", style = MaterialTheme.typography.titleMedium)
                sp.options.forEach { OutlinedButton(onClick = { onChoose(it) }) { Text(label(it)) } }
            }
            SpeciesDecision.Unknown -> Text("認不出魚種。", style = MaterialTheme.typography.titleMedium)
        }
        Text(lengthText(s.result.length))
        val w = s.result.weightGrams
        when {
            w != null -> Text("估算重量：約 ${String.format(Locale.ROOT, "%.0f", w)} 公克")
            s.result.length is LengthResult.Measured && s.result.species is SpeciesDecision.Confident ->
                Text("還沒有這種魚的體長重量係數，無法估算重量。")
        }
        s.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun lengthText(length: LengthResult): String = when (length) {
    is LengthResult.Measured -> {
        val by = when (length.scale.source) {
            ScaleSource.ARUCO_CARD -> "參考卡"
            ScaleSource.RULER -> "量魚尺"
            ScaleSource.USER_ENTERED -> "手動輸入"
        }
        "體長：${String.format(Locale.ROOT, "%.1f", length.mm / 10)} 公分（依$by）"
    }
    is LengthResult.NeedsReference -> when (length.problem) {
        ScaleProblem.MARKER_TOO_SKEWED -> "參考卡拍得太斜，請從正上方重拍。"
        ScaleProblem.MARKER_TOO_SMALL, ScaleProblem.RULER_POINTS_TOO_CLOSE -> "參考物在照片裡太小，請靠近一點重拍。"
        null -> "照片裡找不到參考卡或量魚尺，無法估算體長。請在魚旁邊放參考物後重拍。"
    }
    LengthResult.FishNotFound -> "找不到完整的魚，請讓整條魚都入鏡。"
}
