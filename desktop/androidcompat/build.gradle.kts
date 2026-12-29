import java.net.URI
import java.util.zip.ZipInputStream

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/**
 * As extensões do Tachiyomi são feitas para Android. O AndroidCompat, do Suwayomi (MPL 2.0), imita no computador as partes
 * do Android que elas usam. O código não fica copiado aqui: é baixado do repositório original, sempre neste commit.
 */
val suwayomiCommit = "5e35b798c08547df74faa56e717eb557100d3595"
val compatDir = layout.buildDirectory.dir("suwayomi-$suwayomiCommit")

val fetchCompat by tasks.registering {
    val out = compatDir
    val url = "https://codeload.github.com/Suwayomi/Suwayomi-Server/zip/$suwayomiCommit"
    inputs.property("commit", suwayomiCommit)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.apply { deleteRecursively(); mkdirs() }
        // o que depende do Chromium embutido (KCEF) fica de fora: o app usa o Edge do Windows para isso
        val skip = Regex("webkit/(Kcef\\w*|CefHelper)\\.kt$|^java/org/chromium/|^java/com/android/webview/|AndroidCompatInitializer\\.kt$")
        val roots = mapOf("AndroidCompat/src/main/" to "", "AndroidCompat/Config/src/main/" to "")
        ZipInputStream(URI(url).toURL().openStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { e ->
                val path = e.name.substringAfter('/')
                val rel = when {
                    path == "LICENSE" -> "LICENSE-suwayomi.txt"
                    path.endsWith("manga/impl/util/BytecodeEditor.kt") -> "java/suwayomi/BytecodeEditor.kt"
                    else -> roots.keys.firstOrNull { path.startsWith(it) }?.let { path.removePrefix(it) }
                } ?: return@forEach
                if (skip.containsMatchIn(rel)) return@forEach
                val file = dir.resolve(rel)
                check(file.canonicalPath.startsWith(dir.canonicalPath)) { "caminho inesperado: $rel" }
                file.parentFile.mkdirs()
                file.outputStream().use { zip.copyTo(it) }
            }
        }
    }
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(21)) } }

sourceSets.main {
    java.srcDir(fetchCompat.map { compatDir.get().dir("java") })
    resources.srcDir(fetchCompat.map { compatDir.get().dir("resources") })
}
kotlin.sourceSets.main { kotlin.srcDir(fetchCompat.map { compatDir.get().dir("java") }) }

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:none", "-nowarn"))
}

dependencies {
    api("com.github.Suwayomi:android-jar:1.0.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json-okio:1.13.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.13.0")
    api("io.insert-koin:koin-core:4.2.2")
    api("org.slf4j:slf4j-api:2.0.20")
    api("ch.qos.logback:logback-classic:1.6.8")
    api("io.github.oshai:kotlin-logging-jvm:8.0.7")
    implementation(kotlin("reflect"))
    implementation("ca.gosyer:kotlin-multiplatform-appdirs:2.0.0")
    implementation("com.typesafe:config:1.4.10")
    implementation("io.github.config4k:config4k:0.7.0")
    implementation("org.ow2.asm:asm:9.11.1")
    api("de.femtopedia.dex2jar:dex-translator:2.4.39")
    api("de.femtopedia.dex2jar:dex-tools:2.4.39")
    api("net.dongliu:apk-parser:2.6.10")
    implementation("com.github.Aliucord:axml:ed26565eb0")
    implementation("com.fasterxml.jackson.core:jackson-annotations:2.23")
    compileOnly("xmlpull:xmlpull:1.1.3.4a")
    api("com.android.tools.build:apksig:9.5.3")
    api("androidx.annotation:annotation:1.11.0")
    implementation("org.graalvm.polyglot:polyglot:25.6.5.1")
    implementation("org.graalvm.polyglot:js-community:25.6.5.1")
    implementation("com.russhwolf:multiplatform-settings-jvm:1.3.0")
    implementation("com.russhwolf:multiplatform-settings-serialization-jvm:1.3.0")
    implementation("com.ibm.icu:icu4j:79.1")
    implementation("com.twelvemonkeys.imageio:imageio-core:3.15.3")
    implementation("com.twelvemonkeys.imageio:imageio-metadata:3.15.3")
    implementation("com.twelvemonkeys.imageio:imageio-jpeg:3.15.3")
    implementation("com.twelvemonkeys.imageio:imageio-webp:3.15.3")
    implementation("com.github.usefulness:webp-imageio:0.11.0")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("org.jsoup:jsoup:1.24.1")
}
