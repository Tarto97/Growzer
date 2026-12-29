package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Growzer Brand Palette — Dark-First Organic Minimalism
val GrowzerBgDark = Color(0xFF090D12)
val GrowzerSurfaceDark = Color(0xFF121922)
val GrowzerSurfaceSecondaryDark = Color(0xFF1B2530)
val GrowzerBorderDark = Color(0xFF293542)
val GrowzerTextPrimaryDark = Color(0xFFEDF2F7)
val GrowzerTextSecondaryDark = Color(0xFF91A0AE)

// Growzer Light Palette
val GrowzerBgLight = Color(0xFFF3F6F9)
val GrowzerSurfaceLight = Color(0xFFFFFFFF)
val GrowzerSurfaceSecondaryLight = Color(0xFFE8EEF4)
val GrowzerBorderLight = Color(0xFFD0DAE4)
val GrowzerTextPrimaryLight = Color(0xFF0F1722)
val GrowzerTextSecondaryLight = Color(0xFF566575)

// Brand & Semantic Accents
val GrowzerSage = Color(0xFF8CCB72)
val GrowzerTeal = Color(0xFF61B8A0)
val GrowzerWarning = Color(0xFFE7B46C)
val GrowzerDanger = Color(0xFFE66A72)

// Incognito Surfaces
val GrowzerIncognitoBg = Color(0xFF110F18)
val GrowzerIncognitoSurface = Color(0xFF1A1626)
val GrowzerIncognitoBorder = Color(0xFF332B47)
val GrowzerIncognitoAccent = Color(0xFFB39DDB)

enum class AccentPreset(
    val id: String,
    val label: String,
    val primary: Color,
    val secondary: Color
) {
    SAGE("sage", "Growzer Sage", Color(0xFF8CCB72), Color(0xFF61B8A0)),
    TEAL("teal", "Ocean Teal", Color(0xFF5CC8B0), Color(0xFF55A8E6)),
    SKY("sky", "Nordic Sky", Color(0xFF67B7F7), Color(0xFF61B8A0)),
    AMBER("amber", "Warm Amber", Color(0xFFE7B46C), Color(0xFFD99562)),
    CORAL("coral", "Muted Coral", Color(0xFFE68572), Color(0xFFE7B46C)),
    VIOLET("violet", "Soft Violet", Color(0xFFA78BFA), Color(0xFF61B8A0));

    companion object {
        fun fromId(id: String): AccentPreset = entries.firstOrNull { it.id == id } ?: SAGE
    }
}

enum class ThemeMode(val id: String, val label: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String): ThemeMode = entries.firstOrNull { it.id == id } ?: DARK
    }
}
