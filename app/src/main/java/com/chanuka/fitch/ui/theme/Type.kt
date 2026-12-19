@file:OptIn(ExperimentalTextApi::class)

package com.chanuka.fitch.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.chanuka.fitch.R

// DM Sans (SIL Open Font License, see docs/licenses), the typeface of the Tally design.
private fun dm(weight: Int, opticalSize: Float = 14f) = Font(
    R.font.dm_sans,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize)),
)

val DmSans = FontFamily(dm(400), dm(500), dm(600), dm(650), dm(700))
private val DmDisplay = FontFamily(dm(600, 40f), dm(700, 40f), dm(720, 40f))

val W650 = FontWeight(650)
val W690 = FontWeight(690)
val W720 = FontWeight(720)

val TallyTypography = Typography(
    // Big money amounts: 46sp, tight tracking.
    displayLarge = TextStyle(fontFamily = DmDisplay, fontWeight = FontWeight(710), fontSize = 46.sp, lineHeight = 54.sp, letterSpacing = (-2.5).sp),
    displayMedium = TextStyle(fontFamily = DmDisplay, fontWeight = FontWeight(710), fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-1.8).sp),
    // Screen titles: 31sp.
    headlineLarge = TextStyle(fontFamily = DmDisplay, fontWeight = W720, fontSize = 31.sp, lineHeight = 36.sp, letterSpacing = (-1.55).sp),
    // Sheet titles: 23sp.
    headlineMedium = TextStyle(fontFamily = DmDisplay, fontWeight = W720, fontSize = 23.sp, lineHeight = 28.sp, letterSpacing = (-1).sp),
    headlineSmall = TextStyle(fontFamily = DmSans, fontWeight = W690, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.7).sp),
    // Card titles: 18sp.
    titleLarge = TextStyle(fontFamily = DmSans, fontWeight = W690, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.65).sp),
    titleMedium = TextStyle(fontFamily = DmSans, fontWeight = W690, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.4).sp),
    titleSmall = TextStyle(fontFamily = DmSans, fontWeight = FontWeight(630), fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = (-0.25).sp),
    bodyLarge = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = (-0.25).sp),
    bodyMedium = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 19.5.sp, letterSpacing = (-0.2).sp),
    bodySmall = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = (-0.15).sp),
    labelLarge = TextStyle(fontFamily = DmSans, fontWeight = W650, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.25).sp),
    labelMedium = TextStyle(fontFamily = DmSans, fontWeight = W650, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = (-0.2).sp),
    labelSmall = TextStyle(fontFamily = DmSans, fontWeight = W650, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = (-0.15).sp),
)

/** Numbers line up in columns. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")
