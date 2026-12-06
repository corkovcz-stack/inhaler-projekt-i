package cz.inhaler.pacient

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val FMT_DATUM = DateTimeFormatter.ofPattern("d. M. HH:mm")
private val FMT_DEN = DateTimeFormatter.ofPattern("d. M. 'v' HH:mm")

/** Pod tuto hranici (dávek) nebo 10 % kapacity zobrazime varovani. */
private const val NIZKY_STAV_DAVEK = 20

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reminders.ensureChannel(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) { PacientApp() }
            }
        }
    }
}

@Composable
fun PacientApp() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }

    var pacientId by remember { mutableIntStateOf(prefs.pacientId) }
    var tab by remember { mutableIntStateOf(if (prefs.pacientId < 0) 2 else 0) }
    var hodnoceneUse by remember { mutableStateOf<Pouziti?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val rating = hodnoceneUse
    if (rating != null) {
        BackHandler { hodnoceneUse = null }
        RatingScreen(
            apiUrl = prefs.apiUrl,
            pouziti = rating,
            onDone = {
                hodnoceneUse = null
                refreshKey++
            },
            onCancel = { hodnoceneUse = null },
        )
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Přehled" to "💊", "Historie" to "📋", "Nastavení" to "⚙️")
                    .forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Text(icon) },
                            label = { Text(label) },
                        )
                    }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> OverviewTab(prefs, pacientId, refreshKey)
                1 -> HistoryTab(prefs, pacientId, refreshKey) { hodnoceneUse = it }
                else -> SettingsTab(prefs) { id ->
                    pacientId = id
                    refreshKey++
                    tab = 0
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Přehled

@Composable
fun OverviewTab(prefs: Prefs, pacientId: Int, refreshKey: Int) {
    val ctx = LocalContext.current
    var stav by remember { mutableStateOf<StavInhalatoru?>(null) }
    var predpisy by remember { mutableStateOf(prefs.predpisy) }
    var loading by remember { mutableStateOf(false) }
    var chyba by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(pacientId, refreshKey, reload) {
        if (pacientId < 0) return@LaunchedEffect
        loading = true
        chyba = null
        try {
            val api = Api(prefs.apiUrl)
            stav = api.inhalator(pacientId)
            val nove = api.predpisy(pacientId)
            prefs.predpisy = nove          // pro pripominky i bez pripojeni
            predpisy = nove
            Reminders.scheduleNext(ctx)
        } catch (e: Exception) {
            chyba = "Nelze se spojit se serverem (${e.message}). Zobrazuji uložený rozvrh."
        } finally {
            loading = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Ahoj, ${prefs.pacientJmeno.ifBlank { "pacient" }}", style = MaterialTheme.typography.headlineSmall)

        if (pacientId < 0) {
            Text("Nejdřív vyber pacienta v Nastavení.")
            return@Column
        }
        if (loading) CircularProgressIndicator()
        chyba?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        stav?.let { s ->
            val nizky = s.zbyva <= NIZKY_STAV_DAVEK || s.zbyva * 10 <= s.celkem
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (nizky) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${s.model}${s.lecivoNazev?.let { " · $it" } ?: ""}")
                    Text("Zbývá ${s.zbyva} z ${s.celkem} dávek", style = MaterialTheme.typography.titleLarge)
                    LinearProgressIndicator(
                        progress = { if (s.celkem > 0) s.zbyva.toFloat() / s.celkem else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (nizky) {
                        Text(
                            if (s.zbyva == 0) "Inhalátor je prázdný – vyžádej si nový."
                            else "Léku dochází – kontaktuj lékaře kvůli novému inhalátoru.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        val dalsi = Reminders.nextDue(predpisy, LocalDateTime.now())
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Další připomínka", style = MaterialTheme.typography.labelLarge)
                if (dalsi == null) {
                    Text("Žádná naplánovaná dávka.")
                } else {
                    Text(dalsi.format(FMT_DEN), style = MaterialTheme.typography.titleMedium)
                    Reminders.dueAt(predpisy, dalsi).forEach {
                        Text("${it.lecivoNazev}: ${it.davkaText}")
                    }
                }
            }
        }

        Text("Moje předpisy", style = MaterialTheme.typography.titleMedium)
        if (predpisy.isEmpty()) Text("Žádné aktivní předpisy.")
        predpisy.forEach { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${p.lecivoNazev} – ${p.davkaText}", style = MaterialTheme.typography.titleSmall)
                    Text("Čas: ${p.casy.joinToString(", ") { it.toString() }}")
                    Text("Platí od ${p.od}${p.do_?.let { " do $it" } ?: ""}")
                }
            }
        }

        OutlinedButton(onClick = { reload++ }, enabled = !loading) { Text("Obnovit") }
    }
}

// ------------------------------------------------------------------ Historie

@Composable
fun HistoryTab(prefs: Prefs, pacientId: Int, refreshKey: Int, onRate: (Pouziti) -> Unit) {
    var seznam by remember { mutableStateOf<List<Pouziti>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var chyba by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pacientId, refreshKey) {
        if (pacientId < 0) return@LaunchedEffect
        loading = true
        chyba = null
        try {
            seznam = Api(prefs.apiUrl).pouziti(pacientId)
        } catch (e: Exception) {
            chyba = e.message
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Historie použití", style = MaterialTheme.typography.headlineSmall)
        if (loading) CircularProgressIndicator()
        chyba?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!loading && seznam.isEmpty() && chyba == null) Text("Zatím žádná použití.")

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(seznam, key = { it.id }) { u ->
                Card(Modifier.fillMaxWidth().clickable { onRate(u) }) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(u.datumCas.format(FMT_DATUM), style = MaterialTheme.typography.titleSmall)
                            Text("${u.lecivoNazev ?: "Lék"} · ${u.vstriky}× vstřik")
                        }
                        Text(
                            if (u.hodnoceniId != null) "★ ${u.skore ?: "–"}/5" else "Ohodnotit",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Hodnocení

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun RatingScreen(apiUrl: String, pouziti: Pouziti, onDone: () -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var priznaky by remember { mutableStateOf<List<Priznak>>(emptyList()) }
    var skore by remember { mutableStateOf<Int?>(null) }
    var poznamka by remember { mutableStateOf("") }
    var pred by remember { mutableStateOf(setOf<Int>()) }
    var po by remember { mutableStateOf(setOf<Int>()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var chyba by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pouziti.id) {
        try {
            val api = Api(apiUrl)
            priznaky = api.priznaky()
            if (pouziti.hodnoceniId != null) {
                api.hodnoceni(pouziti.id)?.let {
                    skore = it.skore
                    poznamka = it.poznamka
                    pred = it.pred
                    po = it.po
                }
            }
        } catch (e: Exception) {
            chyba = e.message
        } finally {
            loading = false
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Hodnocení použití", style = MaterialTheme.typography.headlineSmall)
            Text("${pouziti.datumCas.format(FMT_DATUM)} · ${pouziti.lecivoNazev ?: "Lék"}")
            if (loading) CircularProgressIndicator()

            Text("Příznaky před použitím", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                priznaky.forEach { p ->
                    FilterChip(
                        selected = p.id in pred,
                        onClick = { pred = if (p.id in pred) pred - p.id else pred + p.id },
                        label = { Text(p.nazev) },
                    )
                }
            }

            Text("Jak lék zabral?", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..5).forEach { n ->
                    FilterChip(
                        selected = skore == n,
                        onClick = { skore = if (skore == n) null else n },
                        label = { Text("$n") },
                    )
                }
            }
            Text("1 = vůbec, 5 = výborně", style = MaterialTheme.typography.bodySmall)

            Text("Příznaky po použití", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                priznaky.forEach { p ->
                    FilterChip(
                        selected = p.id in po,
                        onClick = { po = if (p.id in po) po - p.id else po + p.id },
                        label = { Text(p.nazev) },
                    )
                }
            }

            OutlinedTextField(
                value = poznamka,
                onValueChange = { poznamka = it },
                label = { Text("Komentář") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )

            chyba?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, enabled = !saving) { Text("Zpět") }
                Button(
                    enabled = !saving && !loading,
                    onClick = {
                        scope.launch {
                            saving = true
                            chyba = null
                            try {
                                Api(apiUrl).ulozitHodnoceni(
                                    pouziti.id, Hodnoceni(skore, poznamka, pred, po)
                                )
                                onDone()
                            } catch (e: Exception) {
                                chyba = e.message
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text("Uložit") }
            }
        }
    }
}

// ------------------------------------------------------------------ Nastavení

@Composable
fun SettingsTab(prefs: Prefs, onPatientChosen: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var apiUrl by remember { mutableStateOf(prefs.apiUrl) }
    var pacienti by remember { mutableStateOf<List<Pacient>>(emptyList()) }
    var vybrany by remember { mutableIntStateOf(prefs.pacientId) }
    var loading by remember { mutableStateOf(false) }
    var chyba by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Nastavení", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = apiUrl,
            onValueChange = { apiUrl = it },
            label = { Text("Adresa API") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !loading,
            onClick = {
                scope.launch {
                    loading = true
                    chyba = null
                    try {
                        prefs.apiUrl = apiUrl.trim()
                        pacienti = Api(prefs.apiUrl).pacienti()
                    } catch (e: Exception) {
                        chyba = e.message
                    } finally {
                        loading = false
                    }
                }
            },
        ) { Text("Načíst pacienty") }
        chyba?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        pacienti.forEach { p ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vybrany = p.id },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = vybrany == p.id, onClick = { vybrany = p.id })
                Text(p.cele)
            }
        }

        if (pacienti.isNotEmpty()) {
            Button(
                enabled = !loading && pacienti.any { it.id == vybrany },
                onClick = {
                    val p = pacienti.first { it.id == vybrany }
                    prefs.pacientId = p.id
                    prefs.pacientJmeno = p.jmeno
                    prefs.predpisy = emptyList()   // stary rozvrh jineho pacienta se nesmi pouzit
                    Reminders.scheduleNext(ctx)
                    onPatientChosen(p.id)
                },
            ) { Text("Přihlásit jako vybraný pacient") }
        }
    }
}
