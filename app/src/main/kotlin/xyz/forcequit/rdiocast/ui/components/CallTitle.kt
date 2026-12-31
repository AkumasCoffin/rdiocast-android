package xyz.forcequit.rdiocast.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

/** Talkgroup name with its short label in small grey text after it. The label
 *  stays in one piece, so it moves to the next line whole instead of splitting. */
fun callTitle(name: String, label: String): AnnotatedString = buildAnnotatedString {
    append(name)
    if (label.isNotBlank() && label != name) {
        append("  ")
        withStyle(SpanStyle(color = RdioPalette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Normal)) {
            append(label.replace(' ', '\u00A0'))
        }
    }
}

/** LED colour for text: lightened so darker ones like violet stay readable. */
fun ledTextColor(color: Color): Color = lerp(color, Color.White, 0.25f)
