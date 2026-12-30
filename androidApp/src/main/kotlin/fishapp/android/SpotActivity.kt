package fishapp.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fishapp.core.spot.AccessStatus
import fishapp.core.spot.DayReport
import fishapp.core.spot.LocalTime
import fishapp.core.spot.SeaLevel
import fishapp.core.spot.SeaText
import fishapp.core.spot.Spot
import fishapp.core.spot.SpotAnalyzer
import fishapp.core.spot.SpotCatalog
import fishapp.core.spot.SpotForecast
import fishapp.core.spot.SpotKind
import fishapp.core.spot.SpotReport
import fishapp.core.spot.TideKind
import fishapp.core.spot.TideSource
import fishapp.core.spot.UserSpots
import kotlinx.coroutines.delay

private const val CWA_WARNINGS = "https://www.cwa.gov.tw/V8/C/P/Warning/W37.html"
private const val CWA_HOME = "https://www.cwa.gov.tw/"

/** Fishing-spot analysis (ADR-011). Separate from the catch screen so the two can change independently. */
class SpotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = SpotStore(this)
        val catalog = store.catalog()
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { SpotApp(store, catalog, onExit = ::finish) }
            }
        }
    }
}

@Composable
private fun SpotApp(store: SpotStore, catalog: SpotCatalog, onExit: () -> Unit) {
    var user by remember { mutableStateOf(store.userSpots()) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept here, not in SpotList, so coming back from a spot keeps the filter and the scroll position.
    var area by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    fun update(u: UserSpots) { store.save(u); user = u }

    val open = openId?.let { id -> (user.custom + catalog.spots).firstOrNull { it.id == id } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (open == null) {
            SpotList(store, catalog, user, area, { area = it }, listState, ::update, onOpen = { openId = it.id }, onExit = onExit)
        } else {
            BackHandler { openId = null }
            SpotDetail(
                store, catalog, open, favourite = open.id in user.favourites,
                onFavourite = { update(user.toggleFavourite(open.id)) },
                onRemove = { openId = null; update(user.remove(open.id)) },
                onBack = { openId = null },
            )
        }
    }
}

@Composable
private fun SpotList(
    store: SpotStore, catalog: SpotCatalog, user: UserSpots,
    area: String?, onArea: (String?) -> Unit, listState: LazyListState,
    onChange: (UserSpots) -> Unit, onOpen: (Spot) -> Unit, onExit: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val visible = user.visible(catalog)
    val areas = visible.map { it.area }.distinct()
    // The chosen area can vanish when its last spot is removed.
    val filter = area?.takeIf { it in areas }

    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onExit) { Text("返回") }
        Text("北部釣點", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { adding = true }) { Text("新增") }
        TextButton(onClick = { settings = true }) { Text("設定") }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                areas.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { a ->
                            FilterChip(selected = filter == a, onClick = { onArea(if (filter == a) null else a) }, label = { Text(a) })
                        }
                    }
                }
            }
        }
        items(visible.filter { filter == null || it.area == filter }, key = { it.id }) { spot ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(spot) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text((if (spot.id in user.favourites) "★ " else "") + spot.name, style = MaterialTheme.typography.titleMedium)
                val (label, color) = accessLabel(spot.access.status)
                Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOf(spot.district, spot.terrain).filter { it.isNotBlank() }.joinToString("，"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            HorizontalDivider()
        }
    }
    if (adding) AddSpotDialog(user, onDone = { it?.let(onChange); adding = false })
    if (settings) SettingsDialog(store, user, onChange, onClose = { settings = false })
}

@Composable
private fun accessLabel(s: AccessStatus): Pair<String, Color> = when (s) {
    AccessStatus.DESIGNATED -> "公告區段可以釣" to MaterialTheme.colorScheme.primary
    AccessStatus.LISTED -> "開放釣點" to MaterialTheme.colorScheme.primary
    AccessStatus.NOT_DESIGNATED -> "漁港未開放垂釣" to MaterialTheme.colorScheme.error
    AccessStatus.PROHIBITED -> "禁止釣魚" to MaterialTheme.colorScheme.error
    AccessStatus.UNKNOWN -> "能不能釣要自己確認" to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun AddSpotDialog(user: UserSpots, onDone: (UserSpots?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var position by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(SpotKind.ROCK) }
    var failed by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("新增釣點") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名稱") }, singleLine = true)
                OutlinedTextField(position, { position = it }, label = { Text("緯度,經度") }, placeholder = { Text("25.128,121.923") }, singleLine = true)
                Text("在 Google 地圖長按那個位置，就能複製座標。", style = MaterialTheme.typography.bodySmall)
                listOf(SpotKind.ROCK to "磯釣", SpotKind.HARBOR to "漁港", SpotKind.ESTUARY to "河口", SpotKind.SHORE to "沙灘").chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (k, label) -> FilterChip(kind == k, { kind = k }, { Text(label) }) }
                    }
                }
                if (failed) Text("請填名稱，並確認座標在台灣，格式是「緯度,經度」。", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val p = position.split(',', '，').map { it.trim().toDoubleOrNull() }
                val lat = p.getOrNull(0)
                val lon = p.getOrNull(1)
                val added = if (p.size == 2 && lat != null && lon != null) user.add(name, lat, lon, kind) else null
                if (added == null) failed = true else onDone(added)
            }) { Text("加入") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("取消") } },
    )
}

