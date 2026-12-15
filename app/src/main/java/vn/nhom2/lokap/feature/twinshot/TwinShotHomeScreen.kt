package vn.nhom2.lokap.feature.twinshot

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.AvatarRing
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPhase
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinTerms
import vn.nhom2.lokap.domain.twinshot.TwinTime

// ---------------------------------------------------------------- HOME

@Composable
internal fun TwinHomeContent(
    state: TwinShotHomeUiState,
    onAction: (TwinShotHomeAction) -> Unit,
    openSession: (String) -> Unit
) {
    val spacing = LokapTheme.spacing
    if (state.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .centeredMaxWidth(ListMaxWidth)
            .padding(horizontal = spacing.lg)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        state.incoming.forEach { InviteCard(it, busyLinked = state.isLinked, isBusy = state.isBusy, onAction = onAction) }
        when (val link = state.link) {
            TwinLinkView.None -> {
                EmptyState(
                    title = "Chụp cùng một người bạn ở xa",
                    actionLabel = "Mời một người bạn",
                    onActionClick = { onAction(TwinShotHomeAction.OpenPicker) }
                )
                // Ảnh mình đã gửi của liên kết cũ vẫn xem và lưu được (D9).
                if (state.hasSent) JournalButton(onAction, Modifier.align(Alignment.CenterHorizontally))
            }
            is TwinLinkView.Pending -> {
                TwinCard {
                    PersonRow(link.partner)
                    Text("Đang chờ ${link.partner.name} trả lời", style = MaterialTheme.typography.bodyLarge, color = LokapTheme.colors.textPrimary)
                    GhostButton(
                        text = "Thu hồi lời mời", onClick = { onAction(TwinShotHomeAction.RevokeInvite) },
                        enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()
                    )
                }
                if (state.hasSent) JournalButton(onAction, Modifier.align(Alignment.CenterHorizontally))
            }
            is TwinLinkView.Ended -> {
                EmptyState(
                    title = "Liên kết đã kết thúc",
                    actionLabel = "Mời một người bạn",
                    onActionClick = { onAction(TwinShotHomeAction.OpenPicker) }
                )
                JournalButton(onAction, Modifier.align(Alignment.CenterHorizontally))
                TextButton(
                    onClick = { onAction(TwinShotHomeAction.DismissEnded) },
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)
                ) { Text("Đóng") }
            }
            is TwinLinkView.Active -> ActiveContent(state, link, onAction, openSession)
        }
        Box(Modifier.padding(bottom = spacing.xl))
    }
}

@Composable
private fun ColumnScope.ActiveContent(
    state: TwinShotHomeUiState,
    link: TwinLinkView.Active,
    onAction: (TwinShotHomeAction) -> Unit,
    openSession: (String) -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val deviceZone = ZoneId.systemDefault()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
        PersonRow(link.partner, Modifier.weight(1f))
        LokapCircleIconButton(
            icon = Icons.Rounded.Add, contentDescription = "Lên lịch",
            onClick = { onAction(TwinShotHomeAction.NewSchedule) }, enabled = !state.isBusy
        )
    }

    if (state.toAnswer.isNotEmpty()) {
        TwinSectionTitle("Chờ bạn trả lời")
        state.toAnswer.forEach { ProposalCard(it, deviceZone, mine = false, isBusy = state.isBusy, onAction = onAction) }
    }
    if (state.waiting.isNotEmpty()) {
        TwinSectionTitle("Chờ ${link.partner.name} trả lời")
        state.waiting.forEach { ProposalCard(it, deviceZone, mine = true, isBusy = state.isBusy, onAction = onAction) }
    }

    TwinSectionTitle("Lịch hẹn")
    if (state.agenda.isEmpty()) {
        Text("Chưa có lịch", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
    }
    state.agenda.forEach { AgendaCard(it, deviceZone, state.isBusy, onAction, openSession) }
    PinkButton(
        text = "Lên lịch", onClick = { onAction(TwinShotHomeAction.NewSchedule) }, leadingIcon = Icons.Rounded.Event,
        enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()
    )

    GhostButton(
        text = "Nhật ký đôi", onClick = { onAction(TwinShotHomeAction.OpenJournal) },
        leadingIcon = Icons.AutoMirrored.Rounded.MenuBook, modifier = Modifier.fillMaxWidth()
    )

    TwinSectionTitle("Nhắc trước")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        TwinConst.LEAD_CHOICES.forEach { minutes ->
            GlassChip(
                label = "$minutes phút", selected = minutes == state.leadMin,
                onClick = { onAction(TwinShotHomeAction.SetLead(minutes)) }
            )
        }
    }

    TextButton(
        onClick = { onAction(TwinShotHomeAction.AskStop) }, enabled = !state.isBusy,
        modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)
    ) { Text("Ngừng liên kết", color = colors.error) }
}

