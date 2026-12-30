package com.mangaverse.mobile

import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.compose.ui.graphics.asComposePath
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.AdaptiveIconDrawable
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import android.util.Log
import kotlinx.coroutines.delay
import com.mangaverse.mobile.ui.openingKind
import com.mangaverse.mobile.ui.nextNotice
import com.mangaverse.mobile.ui.behindDoors
import com.mangaverse.mobile.ui.OpeningKind
import com.mangaverse.mobile.ui.Opening
import com.mangaverse.mobile.ui.OfflineNotice
import com.mangaverse.mobile.ui.Notice
import com.mangaverse.mobile.ui.LocalOpening
import com.mangaverse.mobile.ui.DoorsOpening
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.lifecycle.withStarted
import androidx.lifecycle.lifecycleScope
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreen
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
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

    private var askPermission by mutableStateOf(false)
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askPermission = false }

    /** Onde ficou o ícone da tela de abertura do sistema: a nossa continua dele, no mesmo lugar e tamanho. */
    private var splashIcon by mutableStateOf<Rect?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        readMotion()
        // o app é sempre escuro: hora e bateria claras mesmo com o celular no modo claro
        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT).let { enableEdgeToEdge(it, it) }
        if (savedInstanceState == null) pendingOpen.value = intent
        val notified = NOTIFICATION_EXTRAS.any(intent::hasExtra)
        val opening = Opening(openingKind(shownBefore, savedInstanceState != null, notified), Motion.OPENING_INTRO, Motion.OPENING_LIMIT)
        shownBefore = true
        askPermission = canAskNotifications()
        continueFrom(splash, opening)
        // do Android 12 em diante, voltar no Início só esconde o app; antes ele era fechado e demorava mais para reabrir
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent {
            MangaTheme { CompositionLocalProvider(LocalOpening provides opening) {
                val controller = rememberNavController()
                val nav = remember(controller) { Nav(controller) }
                CompositionLocalProvider(LocalNav provides nav) {
                    val long = { name: String -> navArgument(name) { type = NavType.LongType } }
                    MotionHost(nav) { NavHost(
                        controller, startDestination = "home", modifier = Modifier.behindDoors(opening),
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
                    // primeira abertura: boas-vindas e o guia do app (fica também no Nori do Início e em Ajustes → Guia do app)
                    var welcome by rememberSaveable { mutableStateOf(savedInstanceState == null && GuidePrefs.takeFirstOpen(this@MainActivity)) }
                    // depois de atualizar: o que mudou, uma vez só
                    var news by remember { mutableStateOf(WhatsNew.pending(this@MainActivity)) }
                    val inGuide = controller.currentBackStackEntryAsState().value?.destination?.route == "guide"
                    val notice = nextNotice(opening.done, welcome, inGuide, news.isNotEmpty(), askPermission)
                    // antes do guia: quem apagou o app e instalou de novo recupera os dados
                    val restore = rememberRestoreBackup()
                    if (notice == Notice.WELCOME) WelcomeBackDialog(onRestore = restore, onStartFresh = { nav.guide(); welcome = false })
                    if (notice == Notice.NEWS) WhatsNewDialog(news) { WhatsNew.markSeen(this@MainActivity); news = emptyList() }
                    if (notice == Notice.UPDATE) UpdatePrompt()
                    LaunchedEffect(notice) {
                        if (notice != Notice.PERMISSION) return@LaunchedEffect
                        delay(400) // o guia pode estar abrindo
                        app.notifications.askedPermission = true
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    Box(Modifier.fillMaxSize()) {
                        OfflineNotice(opening, quiet = notice != Notice.UPDATE)
                        DoorsOpening(opening, splashIcon, iconMask)
                    }
                    // para medir a abertura: `adb logcat -s MangaVerse ActivityTaskManager`
                    LaunchedEffect(Unit) {
                        snapshotFlow { opening.ready }.first { it }
                        reportFullyDrawn()
                        snapshotFlow { opening.uncovered }.first { it }
                        Log.i("MangaVerse", "Tela livre (${opening.kind})")
                    }
                    val open by pendingOpen.collectAsState()
                    LaunchedEffect(open) {
                        val i = open ?: return@LaunchedEffect
                        pendingOpen.value = null
                        handleOpen(i, nav)
                        // aberto por uma notificação: não espera o Início, só o título entrar na tela
                        if (opening.kind == OpeningKind.FADE) { withFrameNanos { }; withFrameNanos { }; opening.ready = true }
                    }
                }
            } }
        }
    }

    /** Do Android 12 em diante o sistema recorta o fundo do ícone no formato do aparelho; antes, a biblioteca usa um círculo. */
    private val iconMask by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null
        else runCatching { AdaptiveIconDrawable(ColorDrawable(0), null).iconMask.asComposePath() }.getOrNull()
    }

    /** Tira a tela do sistema da frente só depois de saber onde o ícone dela está: uma abertura só, sem emenda. */
    private fun continueFrom(splash: SplashScreen, opening: Opening) {
        splash.setOnExitAnimationListener { system ->
            val icon = runCatching { system.iconView }.getOrNull()
            if (icon != null && icon.width > 0) {
                val at = IntArray(2).also(icon::getLocationInWindow)
                splashIcon = Rect(at[0].toFloat(), at[1].toFloat(), at[0] + icon.width.toFloat(), at[1] + icon.height.toFloat())
            } else splashIcon = defaultIcon()
            if (opening.done) system.remove()
            // um quadro para a nossa logo assumir o lugar da deles
            else window.decorView.postOnAnimation { window.decorView.postOnAnimation { system.remove() } }
        }
        // algum aparelho pode não avisar: a abertura não fica esperando
        lifecycleScope.launch { withStarted { }; delay(500); if (splashIcon == null) splashIcon = defaultIcon() }
    }

    private fun defaultIcon(): Rect {
        val side = 240 * resources.displayMetrics.density
        val w = window.decorView.width.toFloat()
        val h = window.decorView.height.toFloat()
        return Rect((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2)
    }

    /** Android → Acessibilidade → Remover animações (ou a escala de animação em 0). */
    private fun readMotion() { Motion.reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }

    override fun onStart() {
        super.onStart()
        readMotion()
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

    /** Android 13+: a permissão de notificações (capítulos novos e versão nova do app) é pedida uma vez, depois da abertura. */
    private fun canAskNotifications() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !app.notifications.askedPermission &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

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
        private val NOTIFICATION_EXTRAS = listOf(EXTRA_MANGA, EXTRA_LIBRARY, EXTRA_UPDATE)
        /** O app já apareceu desde que o processo começou: voltar para ele não tem abertura. */
        private var shownBefore = false
    }
}
