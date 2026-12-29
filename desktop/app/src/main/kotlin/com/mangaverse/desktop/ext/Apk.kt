package com.mangaverse.desktop.ext

import android.content.pm.PackageInfo
import android.os.Bundle
import com.android.apksig.ApkVerifier
import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.reader.MultiDexFileReader
import com.googlecode.dex2jar.tools.BaksmaliBaseDexExceptionHandler
import net.dongliu.apk.parser.ApkFile
import org.w3c.dom.Element
import suwayomi.tachidesk.manga.impl.util.BytecodeEditor
import xyz.nulldev.androidcompat.pm.toPackageInfo
import java.io.File
import java.net.URL
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Collections
import java.util.Enumeration
import javax.xml.parsers.DocumentBuilderFactory

/** Lê um APK de extensão como o Android faria: pacote, versão, metadados e assinatura. */
object Apk {
    fun info(file: File): PackageInfo? = runCatching {
        ApkFile(file).use { apk ->
            apk.apkMeta.toPackageInfo(file).apply {
                applicationInfo!!.metaData = metaData(apk.manifestXml)
                applicationInfo!!.publicSourceDir = file.absolutePath
            }
        }
    }.getOrNull()

    private fun metaData(manifest: String): Bundle {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest.byteInputStream())
        val nodes = doc.getElementsByTagName("meta-data")
        return Bundle().apply {
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as Element
                val name = e.getAttribute("android:name")
                val value = e.getAttribute("android:value")
                // mesmos tipos que o Android guarda, porque quem lê pede por tipo
                when (name) {
                    "tachiyomix.extensionLib" -> putFloat(name, value.toFloatOrNull() ?: 0f)
                    "tachiyomix.contentWarning", "tachiyomi.extension.nsfw" ->
                        putInt(name, value.toIntOrNull() ?: value.removePrefix("0x").toIntOrNull(16) ?: 0)
                    else -> putString(name, value)
                }
            }
        }
    }

    /** SHA-256 dos certificados, só se a assinatura conferir com o conteúdo do arquivo (alterado = lista vazia). */
    fun signatures(file: File): List<String> {
        val r = ApkVerifier.Builder(file).setMinCheckedPlatformVersion(26).build().verify()
        if (!r.isVerified) return emptyList()
        return r.signerCertificates.map { c -> MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) } }
    }

    /** Código da extensão pronto para o Java do PC. A conversão é feita uma vez por versão e fica guardada em [jarDir]. */
    fun loader(apk: File, jarDir: File, parent: ClassLoader): ClassLoader {
        val hash = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }.take(16)
        val jar = File(jarDir.apply { mkdirs() }, "${apk.nameWithoutExtension}-$hash.jar")
        if (!jar.isFile) {
            // versões antigas; no Windows a que estiver em uso não sai agora, sai na próxima vez
            jarDir.listFiles { f -> f.name.startsWith("${apk.nameWithoutExtension}-") }.orEmpty().forEach { it.delete() }
            convert(apk, jar)
        }
        return ChildFirstLoader(jar.toURI().toURL(), parent)
    }

    private fun convert(apk: File, jar: File) {
        val tmp = File(jar.path + ".tmp").apply { delete() }
        try {
            val handler = BaksmaliBaseDexExceptionHandler()
            Dex2jar.from(DexConstructors(MultiDexFileReader.open(apk.readBytes()))).withExceptionHandler(handler)
                .reUseReg(false).topoLogicalSort().skipDebug(true).optimizeSynchronized(false).printIR(false)
                .noCode(false).skipExceptions(false).dontSanitizeNames(true).computeFrames(true)
                .to(tmp.toPath())
            BytecodeEditor.fixAndroidClasses(tmp.toPath())
            copyAssets(apk, tmp)
            Files.move(tmp.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    /** As extensões leem arquivos próprios (traduções, scripts) pelo carregador de classes: vão junto para o jar. */
    private fun copyAssets(apk: File, jar: File) {
        java.nio.file.FileSystems.newFileSystem(jar.toPath(), null as ClassLoader?).use { out ->
            java.util.zip.ZipFile(apk).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && !it.name.endsWith(".dex") && !it.name.startsWith("META-INF/") && !it.name.startsWith("res/") && it.name !in SKIP }
                    .forEach { e ->
                        val target = out.getPath("/").resolve(e.name).normalize()
                        target.parent?.let(Files::createDirectories)
                        zip.getInputStream(e).use { Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING) }
                    }
            }
        }
    }

    private val SKIP = setOf("AndroidManifest.xml", "resources.arsc")
}

/**
 * Procura as classes primeiro no Java, depois na extensão e só então no app: cada extensão usa as próprias cópias das
 * bibliotecas que embute, e a API (eu.kanade.tachiyomi.*) vem do app.
 */
private class ChildFirstLoader(jar: URL, parent: ClassLoader) : URLClassLoader(arrayOf(jar), parent) {
    private val boot: ClassLoader = getPlatformClassLoader()

    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
        findLoadedClass(name)?.let { return it }
        // android.* e org.json vêm do app, nunca do módulo de sistema do Java
        try {
            return boot.loadClass(name)
        } catch (_: ClassNotFoundException) {
        }
        try {
            findClass(name)
        } catch (_: ClassNotFoundException) {
            parent.loadClass(name)
        }
    }

    override fun getResource(name: String): URL? = findResource(name) ?: parent.getResource(name)

    override fun getResources(name: String): Enumeration<URL> =
        Collections.enumeration(findResources(name).toList() + parent.getResources(name).toList())
}
