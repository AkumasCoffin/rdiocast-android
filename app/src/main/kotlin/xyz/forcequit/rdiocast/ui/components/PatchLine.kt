package xyz.forcequit.rdiocast.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

/** The other talkgroups a call went to. Nothing is drawn when there are none. */
@Composable
fun PatchLine(names: List<String>, modifier: Modifier = Modifier, size: Float = 12f) {
    if (names.isEmpty()) return
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = RdioPalette.Yellow, fontWeight = FontWeight.SemiBold)) { append("PATCH  ") }
            append(names.joinToString("  ·  "))
        },
        color = RdioPalette.TextMain.copy(alpha = 0.85f),
        style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.4f).sp),
        modifier = modifier,
    )
}
