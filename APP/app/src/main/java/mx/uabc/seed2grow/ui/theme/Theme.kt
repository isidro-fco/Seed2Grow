package mx.uabc.seed2grow.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import mx.uabc.seed2grow.R

/*
 * Tema "Seed2Grow · Rediseño" (Figma). Los nombres de los colores siguen las
 * variables del diseño (color/bg, color/surface, color/primary, ...).
 */

/** Paleta del diseño. Cada medición tiene su color y su "container" (fondo suave). */
@Immutable
data class ColoresS2G(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val nav: Color,
    val border: Color,
    val text: Color,
    val textMuted: Color,
    val textSubtle: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val temp: Color,
    val tempContainer: Color,
    val humidity: Color,
    val humidityContainer: Color,
    val pressure: Color,
    val pressureContainer: Color,
    val light: Color,
    val lightContainer: Color,
    val soil: Color,
    val soilContainer: Color,
    val oscuro: Boolean,
)

private val Claros = ColoresS2G(
    bg = Color(0xFFF3F5EE),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFEBF0E5),
    nav = Color(0xFFFFFFFF),
    border = Color(0xFFDCE3D4),
    text = Color(0xFF15211A),
    textMuted = Color(0xFF5A6A5F),
    textSubtle = Color(0xFF87958B),
    primary = Color(0xFF2E7D4F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4EEDC),
    onPrimaryContainer = Color(0xFF0D3B21),
    danger = Color(0xFFC2413A),
    dangerContainer = Color(0xFFF9DEDB),
    temp = Color(0xFFD9792A),
    tempContainer = Color(0xFFFBE8D6),
    humidity = Color(0xFF2A7FC0),
    humidityContainer = Color(0xFFDCECF8),
    pressure = Color(0xFF6B5BB5),
    pressureContainer = Color(0xFFE7E3F7),
    light = Color(0xFFC99A0E),
    lightContainer = Color(0xFFF8EFC9),
    soil = Color(0xFF8A6440),
    soilContainer = Color(0xFFEFE4D8),
    oscuro = false,
)

private val Oscuros = ColoresS2G(
    bg = Color(0xFF0D1310),
    surface = Color(0xFF151D18),
    surface2 = Color(0xFF1C2620),
    nav = Color(0xFF121A15),
    border = Color(0xFF28342D),
    text = Color(0xFFE5EEE7),
    textMuted = Color(0xFF97A79C),
    textSubtle = Color(0xFF6C7C71),
    primary = Color(0xFF7DD49A),
    onPrimary = Color(0xFF06301A),
    primaryContainer = Color(0xFF1E4A30),
    onPrimaryContainer = Color(0xFFC6F0D2),
    danger = Color(0xFFF28B82),
    dangerContainer = Color(0xFF3D1C1A),
    temp = Color(0xFFF2A65A),
    tempContainer = Color(0xFF3A2716),
    humidity = Color(0xFF6CB6EE),
    humidityContainer = Color(0xFF16293A),
    pressure = Color(0xFFB1A5F0),
    pressureContainer = Color(0xFF262141),
    light = Color(0xFFF2CC4C),
    lightContainer = Color(0xFF352D12),
    soil = Color(0xFFCFA27A),
    soilContainer = Color(0xFF33281E),
    oscuro = true,
)

/* ------------------------------- Tipografía ------------------------------- */

