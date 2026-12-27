package com.mangaverse.mobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/** Ajustes → Dados: apaga tudo, inclusive a cópia em Documentos/MangaVerse, depois de confirmar. */
@Composable
fun WipeDataSettings() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Text("Dados", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { error = null; asking = true }.padding(14.dp),
    ) {
        Text("Apagar todos os dados", color = Danger, fontWeight = FontWeight.SemiBold)
        Text("Deixa o app como recém-instalado.", color = Muted, fontSize = 12.sp)
    }
    if (asking) AlertDialog(
        onDismissRequest = { if (!working) asking = false },
        title = { Text("Apagar todos os dados?") },
        text = {
            Column {
                Text(
                    "A biblioteca, o histórico, os ajustes, as extensões, os capítulos baixados e a cópia em " +
                        "Documentos/${BackupManager.FOLDER} serão apagados. Não dá para desfazer. O app vai fechar.",
                )
                error?.let { Text(it, color = Danger, modifier = Modifier.padding(top = 10.dp)) }
            }
        },
        confirmButton = {
            TextButton({
                working = true
                error = null
                scope.launch {
                    try {
                        app.backup.wipe() // dando certo, o Android fecha o app
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.friendly()
                        working = false
                    }
                }
            }, enabled = !working) { Text(if (working) "Apagando…" else "Apagar tudo", color = Danger) }
        },
        dismissButton = { TextButton({ asking = false }, enabled = !working) { Text("Cancelar") } },
    )
}

private val Danger = Color(0xFFF87171)

internal fun dateTime(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
