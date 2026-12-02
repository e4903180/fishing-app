package fishapp.core.api

import fishapp.core.species.Candidate
import kotlinx.serialization.Serializable

/**
 * Response of the recognition backend's `POST /analyze` (ADR-001).
 * Shared by the app, the desktop bench tool and the backend's JSON schema test,
 * so the three cannot drift apart.
 */
@Serializable
data class AnalyzeResponse(
    /** Ranked candidates per recogniser, e.g. "bioclip", "fishial", "claude". Raw, before fusion. */
    val rankings: Map<String, List<Candidate>> = emptyMap(),
    /** Snout and tail tips in pixels, if the fish was found. */
    val fishEndpoints: Endpoints? = null,
    /** Reference object found in the photo, if any. */
    val reference: DetectedReference? = null,
    /** Free text from Claude explaining the decision. Stored, never parsed. */
    val explanation: String? = null,
    /** Traditional Chinese (Taiwan) names for the scientific names above, where known. */
    val commonNames: Map<String, String> = emptyMap(),
    /** Backend version and model versions, copied into every bench result line. */
    val versions: Map<String, String> = emptyMap(),
)

@Serializable
data class Endpoints(val snoutX: Double, val snoutY: Double, val tailX: Double, val tailY: Double)

@Serializable
data class DetectedReference(
    /** "aruco" or "ruler". */
    val kind: String,
    /** aruco: 4 corners x0,y0..x3,y3. ruler: two points x0,y0,x1,y1. */
    val points: List<Double>,
    /** aruco: side length. ruler: distance between the two points. */
    val mm: Double,
)
