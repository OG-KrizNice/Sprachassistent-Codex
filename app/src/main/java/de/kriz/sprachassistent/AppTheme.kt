package de.kriz.sprachassistent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Paper = Color(0xFFF3F0EA)
internal val Ink = Color(0xFF20221D)
private val LightMuted = Color(0xFF555B51)
internal val Graphite = Color(0xFF202720)
internal val Accent = Color(0xFFCBF975)
private val LightError = Color(0xFF9A2D2A)

private val AppColors = lightColorScheme(
    primary = Graphite,
    onPrimary = Color.White,
    primaryContainer = Accent,
    onPrimaryContainer = Ink,
    secondary = Color(0xFF425743),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E9D9),
    onSecondaryContainer = Ink,
    background = Paper,
    onBackground = Ink,
    surface = Color(0xFFFFFDFA),
    onSurface = Ink,
    onSurfaceVariant = LightMuted,
    surfaceContainerLow = Color(0xFFF8F5EF),
    surfaceContainer = Color(0xFFEEEBE4),
    surfaceContainerHigh = Color(0xFFEBE8E0),
    outline = Color(0xFF777D70),
    outlineVariant = Color(0xFFD8DAD0),
    error = LightError,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF4A0C0D)
)

private val NightColors = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    primaryContainer = Color(0xFF35452B),
    onPrimaryContainer = Color(0xFFE1F4D6),
    secondary = Color(0xFFB8CCB4),
    onSecondary = Color(0xFF253525),
    secondaryContainer = Color(0xFF344232),
    onSecondaryContainer = Color(0xFFDCECD6),
    background = Color(0xFF131713),
    onBackground = Color(0xFFE9EEE4),
    surface = Color(0xFF1E231D),
    onSurface = Color(0xFFE9EEE4),
    onSurfaceVariant = Color(0xFFBAC6B5),
    surfaceContainerLow = Color(0xFF1A1F1A),
    surfaceContainer = Color(0xFF232A22),
    surfaceContainerHigh = Color(0xFF2C342A),
    outline = Color(0xFF8A9984),
    outlineVariant = Color(0xFF434F40),
    error = Color(0xFFFFB4AB)
)

internal enum class Appearance(val title: String) {
    SYSTEM("System"), LIGHT("Hell"), DARK("Dunkel")
}

private val BaseTypography = Typography()
private val AppTypography = BaseTypography.copy(
    headlineLarge = BaseTypography.headlineLarge.copy(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1).sp
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontWeight = FontWeight.Medium, lineHeight = 35.sp, letterSpacing = (-0.6).sp
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp
    ),
    titleLarge = BaseTypography.titleLarge.copy(
        fontWeight = FontWeight.Medium, fontSize = 21.sp, lineHeight = 27.sp
    ),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
)

@Composable
internal fun AssistantTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) NightColors else AppColors,
        typography = AppTypography,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(15.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(26.dp)
        ),
        content = content
    )
}

@Composable
internal fun EditorialPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
internal fun EditorialHeading(title: String, backLabel: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onBack) { Text("‹  $backLabel") }
        Text(title, style = MaterialTheme.typography.headlineLarge)
    }
}
