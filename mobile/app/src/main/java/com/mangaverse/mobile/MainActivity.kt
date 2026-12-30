package com.mangaverse.mobile

import com.mangaverse.mobile.ui.MotionHost
import com.mangaverse.mobile.ui.Motion
import android.provider.Settings
import android.Manifest
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mangaverse.mobile.reader.ReaderScreen
import com.mangaverse.mobile.ui.DownloadsScreen
import com.mangaverse.mobile.ui.ExtensionsTab
import com.mangaverse.mobile.ui.Listing
import com.mangaverse.mobile.ui.SettingsScreen
import com.mangaverse.mobile.ui.UpdatePrompt
import com.mangaverse.mobile.ui.GlobalSearchScreen
import com.mangaverse.mobile.ui.SourceHuntScreen
import com.mangaverse.mobile.ui.ExtensionSearchScreen
import com.mangaverse.mobile.ui.GuidePrefs
import com.mangaverse.mobile.ui.GuideScreen
import com.mangaverse.mobile.ui.HomeScreen
import com.mangaverse.mobile.ui.LocalNav
import com.mangaverse.mobile.ui.MangaScreen
import com.mangaverse.mobile.ui.MangaTheme
import com.mangaverse.mobile.ui.Nav
import com.mangaverse.mobile.ui.SourceScreen
import com.mangaverse.mobile.ui.WebViewScreen
import com.mangaverse.mobile.ui.WhatsNew
import com.mangaverse.mobile.ui.WhatsNewDialog
import com.mangaverse.mobile.ui.WelcomeBackDialog
import com.mangaverse.mobile.ui.rememberRestoreBackup
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Teclas de volume repassadas ao leitor (virar página). */
    val volumeKeys = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    var volumePaging = false

    /** Intent de uma notificação ainda não tratada (abrir um título, a biblioteca ou a atualização). */
    private val pendingOpen = MutableStateFlow<Intent?>(null)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingOpen.value = intent
        askNotificationPermission()
        setContent {
            MangaTheme {
                val controller = rememberNavController()
                val nav = remember(controller) { Nav(controller) }
                CompositionLocalProvider(LocalNav provides nav) {
                    val long = { name: String -> navArgument(name) { type = NavType.LongType } }
                    MotionHost(nav) { NavHost(
                        controller, startDestination = "home",
                        enterTransition = { fadeIn(Motion.fade(Motion.SCREEN)) + slideInHorizontally(Motion.ease(Motion.SCREEN)) { it / 7 } },
                        exitTransition = { fadeOut(Motion.fade()) + slideOutHorizontally(Motion.ease(Motion.SCREEN)) { -it / 16 } },
                        popEnterTransition = { fadeIn(Motion.fade(Motion.SCREEN)) + slideInHorizontally(Motion.ease(Motion.SCREEN)) { -it / 16 } },
                        popExitTransition = { fadeOut(Motion.fade()) + slideOutHorizontally(Motion.ease(Motion.SCREEN)) { it / 7 } },
                    ) {
                        composable("home") { HomeScreen() }
                        composable("manga/{id}", listOf(long("id"))) { MangaScreen(it.arguments!!.getLong("id"), it.savedStateHandle) }
                        composable("hunt/{id}", listOf(long("id"))) { SourceHuntScreen(it.arguments!!.getLong("id")) }
                        composable(
                            "source/{id}?listing={listing}&genre={genre}",
                            listOf(
                                long("id"),
                                navArgument("listing") { type = NavType.StringType; defaultValue = Listing.POPULAR.name },
                                navArgument("genre") { type = NavType.IntType; defaultValue = -1 },
                            ),
                        ) {
                            val args = it.arguments!!
                            val listing = runCatching { Listing.valueOf(args.getString("listing").orEmpty()) }.getOrDefault(Listing.POPULAR)
                            SourceScreen(args.getLong("id"), listing, args.getInt("genre"))
                        }
                        composable("extensions") { ExtensionsTab(onBack = { controller.popBackStack() }) }
                        composable("settings") { SettingsScreen() }
                        composable("guide") {
                            GuideScreen(onDone = {
                                GuidePrefs.markSeen(this@MainActivity)
                                controller.popBackStack()
                            })
                        }
                        composable("search/{q}", listOf(navArgument("q") { type = NavType.StringType })) { GlobalSearchScreen(it.arguments!!.getString("q").orEmpty()) }
                        composable("downloads") { DownloadsScreen() }
                        composable("extsearch?q={q}", listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) {
                            ExtensionSearchScreen(it.arguments?.getString("q").orEmpty())
                        }
                        composable("web/{source}?url={url}", listOf(long("source"), navArgument("url") { type = NavType.StringType; defaultValue = "" })) {
                            WebViewScreen(it.arguments!!.getString("url").orEmpty(), it.arguments!!.getLong("source"))
                        }
                        composable("read/{id}", listOf(long("id"))) { e ->
                            // ao sair, a página do título volta para este capítulo (vale também se trocou de capítulo lendo)
                            LaunchedEffect(e) { controller.previousBackStackEntry?.savedStateHandle?.set(LAST_CHAPTER, e.arguments!!.getLong("id")) }
                            ReaderScreen(
                                e.arguments!!.getLong("id"), onBack = { controller.popBackStack() },
                                // trocar de capítulo substitui o leitor atual: "voltar" sai do leitor
                                openChapter = { id -> controller.navigate("read/$id") { popUpTo("read/{id}") { inclusive = true } } },
                                onChapterShown = { id -> controller.previousBackStackEntry?.savedStateHandle?.set(LAST_CHAPTER, id) },
                            )
                        }
                    } }
                    UpdatePrompt()
                    // primeira abertura: boas-vindas e o guia do app (fica também no Nori do Início e em Ajustes → Guia do app)
                    var welcome by rememberSaveable { mutableStateOf(savedInstanceState == null && GuidePrefs.takeFirstOpen(this@MainActivity)) }
                    // antes do guia: quem apagou o app e instalou de novo recupera os dados
                    val restore = rememberRestoreBackup()
                    if (welcome) WelcomeBackDialog(onRestore = restore, onStartFresh = { welcome = false; nav.guide() })
                    // depois de atualizar: o que mudou, uma vez só
                    var news by remember { mutableStateOf(WhatsNew.pending(this@MainActivity)) }
                    if (!welcome && news.isNotEmpty()) WhatsNewDialog(news) { WhatsNew.markSeen(this@MainActivity); news = emptyList() }
                    val open by pendingOpen.collectAsState()
                    LaunchedEffect(open) {
                        val i = open ?: return@LaunchedEffect
                        pendingOpen.value = null
                        handleOpen(i, nav)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Android → Acessibilidade → Remover animações (ou a escala de animação em 0)
        Motion.reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        // celulares que barram o trabalho em segundo plano: procura capítulos novos ao abrir, se já passou da hora
        app.notifications.checkNow(force = false)
        // avisos que ficaram para trás numa procura interrompida
        app.scope.launch { app.notifications.notifyPending() }
    }

    override fun onStop() {
        super.onStop()
        app.scope.launch { app.backup.autoSave() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingOpen.value = intent
    }

    private fun handleOpen(intent: Intent, nav: Nav) {
        when {
            intent.hasExtra(EXTRA_MANGA) -> {
                nav.homeTab("LIBRARY")
                nav.manga(intent.getLongExtra(EXTRA_MANGA, -1))
            }
            intent.hasExtra(EXTRA_LIBRARY) -> nav.homeTab("LIBRARY")
            // procura de novo para a janela "Nova versão" aparecer (o app pode ter sido aberto do zero)
            intent.hasExtra(EXTRA_UPDATE) -> app.scope.launch { app.updater.check(manual = true) }
        }
    }

    /** Android 13+: pede uma vez a permissão de notificações (capítulos novos e versão nova do app). */
    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || app.notifications.askedPermission) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        app.notifications.askedPermission = true
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (volumePaging && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            volumeKeys.tryEmit(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        /** Último capítulo aberto no leitor, guardado na tela de onde ele foi aberto. */
        const val LAST_CHAPTER = "last_chapter"
        const val EXTRA_MANGA = "open_manga"
        const val EXTRA_LIBRARY = "open_library"
        const val EXTRA_UPDATE = "open_update"
    }
}
