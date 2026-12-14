// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.ui.icons.SfIcons
import android.content.Intent
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import com.music.aurelis.ui.components.IosSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.rememberIsDeviceOnline
import com.music.aurelis.data.listentogether.JamInviteLink
import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.data.listentogether.PartyActivity
import com.music.aurelis.data.listentogether.PartyMember
import com.music.aurelis.data.listentogether.PartyTrack
import com.music.aurelis.data.listentogether.partyUpcomingAfter
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.AurelisSuccessGreen
import com.music.aurelis.ui.theme.AurelisWarningAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.music.aurelis.ui.components.LocalReducedMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenTogetherScreen(
    inviteCode: String? = null,
    onInviteHandled: () -> Unit = {},
    onOpenMoods: (String, String) -> Unit,
    currentSongArtworkUrl: String? = null,
    currentSongVideoId: String? = null,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val state by ListenTogether.state.collectAsStateWithLifecycle()
    val isOnline = rememberIsDeviceOnline()
    val controller = rememberMediaController()
    val resolvedPlayerArtwork = currentSongArtworkUrl
        ?: controller?.currentMediaItem?.mediaMetadata?.artworkUri?.toString()
    val resolvedPlayerVideoId = currentSongVideoId
        ?: controller?.currentMediaItem?.mediaId
    val localArtworkByVideoId = remember(controller, state.queue.seq, state.playback.seq) {
        buildMap<String, String> {
            val c = controller ?: return@buildMap
            val count = c.mediaItemCount.coerceAtMost(100)
            for (i in 0 until count) {
                val item = c.getMediaItemAt(i)
                val uri = item.mediaMetadata.artworkUri?.toString()
                if (!uri.isNullOrBlank() && item.mediaId.isNotBlank()) {
                    put(item.mediaId, uri)
                }
            }
        }
    }
    val activity by ListenTogether.activity.collectAsStateWithLifecycle()

    var codeInput by remember(inviteCode) { mutableStateOf(inviteCode.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var nickname by remember { mutableStateOf(ListenTogether.nickname()) }
    var maxMembers by remember { mutableIntStateOf(5) }
    var sheet by remember { mutableStateOf<PartySheet?>(null) }

    // Hoisted so a sheet can be *animated* away rather than dropped out of the
    // composition, which is the only way one sheet can hand over to another:
    // see the invite that follows a create.
    val sheetState = rememberModalBottomSheetState()

    /**
     * Hands the create sheet over to the invite sheet, with the party page
     * visible in between.
     *
     * Three separate things, and the order is the whole point. The create sheet
     * is *animated* down rather than dropped out of the composition, because
     * swapping one sheet's contents for another's under a drawer that never
     * moved is a swap, and a swap is the one thing that does not read as a new
     * sheet arriving. Then a beat with nothing over the page at all: what is
     * underneath has just become a different page — a code, a member list — and
     * an invite that rises immediately means nobody ever sees that it did. Only
     * then the invite, from a fresh mount, so it slides.
     */
    val showInviteAfterCreate: suspend () -> Unit = {
        runCatching { sheetState.hide() }
        sheet = null
        delay(INVITE_SHEET_DELAY_MS)
        // A second is long enough to have gone and opened something else in,
        // and being interrupted by a drawer nobody asked for is worse than not
        // being offered the link.
        if (sheet == null) sheet = PartySheet.Invite
    }

    /** The system chooser, with the link and the spoken-aloud code together. */
    val shareInvite: () -> Unit = {
        state.code?.let { partyCode ->
            val message = JamInviteLink.url(partyCode) +
                System.lineSeparator() + System.lineSeparator() +
                uiResources.getString(R.string.listen_together_share_text, partyCode)
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                    },
                    null,
                ),
            )
        }
    }

    /**
     * Looks a party up and puts its faces on screen, rather than joining it.
     *
     * Both doors in — a tapped link and six characters typed — come through
     * here, so what the listener agrees to is the same picture either way.
     */
    val openPartyPreview: (String) -> Unit = { previewCode ->
        busy = true
        failure = null
        scope.launch {
            ListenTogether.previewParty(previewCode)
                .onSuccess { sheet = PartySheet.Confirm(it) }
                .onFailure { failure = it.message }
            busy = false
        }
    }

    // A membership outlives the process; the socket does not. Opening it when
    // the screen is looked at — rather than on every cold start — is what keeps
    // a feature nobody is currently using off the radio.
    LaunchedEffect(Unit) { ListenTogether.ensureConnected() }
    DisposableEffect(Unit) {
        ListenTogether.setScreenActive(true)
        onDispose {
            ListenTogether.setScreenActive(false)
        }
    }

    // Guest and account users use the same explicit confirmation sheet.
    LaunchedEffect(inviteCode) {
        val code = inviteCode ?: return@LaunchedEffect
        if (busy) return@LaunchedEffect

        if (state.code.equals(code, ignoreCase = true)) {
            onInviteHandled()
            return@LaunchedEffect
        }

        // A link says which party, not that this device has agreed to join it.
        // The confirm sheet is what actually joins — the same one a typed
        // code goes through, whether or not this device is already in a
        // party.
        openPartyPreview(code)
        onInviteHandled()
    }

    sheet?.let { open ->
        ModalBottomSheet(
            onDismissRequest = {
                sheet = null
                // Closed with the message unread is still read: leaving it set
                // would surface it on the page underneath, as a line about a
                // sheet that is no longer there.
                failure = null
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            when (open) {
                PartySheet.Create -> CreatePartySheet(
                    avatarUrl = ListenTogether.myAvatarUrl(),
                    nickname = nickname,
                    onNicknameChange = {
                        nickname = it.take(80)
                        ListenTogether.setNickname(nickname)
                    },
                    maxMembers = maxMembers,
                    onMaxMembersChange = { maxMembers = it.coerceIn(2, 10) },
                    busy = busy,
                    enabled = isOnline,
                    error = failure,
                    onCreate = {
                        if (!isOnline) return@CreatePartySheet
                        busy = true
                        failure = null
                        scope.launch {
                            failure = ListenTogether.createParty(nickname, maxMembers)
                                .exceptionOrNull()?.message
                            busy = false
                            if (failure == null) showInviteAfterCreate()
                        }
                    },
                )

                PartySheet.JoinCode -> JoinPartySheet(
                    code = codeInput,
                    onCodeChange = { typed ->
                        codeInput = typed.filter(Char::isLetterOrDigit)
                            .uppercase()
                            .take(ListenTogether.CODE_LENGTH)
                        // Typing is the retry. Keeping "no party with that
                        // code" on screen while the code is being corrected
                        // makes it read as a verdict on what is there now.
                        failure = null
                    },
                    busy = busy,
                    enabled = isOnline,
                    error = failure,
                    onSubmit = { if (isOnline) openPartyPreview(codeInput) },
                )

                is PartySheet.Confirm -> JoinConfirmSheet(
                    preview = open.preview,
                    avatarUrl = ListenTogether.myAvatarUrl(),
                    nickname = nickname,
                    onNicknameChange = {
                        nickname = it.take(80)
                        ListenTogether.setNickname(nickname)
                    },
                    busy = busy,
                    error = failure,
                    onDismiss = {
                        sheet = null
                        failure = null
                    },
                    onJoin = {
                        busy = true
                        failure = null
                        scope.launch {
                            val problem = if (state.inParty) {
                                when (
                                    val switched = ListenTogether.switchPartyWithRecovery(
                                        open.preview.code,
                                        nickname,
                                    )
                                ) {
                                    is ListenTogether.SwitchPartyResult.Success -> null
                                    is ListenTogether.SwitchPartyResult.TargetFailedRecovered ->
                                        switched.targetError
                                    is ListenTogether.SwitchPartyResult.TargetFailedNoParty ->
                                        switched.targetError
                                }
                            } else {
                                ListenTogether.joinParty(open.preview.code, nickname)
                                    .exceptionOrNull()?.message
                            }
                            failure = problem
                            busy = false
                            if (problem == null) {
                                codeInput = ""
                                sheet = null
                            }
                        }
                    },
                )

                PartySheet.Invite -> InviteSheet(
                    code = state.code.orEmpty(),
                    link = JamInviteLink.url(state.code.orEmpty()),
                    onShareLink = {
                        sheet = null
                        shareInvite()
                    },
                    onCopyCode = {
                        clipboard.setText(AnnotatedString(state.code.orEmpty()))
                        Toast.makeText(
                            context,
                            uiResources.getString(R.string.copy_code),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )

                PartySheet.Members -> PartyMembersSheetContent(
                    state = state,
                    onSetCapacity = ListenTogether::setMaxMembers,
                    onKick = ListenTogether::kick,
                )

                PartySheet.Options -> PartyOptionsSheetContent(
                    state = state,
                    activity = activity,
                    onCopyCode = {
                        clipboard.setText(AnnotatedString(state.code.orEmpty()))
                        Toast.makeText(
                            context,
                            uiResources.getString(R.string.copy_code),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onShareInvite = { sheet = PartySheet.Invite },
                    onSetHostOnlyControl = ListenTogether::setHostOnlyControl,
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (state.inParty) {
                    Modifier.background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to AccentRed.copy(alpha = 0.30f),
                                0.24f to AccentRed.copy(alpha = 0.14f),
                                0.52f to Color.Transparent,
                            ),
                        ),
                    )
                } else {
                    Modifier
                },
            ),
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        if (!state.inParty) {
            SettingsPageTitle(stringResource(R.string.listen_together))
            Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                JamLiveStatusPill(state)
            }
            Spacer(Modifier.height(6.dp))
            if (!isOnline) {
                CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
                Spacer(Modifier.height(12.dp))
            }
            PartyLanding(
                avatarUrl = ListenTogether.myAvatarUrl(),
                enabled = !busy && isOnline,
                // The last attempt's message does not belong on the next one.
                onCreate = {
                    failure = null
                    sheet = PartySheet.Create
                },
                onJoin = {
                    failure = null
                    sheet = PartySheet.JoinCode
                },
            )
        } else {
            InAParty(
                state = state,
                currentSongArtworkUrl = resolvedPlayerArtwork,
                currentSongVideoId = resolvedPlayerVideoId,
                localArtworkByVideoId = localArtworkByVideoId,
                onCopy = {
                    clipboard.setText(AnnotatedString(state.code.orEmpty()))
                    Toast.makeText(
                        context,
                        uiResources.getString(R.string.copy_code),
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                onShare = { sheet = PartySheet.Invite },
                onOpenMembers = { sheet = PartySheet.Members },
                onOpenOptions = { sheet = PartySheet.Options },
                onOpenMoods = {
                    val current = ListenTogether.state.value
                    val code = current.code
                    val memberId = current.you?.memberId
                    if (code != null && memberId != null) onOpenMoods(code, memberId)
                },
                onLeave = { scope.launch { ListenTogether.leaveParty() } },
                onSetHostOnlyControl = ListenTogether::setHostOnlyControl,
            )
        }

        // Only when nothing is covering it. A sheet is a drawer over the bottom
        // of this page, and every failure it can produce is already shown
        // inside it — printing the same line down here as well means printing
        // it where it cannot be read.
        if (sheet == null) {
            (failure ?: state.error)?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = GROUP_INSET + 4.dp, end = GROUP_INSET + 4.dp, top = 12.dp),
                )
            }
        }


        Spacer(Modifier.height(32.dp))
    }
    }
}

