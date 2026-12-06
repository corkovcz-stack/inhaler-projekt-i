package cz.inhaler.pacient

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class Pacient(val id: Int, val jmeno: String, val prijmeni: String) {
    val cele get() = "$jmeno $prijmeni"
}

data class StavInhalatoru(
    val model: String,
    val lecivoNazev: String?,
    val celkem: Int,
    val zbyva: Int,
)

data class Predpis(
    val id: Int,
    val lecivoNazev: String,
    val davka: Double,
    val jednotka: String,
    val od: LocalDate,
    val do_: LocalDate?,
    val casy: List<LocalTime>,
) {
    val davkaText: String
        get() = (if (davka % 1.0 == 0.0) davka.toInt().toString() else davka.toString()) + " " + jednotka

    fun platiV(den: LocalDate) = !den.isBefore(od) && (do_ == null || !den.isAfter(do_))

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("lecivo", lecivoNazev).put("davka", davka).put("jednotka", jednotka)
        .put("od", od.toString()).put("do", do_?.toString() ?: JSONObject.NULL)
        .put("casy", JSONArray(casy.map { it.toString() }))

    companion object {
        fun fromJson(o: JSONObject): Predpis {
            val casy = o.getJSONArray("casy")
            return Predpis(
                id = o.getInt("id"),
                lecivoNazev = o.getString("lecivo"),
                davka = o.getDouble("davka"),
                jednotka = o.getString("jednotka"),
                od = LocalDate.parse(o.getString("od")),
                do_ = if (o.isNull("do")) null else LocalDate.parse(o.getString("do")),
                casy = (0 until casy.length()).map { LocalTime.parse(casy.getString(it)) },
            )
        }
    }
}

data class Pouziti(
    val id: Long,
    val datumCas: LocalDateTime,
    val davka: Double?,
    val jednotka: String?,
    val vstriky: Int,
    val lecivoNazev: String?,
    val hodnoceniId: Long?,
    val skore: Int?,
)

data class Priznak(val id: Int, val nazev: String)

data class Hodnoceni(
    val skore: Int?,
    val poznamka: String,
    val pred: Set<Int>,
    val po: Set<Int>,
)

class ApiException(val code: Int, message: String) : Exception(message)

private fun JSONObject.strOrNull(key: String) = if (isNull(key)) null else getString(key)
private fun JSONObject.intOrNull(key: String) = if (isNull(key)) null else getInt(key)
private fun JSONObject.longOrNull(key: String) = if (isNull(key)) null else getLong(key)
private fun JSONObject.doubleOrNull(key: String) = if (isNull(key)) null else getDouble(key)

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
                    throw ApiException(code, "HTTP $code: ${detail ?: text}")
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

    suspend fun inhalator(pacientId: Int): StavInhalatoru {
        val o = JSONObject(request("GET", "/pacienti/$pacientId/inhalator"))
        return StavInhalatoru(
            model = o.strOrNull("model") ?: "Inhalátor",
            lecivoNazev = o.strOrNull("lecivo_nazev"),
            celkem = o.getInt("pocet_davek_celkem"),
            zbyva = o.getInt("pocet_davek_zbyva"),
        )
    }

    suspend fun predpisy(pacientId: Int): List<Predpis> {
        val arr = JSONArray(request("GET", "/pacienti/$pacientId/predpisy"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val casy = o.getJSONArray("casy")
            Predpis(
                id = o.getInt("predpis_id"),
                lecivoNazev = o.getString("lecivo_nazev"),
                davka = o.getDouble("davka"),
                jednotka = o.getString("jednotka"),
                od = LocalDate.parse(o.getString("datum_od")),
                do_ = o.strOrNull("datum_do")?.let(LocalDate::parse),
                casy = (0 until casy.length()).map { i -> LocalTime.parse(casy.getString(i)) },
            )
        }
    }

    suspend fun pouziti(pacientId: Int, limit: Int = 50): List<Pouziti> {
        val arr = JSONArray(request("GET", "/pacienti/$pacientId/pouziti?limit=$limit"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Pouziti(
                id = o.getLong("pouziti_id"),
                datumCas = LocalDateTime.parse(o.getString("datum_cas")),
                davka = o.doubleOrNull("velikost_davky"),
                jednotka = o.strOrNull("jednotka"),
                vstriky = o.optInt("pocet_vstriku", 1),
                lecivoNazev = o.strOrNull("lecivo_nazev"),
                hodnoceniId = o.longOrNull("hodnoceni_id"),
                skore = o.intOrNull("skore"),
            )
        }
    }

    suspend fun priznaky(): List<Priznak> {
        val arr = JSONArray(request("GET", "/priznaky"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Priznak(o.getInt("priznak_id"), o.getString("nazev"))
        }
    }

    /** Vrati null, pokud hodnoceni jeste neexistuje. */
    suspend fun hodnoceni(pouzitiId: Long): Hodnoceni? {
        val text = try {
            request("GET", "/pouziti/$pouzitiId/hodnoceni")
        } catch (e: ApiException) {
            if (e.code == 404) return null else throw e
        }
        val o = JSONObject(text)
        fun ids(key: String): Set<Int> {
            val a = o.getJSONArray(key)
            return (0 until a.length()).map { a.getJSONObject(it).getInt("priznak_id") }.toSet()
        }
        return Hodnoceni(
            skore = o.intOrNull("skore"),
            poznamka = o.strOrNull("poznamka") ?: "",
            pred = ids("priznaky_pred"),
            po = ids("priznaky_po"),
        )
    }

    suspend fun ulozitHodnoceni(pouzitiId: Long, h: Hodnoceni) {
        val body = JSONObject()
            .put("skore", h.skore ?: JSONObject.NULL)
            .put("poznamka", h.poznamka.ifBlank { null } ?: JSONObject.NULL)
            .put("priznaky_pred", JSONArray(h.pred.toList()))
            .put("priznaky_po", JSONArray(h.po.toList()))
        request("PUT", "/pouziti/$pouzitiId/hodnoceni", body)
    }
}
