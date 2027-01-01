plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val appVersion = "1.2.1"
val compose = "1.13.0"
val coil = "3.6.3"
val okhttp = "5.5.1"
/** Sistema de quem vai rodar: "windows-x64" no app; "linux-x64" só para os testes automáticos. */
val target = providers.gradleProperty("target").getOrElse("windows-x64")

java { toolchain { languageVersion.set(JavaLanguageVersion.of(21)) } }

/*
 * As telas, a biblioteca e a leitura são as mesmas do app Android: o código vem de ../mobile e só mudam aqui os pontos que
 * dependem do celular. Se um trecho mudar de lugar lá e a troca não encontrar mais o que substituir, a compilação para com
 * o nome do arquivo, em vez de gerar um app quebrado.
 */
class Edits(private val name: String, var text: String) {
    fun swap(old: String, new: String, all: Boolean = false) {
        check(old in text) { "$name: não achei o trecho a trocar: ${old.take(90)}" }
        text = if (all) text.replace(old, new) else text.replaceFirst(old, new)
    }
    /** Troca tudo de [from] até antes de [to] (ou até o fim do arquivo). */
    fun cut(from: String, to: String?, new: String = "") {
        val a = text.indexOf(from)
        check(a >= 0) { "$name: não achei o começo do trecho: ${from.take(90)}" }
        val b = if (to == null) text.length else text.indexOf(to, a + from.length)
        check(b > a) { "$name: não achei o fim do trecho: ${to?.take(90)}" }
        text = text.substring(0, a) + new + text.substring(b)
    }
    fun dropImports(vararg starts: String) {
        text = text.lines().filterNot { l -> starts.any { l.startsWith("import $it") } }.joinToString("\n")
    }
}

