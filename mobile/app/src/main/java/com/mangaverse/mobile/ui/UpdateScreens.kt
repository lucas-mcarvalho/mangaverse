package com.mangaverse.mobile.ui

import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.mangaverse.mobile.notify.Notifications
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.annotation.SuppressLint
import android.net.Uri
import android.os.PowerManager
import com.mangaverse.mobile.app
import com.mangaverse.mobile.update.AppRelease
import com.mangaverse.mobile.update.AppUpdater.State
import kotlinx.coroutines.launch

private fun sizeText(bytes: Long) = if (bytes > 0) " (%.1f MB)".format(bytes / 1_048_576.0) else ""

/**
 * Avisos de atualização por cima de qualquer tela: janela quando há versão nova (ou falta permissão) e um cartão com o
 * progresso enquanto baixa/instala.
 */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    val updater = ctx.app.updater
    val state by updater.state.collectAsState()

    when (val s = state) {
        is State.Available -> ReleaseDialog(
            s.release,
            onUpdate = { updater.downloadAndInstall(s.release) },
            onLater = { updater.dismiss() },
            onSkip = { updater.skip(s.release) },
        )
        is State.NeedsPermission -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text("Permitir atualizações") },
            text = {
                Text(
                    "Para o MangaVerse instalar a versão ${s.release.version} sozinho, o Android precisa que você permita " +
                        "“Instalar apps desconhecidos” para ele. É só ligar a opção e voltar aqui.",
                )
            },
            confirmButton = {
                TextButton({ ctx.startActivity(updater.permissionIntent()) }) { Text("Abrir ajustes") }
                TextButton({ updater.downloadAndInstall(s.release) }) { Text("Já permiti") }
            },
            dismissButton = { TextButton({ updater.dismiss() }) { Text("Depois") } },
        )
        is State.Failed -> if (s.release != null) AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text("A atualização falhou") },
            text = { Text(s.message) },
            confirmButton = { TextButton({ updater.downloadAndInstall(s.release) }) { Text("Tentar de novo") } },
            dismissButton = { TextButton({ updater.dismiss() }) { Text("Fechar") } },
        )
        is State.Downloading, is State.Installing -> Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 88.dp), contentAlignment = Alignment.BottomCenter) {
            val (title, progress) = when (s) {
                is State.Downloading -> "Baixando a versão ${s.release.version}…" to s.progress
                is State.Installing -> "Instalando a versão ${s.release.version}…" to null
            }
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.SystemUpdate, null, tint = AccentLight)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (progress != null) {
                        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(top = 6.dp), color = AccentLight)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = AccentLight)
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun ReleaseDialog(release: AppRelease, onUpdate: () -> Unit, onLater: () -> Unit, onSkip: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        icon = { Icon(Icons.Default.SystemUpdate, null, tint = AccentLight) },
        title = { Text("Nova versão ${release.version}") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text("Você está na versão ${LocalContext.current.app.updater.currentVersion}.", color = Muted, fontSize = 13.sp)
                if (release.notes.isNotBlank()) Text(release.notes, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { Button(onUpdate) { Text("Atualizar${sizeText(release.size)}") } },
        dismissButton = {
            Row {
                TextButton(onSkip) { Text("Pular versão", color = Muted) }
                TextButton(onLater) { Text("Depois") }
            }
        },
    )
}

/** Ajustes gerais: atualizações do app e onde fica o modo +18. */
@Composable
fun SettingsScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val updater = app.updater
    val state by updater.state.collectAsState()
    val settings by updater.settings.collectAsState()
    val extSettings by app.extensions.settings.collectAsState()
    var news by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            title = { Text("Ajustes", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppearanceSettings()

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { nav.guide() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.HelpOutline, null, tint = AccentLight)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Guia do app", fontWeight = FontWeight.SemiBold)
                    Text("Como instalar fontes, pesquisar, ler, baixar e usar a biblioteca.", color = Muted, fontSize = 12.sp)
                }
            }

            Text("Atualizações do app", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
                Text("MangaVerse ${updater.currentVersion}", fontWeight = FontWeight.SemiBold)
                val status = when (val s = state) {
                    State.Idle -> "As versões novas são procuradas nas Releases do GitHub do projeto."
                    State.Checking -> "Procurando…"
                    State.UpToDate -> "Você já está na versão mais nova."
                    is State.Available -> "Versão ${s.release.version} disponível."
                    is State.Downloading -> "Baixando a versão ${s.release.version}… ${(s.progress * 100).toInt()}%"
                    is State.Installing -> "Instalando a versão ${s.release.version}…"
                    is State.NeedsPermission -> "Falta permitir que o MangaVerse instale apps."
                    is State.Failed -> s.message
                }
                Text(status, color = if (state is State.Failed) Color(0xFFF87171) else Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val busy = state is State.Checking || state is State.Downloading || state is State.Installing
                    val available = (state as? State.Available)?.release
                    if (available != null) {
                        Button({ updater.downloadAndInstall(available) }) { Text("Atualizar para ${available.version}") }
                    } else {
                        OutlinedButton({ scope.launch { updater.check(manual = true) } }, enabled = !busy) { Text("Procurar atualização") }
                    }
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentLight)
                    TextButton({ news = true }) { Text("O que mudou") }
                }
            }
            if (news) WhatsNewDialog(WhatsNew.versions) { news = false }
            ToggleRow(
                "Procurar ao abrir o app", "Confere se há versão nova (no máximo a cada 6 horas).", settings.checkOnStart,
            ) { updater.updateSettings(settings.copy(checkOnStart = it)) }
            ToggleRow(
                "Baixar e instalar sozinho",
                "Quando houver versão nova, já baixa e instala. Na primeira vez o Android pede para confirmar; depois, a partir do Android 12, instala sem perguntar.",
                settings.autoInstall, enabled = settings.checkOnStart,
            ) { updater.updateSettings(settings.copy(autoInstall = it)) }

            NotificationSettings()

            Text("Conteúdo", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { nav.extensions() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Modo +18: " + if (extSettings.adultMode) "ligado" else "desligado", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Extensões de hentai/conteúdo adulto ficam separadas e só funcionam com o modo ligado. Muda em Extensões → ícone de ajustes.",
                        color = Muted, fontSize = 12.sp,
                    )
                }
            }

            WipeDataSettings()
        }
    }
}

