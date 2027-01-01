package com.mangaverse.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.desktop.ui.saveBackupAs
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.BackupManager
import com.mangaverse.mobile.notify.Notifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Novidades da versão para PC (tem numeração própria). A cada versão, acrescentar a nova no começo da lista. */
val DESKTOP_VERSIONS = listOf(
    VersionNotes(
        "1.2.1",
        listOf(
            "A barra de cima da janela fica escura, na cor do fundo do app, em vez de branca.",
        ),
    ),
    VersionNotes(
        "1.2.0",
        listOf(
            "Dá para desligar o efeito de virar a página: nos ajustes do leitor, em “Efeito ao virar a página”, escolha Sem efeito.",
            "Ao sair do app, a janela do navegador usada na verificação dos sites volta a fechar junto.",
        ),
    ),
    VersionNotes(
        "1.1.0",
        listOf(
            "A janela aparece na hora, com a abertura nova, enquanto o app se prepara. Antes nada aparecia até tudo carregar.",
            "No leitor, a página dobra como papel e segue o mouse. Prefere como era? Nos ajustes do leitor, em “Efeito ao virar a página”, escolha Deslizar.",
            "Quadro a quadro (tecla Q): avançar passa por cada quadro antes de virar a página.",
            "Biblioteca em grade ou em lista, e um botão Continuar ao parar o mouse sobre a capa.",
            "Removeu algo do histórico sem querer? Dá para desfazer por 5 segundos.",
        ),
    ),
    VersionNotes(
        "1.0.1",
        listOf(
            "A verificação dos sites (captcha) funciona na janela do navegador: antes ela dava erro mesmo feita direito, como no Mugiwaras Oficial.",
        ),
    ),
    VersionNotes(
        "1.0.0",
        listOf(
            "Primeira versão para Windows: as mesmas fontes, a biblioteca e o leitor do app Android, direto no computador, sem servidor.",
            "Para trazer a biblioteca do celular: Ajustes → Backup → Recuperar backup, com o arquivo da pasta Documentos/MangaVerse do celular.",
            "No leitor: setas e espaço viram a página, Ctrl + roda do mouse dá zoom, F11 é tela cheia e Esc volta.",
        ),
    ),
)

@Composable
internal fun NotificationSettings() {
    val notifications = LocalContext.current.app.notifications
    val settings by notifications.settings.collectAsState()
    val lastCheck by notifications.lastCheck.collectAsState()
    val checking by notifications.checking.collectAsState()

    Text("Notificações", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
    ToggleRow(
        "Capítulos novos", "Avisa quando sai capítulo novo de um título da sua biblioteca.", settings.chapters,
    ) { notifications.updateSettings(settings.copy(chapters = it)) }
    ToggleRow(
        "Versão nova do app", "Avisa quando há uma atualização do MangaVerse nas Releases do GitHub.", settings.appUpdates,
    ) { notifications.updateSettings(settings.copy(appUpdates = it)) }
    ToggleRow(
        "Continuar perto do relógio ao fechar",
        "Fechar a janela não encerra o app: ele continua procurando capítulos e baixando. Para encerrar, clique com o botão direito no ícone perto do relógio.",
        settings.tray,
    ) { notifications.updateSettings(settings.copy(tray = it)) }
    Column {
        Text("Procurar a cada", color = if (settings.chapters || settings.appUpdates) Color.Unspecified else Muted)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Notifications.INTERVALS.forEach { h ->
                Pill("$h h", settings.intervalHours == h) { notifications.updateSettings(settings.copy(intervalHours = h)) }
            }
        }
        Text("Enquanto o MangaVerse estiver aberto. Se passou da hora com ele fechado, procura ao abrir.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text(if (lastCheck.at > 0) "Última procura: ${dateTime(lastCheck.at)}" else "Nenhuma procura feita ainda", fontWeight = FontWeight.SemiBold)
        if (lastCheck.summary.isNotBlank()) Text(lastCheck.summary, color = Muted, fontSize = 12.sp)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ notifications.checkNow(force = true) }, enabled = !checking && settings.chapters) { Text(if (checking) "Procurando…" else "Procurar agora") }
            if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentLight)
        }
    }
}

/** Trazer a biblioteca do celular, guardar uma cópia onde quiser. */
@Composable
internal fun BackupSettings() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val restore = rememberRestoreBackup()
    var result by remember { mutableStateOf<String?>(null) }
    Text("Backup", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text("Biblioteca, histórico e ajustes", fontWeight = FontWeight.SemiBold)
        Text(
            "Uma cópia é salva sozinha em Documentos/${BackupManager.FOLDER} ao fechar o app. O arquivo “MangaVerse-backup” do celular também serve aqui, " +
                "e o daqui serve no celular. Recuperar junta com o que já existe, sem apagar nada.",
            color = Muted, fontSize = 12.sp,
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(restore) { Text("Recuperar backup") }
            OutlinedButton({
                val target = saveBackupAs() ?: return@OutlinedButton
                scope.launch {
                    result = try {
                        app.backup.export(target)
                        "Cópia salva em ${target.path}"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "Não deu para salvar: ${e.friendly()}"
                    }
                }
            }) { Text("Salvar uma cópia") }
        }
        result?.let { Text(it, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
    }
}
