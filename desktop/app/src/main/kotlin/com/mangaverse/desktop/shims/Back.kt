@file:Suppress("PackageDirectoryMismatch")

package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Quem trata o "voltar" (Esc, Alt + seta, botão do mouse) antes da navegação; vale o último registrado que estiver ligado. */
object BackStack {
    class Entry(var enabled: Boolean, var action: () -> Unit)

    private val entries = ArrayList<Entry>()
    fun add(e: Entry) { entries += e }
    fun remove(e: Entry) { entries -= e }
    fun handle(): Boolean = entries.lastOrNull { it.enabled }?.let { it.action(); true } ?: false
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    val entry = remember { BackStack.Entry(enabled) { current() } }
    entry.enabled = enabled
    DisposableEffect(entry) {
        BackStack.add(entry)
        onDispose { BackStack.remove(entry) }
    }
}