val edits: Map<String, Edits.() -> Unit> = mapOf(
    "com/mangaverse/mobile/data/Db.kt" to {
        dropImports("android.database.")
        swap("import android.content.Context\n", "import android.content.Context\nimport com.mangaverse.desktop.db.Cursor\nimport com.mangaverse.desktop.db.SQLiteDatabase\nimport com.mangaverse.desktop.db.SQLiteOpenHelper\n")
    },
    "com/mangaverse/mobile/data/Backup.kt" to {
        // só o formato do arquivo, que tem de ser igual ao do celular; onde salvar é outro (BackupManager.kt daqui)
        cut("/**\n * Backup da biblioteca, do histórico e dos ajustes.", null)
        dropImports("android.", "com.mangaverse.mobile.App", "com.mangaverse.mobile.BuildConfig", "kotlinx.coroutines")
    },
    "com/mangaverse/mobile/ext/Extensions.kt" to {
        dropImports("dalvik.", "android.os.Build")
        cut("/**\n * Procura as classes primeiro no sistema", null)
        cut("    private fun archiveInfo(file: File): PackageInfo? {", "    private fun loadFile(", "    private fun archiveInfo(file: File): PackageInfo? = com.mangaverse.desktop.ext.Apk.info(file)\n\n")
        swap("context.packageManager.getApplicationLabel(it).toString()", "it.nonLocalizedLabel?.toString().orEmpty()", all = true)
        swap("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress(\"DEPRECATION\") info.versionCode.toLong()", "@Suppress(\"DEPRECATION\") info.versionCode.toLong()")
        swap("DelegateLastPathClassLoader(app.sourceDir, null, context.classLoader)", "com.mangaverse.desktop.ext.Apk.loader(file, File(context.filesDir, \"exts-jar\"), ExtensionManager::class.java.classLoader)")
        cut("    private fun signatures(info: PackageInfo): List<String> {", "    companion object {", "    private fun signatures(info: PackageInfo): List<String> = com.mangaverse.desktop.ext.Apk.signatures(File(info.applicationInfo!!.sourceDir))\n\n")
    },
    "com/mangaverse/mobile/reader/ReaderScreen.kt" to {
        dropImports("android.app.Activity", "android.view.KeyEvent", "androidx.core.view.", "coil3.imageLoader", "androidx.compose.ui.platform.LocalView", "com.mangaverse.mobile.MainActivity")
        swap("ImageRequest.Builder(ctx)", "ImageRequest.Builder(coil3.PlatformContext.INSTANCE)", all = true)
        swap("ctx.imageLoader", "coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)")
        swap("    val view = LocalView.current\n", "")
        swap("import androidx.compose.ui.graphics.asImageBitmap\n", "")
        swap("layout.decode(k, widthPx)?.asImageBitmap()", "layout.decode(k, widthPx)")
        cut("    // ---------- tela: barras do sistema, tela ligada ----------", "    // ---------- progresso ----------", "    com.mangaverse.desktop.ui.KeepScreenOn(keepOn)\n\n")
        cut("    // teclas de volume (descer = avançar)", "    fun onTap(", """
            |    com.mangaverse.desktop.ui.ReaderKeys(
            |        vertical = mode == Mode.VERTICAL, rtl = rtl, forward = { forward() }, backward = { backward() },
            |        scroll = { dy -> scope.launch { list.animateScrollBy(viewport.height * dy) } },
            |        first = { jump(0) }, last = { jump(total - 1) },
            |        nextChapter = { nextId?.let(openChapter) }, prevChapter = { prevId?.let(openChapter) },
            |        toggleControls = { showControls(!ui) }, toggleGuided = { guided = !guided; prefs.guided = guided }, zoom = zoom, enabled = !chapterList && !settings && !modeMenu,
            |    )
            |
            |""".trimMargin())
        swap(".readerTaps(::onTap, ::onDoubleTap)\n", ".readerTaps(::onTap, ::onDoubleTap)\n            .then(com.mangaverse.desktop.ui.readerWheel(mode == Mode.VERTICAL, zoom, { forward() }, { backward() }))\n")
        swap("                Toggle(\"Virar página com as teclas de volume\", volumeKeys) { volumeKeys = it; prefs.volumeKeys = it }\n", "")
        swap("Gestos: pinça ou toque duplo para zoom ·", "Teclado: setas, espaço e Page Up/Down viram a página; Ctrl + setas troca de capítulo; O esconde as opções; Q liga o quadro a quadro; F11 é tela cheia; Esc volta. Ctrl + roda do mouse ou clique duplo dá zoom ·")
    },
    "com/mangaverse/mobile/reader/ReaderExtras.kt" to {
        swap("ImageRequest.Builder(ctx)", "ImageRequest.Builder(coil3.PlatformContext.INSTANCE)")
    },
    "com/mangaverse/mobile/ui/CoverPixels.kt" to {
        dropImports("coil3.imageLoader", "coil3.request.allowHardware")
        swap("ImageRequest.Builder(context)", "ImageRequest.Builder(coil3.PlatformContext.INSTANCE)")
        swap(".allowHardware(false)", "")
        swap("context.imageLoader", "coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)")
        swap("image.asPainter(context)", "image.asPainter(coil3.PlatformContext.INSTANCE)")
    },
    "com/mangaverse/mobile/ui/Network.kt" to {
        dropImports("android.net.")
        cut("    val manager = context", "}", "    return com.mangaverse.desktop.ui.offline()\n")
    },
    "com/mangaverse/mobile/ui/CatalogScreens.kt" to {
        // o mouse não arrasta o destaque sozinho
        swap("            state = pager, contentPadding", "            modifier = Modifier.then(com.mangaverse.desktop.ui.pagerDrag(pager)), state = pager, contentPadding")
    },
    "com/mangaverse/mobile/ui/HomeScreen.kt" to {
        cut("private enum class Tab(", "@Composable\nfun DownloadsAction(")
        listOf("LibraryTab(", "HistoryTab(", "BrowseTab(").forEach { swap("private fun $it", "internal fun $it") }
        // "aviso bloqueado" é uma situação do Android
        swap("                    ChapterAlertsBlocked()\n", "")
        cut("/** Aviso na biblioteca quando o Android", "private fun sortLibrary(")
    },
    "com/mangaverse/mobile/ui/OtherScreens.kt" to {
        cut("/**\n * Navegador interno", null)
        dropImports("android.", "androidx.activity.", "androidx.compose.ui.viewinterop.")
        swap("Mantenha o app aberto enquanto baixa: o Android pode interromper downloads em segundo plano.", "Mantenha o MangaVerse aberto enquanto baixa.")
    },
    "com/mangaverse/mobile/ui/BackupUi.kt" to {
        dropImports("android.", "androidx.activity.")
        cut("/** Abre o seletor de arquivos já em", "/** Devolve a ação")
        swap("fun restore(uri: Uri)", "fun restore(uri: java.io.File)")
        cut("    val picker = rememberLauncher", "    if (working)")
        cut("    return { runCatching { picker.launch", "}\n\n/** Primeira abertura", "    return { com.mangaverse.desktop.ui.pickBackup()?.let(::restore) }\n")
        swap("Já usava o MangaVerse?", "Já usa o MangaVerse no celular?")
        cut("                \"Recupere a biblioteca,", "            )\n        },\n        confirmButton = { Button(onRestore)", """
            |                "Traga a biblioteca, o histórico e os ajustes: copie para o computador o arquivo “MangaVerse-backup” mais recente da " +
            |                    "pasta Documentos/${'$'}{BackupManager.FOLDER} do celular e escolha-o aqui. Serve também para o backup deste computador.",
            |""".trimMargin())
        swap("confirmButton = { Button(onRestore) { Text(\"Recuperar\") } }", "confirmButton = { Button(onRestore) { Text(\"Escolher arquivo\") } }")
        swap("Não dá para desfazer. O app vai fechar.", "Não dá para desfazer. O app vai reabrir vazio.")
        swap("app.backup.wipe() // dando certo, o Android fecha o app", "app.backup.wipe() // dando certo, o app fecha")
    },
    "com/mangaverse/mobile/ui/UpdateScreens.kt" to {
        dropImports("android.", "androidx.activity.", "androidx.core.")
        cut("        is State.NeedsPermission -> AlertDialog(", "        is State.Failed ->")
        swap("                    is State.NeedsPermission -> \"Falta permitir que o MangaVerse instale apps.\"\n", "")
        cut("/** Avisos de capítulos novos (biblioteca)", "@Composable\nprivate fun ToggleRow(")
        swap("            NotificationSettings()\n", "            NotificationSettings()\n            BackupSettings()\n")
        swap("private fun ToggleRow(", "internal fun ToggleRow(")
        swap("Quando houver versão nova, já baixa e instala. Na primeira vez o Android pede para confirmar; depois, a partir do Android 12, instala sem perguntar.", "Quando houver versão nova, já baixa, fecha e reabre o MangaVerse atualizado.")
    },
    "com/mangaverse/mobile/ui/WhatsNew.kt" to {
        cut("    val versions = listOf(", "    // arquivo próprio, fora do backup", "    val versions = DESKTOP_VERSIONS\n\n")
        cut("        val info = ctx.packageManager", "            .also { if", "        return pending(versions, seen, current, updated = false)\n")
    },
    "com/mangaverse/mobile/ui/Ink.kt" to {
        swap("FontFamily(android.graphics.Typeface.create(\"sans-serif-condensed\", android.graphics.Typeface.BOLD))", "com.mangaverse.desktop.ui.CONDENSED")
    },
    "com/mangaverse/mobile/ui/Common.kt" to {
        swap("ImageRequest.Builder(context)", "ImageRequest.Builder(coil3.PlatformContext.INSTANCE)")
    },
    "com/mangaverse/mobile/ui/MangaScreen.kt" to {
        swap(", decorFitsSystemWindows = false", "")
    },
    "com/mangaverse/mobile/ui/GuideScreen.kt" to {
        swap("ficam no celular", "ficam neste computador")
        cut("        val info = ctx.packageManager", "    }\n", "        return true\n")
        swap("Deslize a capa para ver o próximo destaque ou toque nela", "Arraste a capa para ver o próximo destaque ou clique nela")
        swap("toque na lupa do teclado", "aperte Enter")
        swap("(pinça ou toque duplo para zoom)", "(clique duplo para zoom)")
        swap("Toque duplo ou pinça para zoom. As teclas de volume também viram a página.", "Clique duplo ou Ctrl + roda do mouse para zoom. As setas e o espaço também viram a página, e F11 é tela cheia.")
        swap("Segure um capítulo", "Segure o clique em um capítulo")
    },
)