/** Cor de destaque e tom do fundo; mudam o app inteiro na hora. */
@Composable
private fun AppearanceSettings() {
    Text("Aparência", fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text("Cor do tema", fontWeight = FontWeight.SemiBold)
        Text("Botões, abas, barras de progresso e destaques.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
        AccentSwatches(Modifier.fillMaxWidth())
        Text("Fundo", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val spread = LocalNav.current.theme
            BackgroundTone.entries.forEach { b ->
                val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
                val selected = AppTheme.background == b
                // amostra do fundo: o tom da tela com um "cartão" por cima
                Column(
                    Modifier.weight(1f).onPlaced { here[0] = it }.clip(RoundedCornerShape(10.dp)).background(b.canvas)
                        .border(2.dp, if (selected) AccentLight else b.line, RoundedCornerShape(10.dp))
                        .clickable { spread.from(here[0]?.rectInRoot()?.center ?: Offset.Zero) { AppTheme.updateBackground(b) } }.padding(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)).background(b.surface2))
                    Text(b.label, fontSize = 12.sp, maxLines = 1, color = if (selected) Color.White else Muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

/** Avisos de capítulos novos (biblioteca) e de versão nova do app, verificados de tempos em tempos com o app fechado. */
@Composable
private fun NotificationSettings() {
    val ctx = LocalContext.current
    val notifications = ctx.app.notifications
    val settings by notifications.settings.collectAsState()
    // relê a permissão quando a tela volta (o usuário pode ter mudado nos ajustes do Android)
    var allowed by remember { mutableStateOf(notifications.canNotifyChapters()) }
    val power = remember { ctx.getSystemService(PowerManager::class.java) }
    var unrestricted by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(ctx.packageName)) }
    val lastCheck by notifications.lastCheck.collectAsState()
    val checking by remember { notifications.checking }.collectAsState(false)
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = notifications.canNotifyChapters()
        unrestricted = power.isIgnoringBatteryOptimizations(ctx.packageName)
        onPauseOrDispose { }
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = notifications.canNotifyChapters() }

    Text("Notificações", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
    if (!allowed) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
            Text("Notificações bloqueadas", fontWeight = FontWeight.SemiBold)
            Text("Permita as notificações do MangaVerse para receber os avisos abaixo.", color = Muted, fontSize = 12.sp)
            OutlinedButton(
                {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                        !notifications.askedPermissionTwice
                    ) {
                        notifications.askedPermissionTwice = true
                        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                Modifier.padding(top = 8.dp),
            ) { Text("Permitir notificações") }
        }
    }
    ToggleRow(
        "Capítulos novos", "Avisa quando sai capítulo novo de um título da sua biblioteca.", settings.chapters,
    ) { notifications.updateSettings(settings.copy(chapters = it)) }
    ToggleRow(
        "Versão nova do app", "Avisa quando há uma atualização do MangaVerse nas Releases do GitHub.", settings.appUpdates,
    ) { notifications.updateSettings(settings.copy(appUpdates = it)) }
    Column {
        Text("Procurar a cada", color = if (settings.chapters || settings.appUpdates) Color.Unspecified else Muted)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Notifications.INTERVALS.forEach { h ->
                Pill("$h h", settings.intervalHours == h) { notifications.updateSettings(settings.copy(intervalHours = h)) }
            }
        }
        Text("Só com internet. O Android pode adiar um pouco para economizar bateria. Se atrasar, o app procura ao ser aberto.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text(if (lastCheck.at > 0) "Última procura: ${dateTime(lastCheck.at)}" else "Nenhuma procura feita ainda", fontWeight = FontWeight.SemiBold)
        if (lastCheck.summary.isNotBlank()) Text(lastCheck.summary, color = Muted, fontSize = 12.sp)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ notifications.checkNow(force = true) }, enabled = !checking && settings.chapters) { Text(if (checking) "Procurando…" else "Procurar agora") }
            if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentLight)
        }
    }
    if (!unrestricted) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
        Text("Economia de bateria ligada", fontWeight = FontWeight.SemiBold)
        Text("O Android pode atrasar ou impedir os avisos com o app fechado. Permita o uso sem restrição para recebê-los na hora.", color = Muted, fontSize = 12.sp)
        OutlinedButton(
            {
                @SuppressLint("BatteryLife") // o app é instalado por fora da Play Store e depende disto para avisar
                val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", ctx.packageName, null))
                runCatching { ctx.startActivity(ask) }.onFailure { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            },
            Modifier.padding(top = 8.dp),
        ) { Text("Permitir em segundo plano") }
    }
}

@Composable
private fun ToggleRow(title: String, text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (enabled) Color.Unspecified else Muted)
            Text(text, color = Muted, fontSize = 12.sp)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}
