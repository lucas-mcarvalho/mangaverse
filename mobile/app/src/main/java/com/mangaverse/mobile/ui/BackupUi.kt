package com.mangaverse.mobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.mobile.app
import com.mangaverse.mobile.data.BackupManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Abre o seletor de arquivos já em Documentos/MangaVerse, onde fica o backup automático. */
private class OpenBackup : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).putExtra(
        DocumentsContract.EXTRA_INITIAL_URI,
        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents/${BackupManager.FOLDER}"),
    )
}

/** Devolve a ação "recuperar backup": escolhe o arquivo, junta os dados e reabre o app. Mostra o andamento e o resultado. */
@Composable
fun rememberRestoreBackup(): () -> Unit {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<BackupManager.Restored?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun restore(uri: Uri) {
        working = true
        scope.launch {
            try {
                done = app.backup.restore(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendly()
            }
            working = false
        }
    }
    val picker = rememberLauncherForActivityResult(OpenBackup()) { uri -> uri?.let(::restore) }
    if (working) AlertDialog(
        onDismissRequest = {}, confirmButton = {}, title = { Text("Recuperando…") },
        text = { CircularProgressIndicator(Modifier.size(28.dp), color = AccentLight) },
    )
    done?.let { r ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Dados recuperados") },
            text = {
                Text(
                    "${r.titles} título(s) e ${r.readChapters} capítulo(s) lido(s) voltaram, junto com os seus ajustes. " +
                        "O app vai reabrir e baixar de novo as extensões que você usava.",
                )
            },
            confirmButton = { Button({ app.backup.restart() }) { Text("Reabrir o app") } },
        )
    }
    error?.let { e ->
        AlertDialog(
            onDismissRequest = { error = null }, title = { Text("Não deu para recuperar") }, text = { Text(e) },
            confirmButton = { TextButton({ error = null }) { Text("Fechar") } },
        )
    }
    return { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { error = "Este aparelho não tem um seletor de arquivos." } }
}

/** Primeira abertura depois de instalar: oferece recuperar o backup de uma instalação anterior. */
@Composable
fun WelcomeBackDialog(onRestore: () -> Unit, onStartFresh: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Já usava o MangaVerse?") },
        text = {
            Text(
                "Recupere a biblioteca, o histórico e os ajustes da instalação anterior. Escolha o arquivo “MangaVerse-backup” mais " +
                    "recente na pasta Documentos/${BackupManager.FOLDER} do celular.",
            )
        },
        confirmButton = { Button(onRestore) { Text("Recuperar") } },
        dismissButton = { TextButton(onStartFresh) { Text("Começar do zero") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSettings() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val status by app.backup.status.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    val restore = rememberRestoreBackup()
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupManager.MIME)) { uri ->
        if (uri != null) scope.launch {
            message = try {
                app.backup.export(uri)
                "Cópia salva."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Não deu para salvar: ${e.friendly()}"
            }
        }
    }
    Text("Backup", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text("Biblioteca, histórico e ajustes", fontWeight = FontWeight.SemiBold)
        Text(
            if (app.backup.automatic) {
                "Ao sair do app, uma cópia é salva em Documentos/${BackupManager.FOLDER}. Ela continua no celular se você apagar o app: " +
                    "ao instalar de novo, toque em Recuperar. Os capítulos baixados não entram."
            } else {
                "Neste Android a cópia não é automática. Use “Salvar uma cópia” antes de apagar o app. Os capítulos baixados não entram."
            },
            color = Muted, fontSize = 12.sp,
        )
        if (app.backup.automatic) Text(
            if (status.savedAt > 0) "Última cópia: ${dateTime(status.savedAt)}" else "Ainda não há cópia: ela é criada quando houver algo na biblioteca ou no histórico.",
            fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
        )
        status.error?.let { Text("A última cópia automática falhou: $it", color = Color(0xFFF87171), fontSize = 12.sp) }
        message?.let { Text(it, color = AccentLight, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ create.launch(BackupManager.suggestedName()) }) { Text("Salvar uma cópia") }
            OutlinedButton(restore) { Text("Recuperar backup") }
        }
    }
}

internal fun dateTime(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
