package vn.nhom2.lokap.feature.post

import vn.nhom2.lokap.core.designsystem.component.VoicePlayButton
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.AvatarRing
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.Reaction
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.model.hasRegionAlbum

/** Emoji thả khi nhấn đúp vào ảnh. */
private const val DOUBLE_TAP_EMOJI = "😍"

/** Nút đăng lại dưới ảnh công khai; [enabled] = false: chỉ xem số lượt (ảnh của mình, đang hẹn giờ). */
data class RepostToggle(
    val isReposted: Boolean,
    val count: Int,
    val enabled: Boolean,
    val onToggle: () -> Unit
)

/**
 * Thẻ bài: tác giả, vị trí, chú thích, ảnh, hàng hành động (số cảm xúc → bảng chọn emoji, bình luận → popup).
 * Feed Khám phá và trang ảnh (mở từ Bản đồ, Hồ sơ, Album, Địa danh, Thông báo, Chat) dùng chung; không mở màn nào khác.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCard(
    post: Post,
    now: Instant,
    onReact: (String) -> Unit,
    onAuthorClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** null = ẩn nút bình luận. */
    commentsCount: Int? = null,
    onOpenComments: () -> Unit = {},
    /** Chỉ gắn khi vị trí mở được album ([hasRegionAlbum]); mức Việt Nam vẫn là chữ thường. */
    onLocationClick: (() -> Unit)? = null,
    repost: RepostToggle? = null,
    /** Ảnh chụp khác ngày đăng: ghi ngày chụp ở góc ảnh. Chi tiết bài đã có dòng Chụp/Đăng riêng nên để false. */
    showCaptureDate: Boolean = false,
    headerTrailing: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val isPreview = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    var showHeart by remember { mutableStateOf(false) }
    val heartScale by animateFloatAsState(
        targetValue = if (showHeart) 1.25f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "doubleTapHeart"
    )
    // Dòng tác giả: lúc đăng. Góc ảnh không lặp lại mốc này (chỉ ngày chụp khi khác ngày đăng).
    val timeLabels = remember(post.takenAt, post.createdAt, now) {
        postTimeLabels(post.takenAt, post.createdAt, now, ZoneId.systemDefault())
    }
    val timeLabel = timeLabels.posted
    val locationAction = onLocationClick?.takeIf { post.location.hasRegionAlbum }
    val imageModel: Any = remember(post.imageUrl) {
        if (post.imageUrl.startsWith("/")) File(post.imageUrl) else post.imageUrl
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .background(colors.surface)
            .border(1.dp, colors.outline, LokapTheme.shapes.card)
            .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
        ) {
            AvatarRing(
                avatarUrl = post.author.avatarUrl,
                displayName = post.author.displayName,
                size = 40.dp,
                onClick = onAuthorClick
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = post.author.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(role = Role.Button, onClickLabel = "Xem hồ sơ", onClick = onAuthorClick)
                    )
                    Text(
                        text = " · $timeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                val locText = listOfNotNull(post.location.placeName ?: post.location.wardName, post.location.provinceName)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
                if (locText.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .then(
                                if (locationAction != null) {
                                    Modifier.clickable(role = Role.Button, onClickLabel = "Mở album $locText", onClick = locationAction)
                                } else Modifier
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = locText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            headerTrailing?.invoke()
        }

        if (!post.caption.isNullOrBlank()) {
            Text(
                text = post.caption,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary
            )
        }

        if (post.imageUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceHigh)
                    .border(1.dp, colors.outline, RoundedCornerShape(14.dp))
                    .semantics { contentDescription = post.caption ?: "Ảnh của ${post.author.displayName}" }
                    .pointerInput(post.id, post.myReaction) {
                        detectTapGestures(
                            onDoubleTap = {
                                // Nhấn đúp chỉ thả, không bỏ cảm xúc đang có
                                if (post.myReaction == null) onReact(DOUBLE_TAP_EMOJI)
                                showHeart = true
                                scope.launch {
                                    delay(650)
                                    showHeart = false
                                }
                            }
                        )
                    }
            ) {
                if (!isPreview) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                ImageChip(
                    icon = post.audience.badgeIcon,
                    label = post.audience.badgeLabel,
                    background = colors.primary,
                    content = colors.buttonText,
                    modifier = Modifier.align(Alignment.TopStart),
                    iconOnly = isLargeFont()
                )
                val capturedOn = timeLabels.capturedOn
                if (showCaptureDate && capturedOn != null) {
                    ImageChip(
                        icon = Icons.Filled.PhotoCamera,
                        label = capturedOn,
                        background = Color.Black.copy(alpha = 0.65f),
                        content = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd)
                    )
                }
                if (heartScale > 0.05f) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(72.dp)
                            .scale(heartScale)
                    )
                }
                // Voice kèm ảnh: chạm để nghe (không tự phát khi lướt)
                val audio = post.audioUrl
                val audioMs = post.audioDurationMs
                if (audio != null && audioMs != null) {
                    VoicePlayButton(
                        source = audio,
                        durationMs = audioMs,
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    )
                }
            }
        }

        // Một hàng thì dàn hai đầu như cũ; chữ lớn / máy hẹp thì tự xuống dòng thay vì bị cắt
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            ReactionCountButton(reactions = post.reactions, myReaction = post.myReaction, onReact = onReact)
            if (commentsCount != null) {
                CommentCountButton(count = commentsCount, onClick = onOpenComments)
            }
            if (repost != null) {
                RepostButton(
                    count = repost.count,
                    isReposted = repost.isReposted,
                    enabled = repost.enabled,
                    onClick = repost.onToggle
                )
            }
        }

        footer?.invoke()
    }
}