/**
 * How long the newly made party sits on screen before the invite rises over it.
 *
 * Long enough to be a page that was arrived at rather than a frame that flashed
 * past, short enough that nobody has started reading the member list yet.
 */
private const val INVITE_SHEET_DELAY_MS = 1_000L

/** The six cells of [PartyCodeField], and the Join button under them. */
internal val CODE_CELL_SHAPE = RoundedCornerShape(12.dp)

/**
 * The party code, entered as six cells rather than one box.
 *
 * A code that gets read out loud and typed in by somebody else is a sequence of
 * characters, not a word. Six cells say so without a hint line: they show how
 * many are wanted, which one is being typed, and how far in the reading has
 * got — see [listen_together_code_footer][R.string.listen_together_code_footer]
 * for why the alphabet avoids O and I.
 *
 * One [BasicTextField] underneath, not six. Six fields means six focus targets
 * to hand along on every keystroke and back again on every backspace, and a
 * pasted code that lands entirely in the first one. So the real field is
 * invisible, laid over the cells at [Modifier.matchParentSize], and the cells
 * are only ever a picture of what it holds.
 */
@Composable
internal fun PartyCodeField(
    code: String,
    onCodeChange: (String) -> Unit,
    enabled: Boolean,
    onSubmit: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Rebuilt on every change so the selection is pinned back to the end. The
    // field spans the whole row and shows nothing, so without this a tap
    // anywhere along it would drop the caret into the middle of the code and
    // the next character would appear in a cell that isn't the lit one.
    val field = remember(code) { TextFieldValue(code, TextRange(code.length)) }

    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(ListenTogether.CODE_LENGTH) { index ->
                CodeCell(
                    char = code.getOrNull(index),
                    // Only ever one cell, and only while the keyboard is up: a
                    // ring left lit on a field nobody is typing into reads as
                    // something being wrong with it.
                    active = focused && index == code.length.coerceAtMost(ListenTogether.CODE_LENGTH - 1),
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        BasicTextField(
            value = field,
            onValueChange = { onCodeChange(it.text) },
            enabled = enabled,
            singleLine = true,
            // Both invisible: the cells are where the typing shows up, and a
            // second caret drifting along behind them would be the giveaway
            // that this is one field wearing a costume.
            textStyle = TextStyle(color = Color.Transparent),
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (code.length == ListenTogether.CODE_LENGTH) onSubmit() },
            ),
            modifier = Modifier
                .matchParentSize()
                .onFocusChanged { focused = it.isFocused },
        )
    }
}

