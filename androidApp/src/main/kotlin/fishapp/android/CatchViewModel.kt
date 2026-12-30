package fishapp.android

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fishapp.core.CatchAnalyzer
import fishapp.core.CatchResult
import fishapp.core.api.BackendClient
import fishapp.core.api.BackendException
import fishapp.core.api.BackendUrl
import fishapp.core.weight.LengthWeightTable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

private const val TAG = "CatchViewModel"

sealed interface UiState {
    data object Idle : UiState
    data object Analyzing : UiState
    data class Done(val result: CatchResult, val commonNames: Map<String, String>, val explanation: String?) : UiState
    data class Failed(val message: String, val canRetry: Boolean = false) : UiState
}

/** Holds the running analysis and its result, so rotating the phone does not throw them away. */
class CatchViewModel(app: Application) : AndroidViewModel(app) {
    private val analyzer = CatchAnalyzer(regionalSpecies = null, lengthWeight = loadLengthWeight(app))
    private val backend = BackendClient()
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var job: Job? = null
    private var lastPhoto: Uri? = null

    var backendUrl by mutableStateOf(prefs.getString("backend", "http://192.168.1.10:8000")!!)
    var preview by mutableStateOf<ImageBitmap?>(null)
        private set
    var state by mutableStateOf<UiState>(UiState.Idle)
        private set

    fun analyze(uri: Uri) {
        job?.cancel() // a newer photo replaces the one being analyzed
        if (uri != lastPhoto) preview = null
        lastPhoto = uri
        state = UiState.Analyzing
        val url = backendUrl
        job = viewModelScope.launch {
            state = try {
                val photo = withContext(Dispatchers.IO) { loadPhoto(getApplication<Application>().contentResolver, uri) }
                preview = photo.preview
                val response = withContext(Dispatchers.IO) { backend.analyze(url, photo.bytes, photo.mimeType) }
                UiState.Done(analyzer.analyze(response), response.commonNames, response.explanation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PhotoException) {
                Log.w(TAG, "photo", e)
                UiState.Failed(e.message)
            } catch (e: BackendException) {
                Log.w(TAG, "backend", e)
                UiState.Failed(e.message, canRetry = true)
            } catch (e: Exception) {
                Log.e(TAG, "analysis", e)
                UiState.Failed("辨識失敗，請再試一次。", canRetry = true)
            }
        }
        // Remember the address in its cleaned-up form, and only if it can be one.
        BackendUrl.normalize(url)?.let { prefs.edit().putString("backend", it).apply() }
    }

    fun retry() {
        lastPhoto?.let(::analyze)
    }

    fun choose(species: String) {
        val done = state as? UiState.Done ?: return
        state = done.copy(result = analyzer.choose(done.result, species))
    }

    fun fail(message: String) {
        job?.cancel()
        state = UiState.Failed(message)
    }
}

/** FishBase coefficients ship as an optional asset (non-commercial licence); missing = no weight. */
private fun loadLengthWeight(context: Context): LengthWeightTable = try {
    LengthWeightTable.parseCsv(context.assets.open("length-weight.csv").bufferedReader().use { it.readText() })
} catch (e: FileNotFoundException) {
    LengthWeightTable(emptyMap())
} catch (e: Exception) {
    Log.e(TAG, "length-weight.csv is not usable; weights are off", e)
    LengthWeightTable(emptyMap())
}
