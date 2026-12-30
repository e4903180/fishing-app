package fishapp.bench

import fishapp.core.CatchAnalyzer
import fishapp.core.LengthResult
import fishapp.core.api.AnalyzeResponse
import fishapp.core.eval.Prediction
import fishapp.core.species.SpeciesDecision
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

/** First line of every results file. A run refuses to append to a file with a different config. */
@Serializable
data class RunConfig(val type: String = "config", val recognizer: String, val analysis: String, val speciesList: String, val lengthWeight: String)

/** One line per photo. Keeps the raw backend answer so scoring changes never need a re-run. */
@Serializable
data class ResultLine(val type: String = "result", val prediction: Prediction, val raw: AnalyzeResponse? = null)

class Runner(
    private val recognizer: Recognizer,
    private val analyzer: CatchAnalyzer,
    private val config: RunConfig,
    private val log: (String) -> Unit = ::println,
) {
    /** Processes photos not yet in [out], appending and flushing one line per photo. Returns how many were new. */
    fun run(photos: List<File>, out: File, limit: Int? = null): Int {
        val done = if (out.exists()) readExisting(out) else {
            out.parentFile?.mkdirs()
            out.writeText(json.encodeToString(RunConfig.serializer(), config) + "\n")
            emptySet()
        }
        val todo = photos.filter { it.name !in done }.let { if (limit != null) it.take(limit) else it }
        log("${done.size} already done, ${todo.size} to run")
        todo.forEachIndexed { i, photo ->
            val start = System.nanoTime()
            val line = try {
                val raw = recognizer.recognize(photo)
                val ms = (System.nanoTime() - start) / 1_000_000
                ResultLine(prediction = toPrediction(photo.name, raw, ms), raw = raw)
            } catch (e: Exception) {
                ResultLine(prediction = Prediction(photo.name, emptyList(), error = "${e::class.simpleName}: ${e.message}"))
            }
            out.appendText(json.encodeToString(ResultLine.serializer(), line) + "\n")
            log("[${i + 1}/${todo.size}] ${photo.name} ${line.prediction.error ?: line.prediction.rankedSpecies.firstOrNull() ?: "-"}")
        }
        return todo.size
    }

    /** Photos already answered. A half-written last line and failed photos are dropped so they run again. */
    private fun readExisting(out: File): Set<String> {
        val lines = out.readLines().filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "${out.path} is empty; delete it to start over" }
        val existing = json.decodeFromString(RunConfig.serializer(), lines.first())
        require(existing == config) {
            "${out.path} was made with a different config; use a new output file.\n  file: $existing\n  now:  $config"
        }
        val body = lines.drop(1)
        val parsed = body.mapIndexedNotNull { i, line ->
            try {
                line to json.decodeFromString(ResultLine.serializer(), line).prediction
            } catch (e: SerializationException) {
                if (i == body.lastIndex) null else throw e // only the last line can be cut off by a crash
            }
        }
        val keep = parsed.filter { it.second.error == null }
        if (keep.size < body.size) {
            val tmp = File(out.path + ".tmp")
            tmp.writeText((listOf(lines.first()) + keep.map { it.first }).joinToString("\n", postfix = "\n"))
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return keep.map { it.second.photo }.toSet()
    }

    private fun toPrediction(photo: String, raw: AnalyzeResponse, latencyMs: Long): Prediction {
        val r = analyzer.analyze(raw)
        return Prediction(
            photo = photo,
            rankedSpecies = r.candidates.map { it.scientificName },
            lengthMm = (r.length as? LengthResult.Measured)?.mm,
            weightG = r.weightGrams,
            latencyMs = latencyMs,
            confident = r.species is SpeciesDecision.Confident,
        )
    }
}

fun listPhotos(dir: File): List<File> =
    dir.listFiles().orEmpty().filter { it.isFile && it.extension.lowercase() in PHOTO_EXTENSIONS }.sortedBy { it.name }
