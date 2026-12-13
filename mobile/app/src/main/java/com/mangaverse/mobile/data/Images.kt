package com.mangaverse.mobile.data

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.mangaverse.mobile.ext.ExtensionManager
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.Response
import okio.Buffer
import okio.FileSystem

/** Capa de um título: baixada com o cliente e os cabeçalhos da fonte (alguns sites exigem Referer). */
data class CoverModel(val sourceId: Long, val url: String)

/** Página online de um capítulo. [key] identifica a página no cache (url do capítulo + índice). */
class PageModel(val sourceId: Long, val key: String, val page: Page)

class CoverFetcher(
    private val data: CoverModel, private val loader: ImageLoader, private val ext: ExtensionManager, private val network: NetworkHelper,
) : Fetcher {
    override suspend fun fetch(): FetchResult = cached(loader, "cover:${data.url}") {
        val source = ext.source(data.sourceId) as? HttpSource
        if (source != null) source.client.newCall(GET(data.url, source.headers)).awaitSuccess()
        else network.client.newCall(GET(data.url)).awaitSuccess()
    }

    class Factory(private val ext: ExtensionManager, private val network: NetworkHelper) : Fetcher.Factory<CoverModel> {
        override fun create(data: CoverModel, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.url.isBlank()) null else CoverFetcher(data, imageLoader, ext, network)
    }
}

class PageFetcher(private val data: PageModel, private val loader: ImageLoader, private val ext: ExtensionManager) : Fetcher {
    override suspend fun fetch(): FetchResult = cached(loader, "page:${data.sourceId}:${data.key}") {
        val source = ext.source(data.sourceId) as? HttpSource ?: error("Fonte não instalada")
        resolvePage(source, data.page)
        source.getImage(data.page)
    }

    class Factory(private val ext: ExtensionManager) : Fetcher.Factory<PageModel> {
        override fun create(data: PageModel, options: Options, imageLoader: ImageLoader): Fetcher = PageFetcher(data, imageLoader, ext)
    }
}

/** Algumas fontes só informam a url da imagem depois de abrir a página dela. */
suspend fun resolvePage(source: HttpSource, page: Page) {
    if (page.imageUrl.isNullOrBlank()) page.imageUrl = source.getImageUrl(page)
}

object CoverKeyer : Keyer<CoverModel> {
    override fun key(data: CoverModel, options: Options) = "cover:${data.url}"
}

object PageKeyer : Keyer<PageModel> {
    override fun key(data: PageModel, options: Options) = "page:${data.sourceId}:${data.key}"
}

/** Usa o cache em disco do Coil: na segunda vez a imagem vem do aparelho, sem rede. */
private suspend fun cached(loader: ImageLoader, key: String, open: suspend () -> Response): FetchResult {
    val cache = loader.diskCache
    cache?.openSnapshot(key)?.let { snap ->
        return SourceFetchResult(ImageSource(snap.data, cache.fileSystem, key, snap), null, DataSource.DISK)
    }
    open().use { response ->
        val body = response.body
        val mime = body.contentType()?.let { "${it.type}/${it.subtype}" }?.takeIf { it.startsWith("image/") }
        if (cache != null) {
            val editor = cache.openEditor(key)
            if (editor != null) {
                try {
                    cache.fileSystem.write(editor.data) { writeAll(body.source()) }
                    val snap = editor.commitAndOpenSnapshot()
                    if (snap != null) return SourceFetchResult(ImageSource(snap.data, cache.fileSystem, key, snap), mime, DataSource.NETWORK)
                } catch (e: Exception) {
                    editor.abort()
                    throw e
                }
            }
        }
        val buffer = Buffer().apply { writeAll(body.source()) }
        return SourceFetchResult(ImageSource(buffer, FileSystem.SYSTEM), mime, DataSource.NETWORK)
    }
}