/** One character's worth of [PartyCodeField]. */
@Composable
private fun CodeCell(
    char: Char?,
    active: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    // Animated because the ring moves cell to cell as the code is typed, and a
    // border that simply appears one box to the right on each keystroke reads
    // as flicker rather than as travel.
    //
    // Every cell keeps a ring; only its colour changes. Lighting one and
    // leaving the other five with nothing at all is what turned six boxes into
    // a single floating square — there has to be a row of somewhere-to-type
    // first, or the lit one is not "the cell you are on", it is the only cell.
    val ring by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.outline
            active -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outline
        },
        label = "party code cell ring",
    )
    Box(
        modifier = modifier
            .height(52.dp)
            // surfaceVariant, because these now live in a sheet whose container
            // is the page background: a cell painted in that colour is a cell
            // nobody can see.
            .background(MaterialTheme.colorScheme.surfaceVariant, CODE_CELL_SHAPE)
            .border(1.5.dp, ring, CODE_CELL_SHAPE),
        contentAlignment = Alignment.Center,
    ) {
        if (char != null) {
            Text(
                text = char.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        } else if (active) {
            // A caret, and only in the empty cell being typed into — once there
            // is a character to show, the character already answers "where am I".
            val reducedMotion = LocalReducedMotion.current
            val alpha = if (reducedMotion) {
                1f
            } else {
                val blink = rememberInfiniteTransition(label = "party code caret")
                blink.animateFloat(
                    initialValue = 1f,
                    targetValue = 0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 600, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "party code caret alpha",
                ).value
            }
            Box(
                Modifier
                    .size(width = 2.dp, height = 22.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                        RoundedCornerShape(1.dp),
                    ),
            )
        }
    }
}

