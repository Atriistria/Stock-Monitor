package com.atride.asm.ui.theme

import androidx.compose.ui.graphics.Color

// =========================================================================
// DESIGN.md — High-Precision Chinese Fintech Minimalism Palette
// =========================================================================

// Dark Mode (Obsidian Pro - Default)
val DarkBgCanvas = Color(0xFF0B0C0F)
val DarkBgSurface = Color(0xFF14161B)
val DarkBgInteractive = Color(0xFF1E2128)
val DarkHairline = Color(0x14FFFFFF) // 8% white
val DarkTextPrimary = Color(0xFFF4F6FA)
val DarkTextSecondary = Color(0xFF8E95A5)
val DarkTextMuted = Color(0xFF5A6070)
val DarkRowHighlight = Color(0x0AFFFFFF) // 4% white

// Light Mode (Crisp Financial White)
val LightBgCanvas = Color(0xFFF6F7F9)
val LightBgSurface = Color(0xFFFFFFFF)
val LightBgInteractive = Color(0xFFEDEFF3)
val LightHairline = Color(0x12000000) // 7% black
val LightTextPrimary = Color(0xFF11141A)
val LightTextSecondary = Color(0xFF6B7280)
val LightTextMuted = Color(0xFF9CA3AF)
val LightRowHighlight = Color(0x08000000) // 3% black

// A-Share Semantic Colors (红涨绿跌 · 仅用于涨跌数据)
val StockUp = Color(0xFFF23645)
val StockUpPillBg = Color(0x1FF23645) // 12% alpha
val StockDown = Color(0xFF00B578)
val StockDownPillBg = Color(0x1F00B578) // 12% alpha
val StockFlat = Color(0xFF8E95A5)
val StockFlatPillBg = Color(0x1A8E95A5) // 10% alpha
val AvgPriceLine = Color(0xFFF5A623)

// Market / Board Micro Tags (14% alpha bg)
val MarketTagSh = Color(0xFF3B82F6)
val MarketTagShBg = Color(0x243B82F6)
val MarketTagSz = Color(0xFF06B6D4)
val MarketTagSzBg = Color(0x2406B6D4)
val MarketTagChiNext = Color(0xFF8B5CF6)
val MarketTagChiNextBg = Color(0x248B5CF6)
val MarketTagStar = Color(0xFFF59E0B)
val MarketTagStarBg = Color(0x24F59E0B)

// Neutral & Functional Accents (Restrained Fintech Blue & AI Indigo)
val BrandPrimary = Color(0xFF3B82F6)
val BrandPrimaryContainer = Color(0x243B82F6)
val BrandOnPrimaryContainer = Color(0xFFDBEAFE)

val AiAccent = Color(0xFF8B5CF6)
val AiAccentContainer = Color(0x248B5CF6)
val AiOnAccent = Color(0xFFFFFFFF)

val WarningAmber = Color(0xFFF5A623)
val WarningContainer = Color(0x24F5A623)
val SuccessGreen = StockDown

// Backward-compatible semantic aliases so untouched pages keep compiling cleanly
val StockRedUp = StockUp
val StockRedContainer = StockUpPillBg
val StockGreenDown = StockDown
val StockGreenContainer = StockDownPillBg
val StockFlatGray = StockFlat

val LightBackground = LightBgCanvas
val LightSurface = LightBgSurface
val LightSurfaceVariant = LightBgInteractive
val LightOutline = LightHairline

val DarkBackground = DarkBgCanvas
val DarkSurface = DarkBgSurface
val DarkSurfaceVariant = DarkBgInteractive
val DarkOutline = DarkHairline
