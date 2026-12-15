package vn.nhom2.lokap.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.rounded.Approval
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.io.File
import vn.nhom2.lokap.core.designsystem.component.AvatarRing
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.media.NowPlayingReader
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.ProfileNote

@Composable
internal fun ProfileHeaderSection(
    uiState: ProfileUiState,
    onAction: (ProfileAction) -> Unit,
    modifier: Modifier = Modifier,
    onOpenStudio: () -> Unit = {},
    onOpenTrips: () -> Unit = {}
) {
    val user = uiState.user ?: return
    val colors = LokapTheme.colors
    val activeNote = remember(user.note) { user.note?.takeIf { it.isActive() } }
    val coverUrl = user.coverUrl ?: uiState.visiblePosts.firstOrNull()?.imageUrl ?: user.avatarUrl
    val coverModel: Any? = remember(coverUrl) {
        coverUrl?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/")) File(it) else it }
    }
    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.toString()?.let { onAction(ProfileAction.PickCoverImage(it)) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        colors.primary.copy(alpha = 0.34f),
                                        colors.surfaceHigh
                                    )
                                )
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.18f),
                                    colors.background.copy(alpha = 0.25f),
                                    colors.background.copy(alpha = 0.85f),
                                    colors.background
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.isMe) {
                        CoverOverlayButton(
                            icon = Icons.Rounded.Image,
                            contentDescription = "Đổi ảnh bìa",
                            loading = uiState.isUpdatingCover,
                            onClick = {
                                if (!uiState.isUpdatingCover) {
                                    coverPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            }
                        )
                    } else {
                        CoverOverlayButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                            onClick = { onAction(ProfileAction.NavigateBack) }
                        )
                    }

                    if (uiState.isMe) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverOverlayButton(
                                icon = Icons.Filled.PersonAdd,
                                contentDescription = "Thêm bạn",
                                onClick = { onAction(ProfileAction.OpenAddFriend) }
                            )
                            CoverOverlayButton(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Cài đặt",
                                onClick = { onAction(ProfileAction.OpenSettings) }
                            )
                        }
                    } else {
                        var menuExpanded by remember { mutableStateOf(false) }
                        val isBlocked = uiState.friendStatus == FriendStatus.BLOCKED
                        Box {
                            CoverOverlayButton(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Tuỳ chọn với người này",
                                onClick = { menuExpanded = true }
                            )
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                modifier = Modifier.background(colors.surfaceHigh)
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (isBlocked) "Bỏ chặn" else "Chặn",
                                            color = if (isBlocked) colors.textPrimary else colors.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Block,
                                            contentDescription = null,
                                            tint = if (isBlocked) colors.textPrimary else colors.error
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        if (isBlocked) {
                                            onAction(ProfileAction.Unblock)
                                        } else {
                                            onAction(ProfileAction.OpenBlockDialog)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 92.dp, start = 16.dp, end = 16.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Tên và username được xuống dòng thay vì cắt sớm khi chữ lớn
                    Text(
                        text = user.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "@${user.username}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // FlowRow: cột nào không đủ chỗ thì xuống hàng dưới, không bị ép thành cột chữ dọc
                    // (chữ 160%: "33/34 Tỉnh thành" từng bị bóp còn vài dp và đẩy cả phần đầu dài ra).
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TikTokStatItem(
                            value = if (uiState.photoStatus == ProfilePhotoStatus.READY) uiState.postCount.toString() else "—",
                            label = "Bài viết"
                        )
                        TikTokStatItem(
                            value = uiState.friendCount.toString(),
                            label = "Bạn bè",
                            onClick = if (uiState.isMe) {
                                { onAction(ProfileAction.OpenFriends) }
                            } else {
                                null
                            }
                        )
                        if (uiState.showFootprints) {
                            TikTokStatItem(
                                value = "${uiState.visitedProvincesCount}/${uiState.totalProvincesCount}",
                                label = "Tỉnh thành",
                                onClick = if (uiState.isMe) {
                                    { onAction(ProfileAction.OpenFootprints) }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val noteContext = LocalContext.current
                    if (activeNote != null || uiState.isMe) {
                        ProfileNoteBubble(
                            note = activeNote,
                            isMe = uiState.isMe,
                            onClick = when {
                                uiState.isMe -> ({ onAction(ProfileAction.OpenNoteSheet) })
                                activeNote?.hasMusic == true -> ({
                                    NowPlayingReader.openTrack(
                                        context = noteContext,
                                        title = activeNote.trackTitle.orEmpty(),
                                        artist = activeNote.trackArtist,
                                        appName = activeNote.musicApp
                                    )
                                })
                                else -> null
                            }
                        )
                    }

                    Box(contentAlignment = Alignment.BottomEnd) {
                        AvatarRing(
                            avatarUrl = user.avatarUrl,
                            displayName = user.displayName,
                            size = 68.dp,
                            hasNewPost = uiState.visiblePosts.isNotEmpty(),
                            onClick = if (uiState.isMe) {
                                { onAction(ProfileAction.OpenEditProfileSheet) }
                            } else {
                                null
                            }
                        )
                        if (uiState.isMe) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary)
                                    .border(2.dp, colors.background, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        val bioText = user.bio.ifBlank { uiState.bio }
        if (bioText.isNotBlank()) {
            Text(
                text = bioText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                ),
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        if (uiState.isMe) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TikTokShortcutPill(
                        icon = Icons.Rounded.Edit,
                        label = "Sửa hồ sơ",
                        accent = true,
                        onClick = { onAction(ProfileAction.OpenEditProfileSheet) },
                        modifier = Modifier.weight(1f)
                    )
                    TikTokShortcutPill(
                        icon = Icons.Rounded.AutoStories,
                        label = "Studio",
                        onClick = onOpenStudio,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Chữ lớn: nhãn xuống dòng trong ô; IntrinsicSize.Min giữ bốn ô cao bằng nhau
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactFeatureTile(
                        icon = Icons.Rounded.Group,
                        label = "Bạn bè",
                        onClick = { onAction(ProfileAction.OpenFriends) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    CompactFeatureTile(
                        icon = Icons.Rounded.LocationOn,
                        label = "Dấu chân",
                        onClick = { onAction(ProfileAction.OpenFootprints) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    CompactFeatureTile(
                        icon = Icons.Rounded.Approval,
                        label = "Dấu mộc",
                        onClick = { onAction(ProfileAction.OpenStamps) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    CompactFeatureTile(
                        icon = Icons.Rounded.Luggage,
                        label = "Album chung",
                        onClick = onOpenTrips,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        } else {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                OtherUserRelationshipBar(
                    friendStatus = uiState.friendStatus,
                    isWorking = uiState.isUpdatingFriendship,
                    isFriendLimitReached = uiState.isFriendLimitReached,
                    onAction = onAction
                )
            }
        }
    }
}

@Composable
private fun CoverOverlayButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    loading: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.42f),
            border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = contentDescription,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TikTokStatItem(
    value: String,
    label: String,
    onClick: (() -> Unit)? = null
) {
    val colors = LokapTheme.colors
    Column(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClickLabel = "Mở $label", onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 2.dp, horizontal = 3.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            ),
            color = colors.textPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp
            ),
            color = colors.textSecondary
        )
    }
}

@Composable
private fun TikTokShortcutPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false
) {
    val colors = LokapTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (accent) colors.primarySoft else colors.surfaceHigh,
        border = BorderStroke(
            width = 0.7.dp,
            color = if (accent) colors.primary.copy(alpha = 0.3f) else colors.outline.copy(alpha = 0.28f)
        ),
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (accent) colors.onPrimarySoft else colors.primaryText,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (accent) colors.onPrimarySoft else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactFeatureTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceHigh.copy(alpha = 0.75f),
        border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.24f)),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "Mở $label", onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                // Đủ chỗ cho "Album chung" ở chữ 160% (tách hai dòng theo từ, không còn "Album …")
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfileNoteBubble(
    note: ProfileNote?,
    isMe: Boolean,
    onClick: (() -> Unit)?
) {
    val colors = LokapTheme.colors
    val hasMusic = note?.hasMusic == true
    val hasText = note?.text?.isNotBlank() == true

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceHigh.copy(alpha = 0.96f),
            border = BorderStroke(
                width = 0.8.dp,
                color = if (hasMusic) colors.primary.copy(alpha = 0.45f) else colors.outline.copy(alpha = 0.3f)
            ),
            shadowElevation = 2.dp,
            modifier = Modifier
                .widthIn(min = 84.dp, max = 148.dp)
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(16.dp))
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = "Cập nhật ghi chú",
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
            ) {
                if (hasMusic) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = buildString {
                                append(note?.trackTitle.orEmpty())
                                if (!note?.trackArtist.isNullOrBlank()) {
                                    append(" · ")
                                    append(note?.trackArtist)
                                }
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                when {
                    hasText -> {
                        Text(
                            text = note?.text.orEmpty(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp
                            ),
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    !hasMusic && isMe -> {
                        Text(
                            text = "Bạn có tin vui?",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(colors.surfaceHigh)
                .border(0.6.dp, colors.outline.copy(alpha = 0.3f), CircleShape)
        )
    }
}

@Composable
internal fun ProfileNoteBottomSheetContent(
    noteText: String,
    trackTitle: String,
    trackArtist: String,
    musicApp: String,
    hasExistingNote: Boolean,
    isSaving: Boolean,
    onNoteTextChange: (String) -> Unit,
    onTrackTitleChange: (String) -> Unit,
    onTrackArtistChange: (String) -> Unit,
    onApplyDetectedTrack: (String, String, String) -> Unit,
    onClearMusic: () -> Unit,
    onDeleteNote: () -> Unit,
    onSaveNote: () -> Unit
) {
    val colors = LokapTheme.colors
    val context = LocalContext.current
    var musicHint by remember { mutableStateOf<String?>(null) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.outline,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        focusedLabelColor = colors.primaryText,
        unfocusedLabelColor = colors.textSecondary,
        focusedPlaceholderColor = colors.textTertiary,
        unfocusedPlaceholderColor = colors.textTertiary,
        cursorColor = colors.primary
    )

    // Nút Lưu/Xoá nằm ngoài vùng cuộn: khi bàn phím mở, phần nhập co lại và cuộn được,
    // còn hàng nút luôn đứng ngay trên mép bàn phím thay vì bị che một nửa.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Ghi chú 24 giờ",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                Text(
                    text = "Chia sẻ suy nghĩ hoặc bài nhạc đang nghe để bạn bè cùng thấy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            OutlinedTextField(
                value = noteText,
                onValueChange = onNoteTextChange,
                label = { Text("Ghi chú ngắn (${noteText.length}/${ProfileNote.MAX_TEXT_LENGTH})") },
                placeholder = { Text("Hôm nay của bạn thế nào?") },
                singleLine = false,
                maxLines = 2,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceHigh,
                border = BorderStroke(0.8.dp, colors.outline.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Nhạc đang nghe",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (trackTitle.isNotBlank() || trackArtist.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Xoá nhạc khỏi ghi chú",
                                        onClick = onClearMusic
                                    )
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Xoá nhạc",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.error
                                )
                            }
                        }
                    }

                    if (trackTitle.isNotBlank()) {
                        val subtitle = remember(trackArtist, musicApp) {
                            listOf(trackArtist, musicApp).filter { it.isNotBlank() }.joinToString(" · ")
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.primarySoft.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = colors.onPrimarySoft,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = trackTitle,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    DetectMusicButton(
                        onClick = {
                            if (!NowPlayingReader.hasPermission(context)) {
                                musicHint = "Cần bật quyền Truy cập thông báo cho Lokap để tự đọc nhạc từ Spotify / YouTube Music."
                                NowPlayingReader.openPermissionSettings(context)
                            } else {
                                val detected = NowPlayingReader.getCurrentTrack(context)
                                if (detected != null) {
                                    musicHint = "Đã lấy từ ${detected.appName}"
                                    onApplyDetectedTrack(detected.title, detected.artist.orEmpty(), detected.appName)
                                } else {
                                    musicHint = "Chưa thấy bài nhạc nào đang phát. Bạn hãy mở nhạc trên Spotify / YouTube Music hoặc nhập thủ công bên dưới."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (musicHint != null) {
                        Text(
                            text = musicHint.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = trackTitle,
                            onValueChange = onTrackTitleChange,
                            label = { Text("Tên bài hát") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = trackArtist,
                            onValueChange = onTrackArtistChange,
                            label = { Text("Ca sĩ") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (hasExistingNote) {
                GhostButton(
                    text = "Xoá note",
                    onClick = onDeleteNote,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f)
                )
            }
            PinkButton(
                text = "Lưu ghi chú",
                onClick = onSaveNote,
                loading = isSaving,
                enabled = !isSaving && (noteText.isNotBlank() || trackTitle.isNotBlank()),
                modifier = Modifier.weight(1.4f)
            )
        }
    }
}

/**
 * Nút đọc bài đang phát. Không dùng GhostButton (chỉ một dòng nên bị cắt thành "(Spotify / YT …"):
 * tên dịch vụ nằm ở dòng phụ và cả hai dòng tự xuống dòng khi chữ lớn.
 */
@Composable
private fun DetectMusicButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    OutlinedButton(
        onClick = onClick,
        shape = LokapTheme.shapes.button,
        border = BorderStroke(1.dp, colors.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.surface,
            contentColor = colors.textPrimary
        ),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.sm),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(spacing.sm))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Lấy bài đang phát",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
            Text(
                text = "Spotify / YouTube Music",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