@Composable
private fun InAParty(
    state: ListenTogether.State,
    currentSongArtworkUrl: String? = null,
    currentSongVideoId: String? = null,
    localArtworkByVideoId: Map<String, String> = emptyMap(),
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenOptions: () -> Unit,
    onOpenMoods: () -> Unit,
    onLeave: () -> Unit,
    onSetHostOnlyControl: (Boolean) -> Unit,
) {
    val hostMember = remember(state.members) { state.members.firstOrNull { it.isHost } }
    val memberPairs = remember(state.members) {
        state.members.map { it.displayName to it.avatarUrl }
    }
    val memberNamesLine = remember(state.members) {
        state.members.joinToString(", ") { it.displayName }
    }
    val upcomingTracks = remember(state.queue, state.playback) {
        partyUpcomingAfter(state.queue, state.playback, state.playback.track?.videoId)
    }
    val moodIssue = state.roomMoodIssue()

    // Top wash now spans the full screen behind the top bar; keep header spacing clean.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header: Title + Live Status Pill + Options menu (Activity & Room Settings).
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.listen_together),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                JamLiveStatusPill(state)
            }
            IconButton(onClick = onOpenOptions) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.listen_together_room_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Spotify Jam-inspired active session bar: overlapping avatars + room summary + "+ Invite" CTA.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                .clickable(onClick = onOpenMembers)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MemberAvatarStack(
                members = memberPairs,
                total = state.members.size,
                faceSize = 36.dp,
                shown = 3,
            )
            Column(modifier = Modifier.weight(1f)) {
                val roomTitle = hostMember?.displayName?.takeIf { it.isNotBlank() }?.let { hostName ->
                    stringResource(
                        R.string.listen_together_room_host_title,
                        hostName,
                        state.members.size,
                        state.maxMembers,
                    )
                } ?: stringResource(
                    R.string.listen_together_room_generic_title,
                    state.members.size,
                    state.maxMembers,
                )
                Text(
                    text = roomTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (memberNamesLine.isNotBlank()) {
                    Text(
                        text = memberNamesLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Button(
                onClick = onShare,
                shape = RoundedCornerShape(percent = 50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentRed,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.height(36.dp),
            ) {
                Text(
                    text = stringResource(R.string.listen_together_invite_plus),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Quick Action Pills: Room Code (tap to copy) + Room Mood.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(percent = 50))
                    .clickable(onClick = onCopy)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.copy_code),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.listen_together_code_chip, state.code.orEmpty()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val moodEnabled = moodIssue == null && state.you != null
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(percent = 50))
                    .clickable(enabled = moodEnabled, onClick = onOpenMoods)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (moodEnabled) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.listen_together_room_mood),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (moodEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Compact Now Playing card.
        NowPlayingInTheParty(state, currentSongArtworkUrl, currentSongVideoId)

        // Shared Queue ("Up next in the room") backed by PartyQueue.
        PartyUpcomingQueueSection(upcomingTracks, localArtworkByVideoId)

        // Host playback permissions toggle (or guest notice when locked).
        if (state.you?.isHost == true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .clickable { onSetHostOnlyControl(!state.hostOnlyControl) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.listen_together_allow_others_control),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.listen_together_allow_others_control_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IosSwitch(
                    checked = !state.hostOnlyControl,
                    onCheckedChange = { allowOthers -> onSetHostOnlyControl(!allowOthers) },
                )
            }
        } else if (state.hostOnlyControl) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = SfIcons.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.listen_together_host_only_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Clean outlined Leave Party action.
        OutlinedButton(
            onClick = onLeave,
            shape = RoundedCornerShape(percent = 50),
            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.6f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = AccentRed.copy(alpha = 0.08f),
                contentColor = AccentRed,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(
                text = stringResource(R.string.listen_together_leave),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = AccentRed,
            )
        }
    }
}

@Composable
private fun JamLiveStatusPill(state: ListenTogether.State) {
    val isStandby = !state.inParty
    val isLive = state.inParty && state.connection == ListenTogether.Connection.LIVE && state.clockSynced
    val pillColor = when {
        isStandby -> MaterialTheme.colorScheme.onSurfaceVariant
        isLive -> AurelisSuccessGreen
        else -> AurelisWarningAmber
    }
    val label = when {
        isStandby -> stringResource(R.string.listen_together_standby_badge)
        isLive && state.roundTripMs > 0L -> stringResource(R.string.listen_together_live_badge, state.roundTripMs)
        isLive -> stringResource(R.string.listen_together_live_synced)
        else -> connectionLine(state)
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(pillColor.copy(alpha = if (isStandby) 0.10f else 0.14f))
            .border(1.dp, pillColor.copy(alpha = if (isStandby) 0.24f else 0.35f), RoundedCornerShape(percent = 50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(pillColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = pillColor,
        )
    }
}

/**
 * What the party is playing, and where its playhead is right now.
 *
 * The position is recomputed on a tick rather than read out of the last frame,
 * because that *is* the feature: between server updates each device advances the
 * same anchored position on its own clock, and two phones side by side should
 * show the same number. A value that only moved when a frame arrived would
 * prove nothing.
 */
private fun resolvePartyArtworkUrl(
    track: PartyTrack?,
    currentSongArtworkUrl: String?,
    currentSongVideoId: String?,
): String? {
    val remoteRaw = track?.thumbnailUrl?.trim().orEmpty()
    if (remoteRaw.startsWith("https://", ignoreCase = true) || remoteRaw.startsWith("http://", ignoreCase = true)) {
        return remoteRaw
    }
    if (remoteRaw.startsWith("//") && remoteRaw.length > 2) {
        return "https:$remoteRaw"
    }
    if (track != null && !currentSongArtworkUrl.isNullOrBlank()) {
        if (currentSongVideoId == null || track.videoId == currentSongVideoId) {
            return currentSongArtworkUrl
        }
    }
    val vid = track?.videoId?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    return vid?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
}

@Composable
private fun NowPlayingInTheParty(
    state: ListenTogether.State,
    currentSongArtworkUrl: String? = null,
    currentSongVideoId: String? = null,
) {
    val track = state.playback.track
    val resolvedArtworkUrl = remember(track?.videoId, track?.thumbnailUrl, currentSongArtworkUrl, currentSongVideoId) {
        resolvePartyArtworkUrl(track, currentSongArtworkUrl, currentSongVideoId)
    }
    var positionMs by remember(state.code) { mutableLongStateOf(state.playback.effectivePositionMs) }

    LaunchedEffect(state.code, state.playback.seq, state.clockSynced, state.connection) {
        positionMs = ListenTogether.partyPositionMs() ?: 0L
        if (track != null && state.playback.isPlaying && state.connection == ListenTogether.Connection.LIVE) {
            while (true) {
                delay(1_000)
                positionMs = ListenTogether.partyPositionMs() ?: 0L
            }
        }
    }

    val nothingPlaying = stringResource(R.string.listen_together_nothing_playing)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.listen_together_now_playing),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(0.5.dp, AccentRed.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!resolvedArtworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = resolvedArtworkUrl,
                            contentDescription = track?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(72.dp),
                        )
                    } else {
                        Icon(
                            imageVector = SfIcons.MusicNote,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title?.takeIf { it.isNotBlank() } ?: nothingPlaying,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!track?.artist.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = track?.artist.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (track != null && state.playback.isPlaying) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    if (track != null) {
                        val timeText = buildString {
                            append(elapsed(positionMs))
                            track.durationMs?.takeIf { it > 0L }?.let {
                                append(" / ")
                                append(elapsed(it))
                            }
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            track?.durationMs?.takeIf { it > 0L }?.let { duration ->
                LinearProgressIndicator(
                    progress = { (positionMs.toFloat() / duration).coerceIn(0f, 1f) },
                    color = AccentRed,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
    }
}

@Composable
private fun PartyUpcomingQueueSection(upcoming: List<PartyTrack>, localArtworkByVideoId: Map<String, String> = emptyMap()) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.listen_together_up_next),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(AccentRed.copy(alpha = 0.14f))
                    .border(1.dp, AccentRed.copy(alpha = 0.35f), RoundedCornerShape(percent = 50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.listen_together_shared_queue),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentRed,
                )
            }
        }

        if (upcoming.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            ) {
                Text(
                    text = stringResource(R.string.listen_together_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                upcoming.take(20).forEachIndexed { index, track ->
                    if (index > 0) RowDivider()
                    PartyQueueTrackRow(track, localArtworkByVideoId[track.videoId])
                }
            }
        }
    }
}

@Composable
private fun PartyQueueTrackRow(
    track: PartyTrack,
    localArtworkUrl: String? = null,
) {
    val resolvedArtworkUrl = remember(track.videoId, track.thumbnailUrl, localArtworkUrl) {
        resolvePartyArtworkUrl(track, localArtworkUrl, track.videoId)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!resolvedArtworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = resolvedArtworkUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                Icon(
                    imageVector = SfIcons.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { track.videoId },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (track.artist.isNotBlank()) {
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (track.fromAutoplay) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = stringResource(R.string.listen_together_autoplay_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            track.durationMs?.takeIf { it > 0L }?.let { duration ->
                Text(
                    text = elapsed(duration),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PartyMembersSheetContent(
    state: ListenTogether.State,
    onSetCapacity: (Int) -> Unit,
    onKick: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = stringResource(R.string.listen_together_manage_members),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        SettingsGroup(
            header = stringResource(
                R.string.listen_together_listening,
                state.members.size,
                state.maxMembers,
            ),
            footer = stringResource(R.string.listen_together_members_footer, state.maxMembers),
        ) {
            if (state.you?.isHost == true) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.listen_together_party_size),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            stringResource(R.string.listen_together_host_controls),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { onSetCapacity(state.maxMembers - 1) },
                        enabled = state.maxMembers > maxOf(2, state.members.size),
                    ) { Text("−", color = MaterialTheme.colorScheme.onSurface) }
                    Text(
                        "${state.maxMembers}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(28.dp),
                        textAlign = TextAlign.Center,
                    )
                    TextButton(
                        onClick = { onSetCapacity(state.maxMembers + 1) },
                        enabled = state.maxMembers < 10,
                    ) { Text("+", color = MaterialTheme.colorScheme.onSurface) }
                }
                RowDivider()
            }
            state.members.forEachIndexed { index, member ->
                if (index > 0) RowDivider()
                MemberRow(
                    member = member,
                    isYou = member.memberId == state.you?.memberId,
                    canKick = state.you?.isHost == true && !member.isHost,
                    onKick = { onKick(member.memberId) },
                )
            }
        }
    }
}

@Composable
private fun PartyOptionsSheetContent(
    state: ListenTogether.State,
    activity: List<PartyActivity>,
    onCopyCode: () -> Unit,
    onShareInvite: () -> Unit,
    onSetHostOnlyControl: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.listen_together_room_options),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                state.code?.takeIf { it.isNotBlank() }?.let { code ->
                    Text(
                        text = stringResource(R.string.listen_together_code_chip, code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            JamLiveStatusPill(state)
        }

        // Quick room actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onCopyCode,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.copy_code),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onShareInvite,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Text(
                    text = stringResource(R.string.listen_together_invite_plus),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (state.you?.isHost == true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .clickable { onSetHostOnlyControl(!state.hostOnlyControl) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.listen_together_allow_others_control),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.listen_together_allow_others_control_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IosSwitch(
                    checked = !state.hostOnlyControl,
                    onCheckedChange = { allowOthers -> onSetHostOnlyControl(!allowOthers) },
                )
            }
        }

        PartyActivityList(activity)
    }
}

/** One line saying whether this device is actually keeping up, and how well. */
@Composable
private fun connectionLine(state: ListenTogether.State): String = when {
    !state.inParty -> stringResource(R.string.listen_together_standby_badge)
    state.connection != ListenTogether.Connection.LIVE ->
        stringResource(R.string.listen_together_reconnecting)
    // Live, but the clock has not been measured yet — so the position above is
    // the server's last word on it rather than this device's own reckoning, and
    // saying so is more use than a spinner.
    !state.clockSynced -> stringResource(R.string.listen_together_syncing_clock)
    state.roundTripMs <= 0L -> stringResource(R.string.listen_together_live_synced)
    else -> stringResource(R.string.listen_together_in_sync, state.roundTripMs)
}

/**
 * This device's own party picture, drawn in the slot the rows around it give
 * their glyphs — so the field beside it starts on the same line as every other
 * field on the screen.
 */
@Composable
private fun PartyAvatar(url: String?, size: Dp = ICON_SIZE) {
    if (url != null) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
    } else {
        Icon(
            SfIcons.Person,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(size),
        )
    }
}

@Composable
private fun MemberRow(member: PartyMember, isYou: Boolean, canKick: Boolean = false, onKick: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = ROW_INSET, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (member.avatarUrl != null) {
                AsyncImage(
                    model = member.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp).clip(CircleShape),
                )
            } else {
                Text(
                    text = member.displayName.take(1).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = member.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isYou) {
                    Spacer(Modifier.width(8.dp))
                    Badge(stringResource(R.string.listen_together_you))
                }
            }
            // "Away" rather than "offline": the slot is still theirs, and the
            // server holds it through a grace period precisely so a tunnel or a
            // locked screen does not read to everyone else as leaving.
            if (!member.connected) {
                Text(
                    text = stringResource(R.string.listen_together_away),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (member.isHost) {
            Spacer(Modifier.width(8.dp))
            Badge(stringResource(R.string.listen_together_host))
        } else if (canKick) {
            TextButton(onClick = onKick) { Text(stringResource(R.string.listen_together_remove)) }
        }
    }
}

@Composable
private fun readablePartyAction(entry: PartyActivity): String {
    val raw = entry.action.trim().lowercase()
    val mapped = when (raw) {
        "play" -> stringResource(R.string.listen_together_activity_played)
        "pause" -> stringResource(R.string.listen_together_activity_paused)
        "seek" -> stringResource(R.string.listen_together_activity_seeked)
        "next" -> stringResource(R.string.listen_together_activity_skipped)
        "previous" -> stringResource(R.string.listen_together_activity_went_back)
        "settrack" -> stringResource(R.string.listen_together_activity_set_track)
        "setqueue" -> stringResource(R.string.listen_together_activity_set_queue)
        "queueadd" -> stringResource(R.string.listen_together_activity_added)
        "queueremove" -> stringResource(R.string.listen_together_activity_removed_track)
        "queueclear" -> stringResource(R.string.listen_together_activity_cleared)
        "queuemove" -> stringResource(R.string.listen_together_activity_reordered)
        else -> entry.detail.ifBlank { stringResource(R.string.listen_together_activity_updated) }
    }
    return if (entry.detail.isNotBlank() && !entry.detail.equals(entry.action, ignoreCase = true)) {
        "$mapped · ${entry.detail}"
    } else {
        mapped
    }
}

@Composable
private fun PartyActivityList(entries: List<PartyActivity>) {
    if (entries.isEmpty()) return
    // Collapse consecutive duplicate bursts (e.g. rapid setQueue/setTrack echoes within 2s).
    val compactEntries = remember(entries) {
        val grouped = ArrayList<Pair<PartyActivity, Int>>()
        for (entry in entries) {
            val last = grouped.lastOrNull()
            if (last != null &&
                last.first.by == entry.by &&
                last.first.action == entry.action &&
                kotlin.math.abs(last.first.atMs - entry.atMs) <= 2_500L
            ) {
                grouped[grouped.lastIndex] = last.first to (last.second + 1)
            } else {
                grouped += entry to 1
            }
        }
        grouped.take(25)
    }
    SettingsGroup(
        header = stringResource(R.string.listen_together_activity),
        footer = stringResource(R.string.listen_together_activity_footer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()),
        ) {
            compactEntries.forEachIndexed { idx, (entry, count) ->
                if (idx > 0) RowDivider()
                val timestamp = DateFormat.format("HH:mm", entry.atMs)
                val actionLabel = readablePartyAction(entry)
                val suffix = if (count > 1) " (×$count)" else ""
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ROW_INSET, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (entry.action.equals("setTrack", ignoreCase = true)) AccentRed
                                else MaterialTheme.colorScheme.primary,
                            ),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${entry.by}: $actionLabel$suffix",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = timestamp.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Spinner(modifier: Modifier = Modifier.size(18.dp)) {
    CircularProgressIndicator(
        strokeWidth = 2.dp,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

private fun elapsed(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val minutes = total / 60
    val seconds = total % 60
    return "%d:%02d".format(minutes, seconds)
}
