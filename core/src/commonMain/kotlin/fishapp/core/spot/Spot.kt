package fishapp.core.spot

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class SpotKind { HARBOR, ROCK, ESTUARY, SHORE }

/** Whether fishing is allowed, as published by the authority. "No ban found" is UNKNOWN, never an OK. */
@Serializable
enum class AccessStatus {
    /** Inside a fishing harbour, but only in the section the authority marked. */
    DESIGNATED,
    /** On the Ocean Conservation Administration's list of open spots. */
    LISTED,
    /** Harbour with no designated section: the Fishing Port Act forbids fishing there. */
    NOT_DESIGNATED,
    PROHIBITED,
    UNKNOWN;

    val blocked get() = this == NOT_DESIGNATED || this == PROHIBITED
}

/** An official source, with the day someone last read it. Dates are ISO yyyy-MM-dd. */
@Serializable
data class RuleSource(val title: String, val url: String, val checkedOn: String)

@Serializable
enum class ZoneRule {
    /** Northeast coast: closed in a typhoon warning or at force 8 with 6 m waves; vest and grip shoes in Jan-Mar, Nov-Dec. */
    NORTHEAST,
    /** North coast: same closure, life vest at all times near the edge. */
    NORTH,
}

@Serializable
data class DangerZone(val name: String, val rule: ZoneRule, val source: String)

@Serializable
data class Access(val status: AccessStatus, val note: String, val source: String? = null)

@Serializable
data class Spot(
    val id: String,
    val name: String,
    val district: String,
    val area: String,
    val kind: SpotKind,
    /** Approximate (about 1 km): good enough to pick a forecast cell, not for navigation. */
    val lat: Double,
    val lon: Double,
    val access: Access,
    val terrain: String,
    val dangerZone: DangerZone? = null,
    /** Metres, only when a real source was looked up. Null is shown as "no data". */
    val depthM: Double? = null,
    val depthSource: String? = null,
)

/** Regional season entry. [months] is empty when no source gives a season. */
@Serializable
data class SeasonalSpecies(
    val commonName: String,
    val scientificName: String,
    val kinds: List<SpotKind>,
    val months: List<Int> = emptyList(),
    val methods: List<FishingMethod>,
    val note: String = "",
    val source: String,
)

@Serializable
data class SpotCatalog(
    val version: String,
    val sources: Map<String, RuleSource>,
    val spots: List<Spot>,
    val species: List<SeasonalSpecies>,
) {
    /** Human-readable problems; empty means the file can be used. */
    fun problems(): List<String> = buildList {
        spots.groupBy { it.id }.filter { it.value.size > 1 }.keys.forEach { add("duplicate spot id $it") }
        for (s in spots) {
            if (!validPosition(s.lat, s.lon)) add("${s.id}: position outside Taiwan")
            val refs = listOfNotNull(s.access.source, s.dangerZone?.source)
            refs.filter { it !in sources }.forEach { add("${s.id}: unknown source $it") }
            if (s.access.status != AccessStatus.UNKNOWN && s.access.source == null) add("${s.id}: access status needs a source")
            if (s.depthM != null && s.depthSource == null) add("${s.id}: depth needs a source")
        }
        for (f in species) {
            if (f.source !in sources) add("${f.scientificName}: unknown source ${f.source}")
            if (f.months.any { it !in 1..12 }) add("${f.scientificName}: bad month")
        }
        sources.forEach { (k, v) -> if (LocalTime.parseDate(v.checkedOn) == null) add("source $k: bad date ${v.checkedOn}") }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): SpotCatalog = json.decodeFromString<SpotCatalog>(text).also {
            val p = it.problems()
            require(p.isEmpty()) { "bad spot catalog: " + p.joinToString("; ") }
        }

        fun validPosition(lat: Double, lon: Double) = lat in 21.5..26.5 && lon in 118.0..123.0
    }
}

/** What the user changed: hidden built-in spots, favourites and their own spots. Kept on the phone. */
@Serializable
data class UserSpots(
    val favourites: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val custom: List<Spot> = emptyList(),
) {
    /** Favourites first, then the user's own spots, then the catalog order. */
    fun visible(catalog: SpotCatalog): List<Spot> =
        (custom + catalog.spots).filter { it.id !in hidden }.sortedBy { if (it.id in favourites) 0 else 1 }

    fun toggleFavourite(id: String) = copy(favourites = if (id in favourites) favourites - id else favourites + id)

    /** Built-in spots are hidden (and can come back); the user's own spots are deleted. */
    fun remove(id: String) =
        if (custom.any { it.id == id }) copy(custom = custom.filter { it.id != id }, favourites = favourites - id)
        else copy(hidden = hidden + id, favourites = favourites - id)

    /** Returns null when the name is blank or the position is not in Taiwan. */
    fun add(name: String, lat: Double, lon: Double, kind: SpotKind): UserSpots? {
        if (name.isBlank() || !SpotCatalog.validPosition(lat, lon)) return null
        val n = (custom.mapNotNull { it.id.removePrefix("user-").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val spot = Spot(
            id = "user-$n", name = name.trim(), district = "", area = "我的釣點", kind = kind, lat = lat, lon = lon,
            access = Access(AccessStatus.UNKNOWN, "自己加的釣點，沒有查過能不能釣。"), terrain = "",
        )
        return copy(custom = custom + spot)
    }
}
