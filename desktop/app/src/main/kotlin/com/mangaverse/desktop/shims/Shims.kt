@file:Suppress("PackageDirectoryMismatch")

package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

// No Android o Compose traz estes; no PC não existem. Com o mesmo nome e pacote, as telas do celular compilam iguais.

val LocalContext = staticCompositionLocalOf<Context> { error("Contexto não fornecido") }

class Configuration(val screenWidthDp: Int, val screenHeightDp: Int)

val LocalConfiguration = staticCompositionLocalOf { Configuration(1280, 800) }
