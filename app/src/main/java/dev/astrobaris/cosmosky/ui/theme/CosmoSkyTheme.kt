package dev.astrobaris.cosmosky.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.astrobaris.cosmosky.data.AppearancePreferences
import dev.astrobaris.cosmosky.data.ThemeMode

// CosmoSky brand palette: CosmoSky Black + Cosmic Latte + CosmoSky Blue
val CosmicLatte = Color(0xFFFFF8E7)
val CosmicLatteSurface = Color(0xFFF5ECD8)
val CosmoSkyBlack = Color(0xFF100E12)
val CosmoSkyBlackSurface = Color(0xFF1A171E)
val CosmoSkyBlue = Color(0xFF3B82F6)
val CosmoSkyBlueDark = Color(0xFF1D4ED8)
val Maroon = Color(0xFF5B1F32)

val LikePink = Color(0xFFEC4899)
val RepostGreen = Color(0xFF20B96B)
val FollowBlue = Color(0xFF3B82F6)

@Immutable
data class CosmoSkyExtendedColors(
    val hairlineDivider: Color,
    val mutedText: Color,
    val linkText: Color,
    val unreadHighlight: Color,
    val quoteCardBackground: Color,
    val quoteCardBorder: Color,
    val skeletonBase: Color,
    val likeActive: Color = LikePink,
    val repostActive: Color = RepostGreen,
    val followAccent: Color = FollowBlue,
)

private val DarkExtendedColors = CosmoSkyExtendedColors(
    hairlineDivider = Color(0xFF27232C),
    mutedText = Color(0xFFA098A6),
    linkText = Color(0xFF60A5FA),
    unreadHighlight = Color(0xFF1D1A26),
    quoteCardBackground = Color(0xFF17141B),
    quoteCardBorder = Color(0xFF2E2936),
    skeletonBase = Color(0xFF221E28),
)

private val LightExtendedColors = CosmoSkyExtendedColors(
    hairlineDivider = Color(0xFFE3DAC6),
    mutedText = Color(0xFF62594F),
    linkText = Color(0xFF1D4ED8),
    unreadHighlight = Color(0xFFF3E8D0),
    quoteCardBackground = Color(0xFFFAF2E1),
    quoteCardBorder = Color(0xFFDCD0B8),
    skeletonBase = Color(0xFFEAE0CA),
)

val LocalCosmoSkyColors = staticCompositionLocalOf { DarkExtendedColors }

private val CosmoSkyDarkColors = darkColorScheme(
    primary = CosmoSkyBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF172554),
    onPrimaryContainer = CosmicLatte,
    secondary = Color(0xFF60A5FA),
    onSecondary = CosmoSkyBlack,
    secondaryContainer = Color(0xFF221E28),
    onSecondaryContainer = CosmicLatte,
    tertiary = Maroon,
    onTertiary = CosmicLatte,
    background = CosmoSkyBlack,
    onBackground = CosmicLatte,
    surface = CosmoSkyBlack,
    onSurface = CosmicLatte,
    surfaceVariant = CosmoSkyBlackSurface,
    onSurfaceVariant = Color(0xFFB5ACBC),
    outline = Color(0xFF37313F),
    outlineVariant = Color(0xFF27232C),
)

private val CosmoSkyLightColors = lightColorScheme(
    primary = CosmoSkyBlueDark,
    onPrimary = CosmicLatte,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF0A1D56),
    secondary = CosmoSkyBlue,
    onSecondary = Color.White,
    secondaryContainer = CosmicLatteSurface,
    onSecondaryContainer = CosmoSkyBlack,
    tertiary = Maroon,
    onTertiary = CosmicLatte,
    background = CosmicLatte,
    onBackground = CosmoSkyBlack,
    surface = CosmicLatte,
    onSurface = CosmoSkyBlack,
    surfaceVariant = CosmicLatteSurface,
    onSurfaceVariant = Color(0xFF5A5147),
    outline = Color(0xFFCBC0AA),
    outlineVariant = Color(0xFFE3DAC6),
)

private val CosmoSkyTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.5.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun CosmoSkyTheme(
    appearance: AppearancePreferences = AppearancePreferences(),
    darkThemeOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = darkThemeOverride ?: when (appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }
    val colorScheme = when {
        appearance.useMaterialYou && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> CosmoSkyDarkColors
        else -> CosmoSkyLightColors
    }
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalCosmoSkyColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CosmoSkyTypography,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                content = content,
            )
        }
    }
}
