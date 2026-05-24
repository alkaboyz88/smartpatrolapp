package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

object AppThemeState {
    var isDark by mutableStateOf(true)
}

// Dynamic Brand Palette
val BrandNavyBgd: Color
    get() = if (AppThemeState.isDark) Color(0xFF030D1B) else Color(0xFFF1F5F9)

val BrandNavySolid: Color
    get() = if (AppThemeState.isDark) Color(0xFF081426) else Color(0xFFE2E8F0)

val BrandNavyCard: Color
    get() = if (AppThemeState.isDark) Color(0xFF0D1D35) else Color(0xFFFFFFFF)

val BrandCyanNeon: Color
    get() = if (AppThemeState.isDark) Color(0xFF00E1D9) else Color(0xFF0B7B9F) // Richer Teal for Light Mode readability

val BrandCyanAccent: Color
    get() = if (AppThemeState.isDark) Color(0xFF00A2C9) else Color(0xFF0284C7)

val BrandTealAccent: Color
    get() = if (AppThemeState.isDark) Color(0xFF0A6880) else Color(0xFF0F766E)

// Warning & Status Indicators
val AlertYellow = Color(0xFFFACC15) // Border kuning untuk temuan dari Patroli
val AlertRedSOS = Color(0xFFEF4444) // Border merah untuk SOS critical
val SafeGreenStatus = Color(0xFF22C55E) // Status aman
val AlertPurpleLaporBaru = Color(0xFFA855F7) // Border ungu untuk Lapor Baru
val WarningOrangeMissed = Color(0xFFF59E0B) // Status MISSED (lewat shift)

// Text/Foreground adaptive helpers
val TextWhiteOrSlate: Color
    get() = if (AppThemeState.isDark) Color.White else Color(0xFF0F172A)

val TextGrayOrSlate: Color
    get() = if (AppThemeState.isDark) Color(0xFF6B82A6) else Color(0xFF475569)

// M3 Mappings
val PrimaryDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF00E1D9) else Color(0xFF0B7B9F)

val SecondaryDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF00A2C9) else Color(0xFF0284C7)

val TertiaryDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF0A6880) else Color(0xFF0F766E)

val BackgroundDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF030D1B) else Color(0xFFF1F5F9)

val SurfaceDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF081426) else Color(0xFFFFFFFF)

val OnPrimaryDark: Color
    get() = if (AppThemeState.isDark) Color(0xFF020914) else Color(0xFFFFFFFF)

val OnSecondaryDark: Color
    get() = if (AppThemeState.isDark) Color(0xFFFFFFFF) else Color(0xFFFFFFFF)

val OnBackgroundDark: Color
    get() = if (AppThemeState.isDark) Color(0xFFECF0F6) else Color(0xFF0F172A)

val OnSurfaceDark: Color
    get() = if (AppThemeState.isDark) Color(0xFFD1DDEB) else Color(0xFF1E293B)

