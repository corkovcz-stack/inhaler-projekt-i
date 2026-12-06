package cz.inhaler.sim

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime

data class Pacient(val id: Int, val jmeno: String, val prijmeni: String) {
    val cele get() = "$jmeno $prijmeni"
}

data class Lecivo(val id: Int, val nazev: String)

data class StavInhalatoru(
    val inhalatorId: Int,
    val model: String,
    val lecivoId: Int?,
    val lecivoNazev: String?,
    val celkem: Int,
    val zbyva: Int,
)

data class VysledekPouziti(
    val pouzitiId: Long,
    val datumCas: String,
    val zbyva: Int,
    val celkem: Int,
)

class ApiException(message: String) : Exception(message)

/** Jednoduchy klient pro Inhalator API (bez externich knihoven). */
class Api(baseUrl: String) {
    private val base = baseUrl.trim().trimEnd('/')

    private suspend fun request(method: String, path: String, body: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            val conn = URL(base + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 5000
                conn.readTimeout = 10000
                conn.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(text).opt("detail")?.toString() }.getOrNull()
                    throw ApiException("HTTP $code: ${detail ?: text}")
                }
                text
            } finally {
                conn.disconnect()
            }
        }

    suspend fun pacienti(): List<Pacient> {
        val arr = JSONArray(request("GET", "/pacienti"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Pacient(o.getInt("pacient_id"), o.getString("jmeno"), o.getString("prijmeni"))
        }
    }

    suspend fun leciva(): List<Lecivo> {
        val arr = JSONArray(request("GET", "/lecivo"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Lecivo(o.getInt("lecivo_id"), o.getString("nazev"))
        }
    }

    suspend fun inhalator(pacientId: Int): StavInhalatoru {
        val o = JSONObject(request("GET", "/pacienti/$pacientId/inhalator"))
        return StavInhalatoru(
            inhalatorId = o.getInt("inhalator_id"),
            model = o.optString("model", ""),
            lecivoId = if (o.isNull("lecivo_id")) null else o.getInt("lecivo_id"),
            lecivoNazev = if (o.isNull("lecivo_nazev")) null else o.getString("lecivo_nazev"),
            celkem = o.getInt("pocet_davek_celkem"),
            zbyva = o.getInt("pocet_davek_zbyva"),
        )
    }

    /** Odesle pouziti; cas zaznamu se vezme ze zarizeni v okamziku stisku. */
    suspend fun zapsatPouziti(
        pacientId: Int,
        lecivoId: Int,
        velikostDavky: Double,
        jednotka: String,
        pocetVstriku: Int,
    ): VysledekPouziti {
        val body = JSONObject()
            .put("pacient_id", pacientId)
            .put("lecivo_id", lecivoId)
            .put("velikost_davky", velikostDavky)
            .put("jednotka", jednotka)
            .put("pocet_vstriku", pocetVstriku)
            .put("typ_davky", "merena")
            .put("datum_cas", LocalDateTime.now().toString())
        val o = JSONObject(request("POST", "/pouziti", body))
        return VysledekPouziti(
            pouzitiId = o.getLong("pouziti_id"),
            datumCas = o.getString("datum_cas"),
            zbyva = o.getInt("pocet_davek_zbyva"),
            celkem = o.getInt("pocet_davek_celkem"),
        )
    }
}