/** "Toque em…" vira "Clique em…" só dentro dos textos das telas. */
fun desktopWords(s: String): String = Regex("\"(?:[^\"\\\\]|\\\\.)*\"").replace(s) { m ->
    m.value.replace("Toque ", "Clique ").replace("toque ", "clique ").replace("Tocar ", "Clicar ").replace("do aparelho", "do computador").replace("no aparelho", "no computador")
}

val sharedDir = layout.buildDirectory.dir("shared")
val shareMobile by tasks.registering {
    val src = rootDir.resolve("../mobile/app/src/main/java")
    // têm versão própria em src/main/kotlin
    val own = Regex(
        "com/mangaverse/mobile/(App|MainActivity)\\.kt|com/mangaverse/mobile/(notify|update)/.*|com/mangaverse/mobile/reader/(SiteReader|TallPages)\\.kt|" +
            "eu/kanade/tachiyomi/network/(NetworkHelper|interceptor/(CloudflareInterceptor|WebViewInterceptor))\\.kt",
    )
    inputs.dir(src)
    inputs.file(buildFile)
    outputs.dir(sharedDir)
    doLast {
        val out = sharedDir.get().asFile.apply { deleteRecursively() }
        val pending = edits.keys.toMutableSet()
        src.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(src).invariantSeparatorsPath
            if (own.matches(rel)) return@forEach
            var text = f.readText()
            edits[rel]?.let { e -> text = Edits(rel, text).apply(e).text; pending -= rel }
            if (rel.startsWith("com/mangaverse/mobile/ui/") || rel.startsWith("com/mangaverse/mobile/reader/")) {
                text = desktopWords(text)
                // listas com barra de rolagem e fileiras que andam com o mouse
                text = text.replace("import androidx.compose.foundation.lazy.LazyRow\n", "import com.mangaverse.desktop.ui.LazyRow\n")
                    .replace("import androidx.compose.foundation.horizontalScroll\n", "import com.mangaverse.desktop.ui.horizontalScroll\n")
                    .replace("import androidx.compose.foundation.lazy.grid.LazyVerticalGrid\n", "import com.mangaverse.desktop.ui.LazyVerticalGrid\n")
                    .replace("GridCells.Adaptive(108.dp)", "GridCells.Adaptive(150.dp)")
                if (!rel.endsWith("ReaderScreen.kt")) text = text.replace("import androidx.compose.foundation.lazy.LazyColumn\n", "import com.mangaverse.desktop.ui.LazyColumn\n")
            }
            out.resolve(rel).apply { parentFile.mkdirs() }.writeText(text)
        }
        check(pending.isEmpty()) { "arquivos que não existem mais no app Android: $pending" }
    }
}