val Manrope = FontFamily(
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

val JetBrainsMono = FontFamily(Font(R.font.jetbrains_mono_medium, FontWeight.Medium))

/** Estilos de texto del diseño (mismos nombres que en Figma). */
@Immutable
data class TextosS2G(
    val display: TextStyle,
    val headline: TextStyle,
    val value: TextStyle,
    val title: TextStyle,
    val bodyStrong: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
    val overline: TextStyle,
    val mono: TextStyle,
)

private fun estilo(peso: FontWeight, tam: Int, alto: Int, espaciado: Double = 0.0) = TextStyle(
    fontFamily = Manrope,
    fontWeight = peso,
    fontSize = tam.sp,
    lineHeight = alto.sp,
    letterSpacing = espaciado.sp,
)

private val Textos = TextosS2G(
    display = estilo(FontWeight.ExtraBold, 44, 48, -1.5),
    headline = estilo(FontWeight.ExtraBold, 26, 32, -0.5),
    value = estilo(FontWeight.ExtraBold, 28, 32, -0.6),
    title = estilo(FontWeight.Bold, 17, 24, -0.2),
    bodyStrong = estilo(FontWeight.SemiBold, 15, 22),
    body = estilo(FontWeight.Medium, 15, 22),
    label = estilo(FontWeight.SemiBold, 13, 18),
    caption = estilo(FontWeight.Medium, 12, 16),
    overline = estilo(FontWeight.Bold, 11, 14).copy(letterSpacing = (1.0 / 11).em),
    mono = TextStyle(fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
)

/** Typography de Material con Manrope, para diálogos, snackbars y demás componentes de Material. */
private val TipografiaMaterial = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = Manrope),
        displayMedium = t.displayMedium.copy(fontFamily = Manrope),
        displaySmall = Textos.display,
        headlineLarge = t.headlineLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold),
        headlineMedium = t.headlineMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold),
        headlineSmall = Textos.headline.copy(fontSize = 22.sp, lineHeight = 28.sp),
        titleLarge = Textos.title.copy(fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = Textos.title,
        titleSmall = Textos.label,
        bodyLarge = Textos.body,
        bodyMedium = Textos.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = Textos.caption,
        labelLarge = Textos.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = Textos.label,
        labelSmall = Textos.caption,
    )
}

/* --------------------------------- Tema --------------------------------- */

/** Preferencia de tema elegida en Ajustes → Apariencia. */
enum class ModoTema(val clave: String) { CLARO("claro"), OSCURO("oscuro"), SISTEMA("sistema") }

private val LocalColores = staticCompositionLocalOf { Claros }
private val LocalTextos = staticCompositionLocalOf { Textos }

/** Acceso a los tokens del diseño: `S2G.colores.primary`, `S2G.textos.title`. */
object S2G {
    val colores: ColoresS2G
        @Composable @ReadOnlyComposable get() = LocalColores.current
    val textos: TextosS2G
        @Composable @ReadOnlyComposable get() = LocalTextos.current
}

@Composable
fun temaOscuro(modo: ModoTema): Boolean = when (modo) {
    ModoTema.CLARO -> false
    ModoTema.OSCURO -> true
    ModoTema.SISTEMA -> isSystemInDarkTheme()
}

@Composable
fun Seed2GrowTheme(
    oscuro: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val c = if (oscuro) Oscuros else Claros
    val esquema = if (oscuro) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.primary, onSecondary = c.onPrimary,
            secondaryContainer = c.primaryContainer, onSecondaryContainer = c.onPrimaryContainer,
            tertiary = c.humidity, onTertiary = c.bg,
            error = c.danger, onError = c.bg, errorContainer = c.dangerContainer, onErrorContainer = c.danger,
            background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface2, onSurfaceVariant = c.textMuted,
            surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface2,
            inverseSurface = c.text, inverseOnSurface = c.bg, inversePrimary = Claros.primary,
            outline = c.textSubtle, outlineVariant = c.border,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.primary, onSecondary = c.onPrimary,
            secondaryContainer = c.primaryContainer, onSecondaryContainer = c.onPrimaryContainer,
            tertiary = c.humidity, onTertiary = c.surface,
            error = c.danger, onError = c.surface, errorContainer = c.dangerContainer, onErrorContainer = c.danger,
            background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface2, onSurfaceVariant = c.textMuted,
            surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface2,
            inverseSurface = c.text, inverseOnSurface = c.bg, inversePrimary = Oscuros.primary,
            outline = c.textSubtle, outlineVariant = c.border,
        )
    }
    CompositionLocalProvider(LocalColores provides c, LocalTextos provides Textos) {
        MaterialTheme(colorScheme = esquema, typography = TipografiaMaterial, content = content)
    }
}

/** Colores de las series de la gráfica (los mismos tokens de cada medición). */
data class ColoresGrafica(val temperatura: Color, val humedad: Color, val suelo: Color)

@Composable
@ReadOnlyComposable
fun coloresGrafica(): ColoresGrafica = S2G.colores.let { ColoresGrafica(it.temp, it.humidity, it.soil) }
