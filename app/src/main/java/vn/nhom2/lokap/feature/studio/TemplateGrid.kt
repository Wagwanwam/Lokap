package vn.nhom2.lokap.feature.studio

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import vn.nhom2.lokap.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.studio.*

/** Bìa minh hoạ chỉ dựa vào loại mẫu. Không mở bản thảo hay đọc ảnh riêng. */
@Composable
internal fun SampleView(template: Template, modifier: Modifier, paper: Paper = Paper.SQUARE) {
    if (paper == Paper.SQUARE) {
        val image = when (template) {
            Template.LOVE -> R.drawable.book_preview_love
            Template.YOUTH -> R.drawable.book_preview_youth
            Template.PASSPORT -> R.drawable.book_preview_passport
            Template.DAYS -> R.drawable.book_preview_days
            Template.DISTANCE -> R.drawable.book_preview_distance
            Template.PARALLEL -> R.drawable.book_preview_parallel
        }
        Image(painterResource(image), template.title, modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
        return
    }
    val colors = LokapTheme.colors
    val symbol = when (template) {
        Template.LOVE -> Icons.Rounded.Favorite
        Template.YOUTH -> Icons.Rounded.School
        Template.PASSPORT -> Icons.Rounded.Public
        Template.DAYS -> Icons.Rounded.CalendarMonth
        Template.DISTANCE -> Icons.Rounded.FlightTakeoff
        Template.PARALLEL -> Icons.Rounded.Compare
    }
    val shape = RoundedCornerShape(4.dp, 12.dp, 12.dp, 4.dp)
    val wash = when (template) {
        Template.LOVE -> colors.primary
        Template.YOUTH -> colors.accentLilac
        Template.PASSPORT -> colors.accentCyan
        Template.DAYS -> colors.accentYellow
        Template.DISTANCE -> colors.accentLime
        Template.PARALLEL -> colors.outline
    }
    val ink = colors.textPrimary
    val paperColor = lerp(colors.surface, wash, if (colors.isDark) .22f else .48f)
    Box(modifier.aspectRatio(paper.width / paper.height).clip(shape)
        .background(paperColor).drawBehind {
            val center = Offset(size.width * .53f, size.height * .38f)
            val radius = size.minDimension * .28f
            drawCircle(colors.surface.copy(alpha = .54f), radius, center)
            drawCircle(ink.copy(alpha = .28f), radius + 4.dp.toPx(), center, style = Stroke(1.dp.toPx()))
            drawLine(ink.copy(alpha = .24f), Offset(11.dp.toPx(), 0f),
                Offset(11.dp.toPx(), size.height), 1.dp.toPx())
        }.border(1.dp, ink.copy(alpha = .18f), shape)) {
        Spacer(Modifier.fillMaxHeight().width(8.dp).background(ink.copy(alpha = .12f)))
        Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(symbol, null, Modifier.weight(1f).fillMaxWidth(.38f), tint = ink)
            Text(template.title, style = MaterialTheme.typography.titleSmall, color = ink,
                fontFamily = FontFamily.Serif, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun TemplateGrid(group: Boolean, enabled: Boolean, choose: (Template) -> Unit) {
    val options = Template.entries.filter { !group || it.forGroup }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 540.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            for (row in options.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (template in row) OutlinedCard({ choose(template) }, Modifier.weight(1f), enabled = enabled) {
                    SampleView(template, Modifier.fillMaxWidth())
                    Text(template.title, Modifier.padding(start = 10.dp, top = 10.dp), style = MaterialTheme.typography.titleMedium)
                    Text(template.hint, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
