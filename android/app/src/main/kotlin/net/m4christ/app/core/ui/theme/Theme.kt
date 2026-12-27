package net.m4christ.app.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
  primary = BrandPrimaryLight,
  onPrimary = BrandOnPrimaryLight,
  primaryContainer = BrandPrimaryContainerLight,
  onPrimaryContainer = BrandOnPrimaryContainerLight,
  secondary = BrandSecondaryLight,
  onSecondary = BrandOnSecondaryLight,
  secondaryContainer = BrandSecondaryContainerLight,
  onSecondaryContainer = BrandOnSecondaryContainerLight,
  tertiary = BrandTertiaryLight,
  onTertiary = BrandOnTertiaryLight,
  tertiaryContainer = BrandTertiaryContainerLight,
  onTertiaryContainer = BrandOnTertiaryContainerLight,
  background = BrandBackgroundLight,
  onBackground = BrandOnBackgroundLight,
  surface = BrandSurfaceLight,
  onSurface = BrandOnSurfaceLight,
  surfaceVariant = BrandSurfaceVariantLight,
  onSurfaceVariant = BrandOnSurfaceVariantLight,
  outline = BrandOutlineLight
)

private val DarkColors = darkColorScheme(
  primary = BrandPrimaryDark,
  onPrimary = BrandOnPrimaryDark,
  primaryContainer = BrandPrimaryContainerDark,
  onPrimaryContainer = BrandOnPrimaryContainerDark,
  secondary = BrandSecondaryDark,
  onSecondary = BrandOnSecondaryDark,
  secondaryContainer = BrandSecondaryContainerDark,
  onSecondaryContainer = BrandOnSecondaryContainerDark,
  tertiary = BrandTertiaryDark,
  onTertiary = BrandOnTertiaryDark,
  tertiaryContainer = BrandTertiaryContainerDark,
  onTertiaryContainer = BrandOnTertiaryContainerDark,
  background = BrandBackgroundDark,
  onBackground = BrandOnBackgroundDark,
  surface = BrandSurfaceDark,
  onSurface = BrandOnSurfaceDark,
  surfaceVariant = BrandSurfaceVariantDark,
  onSurfaceVariant = BrandOnSurfaceVariantDark,
  outline = BrandOutlineDark
)

@Composable
fun M4ChristTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit
) {
  MaterialTheme(
    colorScheme = if (darkTheme) DarkColors else LightColors,
    typography = M4ChristTypography,
    content = content
  )
}
