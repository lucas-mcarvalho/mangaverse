package com.mangaverse.mobile.data

import com.mangaverse.mobile.App
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Capítulos "externos" da MangaDex: a MangaDex só guarda um link para o site oficial (MANGA Plus, no caso do One Piece
 * em português) e não tem as páginas. A extensão tenta ler pelo MANGA Plus, que responde 403 — por isso o erro.
 * A versão web trata esses capítulos como não legíveis; aqui fazemos o mesmo e oferecemos alternativas.
 */
object ExternalChapters {
    private val known = ConcurrentHashMap<String, String>() // uuid → link externo ("" = capítulo normal)
    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    fun isMangaDex(source: Source?): Boolean =
        source != null && (source.name.equals("MangaDex", true) || source.javaClass.name.contains(".mangadex", true))

    private fun uuid(c: Chapter) = UUID.find(c.url.substringAfterLast("/chapter/", c.url))?.value

    /** Link externo já conhecido de um capítulo (sem rede). */
    fun cached(c: Chapter): String? = uuid(c)?.let { known[it] }?.takeIf { it.isNotEmpty() }

    /** Consulta a API da MangaDex (100 capítulos por chamada) e devolve capítulo → link externo. */
    suspend fun lookup(app: App, chapters: List<Chapter>): Map<Long, String> = withContext(Dispatchers.IO) {
        val byUuid = chapters.mapNotNull { c -> uuid(c)?.let { it to c } }
        val missing = byUuid.map { it.first }.filter { !known.containsKey(it) }.distinct()
        for (batch in missing.chunked(100)) {
            val url = "https://api.mangadex.org/chapter".toHttpUrl().newBuilder().apply {
                batch.forEach { addQueryParameter("ids[]", it) }
                addQueryParameter("limit", "100")
                addQueryParameter("includeExternalUrl", "1")
                listOf("safe", "suggestive", "erotica", "pornographic").forEach { addQueryParameter("contentRating[]", it) }
            }.build()
            try {
                val body = app.network.client.newCall(GET(url)).awaitSuccess().use { it.body.string() }
                val data = JSONObject(body).optJSONArray("data") ?: continue
                val seen = HashSet<String>()
                for (i in 0 until data.length()) {
                    val o = data.optJSONObject(i) ?: continue
                    val attrs = o.optJSONObject("attributes") ?: continue
                    val ext = attrs.optString("externalUrl").takeIf { it.isNotBlank() && it != "null" }
                    val pages = attrs.optInt("pages", 1)
                    known[o.optString("id")] = ext ?: if (pages == 0) "https://mangadex.org/chapter/${o.optString("id")}" else ""
                    seen += o.optString("id")
                }
                batch.filter { it !in seen }.forEach { known[it] = "" }
            } catch (e: Exception) {
                // sem rede ou API fora do ar: não marca nada; o leitor ainda mostra a explicação se der erro
            }
        }
        byUuid.mapNotNull { (id, c) -> known[id]?.takeIf { it.isNotEmpty() }?.let { c.id to it } }.toMap()
    }

    fun siteName(url: String): String = when {
        "mangaplus" in url -> "MANGA Plus"
        "comikey" in url -> "Comikey"
        "bilibili" in url -> "BILIBILI COMICS"
        "azuki" in url -> "Azuki"
        else -> runCatching { url.toHttpUrl().host.removePrefix("www.") }.getOrDefault("site oficial")
    }
}

/** Erro amigável no leitor quando o capítulo só existe no site oficial. */
class ExternalChapterException(val url: String) :
    Exception("Este capítulo é oficial do ${ExternalChapters.siteName(url)}: a MangaDex não tem as páginas, só o link, e o site bloqueia a leitura por apps (erro 403). Leia em outra fonte (ex.: Mugiwaras Oficial para One Piece) ou abra no site oficial.")