@Composable
private fun SettingsDialog(store: SpotStore, user: UserSpots, onChange: (UserSpots) -> Unit, onClose: () -> Unit) {
    var key by remember { mutableStateOf(store.cwaKey) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("釣點設定") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(key, { key = it }, label = { Text("氣象署授權碼（選填）") }, singleLine = true)
                Text("填了之後，潮汐改用氣象署的潮汐表。授權碼只存在這支手機。", style = MaterialTheme.typography.bodySmall)
                if (user.hidden.isNotEmpty()) {
                    TextButton(onClick = { onChange(user.copy(hidden = emptySet())) }) { Text("恢復 ${user.hidden.size} 個隱藏的釣點") }
                }
                Text(
                    "資料來源：Open-Meteo（CC BY 4.0，限非商用），海象模型來自 Météo-France 等機構；潮汐表來自中央氣象署。" +
                        "App 只把釣點的座標傳給這些來源，不會傳你的位置。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = { store.cwaKey = key; onClose() }) { Text("儲存") } },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
private fun SpotDetail(
    store: SpotStore, catalog: SpotCatalog, spot: Spot, favourite: Boolean,
    onFavourite: () -> Unit, onRemove: () -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val analyzer = remember(catalog) { SpotAnalyzer(catalog) }
    var forecast by remember(spot) { mutableStateOf<SpotForecast?>(null) }
    var failure by remember(spot) { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember(spot) { mutableStateOf(true) }
    var attempt by remember(spot) { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }

    LaunchedEffect(spot, attempt) {
        loading = true
        if (forecast == null) forecast = store.cached(spot)
        val fresh = store.refresh(spot)
        // Keep the older complete forecast on screen when the new one is empty; its age is shown.
        if (fresh.hours.isNotEmpty() || forecast == null) { forecast = fresh; failure = emptyList() } else failure = fresh.problems
        now = System.currentTimeMillis() / 1000
        loading = false
    }
    // Re-judge every minute, so a screen left open turns "expired" by itself.
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() / 1000 } }

    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text("返回") }
        Text(spot.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onFavourite) { Text(if (favourite) "★ 常去" else "☆ 常去") }
    }
    val shown = forecast ?: SpotForecast(now, emptyList())
    val report = analyzer.analyze(spot, shown, now)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AccessSection(context, catalog, report)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) CircularProgressIndicator(Modifier.width(24.dp))
            Text(
                when {
                    loading && forecast == null -> "正在抓預報…"
                    forecast?.hours.isNullOrEmpty() -> "沒有拿到預報"
                    else -> "預報抓取時間 ${LocalTime.monthDay(LocalTime.epochDay(report.fetchedAt))} ${LocalTime.hhmm(report.fetchedAt)}"
                },
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { attempt++ }, enabled = !loading) { Text("更新") }
        }
        if (report.stale) Text("預報超過 6 小時了，不能用來判斷海況。請連上網路後按「更新」。", color = MaterialTheme.colorScheme.error)
        (report.problems + failure).distinct().forEach { Text(it, color = MaterialTheme.colorScheme.error) }

        if (!loading || forecast != null) report.days.forEachIndexed { i, d -> DaySection(d, listOf("今天", "明天", "後天").getOrElse(i) { "" }) }

        Section("出發前一定要看") {
            Text("這裡是 8 公里左右一格的外海模型預報，不知道每塊礁石的浪。最大的浪可能是預報浪高的 1.5 到 2 倍。以現場為準，看到浪打上釣位就離開。")
            Text("App 沒有檢查颱風警報和長浪警戒。")
            Row {
                TextButton(onClick = { openUrl(context, CWA_WARNINGS) }) { Text("看長浪訊息") }
                TextButton(onClick = { openUrl(context, CWA_HOME) }) { Text("看氣象署警報") }
            }
            report.gear.forEach { Text(it) }
        }
        Section("這個月常見的魚") {
            if (report.species.isEmpty()) Text("沒有資料")
            report.species.forEach { s ->
                Text("${s.commonName}：${s.methods.joinToString("、") { it.label }}" + if (s.months.isEmpty()) "（月份不明）" else "")
                if (s.note.isNotBlank()) Text(s.note, style = MaterialTheme.typography.bodySmall)
            }
            Text("這是北部整體的季節資料，不是這個釣點的漁獲紀錄。", style = MaterialTheme.typography.bodySmall)
        }
        Section("地形與水深") {
            Text(spot.terrain.ifBlank { "沒有地形資料" })
            Text(spot.depthM?.let { "水深約 ${SpotAnalyzer.fmt(it)} 公尺（${spot.depthSource}）" } ?: "還沒有水深資料")
            TextButton(onClick = { openMap(context, spot) }) { Text("在地圖找這個地方") }
        }
        TextButton(onClick = onRemove) { Text(if (spot.id.startsWith("user-")) "刪除這個釣點" else "隱藏這個釣點") }
        Text("海象與天氣：Open-Meteo.com（CC BY 4.0）", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun AccessSection(context: Context, catalog: SpotCatalog, report: SpotReport) {
    val status = report.spot.access.status
    Section("能不能釣") {
        report.access.forEachIndexed { i, line ->
            Text(line, color = if (i == 0) accessLabel(status).second else Color.Unspecified)
        }
        listOfNotNull(report.spot.access.source, report.spot.dangerZone?.source).distinct().mapNotNull { catalog.sources[it] }.forEach { s ->
            TextButton(onClick = { openUrl(context, s.url) }) { Text("${s.title}，${s.checkedOn} 查") }
        }
    }
}

private fun levelLook(l: SeaLevel): Pair<String, Color> = when (l) {
    SeaLevel.DANGER -> "不要去" to Color(0xFFB3261E)
    SeaLevel.UNKNOWN -> "無法判斷" to Color(0xFF5F5F5F)
    SeaLevel.CAUTION -> "要小心" to Color(0xFF8A5000)
    SeaLevel.NO_FLAG -> "沒有超過門檻" to Color(0xFF2F5D8A)
}

@Composable
private fun DaySection(d: DayReport, name: String) {
    Section("$name ${LocalTime.monthDay(d.epochDay)}") {
        d.windows.forEach { w ->
            val (label, color) = levelLook(w.level)
            // The last window of a day ends at midnight, which reads better as 24:00.
            val end = if (LocalTime.epochDay(w.end) > d.epochDay) "24:00" else LocalTime.hhmm(w.end)
            Column(Modifier.fillMaxWidth().background(color).padding(8.dp)) {
                Text("${LocalTime.hhmm(w.start)}～$end　$label", color = Color.White, fontWeight = FontWeight.Bold)
                if (w.reasons.isNotEmpty()) Text(w.reasons.joinToString("、"), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        // Every third hour is enough to see the trend.
        d.hours.filter { LocalTime.hhmm(it.hour.time).take(2).toInt() % 3 == 0 }.forEach { r ->
            val h = r.hour
            val parts = listOfNotNull(
                h.waveHeightM?.let { v -> "浪 ${SpotAnalyzer.fmt(v)}m" + (h.wavePeriodS?.let { " ${SpotAnalyzer.fmt(it)}s" } ?: "") + (h.waveDirectionDeg?.let { " " + SeaText.direction(it) } ?: "") },
                h.windMs?.let { v -> "${h.windDirectionDeg?.let(SeaText::direction).orEmpty()}風 ${SpotAnalyzer.fmt(v)}m/s" },
                h.weatherCode?.let(SeaText::weather),
                h.airTempC?.let { "${SpotAnalyzer.fmt(it)}°C" },
                h.rainProbability?.let { "降雨 ${it.toInt()}%" },
            )
            if (parts.isNotEmpty()) Text("${LocalTime.hhmm(h.time)}　${parts.joinToString("，")}", style = MaterialTheme.typography.bodySmall)
        }
        val tides = d.tides.joinToString("，") { (if (it.kind == TideKind.HIGH) "滿潮 " else "乾潮 ") + LocalTime.hhmm(it.time) }
        when (d.tideSource) {
            TideSource.CWA -> Text("$tides（氣象署）")
            TideSource.MODEL -> Text("$tides（模型估算，和實際可能有落差）")
            TideSource.NONE -> Text("沒有潮汐資料")
        }
        d.sun?.let { Text("日出 ${LocalTime.hhmm(it.sunrise)}，日落 ${LocalTime.hhmm(it.sunset)}") }
        if (d.methods.isNotEmpty()) {
            Text("適合的釣法：" + d.methods.joinToString("、") { m -> m.method.label + (m.note?.let { "（$it）" } ?: "") })
        }
    }
}

private fun openUrl(context: Context, url: String) = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** Built-in positions are approximate, so search by name. Only the user's own spots open at their coordinates. */
private fun openMap(context: Context, spot: Spot) {
    val query = if (spot.id.startsWith("user-")) "${spot.lat},${spot.lon}" else "${spot.district} ${spot.name}"
    start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(query))))
}

private fun start(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "手機上沒有可以開啟的 App", android.widget.Toast.LENGTH_SHORT).show()
    }
}
