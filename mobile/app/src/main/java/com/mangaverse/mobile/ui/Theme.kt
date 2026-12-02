package com.mangaverse.mobile.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Cor de destaque escolhida em Ajustes → Aparência (botões, abas, barras de progresso…). */
enum class AccentColor(val label: String, val main: Color, val light: Color) {
    PURPLE("Roxo", Color(0xFF7C3AED), Color(0xFFA78BFA)),
    BLUE("Azul", Color(0xFF2563EB), Color(0xFF60A5FA)),
    CYAN("Ciano", Color(0xFF0891B2), Color(0xFF22D3EE)),
    GREEN("Verde", Color(0xFF059669), Color(0xFF34D399)),
    AMBER("Âmbar", Color(0xFFD97706), Color(0xFFFBBF24)),
    ORANGE("Laranja", Color(0xFFEA580C), Color(0xFFFB923C)),
    RED("Vermelho", Color(0xFFDC2626), Color(0xFFF87171)),
    PINK("Rosa", Color(0xFFDB2777), Color(0xFFF472B6)),
}

/** Tons do fundo e dos cartões. */
enum class BackgroundTone(val label: String, val canvas: Color, val surface1: Color, val surface2: Color, val line: Color) {
    DEFAULT("Escuro", Color(0xFF0B0B10), Color(0xFF101018), Color(0xFF1E1E2B), Color(0xFF2A2A3B)),
    AMOLED("Preto (AMOLED)", Color(0xFF000000), Color(0xFF0A0A0A), Color(0xFF1A1A1A), Color(0xFF262626)),
    NAVY("Azul-noite", Color(0xFF0B1120), Color(0xFF0F172A), Color(0xFF1E293B), Color(0xFF334155)),
}

/**
 * Tema escolhido pelo usuário. As cores ficam em estado do Compose: trocar aqui redesenha todas as telas na hora.
 * [init] é chamado no `App.onCreate`, antes de qualquer tela.
 */
object AppTheme {
    private var prefs: SharedPreferences? = null

    var accent by mutableStateOf(AccentColor.PURPLE)
        private set
    var background by mutableStateOf(BackgroundTone.DEFAULT)
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("theme", Context.MODE_PRIVATE)
        prefs = p
        accent = AccentColor.entries.firstOrNull { it.name == p.getString("accent", null) } ?: AccentColor.PURPLE
        background = BackgroundTone.entries.firstOrNull { it.name == p.getString("background", null) } ?: BackgroundTone.DEFAULT
    }

    fun updateAccent(a: AccentColor) {
        accent = a
        prefs?.edit()?.putString("accent", a.name)?.apply()
    }

    fun updateBackground(b: BackgroundTone) {
        background = b
        prefs?.edit()?.putString("background", b.name)?.apply()
    }
}

// Lidas dentro das telas: como vêm de estado do Compose, mudam junto com o tema.
val Canvas: Color get() = AppTheme.background.canvas
val Surface1: Color get() = AppTheme.background.surface1
val Surface2: Color get() = AppTheme.background.surface2
val Line: Color get() = AppTheme.background.line
val Accent: Color get() = AppTheme.accent.main
val AccentLight: Color get() = AppTheme.accent.light
val Pink = Color(0xFFF472B6)
val Muted = Color(0xFFA1A1AA)
private val OnSurface = Color(0xFFE4E4E7)

@Composable
fun MangaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.White, secondary = AccentLight, background = Canvas, surface = Surface1,
            surfaceVariant = Surface2, onSurface = OnSurface, onSurfaceVariant = Muted, outline = Line,
            surfaceContainer = Surface1, surfaceContainerHigh = Surface2, surfaceContainerHighest = Surface2,
            secondaryContainer = Accent.copy(alpha = .35f), onSecondaryContainer = Color.White,
        ),
    ) {
        // fundo e cor de texto padrão para telas que não usam Scaffold
        androidx.compose.material3.Surface(color = Canvas, contentColor = OnSurface, content = content)
    }
}
