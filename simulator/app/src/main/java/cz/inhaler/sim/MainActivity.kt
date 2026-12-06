package cz.inhaler.sim

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) { SimulatorScreen() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Dropdown(
    label: String,
    items: List<T>,
    selected: T?,
    text: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selected?.let(text) ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(text(item)) },
                    onClick = {
                        onSelect(item)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
fun SimulatorScreen() {
    val scope = rememberCoroutineScope()

    // 10.0.2.2 = localhost pocitace z pohledu Android emulatoru
    var baseUrl by remember { mutableStateOf("http://10.0.2.2:8000") }
    var pacienti by remember { mutableStateOf<List<Pacient>>(emptyList()) }
    var leciva by remember { mutableStateOf<List<Lecivo>>(emptyList()) }

    var pacient by remember { mutableStateOf<Pacient?>(null) }
    var lecivo by remember { mutableStateOf<Lecivo?>(null) }
    var stav by remember { mutableStateOf<StavInhalatoru?>(null) }

    var davka by remember { mutableStateOf("2") }
    var jednotka by remember { mutableStateOf("vstrik") }
    var vstriky by remember { mutableStateOf("2") }

    var loading by remember { mutableStateOf(false) }
    var zprava by remember { mutableStateOf<String?>(null) }
    var chyba by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            chyba = null
            try {
                block()
            } catch (e: Exception) {
                chyba = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    fun nactiStav(p: Pacient) = run {
        stav = null
        lecivo = null
        val s = Api(baseUrl).inhalator(p.id)
        stav = s
        // predvyber leciva v inhalatoru
        s.lecivoId?.let { id -> leciva.firstOrNull { it.id == id }?.let { lecivo = it } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Simulátor inhalátoru", style = MaterialTheme.typography.headlineSmall)

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Adresa API") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = {
                run {
                    val api = Api(baseUrl)
                    pacienti = api.pacienti()
                    leciva = api.leciva()
                    zprava = "Načteno: ${pacienti.size} pacientů, ${leciva.size} léků"
                }
            },
            enabled = !loading,
        ) { Text("Načíst data ze serveru") }

        Dropdown(
            label = "Pacient",
            items = pacienti,
            selected = pacient,
            text = { it.cele },
            onSelect = {
                pacient = it
                nactiStav(it)
            },
            enabled = pacienti.isNotEmpty() && !loading,
        )

        stav?.let { s ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${s.model} (${s.lecivoNazev ?: "bez léku"})")
                    Text("Zbývá dávek: ${s.zbyva} / ${s.celkem}")
                    LinearProgressIndicator(
                        progress = { if (s.celkem > 0) s.zbyva.toFloat() / s.celkem else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Text("Lék v inhalátoru: ${lecivo?.nazev ?: "nepřiřazen"}")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = davka,
                onValueChange = { davka = it.replace(',', '.') },
                label = { Text("Množství") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = jednotka,
                onValueChange = { jednotka = it },
                label = { Text("Jednotka") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = vstriky,
            onValueChange = { vstriky = it.filter(Char::isDigit) },
            label = { Text("Počet vstřiků (odečet z počítadla)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        val davkaNum = davka.toDoubleOrNull()
        val vstrikyNum = vstriky.toIntOrNull()
        val aktualniStav = stav
        val platne = pacient != null && lecivo != null && davkaNum != null &&
            davkaNum.isFinite() && davkaNum >= 0 && aktualniStav != null &&
            vstrikyNum != null && vstrikyNum in 1..aktualniStav.zbyva

        Button(
            onClick = {
                run {
                    val v = Api(baseUrl).zapsatPouziti(
                        pacientId = pacient!!.id,
                        lecivoId = lecivo!!.id,
                        velikostDavky = davkaNum!!,
                        jednotka = jednotka.ifBlank { "vstrik" },
                        pocetVstriku = vstrikyNum!!,
                    )
                    zprava = "Zapsáno #${v.pouzitiId} v ${v.datumCas}"
                    stav = stav?.copy(zbyva = v.zbyva, celkem = v.celkem)
                }
            },
            enabled = platne && !loading,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Použít inhalátor") }

        zprava?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        chyba?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
