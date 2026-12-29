package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Reconhece quando o site pede a verificação do Cloudflare e explica o que fazer. Quem passa pela verificação é a pessoa,
 * na janela aberta por "Abrir o site"; os cookies que o site der ali valem para a extensão.
 */
class CloudflareInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.header("cf-mitigated") != "challenge") return response
        response.close()
        throw IOException("${chain.request().url.host} pediu a verificação do Cloudflare. Abra o site pelo MangaVerse, faça a verificação e tente de novo.")
    }
}
