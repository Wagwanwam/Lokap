package vn.nhom2.lokap.feature.studio

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.data.studio.BookPainter
import vn.nhom2.lokap.domain.studio.*

private const val SCENE = 240

/** Trời, đồi, mặt trời. Ảnh minh hoạ vẽ tại chỗ nên không phải kèm ảnh của ai vào app. */
private val scenes by lazy {
    listOf(
        intArrayOf(0xFFFBCFE8.toInt(), 0xFFFDE68A.toInt(), 0xFF9D174D.toInt(), 0xFFF9A8D4.toInt()),
        intArrayOf(0xFF93C5FD.toInt(), 0xFFE0F2FE.toInt(), 0xFF166534.toInt(), 0xFF4ADE80.toInt()),
        intArrayOf(0xFFFDBA74.toInt(), 0xFFFEF3C7.toInt(), 0xFF7C2D12.toInt(), 0xFFEA580C.toInt()),
        intArrayOf(0xFF312E81.toInt(), 0xFFA78BFA.toInt(), 0xFF1E1B4B.toInt(), 0xFF4338CA.toInt()),
        intArrayOf(0xFFD6D3D1.toInt(), 0xFFF5F5F4.toInt(), 0xFF57534E.toInt(), 0xFFA8A29E.toInt())
    ).zip(listOf(0.3f, 0.44f, 0.58f, 0.72f, 0.58f)) { (top, bottom, near, far), sun -> scene(top, bottom, near, far, sun) }
}

private fun scene(top: Int, bottom: Int, near: Int, far: Int, sun: Float): Bitmap {
    val side = SCENE.toFloat()
    return Bitmap.createBitmap(SCENE, SCENE, Bitmap.Config.ARGB_8888).apply {
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        with(android.graphics.Canvas(this)) {
            brush.shader = LinearGradient(0f, 0f, 0f, side * 0.7f, top, bottom, Shader.TileMode.CLAMP)
            drawRect(0f, 0f, side, side, brush)
            brush.shader = null
            brush.color = 0xFFFFFBEB.toInt()
            drawCircle(side * sun, side * 0.32f, side * 0.1f, brush)
            hill(0.6f, 0.35f, 0.72f, far, brush)
            hill(0.85f, 0.9f, 0.6f, near, brush)
        }
    }
}

private fun android.graphics.Canvas.hill(from: Float, peak: Float, to: Float, tone: Int, brush: Paint) {
    val side = SCENE.toFloat()
    drawPath(Path().apply {
        moveTo(0f, side)
        lineTo(0f, from * side)
        quadTo(side / 2, peak * side, side, to * side)
        lineTo(side, side)
        close()
    }, brush.apply { color = tone })
}

/** Yêu xa là ngày và đêm, so sánh là cùng một cảnh xưa và nay, trang tháng chỉ điền vài ngày. */
private fun picture(page: Page, slot: Int): Bitmap? = when (page.layout) {
    Layout.MONTH -> if (slot % 3 == 0) scenes[slot / 3 % 4] else null
    Layout.TWIN -> scenes[if (slot == 0) 3 else 1]
    Layout.COMPARE -> scenes[if (slot == 0) 4 else 2]
    else -> scenes[slot % 4]
}

@Composable
internal fun SampleView(template: Template, paper: Paper, modifier: Modifier = Modifier) {
    val page = template.sample()
    Canvas(modifier.aspectRatio(paper.width / paper.height).clip(RoundedCornerShape(8.dp)).clearAndSetSemantics {}) {
        drawIntoCanvas {
            BookPainter.draw(it.nativeCanvas, size.width, Book("", template, paper = paper), page, 0, Material(), false) { slot ->
                picture(page, slot)
            }
        }
    }
}

/** [chosen] null thì chạm là mở mẫu, khác null thì là ô chọn một. */
@Composable
internal fun TemplateGrid(options: List<Template>, chosen: Template?, choose: (Template) -> Unit) = BoxWithConstraints {
    val columns = (maxWidth / 96.dp).toInt().coerceIn(2, options.size.coerceAtLeast(2))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in options.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (item in row) TemplateCard(item, chosen, Modifier.weight(1f), choose)
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun TemplateCard(item: Template, chosen: Template?, modifier: Modifier, choose: (Template) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val picked = item == chosen
    Column(
        modifier.clip(shape)
            .then(if (chosen == null) Modifier.clickable(role = Role.Button) { choose(item) }
                else Modifier.selectable(picked, role = Role.RadioButton) { choose(item) })
            .semantics(mergeDescendants = true) { contentDescription = "Mẫu ${item.title}. ${item.hint}" }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SampleView(item, Paper.SQUARE, Modifier.fillMaxWidth().border(
            if (picked) BorderStroke(3.dp, LokapTheme.colors.primaryText) else BorderStroke(1.dp, LokapTheme.colors.outline),
            RoundedCornerShape(8.dp)))
        Text(item.title, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@LokapAdaptivePreviews
@Composable
private fun TemplateGridPreview() = LokapTheme { TemplateGrid(Template.entries, Template.PASSPORT) {} }
