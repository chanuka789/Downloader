package com.chanuka.fitch.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Every colour a Tally screen draws with, for day and night. */
@Immutable
data class TallyColors(
    val isDark: Boolean,
    val page: Color,
    val ink: Color,
    val soft: Color,
    val accent: Color,
    val ember: Color,
    val emberLight: Color,
    val cardTop: Color,       // card fill, top-left of its gradient
    val cardBottom: Color,    // card fill, bottom-right
    val cardEdge: Color,      // the thin bright border
    val shadow: Color,
    val iconTint: Color,
    val iconInk: Color,
    val segTrack: Color,
    val segOn: Color,
    val hairline: Color,
    val track: Color,
    val toggleOff: Color,
    val field: Color,
    val goodBg: Color, val goodInk: Color,
    val warnBg: Color, val warnInk: Color,
    val dangerBg: Color, val dangerInk: Color,
    val glowA: Color, val glowB: Color, val glowC: Color,   // soft colour washes on the page
    val navActiveTop: Color, val navActiveBottom: Color, val navActiveInk: Color,
    val sheetTop: Color, val sheetBottom: Color,
    val scrim: Color,
    val waveA: Color, val waveB: Color, val waveC: Color,   // the silk ribbon on hero cards
)

val DayColors = TallyColors(
    isDark = false,
    page = Page, ink = Ink, soft = InkSoft, accent = Accent, ember = Ember, emberLight = EmberLight,
    cardTop = Color.White.copy(alpha = 0.68f), cardBottom = Color.White.copy(alpha = 0.38f),
    cardEdge = Color.White.copy(alpha = 0.79f), shadow = Color(0xFF684028).copy(alpha = 0.10f),
    iconTint = IconTint, iconInk = Ember,
    segTrack = SegTrack, segOn = Color.White, hairline = Hairline, track = TrackGrey, toggleOff = ToggleOff,
    field = Color.White.copy(alpha = 0.66f),
    goodBg = GoodBg, goodInk = GoodInk, warnBg = WarnBg, warnInk = WarnInk, dangerBg = DangerBg, dangerInk = DangerInk,
    glowA = Color(0xFFF9D9CA), glowB = Color(0xAADCD8CE), glowC = Color(0xFFF7DED4),
    navActiveTop = Color(0xFFFFF2E9), navActiveBottom = Color(0xFFF6DDCD), navActiveInk = Color(0xFF9E4426),
    sheetTop = Color(0xF5FFFFFC), sheetBottom = Color(0xF5F9E8DE),
    scrim = Color(0x4D362B25),
    waveA = Color(0xFFEBC7AA), waveB = Color(0xFFFFE6CA), waveC = Color(0xFFE69A77),
)

val NightColors = TallyColors(
    isDark = true,
    page = NightPage, ink = NightInk, soft = NightSoft, accent = NightAccent, ember = Color(0xFFD5714B), emberLight = Color(0xFFE99772),
    cardTop = Color.White.copy(alpha = 0.10f), cardBottom = Color.White.copy(alpha = 0.04f),
    cardEdge = Color.White.copy(alpha = 0.13f), shadow = Color.Black.copy(alpha = 0.35f),
    iconTint = NightIconTint, iconInk = NightAccent,
    segTrack = NightSegTrack, segOn = Color.White.copy(alpha = 0.16f), hairline = NightHairline, track = NightTrack,
    toggleOff = Color(0xFF4A423C), field = Color.White.copy(alpha = 0.08f),
    goodBg = NightGoodBg, goodInk = NightGoodInk, warnBg = NightWarnBg, warnInk = NightWarnInk, dangerBg = NightDangerBg, dangerInk = NightDangerInk,
    glowA = Color(0xFF5A2E1C), glowB = Color(0x66403A33), glowC = Color(0xFF47261A),
    navActiveTop = Color(0xFF4A2A1C), navActiveBottom = Color(0xFF3A2016), navActiveInk = NightAccent,
    sheetTop = Color(0xF7241D18), sheetBottom = Color(0xF7302019),
    scrim = Color(0x99000000),
    waveA = Color(0xFF8A5136), waveB = Color(0xFFB86E48), waveC = Color(0xFFD5714B),
)

val LocalTallyColors = staticCompositionLocalOf { DayColors }
