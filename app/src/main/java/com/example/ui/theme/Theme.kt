package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme =
  darkColorScheme(
    primary = ZionGold,
    onPrimary = ZionOnGoldContainer,
    primaryContainer = ZionNavyDark,
    onPrimaryContainer = ZionGoldContainer,
    secondary = ZionNavyContainer,
    onSecondary = ZionOnNavyContainer,
    secondaryContainer = ZionSurfaceVariantDark,
    onSecondaryContainer = ZionNavyContainer,
    tertiary = ZionTealContainer,
    onTertiary = ZionOnTealContainer,
    background = ZionSurfaceDark,
    onBackground = Color(0xFFE5E8F0),
    surface = ZionSurfaceDark,
    onSurface = Color(0xFFE5E8F0),
    surfaceVariant = ZionSurfaceVariantDark,
    onSurfaceVariant = Color(0xFFC5CAD8),
  )

private val LightColorScheme =
  lightColorScheme(
    primary = ZionNavy,
    onPrimary = Color.White,
    primaryContainer = ZionNavyContainer,
    onPrimaryContainer = ZionOnNavyContainer,
    secondary = ZionGold,
    onSecondary = ZionOnGoldContainer,
    secondaryContainer = ZionGoldContainer,
    onSecondaryContainer = ZionOnGoldContainer,
    tertiary = ZionTeal,
    onTertiary = Color.White,
    tertiaryContainer = ZionTealContainer,
    onTertiaryContainer = ZionOnTealContainer,
    background = ZionSurfaceLight,
    onBackground = Color(0xFF151923),
    surface = ZionSurfaceLight,
    onSurface = Color(0xFF151923),
    surfaceVariant = ZionSurfaceVariantLight,
    onSurfaceVariant = Color(0xFF424754),
  )

@Composable
fun ZionAcademyTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }

      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}

