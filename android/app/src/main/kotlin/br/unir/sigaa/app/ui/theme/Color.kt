package br.unir.sigaa.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * Paleta oficial de 12 cores do SIGAA UNIR (`/shared/beta/css/tema1.css` .. `tema12.css`).
 * Sincronizável bidirecionalmente com o perfil do usuário no portal web.
 */
enum class SigaaColorTheme(
    val sigaaId: Int,
    val label: String,
    val primaryHex: Color,
    val darkAccentHex: Color,
) {
    ROSA(1, "Rosa", Color(0xFFDC4FAD), Color(0xFFA83D84)),
    CARMIM(2, "Carmim", Color(0xFFAC193D), Color(0xFF8C1432)),
    CORAL(3, "Coral", Color(0xFFDD4726), Color(0xFFB0371D)),
    LARANJA(4, "Laranja", Color(0xFFFF8F32), Color(0xFFC46B1E)),
    VERDE_LIMA(5, "Verde Lima", Color(0xFF72A600), Color(0xFF537800)),
    VERDE_UNIR(6, "Verde UNIR", Color(0xFF008A17), Color(0xFF006B12)),
    TURQUESA(7, "Turquesa", Color(0xFF3E8E97), Color(0xFF2D6D74)),
    AZUL_CELESTE(8, "Azul Celeste", Color(0xFF0072C6), Color(0xFF005694)),
    AZUL_SIGAA(9, "Azul SIGAA", Color(0xFF404E82), Color(0xFF2A3663)),
    ROXO(10, "Roxo", Color(0xFF8C0095), Color(0xFF5A0061)),
    BORDO(11, "Bordô", Color(0xFF6B2A0C), Color(0xFF4A1B05)),
    GRAFITE(12, "Grafite", Color(0xFF34383D), Color(0xFF1F2226));

    companion object {
        fun fromSigaaId(id: Int?): SigaaColorTheme =
            entries.firstOrNull { it.sigaaId == id } ?: AZUL_SIGAA
    }
}

/**
 * Gera um ColorScheme Material 3 Expressive equilibrado (Claro ou Escuro) a partir de qualquer
 * uma das 12 cores oficiais do SIGAA UNIR, garantindo contraste legível em todos os containers.
 */
fun buildSigaaColorScheme(theme: SigaaColorTheme, darkTheme: Boolean): ColorScheme {
    val seed = theme.primaryHex
    val deep = theme.darkAccentHex
    val neutralTint = lerp(Color(0xFF646B6E), seed, 0.22f)
    val tertiarySeed = when (theme) {
        SigaaColorTheme.VERDE_UNIR, SigaaColorTheme.VERDE_LIMA, SigaaColorTheme.TURQUESA -> Color(0xFF7B5700)
        SigaaColorTheme.AZUL_CELESTE, SigaaColorTheme.AZUL_SIGAA -> Color(0xFF006B5B)
        SigaaColorTheme.ROSA, SigaaColorTheme.ROXO, SigaaColorTheme.CARMIM -> Color(0xFF3B6470)
        else -> Color(0xFF355C7D)
    }

    return if (!darkTheme) {
        val primary = if (seed.luminance() > 0.36f) deep else seed
        val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF1A1C1E) else Color.White
        val primaryContainer = lerp(Color.White, seed, 0.20f)
        val onPrimaryContainer = lerp(Color.Black, deep, 0.38f)

        val secondary = lerp(Color(0xFF4B555B), deep, 0.45f)
        val secondaryContainer = lerp(Color.White, seed, 0.13f)
        val onSecondaryContainer = lerp(Color.Black, deep, 0.32f)

        val tertiary = tertiarySeed
        val tertiaryContainer = lerp(Color.White, tertiarySeed, 0.22f)
        val onTertiaryContainer = lerp(Color.Black, tertiarySeed, 0.35f)

        val bg = lerp(Color(0xFFFCFCFD), seed, 0.025f)
        val surfLowest = Color.White
        val surfLow = lerp(Color(0xFFF6F7F8), seed, 0.045f)
        val surf = lerp(Color(0xFFF0F2F4), seed, 0.065f)
        val surfHigh = lerp(Color(0xFFEAECEF), seed, 0.085f)
        val surfHighest = lerp(Color(0xFFE3E6EA), seed, 0.105f)

        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = Color.White,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = Color(0xFFBA1A1A),
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
            background = bg,
            onBackground = Color(0xFF191C1D),
            surface = bg,
            onSurface = Color(0xFF191C1D),
            surfaceVariant = lerp(Color(0xFFE0E3E6), seed, 0.09f),
            onSurfaceVariant = Color(0xFF42474A),
            outline = lerp(Color(0xFF72787B), neutralTint, 0.25f),
            outlineVariant = lerp(Color(0xFFC2C7CB), seed, 0.12f),
            surfaceContainerLowest = surfLowest,
            surfaceContainerLow = surfLow,
            surfaceContainer = surf,
            surfaceContainerHigh = surfHigh,
            surfaceContainerHighest = surfHighest,
        )
    } else {
        val primary = if (theme == SigaaColorTheme.GRAFITE) Color(0xFFD0D5DB) else lerp(seed, Color.White, 0.42f)
        val onPrimary = lerp(Color.Black, deep, 0.28f)
        val primaryContainer = if (theme == SigaaColorTheme.GRAFITE) Color(0xFF3E4248) else lerp(Color(0xFF141719), deep, 0.65f)
        val onPrimaryContainer = lerp(Color.White, seed, 0.22f)

        val secondary = lerp(Color(0xFFB4BEC4), primary, 0.35f)
        val secondaryContainer = lerp(Color(0xFF1D2225), deep, 0.40f)
        val onSecondaryContainer = lerp(Color.White, seed, 0.16f)

        val tertiary = lerp(tertiarySeed, Color.White, 0.48f)
        val tertiaryContainer = lerp(Color(0xFF1B1E20), tertiarySeed, 0.55f)
        val onTertiaryContainer = lerp(Color.White, tertiarySeed, 0.20f)

        val bg = lerp(Color(0xFF101214), seed, 0.04f)
        val surfLowest = lerp(Color(0xFF0A0C0D), seed, 0.03f)
        val surfLow = lerp(Color(0xFF171A1C), seed, 0.055f)
        val surf = lerp(Color(0xFF1C2023), seed, 0.07f)
        val surfHigh = lerp(Color(0xFF252A2E), seed, 0.085f)
        val surfHighest = lerp(Color(0xFF2F353A), seed, 0.10f)

        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = Color(0xFF161D20),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = Color(0xFF1D1708),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            background = bg,
            onBackground = Color(0xFFE2E4E6),
            surface = bg,
            onSurface = Color(0xFFE2E4E6),
            surfaceVariant = lerp(Color(0xFF3E4448), seed, 0.10f),
            onSurfaceVariant = Color(0xFFC1C7CB),
            outline = Color(0xFF8B9196),
            outlineVariant = lerp(Color(0xFF3E4448), seed, 0.12f),
            surfaceContainerLowest = surfLowest,
            surfaceContainerLow = surfLow,
            surfaceContainer = surf,
            surfaceContainerHigh = surfHigh,
            surfaceContainerHighest = surfHighest,
        )
    }
}