val generatedDir = layout.buildDirectory.dir("generated/version")
val writeVersion by tasks.registering {
    val v = appVersion
    inputs.property("v", v)
    outputs.dir(generatedDir)
    doLast {
        val code = v.split('.').map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }
        generatedDir.get().file("com/mangaverse/mobile/BuildConfig.kt").asFile.apply { parentFile.mkdirs() }.writeText(
            "package com.mangaverse.mobile\n\nobject BuildConfig {\n    const val VERSION_NAME = \"$v\"\n    const val VERSION_CODE = $code\n    const val UPDATE_REPO = \"lucas-mcarvalho/mangaverse\"\n}\n",
        )
    }
}

kotlin {
    // as regras do código compartilhado são conferidas pelos mesmos testes do celular
    sourceSets.test { kotlin.srcDir(rootDir.resolve("../mobile/app/src/test/java")); kotlin.exclude("**/SiteReaderTest.kt") }
    sourceSets.main {
        kotlin.srcDir(shareMobile)
        kotlin.srcDir(writeVersion)
    }
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.ui.ExperimentalComposeUiApi", "kotlinx.serialization.ExperimentalSerializationApi",
        )
        suppressWarnings.set(true)
    }
}
// só a imagem do mascote; o resto dos recursos do Android não serve aqui
tasks.processResources { from(rootDir.resolve("../mobile/app/src/main/res/drawable-nodpi")) { into("mobile") } }

dependencies {
    // antes do android-jar: as classes de verdade têm de vir antes dos moldes vazios do Android
    implementation(project(":androidcompat"))

    implementation("org.jetbrains.compose.desktop:desktop-jvm-$target:$compose")
    implementation("org.jetbrains.compose.material3:material3:$compose")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.10.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("io.coil-kt.coil3:coil-compose:$coil")
    implementation("io.coil-kt.coil3:coil-network-okhttp:$coil")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("net.java.dev.jna:jna-platform:5.17.0")

    // o que as extensões esperam encontrar no app (as mesmas versões do Android)
    implementation("com.squareup.okhttp3:okhttp:$okhttp")
    implementation("com.squareup.okhttp3:okhttp-brotli:$okhttp")
    implementation("com.squareup.okhttp3:okhttp-zstd:$okhttp")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:$okhttp")
    implementation("com.squareup.zstd:zstd-kmp-okio:0.4.0")
    implementation("uy.kohesive.injekt:injekt-core:1.16.1")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("org.jsoup:jsoup:1.24.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:$compose")
}

tasks.test {
    maxHeapSize = "1500m"
    // pasta de dados à parte: os testes não encostam na biblioteca de verdade
    systemProperty("mangaverse.data", layout.buildDirectory.dir("test-data").get().asFile.absolutePath)
    systemProperty("kotlinx.coroutines.fast.service.loader", "false") // como no launcher.c
    systemProperty("telas", layout.buildDirectory.dir("telas").get().asFile.absolutePath)
    systemProperty("online", providers.gradleProperty("online").getOrElse("false"))
    testLogging { showStandardStreams = true; events("passed", "failed", "skipped") }
    outputs.upToDateWhen { false }
}

/** Todos os .jar do app, na ordem do classpath, prontos para o instalador (ver ../build.sh). */
val stage by tasks.registering {
    val jars = files(tasks.jar, configurations.runtimeClasspath)
    val dir = layout.buildDirectory.dir("stage").get().asFile
    val info = layout.buildDirectory.get().asFile
    val version = appVersion
    inputs.files(jars)
    outputs.dir(dir)
    doLast {
        dir.deleteRecursively()
        dir.mkdirs()
        // numerados: há bibliotecas diferentes com arquivos de mesmo nome (compose "runtime" do Google e da JetBrains)
        val names = jars.files.filter { it.isFile }.mapIndexed { i, f -> "%03d-%s".format(i, f.name).also { f.copyTo(dir.resolve(it)) } }
        info.resolve("classpath.txt").writeText(names.joinToString("\n"))
        info.resolve("version.txt").writeText(version)
    }
}
