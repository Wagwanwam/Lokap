package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*

// Trang sách luôn là giấy sáng, kể cả khi app ở chế độ tối.
private val Paper = Color(0xFFFFFDF7)
private val Ink = Color(0xFF18181B)
private val Stamp = Color(0xFFBE185D)

/** Xem trước mẫu 03. Mỗi người thấy theo ảnh mình được xem. Chưa xuất hay in được. */
@Composable
internal fun PassportBook(group: TripAlbum) {
    var print by rememberSaveable { mutableStateOf(false) }
    val draft = print && group.me.canEdit
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        if (group.me.canEdit) item {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Bản in",Modifier.weight(1f))
                Switch(checked=print,onCheckedChange={ print=it })
            }
            if (draft) {
                if (group.printableCover() == null) Text("Bìa để trống vì chưa được chủ ảnh cho in.")
                Text("Ảnh trong trang chặng sẽ xin quyền khi làm sách.")
            }
        }
        if (group.more) item { Text("Album còn ảnh chưa tải. Bấm Xem thêm ở album để đủ ảnh.") }
        itemsIndexed(group.passport(draft)) { index, page ->
            Column(Modifier.widthIn(max=CardMaxWidth).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Paper)
                .heightIn(min=320.dp).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                CompositionLocalProvider(LocalContentColor provides Ink) {
                    Page(page)
                    Text("${index+1}",Modifier.fillMaxWidth(),textAlign=TextAlign.Center,
                        style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Page(page: BookPage) = when (page) {
    is BookPage.Cover -> {
        Text("HỘ CHIẾU",Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=Stamp,fontWeight=FontWeight.Bold)
        PaperFrame(page.photo,Modifier.fillMaxWidth().aspectRatio(1f))
        Text(page.title,Modifier.fillMaxWidth(),textAlign=TextAlign.Center,style=MaterialTheme.typography.headlineSmall)
        Text(tripDates(page.start, page.end),Modifier.fillMaxWidth(),textAlign=TextAlign.Center)
    }
    is BookPage.Stage -> {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(page.stage.name,style=MaterialTheme.typography.titleLarge)
                if (page.stage.place.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Place,"Địa điểm",Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Text(page.stage.place)
                }
            }
            // Tem chỉ ghi lại chặng đã đặt, không xác nhận ai có mặt.
            Text(tripDates(page.stage.day),Modifier.rotate(-8f).border(2.dp,Stamp,RoundedCornerShape(6.dp)).padding(8.dp),
                color=Stamp,fontWeight=FontWeight.Bold)
        }
        PaperFrame(page.large,Modifier.fillMaxWidth().aspectRatio(4f/3f))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            repeat(3) { PaperFrame(page.small.getOrNull(it),Modifier.weight(1f).aspectRatio(1f)) }
        }
    }
    BookPage.Notes -> {
        Text("Lưu bút",style=MaterialTheme.typography.titleLarge)
        repeat(7) { HorizontalDivider(Modifier.padding(top=26.dp),color=Ink.copy(alpha=0.2f)) }
    }
    BookPage.End -> {
        Spacer(Modifier.height(80.dp))
        Text("Nếu quay lại, bạn muốn làm gì?",Modifier.fillMaxWidth(),textAlign=TextAlign.Center,
            style=MaterialTheme.typography.titleLarge)
        repeat(3) { HorizontalDivider(Modifier.padding(top=26.dp),color=Ink.copy(alpha=0.2f)) }
    }
}

@Composable
private fun PaperFrame(photo: TripPhoto?, modifier: Modifier) {
    if (photo == null) Box(modifier.border(1.dp,Ink.copy(alpha=0.2f),RoundedCornerShape(4.dp)))
    else PrivateImage(photo.url,modifier.clip(RoundedCornerShape(4.dp)))
}

@LokapAdaptivePreviews
@Composable
private fun PassportPreview() {
    LokapTheme { PassportBook(sampleAlbum()) }
}