@Composable
private fun ImageChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    background: Color,
    content: Color,
    modifier: Modifier = Modifier,
    /** Chữ lớn: chỉ icon, nhãn đọc qua contentDescription. */
    iconOnly: Boolean = false
) {
    Row(
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (iconOnly) label else null,
            tint = content,
            modifier = Modifier.size(if (iconOnly) 24.dp else 15.dp)
        )
        if (!iconOnly) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = content,
                fontSize = 12.sp
            )
        }
    }
}

@Preview(
    name = "PostCard - 320dp chữ 2.0",
    widthDp = 320,
    fontScale = 2f,
    showBackground = true,
    backgroundColor = 0xFF121214
)
@Composable
private fun PostCardNarrowLargeFontPreview() {
    val now = Instant.parse("2026-11-20T10:00:00Z")
    LokapTheme {
        PostCard(
            post = Post(
                id = "preview_post",
                author = User(
                    id = "u_lan",
                    username = "ngoclan",
                    displayName = "Nguyễn Thị Ngọc Lan",
                    avatarUrl = null
                ),
                imageUrl = "https://example.com/hoi-an.jpg",
                caption = "Hoàng hôn phố cổ Hội An, đèn lồng sáng rực cả bờ sông Hoài",
                audience = Audience.PUBLIC,
                location = PostLocation(
                    level = LocationLevel.PLACE,
                    provinceCode = "48",
                    provinceName = "Đà Nẵng",
                    wardCode = null,
                    wardName = "Hội An",
                    placeName = "Phố cổ Hội An",
                    landmarkId = null,
                    lat = null,
                    lng = null
                ),
                takenAt = now.minusSeconds(2 * 3_600),
                publicVisibleAt = null,
                reactions = listOf(Reaction("😍", 128), Reaction("🔥", 47), Reaction("😂", 9)),
                myReaction = "😍",
                sendState = PostSendState.SENT
            ),
            now = now,
            onReact = {},
            onAuthorClick = {},
            commentsCount = 36,
            onLocationClick = {},
            repost = RepostToggle(isReposted = false, count = 12, enabled = true) {},
            modifier = Modifier.padding(8.dp)
        )
    }
}