@Composable
private fun JournalButton(onAction: (TwinShotHomeAction) -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = { onAction(TwinShotHomeAction.OpenJournal) }, modifier = modifier.heightIn(min = 48.dp)) {
        Text("Nhật ký đôi")
    }
}

@Composable
private fun PersonRow(person: TwinPerson, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.md)
    ) {
        AvatarRing(avatarUrl = person.avatarUrl, displayName = person.name, size = 48.dp)
        Text(
            person.name, style = MaterialTheme.typography.titleMedium, color = LokapTheme.colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InviteCard(card: TwinInviteCard, busyLinked: Boolean, isBusy: Boolean, onAction: (TwinShotHomeAction) -> Unit) {
    TwinCard {
        PersonRow(card.from)
        Text("${card.from.name} mời bạn chụp TwinShot", style = MaterialTheme.typography.bodyLarge, color = LokapTheme.colors.textPrimary)
        if (busyLinked) {
            Text("Bạn đang có một liên kết TwinShot", style = MaterialTheme.typography.bodyMedium, color = LokapTheme.colors.textSecondary)
            GhostButton(
                text = "Từ chối", onClick = { onAction(TwinShotHomeAction.DeclineInvite(card.pair.id)) },
                enabled = !isBusy, modifier = Modifier.fillMaxWidth()
            )
        } else {
            PinkButton(
                text = "Xem lời mời", onClick = { onAction(TwinShotHomeAction.OpenInvite(card.pair.id)) },
                enabled = !isBusy, modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Giờ trên máy này (to) + giờ theo múi giờ của lịch (nhỏ). */
@Composable
private fun TwoClocks(at: Instant, scheduleZone: ZoneId, deviceZone: ZoneId) {
    val colors = LokapTheme.colors
    Text(TwinClockText.device(at, deviceZone), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
    Text(TwinClockText.original(at, scheduleZone), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
}

private fun TwinTerms.summary(): String = buildString {
    append(mode.label)
    append(" · ").append(durationMin).append(" phút")
    if (mode == TwinMode.RELAY) append(" · hạn ").append(relayHours).append(" giờ")
    append(" · ").append(repeat.label)
}

@Composable
private fun ProposalCard(
    item: TwinProposalItem,
    deviceZone: ZoneId,
    mine: Boolean,
    isBusy: Boolean,
    onAction: (TwinShotHomeAction) -> Unit
) {
    val colors = LokapTheme.colors
    val s = item.schedule
    val o = item.override
    TwinCard {
        Text(s.terms.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        when {
            o != null -> Text("Chỉ lần ${TwinClockText.day(o.day)}", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            s.replaces != null && s.fromDay != null ->
                Text("Từ ${TwinClockText.day(s.fromDay!!)}", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        }
        TwoClocks(item.startAt, s.terms.zoneId, deviceZone)
        if (o == null) Text(s.terms.summary(), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        if (s.terms.prompt.isNotBlank() && o == null) {
            Text(s.terms.prompt, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
        }
        if (mine) {
            if (o == null) {
                GhostButton(
                    text = "Huỷ lịch", onClick = { onAction(TwinShotHomeAction.AskCancelSchedule(s.id)) },
                    enabled = !isBusy, modifier = Modifier.fillMaxWidth()
                )
            }
            return@TwinCard
        }
        if (o != null) {
            PinkButton(
                text = "Đồng ý", onClick = { onAction(TwinShotHomeAction.AnswerOverride(s.id, o.day, o.version, agree = true)) },
                enabled = !isBusy, modifier = Modifier.fillMaxWidth()
            )
            GhostButton(
                text = "Từ chối", onClick = { onAction(TwinShotHomeAction.AnswerOverride(s.id, o.day, o.version, agree = false)) },
                enabled = !isBusy, modifier = Modifier.fillMaxWidth()
            )
            return@TwinCard
        }
        if (!item.canAgree) {
            Text("Giờ hẹn không khớp múi giờ, hãy đề xuất lại", style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        PinkButton(
            text = "Đồng ý", onClick = { onAction(TwinShotHomeAction.Answer(s.id, s.version, agree = true)) },
            enabled = !isBusy && item.canAgree, modifier = Modifier.fillMaxWidth()
        )
        GhostButton(
            text = "Đề xuất giờ khác", onClick = { onAction(TwinShotHomeAction.Repropose(s.id)) },
            enabled = !isBusy, modifier = Modifier.fillMaxWidth()
        )
        TextButton(
            onClick = { onAction(TwinShotHomeAction.Answer(s.id, s.version, agree = false)) }, enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text("Từ chối", color = colors.error) }
    }
}

@Composable
private fun AgendaCard(
    item: TwinAgendaItem,
    deviceZone: ZoneId,
    isBusy: Boolean,
    onAction: (TwinShotHomeAction) -> Unit,
    openSession: (String) -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val s = item.schedule
    val occ = item.occurrence
    var menu by remember { mutableStateOf(false) }
    TwinCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(s.terms.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                TwoClocks(occ.startAt, s.terms.zoneId, deviceZone)
            }
            Box {
                LokapCircleIconButton(
                    icon = Icons.Rounded.MoreVert, contentDescription = "Tuỳ chọn lần hẹn",
                    onClick = { menu = true }, enabled = !isBusy
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (item.canEdit) {
                        DropdownMenuItem(text = { Text("Chỉ lần này") }, onClick = {
                            menu = false; onAction(TwinShotHomeAction.OnceOnly(s.id, occ.day))
                        })
                        if (s.terms.repeat != TwinRepeat.NONE) {
                            DropdownMenuItem(text = { Text("Từ hôm nay") }, onClick = {
                                menu = false; onAction(TwinShotHomeAction.FromToday(s.id, occ.day))
                            })
                        }
                        DropdownMenuItem(text = { Text("Huỷ lần này") }, onClick = {
                            menu = false; onAction(TwinShotHomeAction.AskCancelOccurrence(s.id, occ.day))
                        })
                    }
                    DropdownMenuItem(text = { Text("Huỷ lịch") }, onClick = {
                        menu = false; onAction(TwinShotHomeAction.AskCancelSchedule(s.id))
                    })
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            GlassChip(label = item.phase.label, selected = item.phase == TwinPhase.OPEN)
            GlassChip(label = s.terms.mode.label)
            if (occ.overridden) GlassChip(label = "Đã đổi giờ")
        }
        if (item.pendingOverride != null) {
            Text("Đang chờ trả lời đổi giờ", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        if (item.phase == TwinPhase.OPEN) {
            PinkButton(
                text = "Mở phòng", onClick = { openSession(occ.sessionId) }, leadingIcon = Icons.Rounded.CameraAlt,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// ---------------------------------------------------------------- SCOPE

private val SCOPE_LINES = listOf(
    Icons.Rounded.Person to "Tên và ảnh đại diện",
    Icons.Rounded.Event to "Lịch hẹn và múi giờ của lịch",
    Icons.Rounded.CameraAlt to "Ảnh bạn gửi trong buổi hẹn",
    Icons.AutoMirrored.Rounded.Chat to "Lời nhắn",
    Icons.Rounded.Schedule to "Giờ địa phương lúc chụp",
    Icons.Rounded.LocationCity to "Tên thành phố nếu bạn tự gõ",
    Icons.Rounded.LocationOff to "Không dùng GPS"
)

@Composable
internal fun TwinScopePanel(scope: TwinScope, isBusy: Boolean, onAction: (TwinShotHomeAction) -> Unit) {
    val spacing = LokapTheme.spacing
    val person = when (scope) {
        is TwinScope.Invite -> scope.friend
        is TwinScope.Accept -> scope.invite.from
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .centeredMaxWidth(ListMaxWidth)
            .padding(horizontal = spacing.lg)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        PersonRow(person)
        TwinCard {
            SCOPE_LINES.forEach { (icon, text) -> TwinIconLine(icon, text) }
        }
        when (scope) {
            is TwinScope.Invite -> PinkButton(
                text = "Gửi lời mời", onClick = { onAction(TwinShotHomeAction.SendInvite) },
                loading = isBusy, enabled = !isBusy, modifier = Modifier.fillMaxWidth()
            )
            is TwinScope.Accept -> {
                PinkButton(
                    text = "Đồng ý", onClick = { onAction(TwinShotHomeAction.AcceptInvite) },
                    loading = isBusy, enabled = !isBusy, modifier = Modifier.fillMaxWidth()
                )
                GhostButton(
                    text = "Từ chối", onClick = { onAction(TwinShotHomeAction.DeclineInvite(scope.invite.pair.id)) },
                    enabled = !isBusy, modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Box(Modifier.padding(bottom = spacing.xl))
    }
}

// ---------------------------------------------------------------- Chọn bạn

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TwinFriendPicker(state: TwinShotHomeUiState, onAction: (TwinShotHomeAction) -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    ModalBottomSheet(
        onDismissRequest = { onAction(TwinShotHomeAction.ClosePicker) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = LokapTheme.shapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.textPrimary
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = spacing.lg)) {
            Text("Chọn bạn", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = spacing.md))
            when {
                !state.friendsLoaded -> Box(Modifier.fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) {
                    LokapPulseLoader()
                }
                state.friends.isEmpty() ->
                    Text("Chưa có bạn bè", color = colors.textSecondary, modifier = Modifier.padding(vertical = spacing.lg))
                else -> LazyColumn(Modifier.fillMaxWidth()) {
                    items(state.friends, key = { it.id }) { friend ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { onAction(TwinShotHomeAction.PickFriend(friend.id)) }
                                .padding(vertical = spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.md)
                        ) {
                            AvatarRing(avatarUrl = friend.avatarUrl, displayName = friend.displayName, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text(friend.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("@${friend.username}", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(bottom = spacing.lg))
        }
    }
}

// ---------------------------------------------------------------- Preview

@LokapAdaptivePreviews
@Composable
private fun TwinShotActivePreview() {
    val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    val start = LocalDateTime.of(2026, 12, 19, 19, 0)
    val pair = TwinPair(
        "a_b", listOf("a", "b"), "a", TwinPairStatus.ACTIVE, 1, null, null, null, null, null, null
    )
    val schedule = TwinSchedule(
        id = "s", pairId = "a_b", generation = 1,
        terms = TwinTerms(TwinActivity.DINNER, "Cùng ăn tối", "Hôm nay bạn ăn món gì?", TwinMode.SIMULTANEOUS, start, zone, 45, 24, TwinRepeat.WEEKLY),
        startAt = TwinTime.startAt(start, zone), version = 1, proposedBy = "b", awaiting = "a", acceptedVersion = null,
        status = TwinScheduleStatus.PROPOSED, replaces = null, fromDay = null, endDay = null, replacedBy = null, updatedBy = "b"
    )
    val occ = TwinTime.occurrences(schedule, emptyMap(), schedule.startAt.minusSeconds(1), schedule.startAt.plusSeconds(1)).first()
    LokapTheme {
        TwinShotScreen(
            state = TwinShotHomeUiState(
                meId = "a", isLoading = false,
                link = TwinLinkView.Active(pair, TwinPerson("b", "Bình", null)),
                toAnswer = listOf(TwinProposalItem(schedule, null, schedule.startAt)),
                agenda = listOf(TwinAgendaItem(schedule, occ, TwinPhase.UPCOMING, null))
            ),
            onAction = {}, onBack = {}, openSession = {}
        )
    }
}
