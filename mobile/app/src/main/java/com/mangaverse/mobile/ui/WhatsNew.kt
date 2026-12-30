package com.mangaverse.mobile.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.BuildConfig
import com.mangaverse.mobile.update.AppUpdater

/** O que mudou numa versão, em frases curtas para quem usa o app. */
class VersionNotes(val version: String, val items: List<String>)

/**
 * Novidades mostradas uma vez depois de atualizar (e em Ajustes → O que mudou). Vêm dentro do app: aparecem sem
 * internet e também para quem instalou o APK à mão. A cada versão, acrescentar a nova no começo da lista.
 */
object WhatsNew {
    val versions = listOf(
        VersionNotes(
            "2.15.0",
            listOf(
                "Dá para desligar o efeito de virar a página: nos ajustes do leitor, em “Efeito ao virar a página”, escolha Sem efeito.",
                "Mugiwaras Oficial e Leitor de Mangás: quando o site mostra “Bloqueador detectado” por engano, o app abre o capítulo de novo sozinho. Não precisa mais tocar na seta circular.",
            ),
        ),
        VersionNotes(
            "2.14.0",
            listOf(
                "Abertura nova: o livro da logo se abre e mostra o Início. Sem internet, o app avisa que os capítulos baixados estão prontos para ler.",
                "No leitor, a página dobra como papel e segue o dedo. Prefere como era? Nos ajustes do leitor, em “Efeito ao virar a página”, escolha Deslizar.",
                "Quadro a quadro, nos ajustes do leitor: avançar passa por cada quadro antes de virar a página.",
                "No fim do capítulo, continue arrastando até completar o anel e solte para abrir o próximo.",
                "Biblioteca em grade ou em lista. No histórico, arraste um título para o lado para remover, com 5 segundos para desfazer.",
            ),
        ),
        VersionNotes(
            "2.13.0",
            listOf(
                "A biblioteca, o histórico e os ajustes continuam salvos sozinhos na pasta Documentos/MangaVerse. As opções de salvar uma cópia e recuperar saíram dos Ajustes: se você reinstalar o app, ele pergunta na primeira abertura se quer os dados de volta.",
                "Ajustes → Dados → Apagar todos os dados: deixa o app como recém-instalado e apaga também a cópia da pasta.",
            ),
        ),
        VersionNotes(
            "2.12.0",
            listOf(
                "Mugiwaras Oficial, Leitor de Mangás e outros sites que bloqueiam apps: o capítulo agora abre dentro do leitor, na página do próprio site, com os anúncios dele. Título, capítulo anterior e próximo, histórico e “lido” funcionam como nos outros.",
                "Janelas que o site abrir aparecem por cima: feche e volte para o capítulo.",
                "Se o site avisar “Bloqueador detectado”, toque em Abrir de novo (a seta circular na barra de cima).",
            ),
        ),
        VersionNotes(
            "2.11.0",
            listOf(
                "Capítulo com “HTTP error 403”: alguns sites, como Leitor de Mangás e Mugiwaras Oficial, passaram a bloquear as páginas para apps. Agora o leitor explica o que houve e deixa ler no site, sem sair do MangaVerse, ou procurar outra fonte.",
                "Esta janela: depois de cada atualização, o app mostra o que mudou. Para rever, vá em Ajustes → O que mudou.",
            ),
        ),
        VersionNotes(
            "2.10.0",
            listOf(
                "Backup que sobrevive à desinstalação, salvo em Documentos/MangaVerse ao sair do app.",
                "O olho na barra do leitor esconde todas as opções; um botão flutuante traz de volta.",
                "Previsão do próximo capítulo na página da obra.",
                "Avisos de capítulo novo mais confiáveis e “Procurar agora” em Ajustes → Notificações.",
            ),
        ),
    )

    // arquivo próprio, fora do backup: recuperar os dados de outra instalação não pode mudar a versão já vista
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    fun markSeen(ctx: Context) = prefs(ctx).edit().putString("seen", BuildConfig.VERSION_NAME).apply()

    /**
     * Novidades a mostrar agora, até [markSeen]; vazio se não houve atualização. Instalação nova não mostra nada, e
     * quem vem de uma versão que ainda não guardava isso vê só as da versão atual.
     */
    fun pending(ctx: Context): List<VersionNotes> {
        val seen = prefs(ctx).getString("seen", null)
        val current = BuildConfig.VERSION_NAME
        if (seen == current) return emptyList()
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return pending(versions, seen, current, updated = info.firstInstallTime != info.lastUpdateTime)
            .also { if (it.isEmpty()) markSeen(ctx) }
    }

    fun pending(all: List<VersionNotes>, seen: String?, current: String, updated: Boolean): List<VersionNotes> = when {
        seen != null -> all.filter { AppUpdater.isNewer(it.version, seen) && !AppUpdater.isNewer(it.version, current) }
        updated -> all.filter { it.version == current }
        else -> emptyList()
    }
}

@Composable
fun WhatsNewDialog(notes: List<VersionNotes>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Nori(Pose.WAVE, Modifier.size(72.dp)) },
        title = { Text(if (notes.size == 1) "O que mudou na ${notes[0].version}" else "O que mudou") },
        text = {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                notes.forEach { v ->
                    if (notes.size > 1) Text("Versão ${v.version}", fontWeight = FontWeight.Bold, color = AccentLight)
                    v.items.forEach { item ->
                        Row {
                            Text("•", color = AccentLight, modifier = Modifier.padding(end = 8.dp))
                            Text(item, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClose) { Text("Entendi") } },
    )
}
