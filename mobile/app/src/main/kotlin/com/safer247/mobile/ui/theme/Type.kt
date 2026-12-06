package com.safer247.mobile.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.safer247.mobile.R

/**
 * Inter (UI text; the same family as the web console) ships as one variable font; each weight
 * below picks a point on its `wght` axis (needs Android 8 / API 26, our `minSdk`).
 * IBM Plex Mono (metadata) uses static files.
 * Both fonts are bundled in `res/font/` (SIL OFL 1.1, see `mobile/licenses/`), so the app needs
 * no network to render.
 */
@OptIn(ExperimentalTextApi::class) // variationSettings on Font(...) is still experimental
private fun inter(weight: Int) = Font(
    resId = R.font.inter,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))

val PlexMono = FontFamily(
    Font(R.font.ibmplexmono_regular, FontWeight.Normal),
    Font(R.font.ibmplexmono_medium, FontWeight.Medium),
    Font(R.font.ibmplexmono_semibold, FontWeight.SemiBold)
)

/** Text styles named after how the prototype uses them, not after Material roles. */
object SaferType {
    val Title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.19).sp)
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 14.5.sp, lineHeight = 20.sp)
    val BodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
    val Button = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, lineHeight = 20.sp)

    /** Upper-case labels such as `LANDSLIDE`, `ALL`, `REPORTS`. */
    val Label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 0.78.sp)

    /** Call signs and sender tags: `BASE-1`, `R-12`. */
    val CallSign = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.44.sp)

    /** Action words in the app bar: `FIND`. */
    val Action = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.72.sp)

    /** Timestamps and small metadata: `14:22`, `HALAPITAN`. */
    val Meta = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Normal, fontSize = 10.sp, lineHeight = 14.sp)

    /** Status strip text: `CABLE · LISTENING`. */
    val Strip = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.5.sp)

    /** Section headings in lists and settings: `READING`, `SETUP`. */
    val SectionLabel = TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp)
}
