package com.anindra.messages.ui

import com.anindra.messages.data.OutgoingVideo
import com.anindra.messages.data.RichPart
import com.anindra.messages.data.ReviewAvailability
import com.anindra.messages.data.RecipientSend
import com.anindra.messages.copyComposerAttachment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.rounded.PlayArrow
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.SubscriptionManager
import android.widget.Toast
import android.text.SpannableStringBuilder
import android.text.style.URLSpan
import android.text.util.Linkify
import androidx.activity.compose.BackHandler
import androidx.core.app.NotificationManagerCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Schedule

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.anindra.messages.sms.SmsSender
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anindra.messages.data.ComposerState
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anindra.messages.AppViewModel
import com.anindra.messages.R
import com.anindra.messages.hideUrls
import com.anindra.messages.data.Conversation
import com.anindra.messages.data.Message
import com.anindra.messages.data.MessageSearch
import com.anindra.messages.data.SimCard
import com.anindra.messages.data.SimCards
import com.anindra.messages.data.SimSwitcher
import com.anindra.messages.data.MessageLockCrypto
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.anindra.messages.ui.theme.LocalReduceMotion
import com.anindra.messages.ui.theme.Motion
import com.anindra.messages.ui.theme.motionSpring
import com.anindra.messages.ui.theme.motionTween
import com.anindra.messages.ui.theme.chatBar
import com.anindra.messages.ui.theme.ChatMetaWeight
import com.anindra.messages.ui.theme.incomingBubble
import com.anindra.messages.ui.theme.inputPill
import com.anindra.messages.ui.theme.onSelectedBubble
import com.anindra.messages.ui.theme.outgoingBubble
import com.anindra.messages.ui.theme.selectedBubble
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.runtime.mutableStateListOf


private val EMOJIS = MessageReactions.EMOJI

private const val INITIAL_CHUNK = 40
private const val AUTO_CHUNK = 40
private const val AUTO_CAP = 400
private const val LOAD_EARLIER_STEP = 200

/** The first visible chat row at the moment the pager grows, restored once the
 *  older rows land. LazyColumn re-anchors by key itself, but only within a
 *  bounded window around the previous index, so a LOAD_EARLIER_STEP prepend
 *  pushes that key out of the window and the view drifts up the thread. */
private class PrependAnchor(val key: Any, val offset: Int)

/** Partial-text copy (#231). The message text is shown in a dialog inside a
 *  SelectionContainer: the system handles and the Copy/Share toolbar then work
 *  normally, and the chat keeps its own long-press behaviour instead of losing
 *  every contextual option. */
@Composable
internal fun TextCopyDialog(
    body: String,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_select_text)) },
        text = {
            // Plain selectable text, no outlined-field chrome: the platform
            // still raises its own handles/Copy toolbar inside the dialog.
            SelectionContainer {
                Text(body, style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_close)) }
        }
    )
}

@Composable
internal fun FailedSendActions(onRetry: () -> Unit, onChooseSim: (() -> Unit)?, statusLabel: Int = R.string.chat_status_not_sent, onSplit: (() -> Unit)? = null, onSmaller: (() -> Unit)? = null) {
    androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(statusLabel), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelSmall)
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.chat_retry))
        }
        if (onSmaller != null) TextButton(onClick = onSmaller, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.retry_smaller_photos))
        }
        if (onSplit != null) TextButton(onClick = onSplit, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.send_photos_separately))
        }
        if (onChooseSim != null) TextButton(onClick = onChooseSim, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.choose_retry_sim))
        }
    }
}

@Composable
internal fun GroupSendActions(rows: List<RecipientSend>, onRetry: () -> Unit, onChooseSim: (() -> Unit)?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val app = LocalContext.current.applicationContext as? com.anindra.messages.MessagesApplication
    var names by remember(rows) { mutableStateOf(emptyMap<String, String?>()) }
    var blocked by remember(rows) { mutableStateOf(emptySet<String>()) }
    var revision by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose { }
    }
    LaunchedEffect(rows, expanded, revision) {
        val repo = app?.repository ?: return@LaunchedEffect
        if (!expanded && rows.none { it.failed }) return@LaunchedEffect
        val details = withContext(kotlinx.coroutines.Dispatchers.IO) {
            val blockedAddresses = rows.filter { it.failed && repo.isAddressBlocked(it.address) }.map { it.address }.toSet()
            val contactNames = if (expanded) rows.associate { it.address to repo.contactNameFor(it.address) } else emptyMap()
            blockedAddresses to contactNames
        }
        blocked = details.first
        names = details.second
    }
    val states = rows.associateWith { MessageDetails.status(it.status, it) }
    val counts = states.filterKeys { it.address !in blocked }.values.groupingBy { it }.eachCount().map { (state, count) ->
        "$count ${stringResource(MessageDetails.label(state))}"
    }
    val blockedLabel = if (blocked.isEmpty()) null else "${blocked.size} ${stringResource(R.string.access_blocked)}"
    val summary = (counts + listOfNotNull(blockedLabel)).joinToString(" · ")
    val disclosure = stringResource(if (expanded) R.string.group_details_expanded else R.string.group_details_collapsed)
    Column {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.semantics { stateDescription = disclosure }) {
            Text(summary, Modifier.weight(1f, fill = false))
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null)
        }
        if (expanded) RecipientSend.displayOrder(rows).forEach { row ->
            val status = when {
                row.address in blocked -> stringResource(R.string.access_blocked)
                row.failed && row.failureReason == "no_service" -> stringResource(R.string.group_no_service)
                row.failed && row.failureReason == "radio_off" -> stringResource(R.string.group_radio_off)
                row.failed && row.failureReason.toIntOrNull() != null -> stringResource(smsFailureLabel(row.failureReason.toInt()))
                else -> stringResource(MessageDetails.label(states.getValue(row)))
            }
            val number = BidiText.ltr(formatPhoneNumber(row.address))
            Text(listOfNotNull(names[row.address]?.takeUnless { it == row.address }, number, status).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
        }
        if (rows.any { it.failed && it.address !in blocked }) {
            androidx.compose.foundation.layout.FlowRow {
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.retry_failed))
                }
                if (onChooseSim != null) TextButton(onClick = onChooseSim) { Text(stringResource(R.string.choose_retry_sim)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatBubble(
    msg: Message,
    showTime: Boolean,
    senderName: String? = null,
    onTap: () -> Unit,
    onImageTap: (String) -> Unit = {},
    deliveryReports: Boolean,
    highlightLinks: Boolean,
    linkWarningEnabled: Boolean,
    hideLinks: Boolean,
    isUnlocked: Boolean,
    showSimIndicator: Boolean,
    isSelected: Boolean = false,
    animateIn: Boolean = false,
    position: BubblePosition = BubblePosition.SINGLE,
    onEntranceStart: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onRetry: () -> Unit = {},
    onSplit: (() -> Unit)? = null,
    onSmaller: (() -> Unit)? = null,
    onChooseSim: (() -> Unit)? = null,
    onReact: (String) -> Unit = {},
    showReactionBar: Boolean = false,
    searchQuery: String? = null,
    isSearchFocus: Boolean = false,
    searchHighlightAlpha: Float = 0f
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    val isLockedAndHidden = msg.locked && !isUnlocked
    val displayBody = if (isLockedAndHidden) "@Lock" else msg.body
    val searchResultLabel = stringResource(R.string.chat_search_result)
    val slidePx = with(LocalDensity.current) { BubbleEntrance.SLIDE_DP.dp.toPx() }
    val bubbleReduceMotion = LocalReduceMotion.current
    val entrance = remember(msg.id) { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(msg.id) {
        if (animateIn) {
            onEntranceStart()
            android.util.Log.d("BubbleAnim", "entrance id=${msg.id} mine=${msg.isMe}")
            entrance.animateTo(
                1f,
                tween(BubbleEntrance.DURATION_MS, easing = Motion.emphasized(bubbleReduceMotion))
            )
        }
    }
    val bodyText = rememberLinkedText(
        displayBody,
        highlightLinks && !isLockedAndHidden,
        hideLinks && !isLockedAndHidden,
        onLinkClick = { pendingUrl = it },
        textColor = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface,
        searchQuery = if (isLockedAndHidden) null else searchQuery,
        searchHighlightAlpha = searchHighlightAlpha
    )

    if (senderName != null && !msg.isMe) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
        ) {
            PersonAvatar(
                msg.address.ifBlank { senderName ?: "" },
                size = 18.dp
            )
            Spacer(Modifier.width(6.dp))
            Text(
                senderName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }

    val corners = bubbleCorners(position, msg.isMe)
    LaunchedEffect(msg.id, position) {
        android.util.Log.d(
            "BubbleShape",
            "id=${msg.id} position=$position mine=${msg.isMe} " +
                "topStart=${corners.topStart} topEnd=${corners.topEnd} " +
                "bottomStart=${corners.bottomStart} bottomEnd=${corners.bottomEnd}"
        )
    }

    pendingUrl?.let { url ->
        if (linkWarningEnabled) {
            LinkWarningDialog(
                url = url,
                onDismiss = { pendingUrl = null },
                onOpen = { pendingUrl = null; openUrl(context, url) }
            )
        } else {
            pendingUrl = null
            openUrl(context, url)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = entrance.value
                alpha = BubbleEntrance.alpha(p)
                scaleX = BubbleEntrance.scale(p)
                scaleY = BubbleEntrance.scale(p)
                translationX = BubbleEntrance.translationX(p, msg.isMe, slidePx)
                transformOrigin = TransformOrigin(
                    pivotFractionX = if (msg.isMe) 1f else 0f,
                    pivotFractionY = 1f
                )
            },
        horizontalArrangement = if (msg.isMe) Arrangement.End else Arrangement.Start
    ) {
        Column(horizontalAlignment = if (msg.isMe) Alignment.End else Alignment.Start) {
            val barGapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
            Layout(
                content = {
            Box {
                if (!isLockedAndHidden && (msg.photoUris.isNotEmpty() || msg.audioPartIds.isNotEmpty() || msg.richParts.isNotEmpty())) {
                    Column(
                        horizontalAlignment = if (msg.isMe) Alignment.End else Alignment.Start,
                    ) {
                        msg.richParts.filter { it.kind != RichPart.AUDIO }.forEach { part -> key(part) { RichAttachment(part) } }
                    msg.audioUris.forEachIndexed { index, value -> key(index, value) { AudioAttachment(value, index + 1) } }
                    val photos = msg.photoUris
                        photos.forEachIndexed { index, uri ->
                            ImageBubble(
                                uri = uri, isMe = msg.isMe,
                                description = if (photos.size == 1) stringResource(R.string.access_photo)
                                    else stringResource(R.string.photo_position, index + 1, photos.size),
                                modifier = Modifier.combinedClickable(
                                    onClick = { onImageTap(uri) },
                                    onLongClick = { onLongPress() }
                                )
                            )
                        }
                        if (msg.body.isNotBlank()) {
                            Surface(
                                color = if (isSelected) cs.selectedBubble else if (msg.isMe) cs.outgoingBubble else cs.incomingBubble,
                                shape = RoundedCornerShape(16.dp),
                                border = if (isSearchFocus) BorderStroke(2.dp, cs.primary.copy(alpha = searchHighlightAlpha)) else null,
                                modifier = Modifier.widthIn(max = 260.dp).padding(top = 2.dp)
                                    .combinedClickable(
                                        onClick = { onTap() },
                                        onLongClick = { onLongPress() }
                                    )
                            ) {
                                Text(
                                    text = bodyText,
                                    style = MaterialTheme.typography.bodyLarge.merge(
                                        TextStyle(color = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface)
                                    ),
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .semantics {
                                            if (isSearchFocus) contentDescription =
                                                A11y.describe(bodyText.text, searchResultLabel)
                                        }
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        color = if (isSelected) cs.selectedBubble else if (msg.isMe) cs.outgoingBubble else cs.incomingBubble,
                        shape = corners.toShape(),
                        border = if (isSearchFocus) BorderStroke(2.dp, cs.primary.copy(alpha = searchHighlightAlpha)) else null,
                        modifier = Modifier.widthIn(max = 300.dp).combinedClickable(
                            onClick = { onTap() },
                            onLongClick = { onLongPress() }
                        )
                    ) {
                        Column {
                            Text(
                                text = bodyText,
                                style = MaterialTheme.typography.bodyLarge.merge(
                                    TextStyle(color = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface)
                                ),
                                modifier = Modifier
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                    .semantics {
                                        if (isSearchFocus) contentDescription =
                                            A11y.describe(bodyText.text, searchResultLabel)
                                    }
                            )
                            if (msg.hasGroupSendResults && msg.isMe && !isLockedAndHidden) {
                                GroupSendActions(msg.recipientSends, onRetry, onChooseSim)
                            }
                        }
                    }
                }

            }

                    AnimatedVisibility(
                        visible = showReactionBar && !isLockedAndHidden,
                        enter = fadeIn(motionTween(bubbleReduceMotion, Motion.DURATION_SHORT4)) +
                            scaleIn(
                                initialScale = 0.85f,
                                animationSpec = motionTween(bubbleReduceMotion, Motion.DURATION_SHORT4)
                            ),
                        exit = fadeOut(motionTween(bubbleReduceMotion, Motion.DURATION_SHORT4)) +
                            scaleOut(
                                targetScale = 0.85f,
                                animationSpec = motionTween(bubbleReduceMotion, Motion.DURATION_SHORT4)
                            )
                    ) {
                        ReactionBar(selected = msg.reactions.keys, onReact = onReact)
                    }
                }
            ) { measurables, constraints ->
                val bubble = measurables[0].measure(constraints)
                val bar = if (measurables.size > 1) measurables[1].measure(constraints) else null
                layout(bubble.width, bubble.height) {
                    bubble.place(0, 0)
                    bar?.let {
                        val x = if (msg.isMe) bubble.width - it.width else 0
                        it.place(x, -it.height - barGapPx)
                    }
                }
            }

            if (!isLockedAndHidden && msg.reactions.isNotEmpty()) {
                ReactionChips(
                    reactions = msg.reactions,
                    modifier = Modifier.offset(y = (-6).dp)
                )
            }

            if (!msg.hasGroupSendResults && msg.status == "failed" && msg.isMe) {
                FailedSendActions(onRetry, onChooseSim, smsFailureLabel(msg), onSplit, onSmaller)
            } else if (showTime) {
                // Google shows the type only on your own messages.
                val statusText = if (msg.isMe) {
                    MessageDetails.bubbleStatusLabel(msg, deliveryReports)?.let { stringResource(it) }
                        ?: com.anindra.messages.data.MmsSupport.outgoingKind(msg.mediaType, msg.transport)
                } else ""
                val simLabel = if (showSimIndicator && msg.subId > 0) {
                    try {
                        val slotIndex = SubscriptionManager.getSlotIndex(msg.subId)
                        if (slotIndex >= 0) String.format(context.getString(R.string.sim_slot_suffix), slotIndex + 1) else ""
                    } catch (_: Exception) { "" }
                } else ""
                val time = formatTimeOnly(msg.timestamp, is24HourFormat(context))
                val label = if (msg.isMe) {
                    "$time \u2022 $statusText$simLabel"
                } else {
                    "$time$simLabel"
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = ChatMetaWeight
                    ),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(
                        top = 6.dp,
                        bottom = 2.dp,
                        start = if (msg.isMe) 0.dp else 4.dp,
                        end = if (msg.isMe) 4.dp else 0.dp
                    )
                )
            }
        }
    }
}


/** The tap-to-toggle emoji bar shown on a long-pressed message (issue #188). */
@Composable
internal fun ReactionBar(
    selected: Set<String>,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceVariant,
        shadowElevation = 3.dp,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            MessageReactions.EMOJI.forEach { emoji ->
                val on = emoji in selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (on) cs.primaryContainer else Color.Transparent)
                        .clickable { onReact(emoji) }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Text(text = emoji, fontSize = 22.sp)
                }
            }
        }
    }
}

/**
 * The single aggregate pill that straddles the bubble's bottom edge, the way a
 * reaction should look. A row of separate surfaces below the bubble read as
 * another message instead. Display-only — reactions change from the long-press
 * bar.
 */
@Composable
internal fun ReactionChips(
    reactions: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val ordered = MessageReactions.ordered(reactions)
    val total = ordered.sumOf { it.second }
    Surface(
        shape = RoundedCornerShape(50),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 2.dp,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            ordered.take(3).forEach { (emoji, _) ->
                Text(text = emoji, fontSize = 14.sp)
            }
            if (total > 1) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = total.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: AppViewModel,
    conversationId: Long,
    searchQuery: String? = null,
    initialDraft: String = "",
    initialMedia: List<android.net.Uri> = emptyList(),
    onBack: () -> Unit,
    onOpenDetails: () -> Unit = {},
    onAddPeople: () -> Unit = {},
    onInitialDraftConsumed: () -> Unit = {},
    onInitialMediaConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val reduceMotion = LocalReduceMotion.current
    val toolbarFade = motionTween<Float>(reduceMotion, Motion.DURATION_SHORT4)
    val toolbarSlide = motionSpring<IntOffset>(reduceMotion)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val convo by remember(conversationId) { vm.conversationById(conversationId) }.collectAsState(initial = null)
    val membershipRevision by vm.membershipRevision.collectAsState()
    var isGroupConversation by remember(conversationId, membershipRevision) {
        mutableStateOf(false)
    }
    LaunchedEffect(conversationId, membershipRevision) {
        isGroupConversation = vm.isGroup(conversationId)
    }
    val vmContacts by remember(vm) { vm.contacts }.collectAsState(initial = emptyList())
    val workNums = remember(vmContacts) {
        vmContacts.filter { it.workProfile }.map { phoneKey(it.number) }.toSet()
    }
    val listState = rememberLazyListState()
    // Progressive loading: latest chunk first, shimmer while older messages queue
    var pageLimit by remember(conversationId) { mutableIntStateOf(INITIAL_CHUNK) }
    var messagesLoaded by remember(conversationId) { mutableStateOf(false) }
    val messagesFlow = remember(conversationId, pageLimit) { vm.messages(conversationId, limit = pageLimit) }
    val messages by messagesFlow
        .onEach { messagesLoaded = true }
        .collectAsState(initial = emptyList())
    val totalCount by remember(conversationId) { vm.messageCountFlow(conversationId) }.collectAsState(initial = 0)

    val allScheduled by remember(vm) { vm.scheduledMessages() }.collectAsState(initial = emptyList())
    val scheduledHere = remember(allScheduled, conversationId) {
        com.anindra.messages.data.ScheduledTray.messages(allScheduled, conversationId)
    }
    val chatRows = rememberChatRows(messages, emptyList(), conversationId)
    var managedSchedule by remember(conversationId) { mutableStateOf<com.anindra.messages.data.ScheduledMessage?>(null) }
    var scheduleContent by rememberSaveable(conversationId) { mutableStateOf<com.anindra.messages.data.ScheduledMessage?>(null) }
    var editingSchedule by remember(conversationId) { mutableStateOf<com.anindra.messages.data.ScheduledMessage?>(null) }
    val sentIndexAt = rememberSentIndexAt(chatRows)
    val lastSentRow = remember(chatRows, sentIndexAt) { sentIndexAt.indexOfLast { it >= 0 } }
    // In-chat search (from the overflow menu): matches this conversation only.
    var searchOpen by remember { mutableStateOf(false) }
    var chatQuery by remember { mutableStateOf("") }
    // The query driving the highlight: the in-chat search while it is open,
    // otherwise the query handed over from the home list. `activeSearch` is
    // trimmed so a query of only spaces behaves like no search at all.
    val activeSearch = remember(searchQuery, searchOpen, chatQuery) {
        (if (searchOpen) chatQuery else searchQuery)?.trim()?.takeIf { it.isNotEmpty() }
    }
    // The matches come from the whole thread, not just the loaded window: the
    // home list surfaces a thread on a hit buried past the 400-message auto-load
    // cap, so the chat has to be able to reach it too (the pager grows on
    // demand while a hit is older than what it holds).
    val hideLinks = vm.settings.hideLinks
    val searchMatches by remember(conversationId, activeSearch, hideLinks) {
        if (activeSearch == null) flowOf(emptyList())
        else vm.messageIdsMatching(conversationId, activeSearch, hideLinks)
    }.collectAsState(initial = emptyList())
    // Which match is in focus: the newest one by default, moved by the
    // previous/next buttons. Stored as an id override rather than an index,
    // because an index into the loaded window moves every time the pager
    // prepends another chunk of older messages, and the old index-keyed effect
    // snapped the view back to the hit on each one (issue #284).
    var focusedOverrideId by remember(activeSearch) { mutableStateOf<Long?>(null) }
    val focusedSearchId = focusedOverrideId ?: searchMatches.lastOrNull()
    val focusedMatchIndex = focusedSearchId?.let { searchMatches.indexOf(it) } ?: -1
    // A hit older than the loaded window is not a row yet; the scroll and flash
    // effects below re-run when the pager grows it into one.
    val focusedRowLoaded = focusedSearchId != null &&
        chatRows.any { it is ChatRow.Sent && it.message.id == focusedSearchId }
    fun navigateMatch(delta: Int) {
        if (searchMatches.isEmpty()) return
        val from = focusedMatchIndex.takeIf { it >= 0 } ?: -1
        focusedOverrideId = searchMatches[MessageSearch.step(from, delta, searchMatches.size)]
    }
    // Highest id already on screen when the chat was opened (or first loaded);
    // only newer arrivals play the entrance animation, so scrolling back and
    // forward never replays it.
    var entranceBaseline by remember(conversationId) { mutableStateOf(-1L) }
    val animatedIds = remember(conversationId) { mutableStateListOf<Long>() }
    LaunchedEffect(messages, messagesLoaded) {
        if (entranceBaseline < 0 && messagesLoaded) {
            entranceBaseline = messages.maxOfOrNull { it.id } ?: 0L
        }
    }
    val pendingEarlier = messagesLoaded && totalCount > pageLimit && pageLimit < AUTO_CAP
    // The focused hit older than everything loaded needs the pager past AUTO_CAP;
    // without this the home list surfaces a thread the chat can never reach.
    // Follows the *focused* hit, not the oldest match: keying on the oldest made
    // one ancient hit anywhere in the thread walk the whole history in 200-row
    // steps while the view sat on a hit that was already loaded (issue #284).
    val oldestLoadedId = messages.minOfOrNull { it.id }
    val searchWantsOlder = activeSearch != null && focusedSearchId != null &&
        oldestLoadedId != null && focusedSearchId < oldestLoadedId
    val deliverySettingsRevision by vm.settings.revision.collectAsState()
    val deliveryReports = remember(deliverySettingsRevision) { vm.deliveryReportsEnabled() }
    val savedComposition = vm.compositions[conversationId]?.takeIf { it.state == ComposerState.DRAFT }
    var draft by remember(conversationId) { mutableStateOf(savedComposition?.draft.orEmpty()) }
    var draftLoaded by remember(conversationId) { mutableStateOf(false) }
    var draftEdited by remember(conversationId) { mutableStateOf(false) }
    var showEmoji by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var attachSheet by remember { mutableStateOf(false) }
    // Picked media waits here until the user sends it, so a picture can be
    // explained or dropped before it leaves — it is no longer sent on pick.
    val pendingMedia = remember(conversationId) {
        mutableStateListOf<Uri>().apply { savedComposition?.media?.mapTo(this, Uri::parse) }
    }

    val selectedMessageIds = remember { mutableStateListOf<Long>() }
    var textCopyMessage by remember { mutableStateOf<Message?>(null) }
    val selectionActive = selectedMessageIds.isNotEmpty()

    var cameraFileUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    var currentSimId by remember(conversationId) { mutableIntStateOf(savedComposition?.simId ?: vm.settings.simSubscriptionId) }
    var sims by remember { mutableStateOf(emptyList<SimCard>()) }

    var numberIsBlocked by remember { mutableStateOf(false) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    // Reactions carry an SMS fallback, so they are only offered where a message
    // could actually be sent: a dialable address that is not blocked. Otherwise
    // an alphanumeric sender ID (or a blocked number) got a reaction whose
    // fallback could never go out.
    val canReact = remember(convo, numberIsBlocked) {
        val addr = convo?.address ?: ""
        addr.isNotBlank() && isPhoneNumber(addr) && !numberIsBlocked
    }
    var showPermanentDeleteDialog by remember { mutableStateOf(false) }

    var forwardingMessageIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showForwardPicker by remember { mutableStateOf(false) }

    var detailsMessage by remember { mutableStateOf<Message?>(null) }
    var previewImageUri by remember { mutableStateOf<String?>(null) }
    var previewMessageId by remember { mutableLongStateOf(0L) }
    var forwardingPhoto by remember { mutableStateOf<String?>(null) }

    val pending = vm.pendingSend(conversationId)
    val sendCountdown = vm.sendCountdowns[conversationId] ?: 0
    val needsReview = pending?.state == ComposerState.REVIEW
    var reviewDialog by rememberSaveable(conversationId) { mutableStateOf(false) }
    val visibleMedia = pending?.media?.map(Uri::parse) ?: pendingMedia
    fun cancelDelayedSend() {
        val canceled = vm.cancelSend(conversationId) ?: return
        draftEdited = true
        currentSimId = canceled.simId
        draft = canceled.draft
        pendingMedia.clear()
        pendingMedia.addAll(canceled.media.map(Uri::parse))
    }

    fun saveComposerDraft() {
        vm.saveComposerDraft(conversationId, draft, pendingMedia.toList(), currentSimId)
    }

    var showSchedulePicker by remember { mutableStateOf(false) }
    var savingSchedule by remember(conversationId) { mutableStateOf(false) }

    // SIM management
    var retryingMessageId by remember { mutableStateOf(-1L) }
    var showRetrySimPicker by remember { mutableStateOf(false) }

    val phoneStatePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            sims = SimCards.load(context).filter { it.slotIndex >= 0 }.sortedBy { it.slotIndex }
            if (sims.isNotEmpty() && sims.none { it.subscriptionId == currentSimId }) {
                currentSimId = sims.first().subscriptionId
                vm.settings.simSubscriptionId = currentSimId
            }
        }
    }

    // Message locking
    var unlockedIds by remember { mutableStateOf(setOf<Long>()) }
    val activity = context as? androidx.fragment.app.FragmentActivity
    val biometricExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            biometricExecutor.shutdown()
        }
    }

    LaunchedEffect(conversationId, convo?.preferredReplySim, sims) {
        val preferred = convo?.preferredReplySim ?: -1
        if (savedComposition == null && sims.any { it.subscriptionId == preferred }) currentSimId = preferred
    }

    fun cycleSim() {
        val next = SimSwitcher.next(currentSimId, sims) ?: return
        currentSimId = next.subscriptionId
        vm.setPreferredReplySim(conversationId, next.subscriptionId)
        vm.settings.simSubscriptionId = next.subscriptionId
        val carrier = next.carrierName?.ifBlank { null }
        val label = if (carrier != null) String.format("%s · SIM %s", carrier, next.slotIndex + 1) else String.format(context.getString(R.string.settings_sim_label), next.slotIndex + 1)
        Toast.makeText(context, context.getString(R.string.chat_sending_via, label), Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        sims = SimCards.load(context).filter { it.slotIndex >= 0 }.sortedBy { it.slotIndex }
        if (sims.isNotEmpty() && sims.none { it.subscriptionId == currentSimId }) {
            currentSimId = sims.first().subscriptionId
            vm.settings.simSubscriptionId = currentSimId
        }
        if (sims.isEmpty() &&
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            cameraFileUri?.let { pendingMedia.add(it) }
            saveComposerDraft()
        }
    }

    val contactLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null) {
            scope.launch {
                val retained = withContext(Dispatchers.IO) { context.copyPickedContact(uri) }
                if (retained != null) {
                    pendingMedia.add(retained)
                    saveComposerDraft()
                } else Toast.makeText(context, R.string.card_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        uris.filter { it !in pendingMedia }.forEach { uri ->
            val retained = try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                uri
            } catch (_: SecurityException) {
                context.copyComposerAttachment(uri)
            }
            if (retained != null) pendingMedia.add(retained)
            else Toast.makeText(context, R.string.chat_image_save_failed, Toast.LENGTH_SHORT).show()
        }
        saveComposerDraft()
    }

    var copyingVideo by remember(conversationId) { mutableStateOf(false) }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !copyingVideo) scope.launch {
            copyingVideo = true
            val attachments = pendingMedia.toList()
            val caption = draft
            val sim = currentSimId
            val result = try {
                withContext(Dispatchers.IO) {
                    val remaining = OutgoingVideo.remaining(context, sim, caption, attachments, adding = true)
                    OutgoingVideo.copy(context, uri, remaining)
                }
            } finally {
                copyingVideo = false
            }
            when (result) {
                is OutgoingVideo.Pick.Saved -> {
                    pendingMedia.add(result.uri)
                    saveComposerDraft()
                }
                OutgoingVideo.Pick.TooLarge -> Toast.makeText(context, R.string.video_over_sim_limit, Toast.LENGTH_LONG).show()
                OutgoingVideo.Pick.Unreadable -> Toast.makeText(context, R.string.mms_failure_io, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun leaveChat() {
        if (vm.pendingSend(conversationId) == null) vm.saveDraftAndMaybeTrash(conversationId, draft.trim())
        onBack()
    }

    fun toggleSelection(id: Long) {
        if (id in selectedMessageIds) selectedMessageIds.remove(id) else selectedMessageIds.add(id)
    }

    fun clearSelection() {
        selectedMessageIds.clear()
    }

    /**
     * Toggle a local reaction and mirror it to the other side as readable text.
     * SMS cannot carry a reaction, so the recipient sees `Reacted 👍 to "..."`;
     * the emoji on this device is what actually changes.
     */
    fun applyReaction(msg: Message, emoji: String) {
        val wasPresent = msg.reactions.containsKey(emoji)
        vm.setReactions(msg.id, MessageReactions.toggle(msg.reactions, emoji))
        // The fallback is our app-to-app protocol; with no body to quote there is
        // nothing for the other side to attach the reaction to, so it stays local.
        val snippet = MessageReactions.quote(msg.body)
        if (snippet.isNotBlank()) {
            val body = if (wasPresent) {
                com.anindra.messages.data.ReactionFallback.remove(emoji, snippet)
            } else {
                com.anindra.messages.data.ReactionFallback.add(emoji, snippet)
            }
            vm.sendReactionFallback(conversationId, body)
        }
        clearSelection()
    }

    /** Select every unlocked message so bulk actions cannot trash locked ones. */
    fun selectAllMessages() {
        val locked = messages.filter { it.locked }.map { it.id }.toSet()
        selectedMessageIds.clear()
        selectedMessageIds.addAll(SelectionToolbar.selectAllCandidates(messages.map { it.id }, locked))
    }

    /** Partial-text copy (#231). A dialog is used instead of turning the bubble
     *  into a selection surface: that mode swallowed the long-press and left the
     *  user with no visible way back. Opening is deferred a frame so the
     *  dropdown's dismiss click cannot land on the new dialog's scrim. */
    fun startTextSelection(id: Long) {
        val msg = messages.firstOrNull { it.id == id } ?: return
        clearSelection()
        scope.launch {
            delay(150)
            textCopyMessage = msg
        }
    }

    fun saveMessageImage(id: Long) {
        vm.saveMessageImage(id)
        clearSelection()
    }

    fun visibleCopyBody(message: Message): String = when {
        MessageLockState.isHidden(message.locked, message.id, unlockedIds) -> "@Lock"
        vm.settings.hideLinks -> hideUrls(message.body)
        else -> message.body
    }

    fun selectedText(): String {
        val byId = messages.associateBy { it.id }
        return selectedMessageIds.mapNotNull { byId[it] }.joinToString("\n", transform = ::visibleCopyBody)
    }

    fun copySelection(transcript: Boolean = false) {
        val text = if (transcript) {
            val date = android.text.format.DateFormat.getDateFormat(context)
            val clock = android.text.format.DateFormat.getTimeFormat(context)
            ChatTranscript.format(messages.filter { it.id in selectedMessageIds }, sender = { message ->
                val address = message.address.ifBlank { convo?.address.orEmpty() }
                if (message.isMe) context.getString(R.string.notif_you)
                else vm.contactNameFor(address) ?: convo?.name?.takeIf { convo?.recipientCount == 1 && convo?.address == address && it.isNotBlank() } ?: address
            }, time = { millis ->
                val instant = java.util.Date(millis)
                "${date.format(instant)} ${clock.format(instant)}"
            }, visibleBody = ::visibleCopyBody)
        } else selectedText()
        if (text.isNotBlank()) {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.chat_messages_label), text))
            Toast.makeText(context, context.getString(R.string.chat_copied), Toast.LENGTH_SHORT).show()
        }
    }

    fun forwardSelection() {
        val ids = messages.filter { it.id in selectedMessageIds }.map { it.id }
        if (ids.isEmpty()) return
        if (!vm.settings.forwardingEnabled) {
            // The toolbar offers Forward whatever the setting says, so a policy
            // that turns forwarding off has to say so. Swallowing the tap here is
            // what made the button look broken.
            Toast.makeText(context, context.getString(R.string.settings_forwarding_subtitle), Toast.LENGTH_SHORT).show()
            return
        }
        forwardingPhoto = null
        forwardingMessageIds = ids
        showForwardPicker = true
    }

    fun shareSelection() {
        val text = selectedText()
        if (text.isNotBlank()) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, context.getString(R.string.chat_share)))
        }
    }

    fun deleteSelection() {
        val ids = selectedMessageIds.toList()
        ids.forEach { vm.deleteMessage(it) }
        clearSelection()
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = if (ids.size == 1) context.getString(R.string.chat_message_deleted) else String.format(context.getString(R.string.chat_messages_deleted), ids.size),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                ids.forEach { vm.restoreMessage(it) }
            }
        }
    }

    fun lockUnlockSelection() {
        val targets = messages.filter { it.id in selectedMessageIds }
        if (targets.isEmpty()) return
        if (targets.any { !it.locked }) {
            targets.forEach { vm.setLocked(it.id, true) }
            unlockedIds = MessageLockState.onLock(unlockedIds, targets.map { it.id })
            Toast.makeText(context, context.getString(R.string.chat_locked), Toast.LENGTH_SHORT).show()
            clearSelection()
        } else if (activity != null) {
            val biometricManager = BiometricManager.from(activity)
            val canAuth = biometricManager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            if (canAuth == BiometricManager.BIOMETRIC_SUCCESS) {
                val authCipher = MessageLockCrypto.newAuthCipher()
                val prompt = BiometricPrompt(activity, biometricExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            // Tie the unlock to the authenticated Keystore key: a
                            // crypto operation with the CryptoObject cipher proves the
                            // user actually authenticated, instead of trusting a
                            // boolean that UI-hooking tools can flip.
                            val cipher = result.cryptoObject?.cipher
                            val authenticated = cipher == null || MessageLockCrypto.proveAuth(cipher)
                            activity.runOnUiThread {
                                if (authenticated) {
                                    targets.forEach { vm.setLocked(it.id, false) }
                                    unlockedIds = MessageLockState.onUnlock(unlockedIds, targets.map { it.id })
                                }
                            }
                        }
                    })
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(context.getString(R.string.lock_unlock_title))
                    .setSubtitle(context.getString(R.string.lock_auth_subtitle))
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                if (authCipher != null) {
                    prompt.authenticate(info, BiometricPrompt.CryptoObject(authCipher))
                } else {
                    prompt.authenticate(info)
                }
            } else {
                targets.forEach { vm.setLocked(it.id, false) }
                unlockedIds = MessageLockState.onUnlock(unlockedIds, targets.map { it.id })
            }
            clearSelection()
        }
    }

    // Registered last so it is the innermost handler: while the preview is up,
    // back closes it instead of leaving the chat.
    BackHandler(enabled = previewImageUri != null) { previewImageUri = null }
    BackHandler(onBack = ::leaveChat)
    BackHandler(enabled = selectionActive) { clearSelection() }
    BackHandler(enabled = searchOpen) {
        searchOpen = false
        chatQuery = ""
    }

    // Bottom on load + new messages. Int.MAX_VALUE clamps to the last row, so the newest
    // message is brought into view even before layout has counted the freshly added row.
    // A focused search hit wins: the chat opens on it, and next/previous moves it.
    var hasScrolledToBottom by remember(conversationId) { mutableStateOf(false) }
    var scrolledToFocusedId by remember(conversationId) { mutableStateOf<Long?>(null) }
    val newestId = messages.lastOrNull()?.id
    // Keyed on the message id, not its row index: prepended chunks shift the
    // index but not the id, so this fires once when a hit takes focus and is
    // never re-triggered by the pager loading more history underneath it — the
    // marker is the id it last scrolled to, so chunk loads cannot snap the view
    // back. A hit older than the loaded window first has to be paged in, so the
    // effect also re-runs when that happens, and only then.
    LaunchedEffect(focusedSearchId, focusedRowLoaded) {
        val id = focusedSearchId ?: return@LaunchedEffect
        if (scrolledToFocusedId == id) return@LaunchedEffect
        val target = chatRows.indexOfFirst { it is ChatRow.Sent && it.message.id == id }
        if (target >= 0) {
            listState.scrollToItem(target)
            hasScrolledToBottom = true
            scrolledToFocusedId = id
        }
    }
    LaunchedEffect(newestId) {
        if (focusedSearchId == null && newestId != null) {
            listState.scrollToItem(Int.MAX_VALUE)
            hasScrolledToBottom = true
        }
    }
    // Retry once if the first scroll raced the layout pass.
    LaunchedEffect(messages.size) {
        if (!hasScrolledToBottom && messages.isNotEmpty() && focusedSearchId == null) {
            delay(80)
            listState.scrollToItem(Int.MAX_VALUE)
            hasScrolledToBottom = true
        }
    }
    // A picture row has no height until Coil decodes it, so the list grows
    // after the scroll above already reached what was then the bottom. Follow
    // that growth, but only while the user is still parked at the bottom.
    // Keyed on newestId so each arrival opens its own window: keying it on the
    // conversation alone meant a picture arriving seconds after the chat
    // settled found every window expired and left only its upper part showing.
    var userDraggedList by remember(conversationId) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) userDraggedList = true
        }
    }
    LaunchedEffect(conversationId, newestId, focusedSearchId) {
        if (focusedSearchId != null || newestId == null) return@LaunchedEffect
        withTimeoutOrNull(4_000L) {
            snapshotFlow {
                val info = listState.layoutInfo
                info.totalItemsCount to info.visibleItemsInfo.sumOf { it.size }
            }.collect {
                if (!userDraggedList) listState.scrollToItem(Int.MAX_VALUE)
            }
        }
    }
    val chatLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(conversationId, messages.size) {
        if (messages.isNotEmpty() &&
            chatLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        ) {
            vm.markRead(conversationId)
            com.anindra.messages.sms.NotificationHelper.clearConversationNotification(
                context, conversationId
            )
        }
    }

    // The search hit flashes like a settings jump: fade in, hold, fade out, so
    // it points at the message without painting it permanently.
    var searchFlashOn by remember(conversationId, activeSearch) { mutableStateOf(false) }
    val searchFlashAlpha by animateFloatAsState(
        targetValue = if (searchFlashOn) 1f else 0f,
        animationSpec = motionTween(
            reduceMotion,
            if (searchFlashOn) Motion.DURATION_MEDIUM2 else Motion.DURATION_LONG1
        ),
        label = "chat-search-flash"
    )
    LaunchedEffect(activeSearch, focusedSearchId, focusedRowLoaded) {
        if (activeSearch == null || focusedSearchId == null) {
            searchFlashOn = false
            return@LaunchedEffect
        }
        delay(if (reduceMotion) 0L else 150L)
        searchFlashOn = true
        delay(if (reduceMotion) 3500L else 1900L)
        searchFlashOn = false
    }
    // Load chunks while pinned near the bottom so inserting rows doesn't jump the
    // view; a search hit older than the window loads without waiting, in bigger
    // steps, so the chat reaches what the home list found.
    LaunchedEffect(pageLimit, totalCount, searchWantsOlder) {
        if (!pendingEarlier && !searchWantsOlder) return@LaunchedEffect
        if (!searchWantsOlder) {
            val nearBottom: () -> Boolean = {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                info.totalItemsCount == 0 || last >= info.totalItemsCount - 2
            }
            while (!nearBottom()) delay(80)
        }
        delay(240)
        // Hold the first visible row across the prepend. LazyColumn re-anchors by
        // key, but only within a bounded window around the previous index, so a
        // LOAD_EARLIER_STEP prepend pushes that key out of the window and the
        // view silently drifts up the thread (issue #284). Without this the
        // search fix alone leaves an intermittent few-row drift.
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
        val anchor = first?.let { PrependAnchor(it.key, it.offset) }
        val rowsBefore = chatRows.size
        pageLimit = (pageLimit + if (searchWantsOlder) LOAD_EARLIER_STEP else AUTO_CHUNK)
            .coerceAtMost(if (searchWantsOlder) totalCount else AUTO_CAP)
        if (anchor != null) {
            snapshotFlow { chatRows.size }.first { it > rowsBefore }
            val idx = chatRows.indexOfFirst { it.key == anchor.key }
            if (idx >= 0) listState.scrollToItem(idx, anchor.offset)
        }
    }
    LaunchedEffect(conversationId) {
        vm.markRead(conversationId)
        vm.setViewedConversation(conversationId)
        com.anindra.messages.sms.NotificationHelper.clearConversationNotification(
            context, conversationId
        )
        draftLoaded = false
    }
    DisposableEffect(conversationId) {
        onDispose { vm.setViewedConversation(0L) }
    }
    LaunchedEffect(conversationId, initialDraft, initialMedia) {
        if (initialMedia.isNotEmpty()) {
            cancelDelayedSend()
            initialMedia.filter { it !in pendingMedia }.forEach { pendingMedia.add(it) }
            if (initialDraft.isNotBlank()) draft = initialDraft
            saveComposerDraft()
            draftEdited = true
            onInitialMediaConsumed()
            onInitialDraftConsumed()
        } else if (initialDraft.isNotBlank()) {
            cancelDelayedSend()
            draftEdited = true
            draft = initialDraft
            saveComposerDraft()
            onInitialDraftConsumed()
        }
    }
    LaunchedEffect(convo) {
        if (convo != null && !draftLoaded) {
            draft = if (vm.pendingSend(conversationId) != null) ""
            else savedComposition?.draft ?: ChatDraftRestore.restore(convo!!.draft, draft, draftEdited)
            draftLoaded = true
            numberIsBlocked = vm.isNumberBlocked(convo!!.address)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val topBarMode = when {
                selectionActive -> "select"
                searchOpen -> "search"
                else -> "normal"
            }
            AnimatedContent(
                targetState = topBarMode,
                transitionSpec = {
                    (fadeIn(toolbarFade) +
                        slideInVertically(
                            animationSpec = toolbarSlide,
                            initialOffsetY = { -it / 4 }
                        )) togetherWith
                        (fadeOut(toolbarFade) +
                            slideOutVertically(
                                animationSpec = toolbarSlide,
                                targetOffsetY = { it / 4 }
                            ))
                },
                label = stringResource(R.string.access_chat_top_bar)
            ) { mode ->
            when (mode) {
            "select" -> {
                MessageSelectionToolbar(
                    count = selectedMessageIds.size,
                    allLocked = messages.filter { it.id in selectedMessageIds }.all { it.locked },
                    onSelectAll = { selectAllMessages() },
                    onSelectText = messages.firstOrNull { it.id in selectedMessageIds }
                        ?.takeIf { it.body.isNotBlank() }
                        ?.let { m -> { startTextSelection(m.id) } },
                    onSaveImage = messages.firstOrNull { it.id in selectedMessageIds }
                        ?.takeIf { it.photoUris.size == 1 }
                        ?.let { m -> { saveMessageImage(m.id) } },
                    onClose = { clearSelection() },
                    onCopy = { copySelection() },
                    onTranscript = { copySelection(transcript = true) },
                    onForward = { forwardSelection() },
                    onShare = { shareSelection() },
                    onViewDetails = {
                        detailsMessage = messages.firstOrNull { it.id in selectedMessageIds }
                        clearSelection()
                    },
                    onDelete = { deleteSelection() },
                    onLockUnlock = { lockUnlockSelection() }
                )
            }
            "search" -> {
                ChatSearchBar(
                    query = chatQuery,
                    onQueryChange = { chatQuery = it },
                    matchIndex = focusedMatchIndex,
                    matchCount = searchMatches.size,
                    onPrevious = { navigateMatch(-1) },
                    onNext = { navigateMatch(1) },
                    onClose = { searchOpen = false; chatQuery = "" }
                )
            }
            else -> {
    val workProfile = convo?.let { c ->
        val key = phoneKey(c.address)
        key.isNotEmpty() && key in workNums
    } ?: false

            ChatTopBar(
                convo = convo,
                workProfile = workProfile,
                sims = sims,
                currentSimId = currentSimId,
                menuOpen = menuOpen,
                numberIsBlocked = numberIsBlocked,
                blockingEnabled = vm.settings.blockingEnabled,
                sendCountdown = sendCountdown,
                onBack = ::leaveChat,
                onOpenDetails = onOpenDetails,
                onMenuToggle = { menuOpen = true },
                onMenuDismiss = { menuOpen = false },
                onSimSelect = { simId, label ->
                    cancelDelayedSend()
                    currentSimId = simId
                    saveComposerDraft()
                    vm.setPreferredReplySim(conversationId, simId)
                    vm.settings.simSubscriptionId = simId
                    Toast.makeText(context, context.getString(R.string.chat_sending_via, label), Toast.LENGTH_SHORT).show()
                },
                onArchive = {
                    vm.setArchived(conversationId, true)
                    Toast.makeText(context, context.getString(R.string.chat_archived), Toast.LENGTH_SHORT).show()
                    onBack()
                },
                onDelete = {
                    if (vm.settings.permanentDeleteEnabled) {
                        if (vm.settings.permanentDeleteWarn) {
                            showPermanentDeleteDialog = true
                        } else {
                            vm.deleteConversation(conversationId)
                            onBack()
                        }
                    } else {
                        vm.deleteConversation(conversationId)
                        Toast.makeText(context, context.getString(R.string.chat_moved_to_trash), Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                },
                onBlock = {
                    convo?.address?.let { addr ->
                        vm.blockNumber(addr)
                        Toast.makeText(context, context.getString(R.string.chat_moved_to_spam), Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                },
                onUnblock = {
                    convo?.address?.let { addr ->
                        vm.unblockNumber(addr)
                        numberIsBlocked = false
                        Toast.makeText(context, context.getString(R.string.chat_number_unblocked), Toast.LENGTH_SHORT).show()
                    }
                },
                onAddPeople = onAddPeople,
                onSearch = { searchOpen = true; chatQuery = "" }
            )
            }
            }
            }
        },
        bottomBar = {
            Column(
                Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
            ) {
                if (!selectionActive) {
                    ScheduledMessageTray(scheduledHere, onManage = { managedSchedule = it })
                }
                AnimatedVisibility(
                    visible = showEmoji && !selectionActive && sendCountdown == 0,
                    enter = if (reduceMotion) fadeIn(tween(0))
                    else fadeIn(motionTween(false, Motion.DURATION_SHORT4)) +
                        expandVertically(
                            animationSpec = motionSpring(false),
                            expandFrom = Alignment.Top
                        ),
                    exit = if (reduceMotion) fadeOut(tween(0))
                    else fadeOut(motionTween(false, Motion.DURATION_SHORT4)) +
                        shrinkVertically(
                            animationSpec = motionSpring(false),
                            shrinkTowards = Alignment.Top
                        )
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        EMOJIS.forEach { e ->
                            Text(
                                e,
                                style = MaterialTheme.typography.headlineMedium,
                                modifier = Modifier
                                    .clickable { cancelDelayedSend(); draftEdited = true; draft += e; saveComposerDraft() }
                                    .padding(6.dp)
                            )
                        }
                    }
                }
                if (needsReview) {
                    Text(stringResource(R.string.interrupted_hint), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (copyingVideo) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (visibleMedia.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleMedia.forEachIndexed { index, uri ->
                            val card = RichPart.isCardFile(uri.toString())
                            val video = OutgoingVideo.isComposerVideo(uri.toString())
                            Box(if (card || video) Modifier.widthIn(max = 280.dp).heightIn(max = 150.dp) else Modifier.size(72.dp)) {
                                if (video) Text(stringResource(R.string.video_message), Modifier.padding(start = 8.dp, top = 14.dp, end = 50.dp))
                                else if (card) Column(Modifier.padding(end = 48.dp).verticalScroll(rememberScrollState())) {
                                    RichAttachment(RichPart(RichPart.CARD, uri.toString()), allowContactInsert = false)
                                }
                                else coil3.compose.AsyncImage(
                                    model = uri,
                                    contentDescription = stringResource(R.string.photo_position, index + 1, visibleMedia.size),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                IconButton(
                                    onClick = {
                                        cancelDelayedSend()
                                        pendingMedia.remove(uri)
                                        saveComposerDraft()
                                    },
                                    modifier = Modifier.align(Alignment.TopEnd).size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = when {
                                            video -> stringResource(R.string.video_remove)
                                            card -> stringResource(R.string.card_remove)
                                            else -> stringResource(R.string.remove_photo_position, index + 1, visibleMedia.size)
                                        },
                                        tint = MaterialTheme.colorScheme.inverseOnSurface,
                                        modifier = Modifier.size(24.dp)
                                            .background(MaterialTheme.colorScheme.inverseSurface, CircleShape).padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                val chatAddress = convo?.address ?: ""
                if (chatAddress.isBlank() || isPhoneNumber(chatAddress)) {
                    InputBar(
                        draft = pending?.draft ?: draft,
                        placeholder = stringResource(R.string.text_placeholder),
                        sims = sims,
                        currentSimId = pending?.simId ?: currentSimId,
                        onCycleSim = { cancelDelayedSend(); cycleSim(); saveComposerDraft() },
                        onDraftChange = {
                            if (it != (pending?.draft ?: draft)) {
                                cancelDelayedSend()
                                draftEdited = true
                            }
                            draft = it
                            saveComposerDraft()
                        },
                        sendCountdown = sendCountdown,
                        needsReview = needsReview,
                        onSendNow = { pending?.let { vm.sendNow(conversationId, it) } },
                        onCancelSend = ::cancelDelayedSend,
                        hasAttachments = visibleMedia.isNotEmpty(),
                        attachmentLoading = copyingVideo,
                        longTextMms = vm.settings.longTextMms && (convo?.recipientCount ?: 1) <= 1,
                        groupMms = convo?.groupMms == true && (convo?.recipientCount ?: 0) > 1,
                        onSend = {
                            val addr = convo?.address ?: return@InputBar
                            if (vm.isNumberBlocked(addr)) {
                                showBlockedDialog = true
                                return@InputBar
                            }
                            if (needsReview) { reviewDialog = true; return@InputBar }
                            if (pendingMedia.any { OutgoingVideo.isComposerVideo(it.toString()) } &&
                                OutgoingVideo.remaining(context, currentSimId, draft, pendingMedia, adding = false) < 0) {
                                Toast.makeText(context, R.string.video_over_sim_limit, Toast.LENGTH_LONG).show()
                                return@InputBar
                            }
                            vm.submitMessage(conversationId, draft, pendingMedia.toList(), currentSimId)
                            draftEdited = true
                            draft = ""
                            pendingMedia.clear()
                            showEmoji = false
                        },
                        schedulingEnabled = vm.settings.scheduledMessagesEnabled && pending == null && pendingMedia.none { RichPart.isCardFile(it.toString()) || OutgoingVideo.isComposerVideo(it.toString()) },
                        onSchedule = {
                            val text = draft.trim()
                            if (text.isNotEmpty() || pendingMedia.isNotEmpty()) {
                                val addr = convo?.address ?: ""
                                if (vm.isNumberBlocked(addr)) {
                                    showBlockedDialog = true
                                    return@InputBar
                                }
                                if (addr.isBlank()) return@InputBar
                                showSchedulePicker = true
                            }
                        },
                        onEmojiToggle = { showEmoji = !showEmoji },
                        onAttach = { cancelDelayedSend(); attachSheet = true },
                        showEmojiButton = vm.settings.emojiButtonEnabled
                    )
                } else {
                    AlphanumericNotice(address = chatAddress)
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val revealed = remember { mutableStateListOf<Long>() }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                itemsIndexed(chatRows, key = { _, row -> row.key }) { idx, row ->
                    val msg = (row as ChatRow.Sent).message
                    val prevRow = chatRows.getOrNull(idx - 1)
                    val prev = (prevRow as? ChatRow.Sent)?.message
                    val groupStart = prev == null || startsNewGroup(prev, msg)
                    val isLastMessage = idx == lastSentRow
                    val isRevealed = msg.id in revealed

                    Column(Modifier.fillMaxWidth()) {
                        if (groupStart) {
                            Box(
                                Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    formatGroupLabel(
                                        msg.timestamp,
                                        is24HourFormat(context),
                                        stringResource(R.string.time_yesterday)
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = ChatMetaWeight
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        ChatBubble(
                            msg = msg,
                            showTime = isLastMessage || isRevealed,
                            // Only a group needs a sender: in a 1:1 chat there is
                            // only one other person and the header names them.
                            senderName = if (isGroupConversation && !msg.isMe) {
                                val sender = msg.address.ifBlank { convo?.address ?: "" }
                                vm.contactNameFor(sender) ?: formatPhoneNumber(sender)
                            } else {
                                null
                            },
                            onTap = {
                                if (selectionActive) toggleSelection(msg.id)
                                else if (isRevealed) revealed.remove(msg.id) else revealed.add(msg.id)
                            },
                            // Selection still wins over the preview, otherwise a
                            // tap while selecting would open a full-screen view
                            // instead of marking the message.
                            onImageTap = { uri ->
                                if (selectionActive) toggleSelection(msg.id)
                                else {
                                    previewMessageId = msg.id
                                    previewImageUri = uri
                                }
                            },
                            deliveryReports = deliveryReports,
                            highlightLinks = vm.settings.highlightLinks,
                            linkWarningEnabled = vm.settings.linkOpenWarningEnabled,
                            hideLinks = vm.settings.hideLinks,
                            isUnlocked = unlockedIds.contains(msg.id),
                            showSimIndicator = vm.settings.showSimIndicator,
                            isSelected = msg.id in selectedMessageIds,
                            searchQuery = if (msg.id == focusedSearchId) activeSearch else null,
                            isSearchFocus = msg.id == focusedSearchId,
                            searchHighlightAlpha = if (msg.id == focusedSearchId) searchFlashAlpha else 0f,
                            position = bubblePosition(messages, sentIndexAt[idx]),
                            animateIn = BubbleEntrance.shouldAnimate(
                                msg.id, entranceBaseline, msg.id in animatedIds,
                                reduceMotion = LocalReduceMotion.current
                            ),
                            onEntranceStart = { if (msg.id !in animatedIds) animatedIds.add(msg.id) },
                            onLongPress = { toggleSelection(msg.id) },
                            onReact = { emoji -> applyReaction(msg, emoji) },
                            showReactionBar = canReact &&
                                selectedMessageIds.size == 1 &&
                                msg.id in selectedMessageIds,
                            onRetry = { vm.retryMessage(msg.id) },
                            onSmaller = if (msg.canRetrySmallerPhotos) ({ vm.retryMessage(msg.id, smallerPhotos = true) }) else null,
                            onSplit = if (msg.smsError == com.anindra.messages.data.MmsSupport.PHOTOS_TOO_LARGE) ({ vm.sendPhotosSeparately(msg.id) }) else null,
                            onChooseSim = if (SimSwitcher.canChooseRetrySim(msg.subId, sims)) ({
                                retryingMessageId = msg.id
                                showRetrySimPicker = true
                            }) else null
                        )
                    }
                }
            }
            // Back to the newest message, offered only once the view has left
            // it: after opening a search hit, or after reading back.
            val showJumpToLatest by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    last >= 0 && last < info.totalItemsCount - 2
                }
            }
            AnimatedVisibility(
                visible = showJumpToLatest && !selectionActive,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val last = (chatRows.size - 1).coerceAtLeast(0)
                            if (reduceMotion) listState.scrollToItem(last)
                            else listState.animateScrollToItem(last)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        stringResource(R.string.chat_scroll_to_latest)
                    )
                }
            }
        }
    }

    managedSchedule?.let { message ->
        ScheduledMessageActions(
            message = message,
            onEdit = { managedSchedule = null; scheduleContent = message },
            onReschedule = { managedSchedule = null; editingSchedule = message },
            onSendNow = { complete -> vm.sendScheduledMessageNow(message.id, complete) },
            onCancel = { managedSchedule = null; vm.cancelScheduledMessage(message.id) },
            onDismiss = { managedSchedule = null }
        )
    }
    scheduleContent?.let { ScheduledEditor(it, vm::scheduledThumbnail, vm::saveScheduledEdit) { scheduleContent = null } }
    editingSchedule?.let { message ->
        ReschedulePicker(
            timestamp = message.timestamp,
            onDone = { timestamp ->
                vm.rescheduleMessage(message.id, timestamp) { ok ->
                    if (ok) editingSchedule = null
                    else Toast.makeText(context, context.getString(R.string.chat_schedule_failed), Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { editingSchedule = null }
        )
    }

    if (attachSheet) {
        AttachSheet(
            onContact = {
                attachSheet = false
                val picker = Intent(Intent.ACTION_PICK).setType(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
                runCatching { contactLauncher.launch(picker) }.onFailure {
                    Toast.makeText(context, R.string.card_unavailable, Toast.LENGTH_SHORT).show()
                }
            },
            onVideo = {
                attachSheet = false
                videoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            },
            onGallery = {
                attachSheet = false
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onCamera = {
                attachSheet = false
                val dir = File(context.filesDir, "composer-media").apply { mkdirs() }
                val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
                cameraFileUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                cameraLauncher.launch(cameraFileUri!!)
            },
            onDismiss = { attachSheet = false }
        )
    }

    if (reviewDialog && needsReview && pending != null) {
        val reviewScope = rememberCoroutineScope()
        var enlargedPhoto by rememberSaveable { mutableStateOf<String?>(null) }
        var availability by remember(pending) { mutableStateOf<ReviewAvailability?>(null) }
        var checking by remember(pending) { mutableStateOf(false) }
        var revision by remember { mutableIntStateOf(0) }
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
            revision++
            onPauseOrDispose { availability = null }
        }
        LaunchedEffect(pending, revision) { availability = ReviewAvailability.inspect(context, pending) }
        var expandedMembers by rememberSaveable { mutableStateOf(false) }
        var members by remember(conversationId, membershipRevision) { mutableStateOf(emptyList<Pair<String, String?>>()) }
        LaunchedEffect(conversationId, membershipRevision, revision) {
            members = withContext(kotlinx.coroutines.Dispatchers.IO) {
                vm.conversationRecipients(conversationId).filter(::isPhoneNumber).map { it to vm.contactNameFor(it) }
            }
        }
        var replaceIndex by rememberSaveable { mutableIntStateOf(-1) }
        var replaceUri by rememberSaveable { mutableStateOf<String?>(null) }
        val replacement = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            val index = replaceIndex
            if (uri != null && pending.media.getOrNull(index) == replaceUri && index in pending.media.indices) {
                reviewScope.launch {
                    val saved = withContext(kotlinx.coroutines.Dispatchers.IO) { context.copyComposerAttachment(uri) }
                    if (saved != null) vm.editReview(conversationId, pending,
                        pending.copy(media = pending.media.toMutableList().apply { set(index, saved.toString()) }))
                    else Toast.makeText(context, R.string.chat_image_save_failed, Toast.LENGTH_SHORT).show()
                }
            }
            replaceIndex = -1
            replaceUri = null
        }
        var selectedMissing by rememberSaveable(pending) { mutableIntStateOf(-1) }
        var choosingSim by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { reviewDialog = false },
            title = { Text(stringResource(R.string.review_message)) },
            text = {
                androidx.compose.foundation.layout.BoxWithConstraints {
                    val repairHeight = maxHeight * 0.55f
                    Column {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            convo?.let { thread ->
                                val recipient = ContactDetails.listLabel(thread.groupTitle, thread.name, thread.address, thread.display)
                                Text(stringResource(R.string.review_recipient, recipient), style = MaterialTheme.typography.titleMedium)
                                if (thread.groupTitle.isBlank() && recipient != thread.display && thread.display.isNotBlank()) {
                                    Text(BidiText.ltr(thread.display), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (members.size > 1) {
                                TextButton(onClick = { expandedMembers = !expandedMembers }) {
                                    Text(stringResource(R.string.review_members, members.size))
                                }
                                if (expandedMembers) members.forEach { (number, name) ->
                                    Text(listOfNotNull(name?.takeUnless { it == number }, BidiText.ltr(formatPhoneNumber(number))).joinToString(" · "))
                                }
                            }
                            if (pending.draft.isNotBlank()) Text(pending.draft)
                            if (pending.media.isNotEmpty()) {
                                val photoCount = pending.media.count { !RichPart.isCardFile(it) && !OutgoingVideo.isComposerVideo(it) }
                                if (photoCount > 0) Text(photoCountLabel(context, photoCount))
                                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(pending.media.size) { index ->
                                        val photo = pending.media[index]
                                        if (OutgoingVideo.isComposerVideo(photo)) {
                                            Text(stringResource(R.string.video_message))
                                        } else if (com.anindra.messages.data.RichPart.isCardFile(photo)) {
                                            Text(stringResource(R.string.mms_contact_card))
                                        } else if (availability?.missing?.contains(index) == true) {
                                            val label = stringResource(R.string.missing_review_photo, index + 1, pending.media.size)
                                            TextButton(onClick = { selectedMissing = index },
                                                modifier = Modifier.semantics { contentDescription = label }) {
                                                Text(stringResource(R.string.photo_position, index + 1, pending.media.size))
                                            }
                                        } else coil3.compose.AsyncImage(model = photo,
                                            contentDescription = stringResource(R.string.photo_position, index + 1, pending.media.size),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
                                                .clickable(role = Role.Button) { enlargedPhoto = photo })
                                    }
                                }
                            }
                        }
                        Column(Modifier.heightIn(max = repairHeight).verticalScroll(rememberScrollState())) {
                            val index = selectedMissing.takeIf { availability?.missing?.contains(it) == true } ?: availability?.firstMissing
                            if (index != null) {
                                val isCard = com.anindra.messages.data.RichPart.isCardFile(pending.media[index])
                                val isVideo = OutgoingVideo.isComposerVideo(pending.media[index])
                                val position = when {
                                    isCard -> stringResource(R.string.mms_contact_card)
                                    isVideo -> stringResource(R.string.video_message)
                                    else -> stringResource(R.string.photo_position, index + 1, pending.media.size)
                                }
                                val replace = stringResource(R.string.replace_review_photo)
                                val remove = stringResource(when { isCard -> R.string.card_remove; isVideo -> R.string.video_remove; else -> R.string.remove_review_photo })
                                val missing = availability?.missing?.size ?: 0
                                Text(if (isVideo) stringResource(R.string.mms_failure_io) else if (isCard) stringResource(R.string.card_unavailable) else stringResource(R.string.missing_review_photo, index + 1, pending.media.size),
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                if (missing > 1) Text(stringResource(R.string.review_missing_remaining, missing),
                                    style = MaterialTheme.typography.bodySmall)
                                androidx.compose.foundation.layout.FlowRow {
                                    if (!isCard && !isVideo) TextButton(onClick = {
                                        replaceIndex = index
                                        replaceUri = pending.media[index]
                                        replacement.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }, modifier = Modifier.semantics { contentDescription = "$replace · $position" }) { Text(replace) }
                                    TextButton(onClick = {
                                        vm.editReview(conversationId, pending, pending.copy(media =
                                            pending.media.filterIndexed { i, _ -> i != index }))
                                    }, modifier = Modifier.semantics { contentDescription = "$remove · $position" }) { Text(remove) }
                                }
                            }
                            val active = availability?.active.orEmpty()
                            val sim = active.firstOrNull { it.subscriptionId == pending.simId }
                            if (availability?.inactive(pending.simId) == true) {
                                Text(stringResource(R.string.review_sim_inactive))
                                if (active.isNotEmpty()) TextButton(onClick = { choosingSim = true }) {
                                    Text(stringResource(R.string.choose_retry_sim))
                                }
                            } else if (sim != null) Text(stringResource(R.string.settings_sim_label, sim.slotIndex + 1))
                            else if (pending.simId >= 0) Text(stringResource(R.string.settings_sim_unknown))
                            else if (sims.size > 1) Text(stringResource(R.string.settings_sim_default))
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = !checking && members.isNotEmpty() && availability?.ready(pending) == true, onClick = {
                checking = true
                reviewScope.launch {
                    val checked = ReviewAvailability.inspect(context, pending)
                    availability = checked
                    checking = false
                    if (checked.ready(pending) && vm.pendingSend(conversationId) == pending) {
                        reviewDialog = false
                        vm.confirmReviewedSend(conversationId, pending)
                    }
                }
            }) { Text(stringResource(R.string.chat_send_now)) } },
            dismissButton = { TextButton(onClick = {
                cancelDelayedSend()
                reviewDialog = false
            }) { Text(stringResource(R.string.keep_as_draft)) } })
        if (choosingSim) AlertDialog(onDismissRequest = { choosingSim = false },
            title = { Text(stringResource(R.string.choose_retry_sim)) },
            text = { Column { availability?.active.orEmpty().forEach { card ->
                TextButton(onClick = {
                    vm.editReview(conversationId, pending, pending.copy(simId = card.subscriptionId))
                    choosingSim = false
                }) { Text(listOfNotNull(stringResource(R.string.settings_sim_label, card.slotIndex + 1),
                    card.carrierName?.takeIf(String::isNotBlank)).joinToString(" · ")) }
            } } }, confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingSim = false }) { Text(stringResource(R.string.chat_cancel)) } })
        enlargedPhoto?.let { photo ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { enlargedPhoto = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                ImagePreview(uri = photo, onDismiss = { enlargedPhoto = null })
            }
        }
    }

    if (showRetrySimPicker && retryingMessageId > 0) {
        SimPickerDialog(
            sims = sims,
            currentSimId = messages.firstOrNull { it.id == retryingMessageId }?.subId ?: -1,
            onSelect = { simId ->
                showRetrySimPicker = false
                vm.retryMessage(retryingMessageId, simId)
                retryingMessageId = -1
            },
            onDismiss = {
                showRetrySimPicker = false
                retryingMessageId = -1
            }
        )
    }

    if (showBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedDialog = false },
            title = { Text(stringResource(R.string.chat_number_blocked)) },
            text = { Text(stringResource(R.string.chat_blocked_send)) },
            confirmButton = {
                TextButton(onClick = {
                    showBlockedDialog = false
                    convo?.address?.let { addr ->
                        vm.unblockNumber(addr)
                        numberIsBlocked = false
                    }
                }) { Text(stringResource(R.string.chat_unblock)) }
            },
            dismissButton = {
                TextButton(onClick = { showBlockedDialog = false }) { Text(stringResource(R.string.chat_cancel)) }
            }
        )
    }

    if (showPermanentDeleteDialog) {
        PermanentDeleteConfirmDialog(
            onConfirm = { dontShowAgain ->
                if (dontShowAgain) vm.settings.permanentDeleteWarn = false
                showPermanentDeleteDialog = false
                vm.deleteConversation(conversationId)
                onBack()
            },
            onDismiss = { showPermanentDeleteDialog = false }
        )
    }

    detailsMessage?.let { detail ->
        MessageDetailsDialog(
            message = detail,
            address = convo?.address ?: "",
            onDismiss = { detailsMessage = null }
        )
    }

    previewImageUri?.let { uri ->
        ImagePreview(
            uri = uri, onDismiss = { previewImageUri = null },
            onSave = { vm.saveMessageImage(previewMessageId, uri) },
            onForward = if (vm.settings.forwardingEnabled) ({
                forwardingPhoto = uri
                forwardingMessageIds = listOf(previewMessageId)
                previewImageUri = null
                showForwardPicker = true
            }) else null
        )
    }

    if (showForwardPicker) {
        val vmContacts by vm.contacts.collectAsState()
        val vmConversations by vm.conversations.collectAsState(initial = emptyList())
        ForwardPicker(
            contacts = vmContacts,
            conversations = vmConversations,
            onPick = { target ->
                showForwardPicker = false
                vm.forwardMessages(forwardingMessageIds, target, forwardingPhoto) {
                    Toast.makeText(context, context.getString(R.string.chat_forwarded), Toast.LENGTH_SHORT).show()
                }
                forwardingMessageIds = emptyList()
            },
            onDismiss = {
                showForwardPicker = false
                forwardingMessageIds = emptyList()
            }
        )
    }

    if (showSchedulePicker) {
        ReschedulePicker(
            timestamp = remember { System.currentTimeMillis() + 5 * 60_000L },
            saving = savingSchedule,
            onDone = { ts ->
                val text = draft.trim()
                val addr = convo?.address ?: return@ReschedulePicker
                if (savingSchedule) return@ReschedulePicker
                savingSchedule = true
                vm.scheduleMessage(addr, text, ts, conversationId, currentSimId, pendingMedia.toList()) { ok ->
                    savingSchedule = false
                    if (!ok) {
                        Toast.makeText(
                            context, context.getString(R.string.chat_schedule_failed), Toast.LENGTH_LONG
                        ).show()
                        return@scheduleMessage
                    }
                    val timeText = formatDateTime(ts, "MMM d,", is24HourFormat(context))
                    Toast.makeText(context, context.getString(R.string.chat_scheduled_for, timeText), Toast.LENGTH_SHORT).show()
                    draftEdited = true
                    draft = ""
                    pendingMedia.clear()
                    saveComposerDraft()
                    showEmoji = false
                    showSchedulePicker = false
                }
            },
            onDismiss = { showSchedulePicker = false }
        )
    }
    textCopyMessage?.let { msg ->
        TextCopyDialog(
            body = msg.body,
            onDismiss = { textCopyMessage = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSelectionToolbar(
    count: Int,
    allLocked: Boolean,
    onSelectAll: () -> Unit,
    onSelectText: (() -> Unit)?,
    onSaveImage: (() -> Unit)?,
    onClose: () -> Unit,
    onCopy: () -> Unit,
    onTranscript: () -> Unit,
    onForward: () -> Unit,
    onShare: () -> Unit,
    onViewDetails: () -> Unit,
    onDelete: () -> Unit,
    onLockUnlock: () -> Unit
) {
    var overflow by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.chatBar,
            navigationIconContentColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.primary,
            actionIconContentColor = MaterialTheme.colorScheme.primary
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, stringResource(R.string.icon_cancel_selection), tint = MaterialTheme.colorScheme.primary)
            }
        },
        title = {
            Text(count.toString(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        },
        actions = {
            if (SelectionToolbar.showCopy(count)) {
                IconButton(onClick = onCopy) {
                    Icon(Icons.Default.ContentCopy, stringResource(R.string.icon_copy), tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (SelectionToolbar.showForward(count)) {
                IconButton(onClick = onForward) {
                    Icon(
                        painterResource(R.drawable.ic_forward),
                        stringResource(R.string.chat_forward),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (SelectionToolbar.showTrash(count)) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, stringResource(R.string.chat_trash), tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (SelectionToolbar.showMore(count)) {
                Box {
                    IconButton(onClick = { overflow = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.icon_more_options), tint = MaterialTheme.colorScheme.primary)
                    }
                    DropdownMenu(
                        expanded = overflow,
                        onDismissRequest = { overflow = false },
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_select_all)) },
                            onClick = { overflow = false; onSelectAll() }
                        )
                        if (count > 1) DropdownMenuItem(
                            text = { Text(stringResource(R.string.copy_chat_transcript)) },
                            onClick = { overflow = false; onTranscript() }
                        )
                        if (onSelectText != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_select_text)) },
                                onClick = { overflow = false; onSelectText() }
                            )
                        }
                        if (onSaveImage != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_save_image)) },
                                onClick = { overflow = false; onSaveImage() }
                            )
                        }
                        if (SelectionToolbar.showSingleMessageActions(count)) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_share)) },
                                onClick = { overflow = false; onShare() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_view_details)) },
                                onClick = { overflow = false; onViewDetails() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(SelectionToolbar.lockLabelRes(allLocked))) },
                                onClick = { overflow = false; onLockUnlock() }
                            )
                        }
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchIndex: Int,
    matchCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.chatBar
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    stringResource(R.string.icon_close_search)
                )
            }
        },
        title = {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.chat_search_hint)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
        },
        actions = {
            if (matchCount > 0 && matchIndex >= 0) {
                Text(
                    String.format(
                        stringResource(R.string.chat_search_counter),
                        matchIndex + 1,
                        matchCount
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                IconButton(
                    onClick = onPrevious,
                    enabled = matchIndex > 0,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        stringResource(R.string.chat_search_previous),
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(
                    onClick = onNext,
                    enabled = matchIndex in 0 until matchCount - 1,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        stringResource(R.string.chat_search_next),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTopBar(
    convo: com.anindra.messages.data.Conversation?,
    workProfile: Boolean,
    sims: List<SimCard>,
    currentSimId: Int,
    menuOpen: Boolean,
    numberIsBlocked: Boolean,
    blockingEnabled: Boolean,
    sendCountdown: Int,
    onBack: () -> Unit,
    onOpenDetails: () -> Unit,
    onMenuToggle: () -> Unit,
    onMenuDismiss: () -> Unit,
    onSimSelect: (subscriptionId: Int, label: String) -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    onAddPeople: () -> Unit,
    onSearch: () -> Unit
) {
    val context = LocalContext.current
    val shortcutScope = rememberCoroutineScope()
    val chosenShortcut by produceState<Boolean?>(null, convo?.id, menuOpen) {
        value = null
        if (menuOpen && convo != null) value = withContext(Dispatchers.IO) {
            com.anindra.messages.ChatShortcuts.chosen(context, convo.id)
        }
    }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.chatBar
        ),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.icon_back))
            }
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onOpenDetails() }
            ) {
                PersonAvatar(convo?.groupTitle?.ifBlank { convo.address } ?: "?", size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            convo?.let {
                                if (it.groupTitle.isNotBlank()) it.groupTitle
                                else if (it.name != it.address) it.name
                                else BidiText.ltr(it.display)
                            } ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        if (workProfile) {
                            Spacer(Modifier.width(6.dp))
                            WorkProfileBadge()
                        }
                    }
                    if (convo?.draft?.isNotBlank() == true && sendCountdown == 0) {
                        Text(
                            stringResource(R.string.chat_draft_prefix),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        },
        actions = {
            IconButton(onClick = {
                convo?.address?.let {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$it")))
                }
            }) { Icon(Icons.Rounded.Call, stringResource(R.string.icon_call)) }

            Box {
                IconButton(onClick = onMenuToggle) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.icon_more_options))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = onMenuDismiss,
                    containerColor = MaterialTheme.colorScheme.chatBar
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_search)) },
                        onClick = { onMenuDismiss(); onSearch() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_add_people)) },
                        onClick = { onMenuDismiss(); onAddPeople() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_details)) },
                        onClick = { onMenuDismiss(); onOpenDetails() }
                    )
                    if (convo != null && !numberIsBlocked && !convo.blocked) {
                        val chosen = chosenShortcut
                        DropdownMenuItem(
                            enabled = chosen != null,
                            text = { Text(stringResource(if (chosen == true) R.string.shortcut_remove else R.string.shortcut_add)) },
                            onClick = {
                                onMenuDismiss()
                                shortcutScope.launch {
                                    val updated = withContext(Dispatchers.IO) {
                                        com.anindra.messages.ChatShortcuts.set(context, convo, chosen != true)
                                    }
                                    if (!updated) Toast.makeText(context, R.string.shortcut_unavailable, Toast.LENGTH_LONG).show()
                                }
                            }
                        )
                    }
                    if (SimSwitcher.shouldShowSwitch(sims.size)) {
                        sims.sortedBy { it.slotIndex }.forEach { sub ->
                            val carrier = sub.carrierName?.ifBlank { null }
                            val simLabel = buildString {
                                append(String.format(context.getString(R.string.settings_sim_label), sub.slotIndex + 1))
                                if (carrier != null) append(String.format(" · %s", carrier))
                            }
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(simLabel, modifier = Modifier.weight(1f))
                                        RadioButton(
                                            selected = sub.subscriptionId == currentSimId,
                                            onClick = null
                                        )
                                    }
                                },
                                enabled = sendCountdown == 0,
                                onClick = {
                                    onMenuDismiss()
                                    onSimSelect(sub.subscriptionId, simLabel)
                                }
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_archive)) },
                        onClick = { onMenuDismiss(); onArchive() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_delete)) },
                        onClick = { onMenuDismiss(); onDelete() }
                    )
                    if (blockingEnabled) {
                        if (numberIsBlocked) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_unblock_number)) },
                                onClick = { onMenuDismiss(); onUnblock() }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_block_number)) },
                                onClick = { onMenuDismiss(); onBlock() }
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
internal fun ChatMessageList(
    messages: List<com.anindra.messages.data.Message>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    deliveryReports: Boolean,
    sims: List<SimCard>,
    highlightLinks: Boolean,
    linkWarningEnabled: Boolean,
    hideLinks: Boolean,
    forwardingEnabled: Boolean,
    unlockedIds: Set<Long>,
    showEntrySkeleton: Boolean,
    pendingEarlier: Boolean,
    hasEarlierButton: Boolean,
    onLoadEarlier: () -> Unit,
    onRetry: (msgId: Long) -> Unit,
    onRetryWithPicker: (msgId: Long) -> Unit,
    onLongPress: (msgId: Long) -> Unit,
    onLockUnlock: (msgId: Long, wantLock: Boolean) -> Unit,
    onDeleteMessage: (msgId: Long) -> Unit,
    showSimIndicator: Boolean = true
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showEntrySkeleton) {
            items(3, key = { "entry_skeleton_$it" }) { SkeletonMessageRow() }
        } else {
            if (pendingEarlier) {
                items(3, key = { "skeleton_$it" }) { SkeletonMessageRow() }
            }
            if (hasEarlierButton) {
                item(key = "load_earlier") {
                    TextButton(
                        onClick = onLoadEarlier,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.chat_loading_earlier))
                    }
                }
            }
        }
        itemsIndexed(messages, key = { _, msg -> msg.id }) { idx, msg ->
            // per-row unlock bit bounds recomposition to that single item
            val rowIsUnlocked = remember(msg.id, unlockedIds) { msg.id in unlockedIds }
            MessageRow(
                msg = msg,
                showDividerBefore = idx == 0 || !sameDay(messages[idx - 1].timestamp, msg.timestamp),
                showStatus = idx == messages.lastIndex && msg.isMe,
                deliveryReports = deliveryReports,
                forwardingEnabled = forwardingEnabled,
                onRetry = { onRetry(msg.id) },
                onChooseSim = if (SimSwitcher.canChooseRetrySim(msg.subId, sims)) ({ onRetryWithPicker(msg.id) }) else null,
                onLongPress = { onLongPress(msg.id) },
                highlightLinks = highlightLinks,
                linkWarningEnabled = linkWarningEnabled,
                hideLinks = hideLinks,
                onLockUnlock = { wantLock -> onLockUnlock(msg.id, wantLock) },
                onDelete = { onDeleteMessage(msg.id) },
                isUnlocked = rowIsUnlocked,
                showSimIndicator = showSimIndicator
            )
        }
    }
}

/** Shimmer placeholder bubbles shown while earlier messages are still loading. */
@Composable
internal fun SkeletonMessageRow() {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .width(210.dp)
                    .height(44.dp)
                    .clip(bubbleCorners(BubblePosition.SINGLE, isMe = true).toShape())
                    .shimmer()
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            Box(
                Modifier
                    .width(160.dp)
                    .height(44.dp)
                    .clip(bubbleCorners(BubblePosition.SINGLE, isMe = false).toShape())
                    .shimmer()
            )
        }
    }
}

/** Locale-formatted number, LTR-isolated so RTL layouts don't reorder its groups. */
fun formatPhoneNumber(raw: String): String =
    BidiText.ltr(
        com.anindra.messages.data.PhoneNumberUtils.displayFor(
            raw, com.anindra.messages.data.PhoneNumberUtils.region()
        )
    )

/** Stable identity for cross-referencing a stored address against a contact
 *  number: E.164 when valid, else the address unchanged (alphanumeric IDs). */
fun phoneKey(address: String): String =
    com.anindra.messages.data.AddressIdentity.canonical(
        address, com.anindra.messages.data.PhoneNumberUtils.region()
    )

/** True for actual phone/short-code numbers; false for alphanumeric sender IDs (DK-AIRCEL, VM-HDFCBK…). */
fun isPhoneNumber(address: String): Boolean =
    com.anindra.messages.data.AddressIdentity.isReplyable(address)

fun openUrl(context: android.content.Context, url: String) {
    val target = if (url.startsWith("http://") || url.startsWith("https://")) url else return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
    } catch (_: Exception) {
    }
}

@Composable
private fun rememberLinkedText(
    body: String,
    highlight: Boolean,
    hide: Boolean = false,
    onLinkClick: (String) -> Unit = {},
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    searchQuery: String? = null,
    searchHighlightAlpha: Float = 1f
): AnnotatedString {
    val linkColor = if (highlight) textColor.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary
    val searchBackground = MaterialTheme.colorScheme.tertiaryContainer.copy(
        alpha = 0.6f * searchHighlightAlpha.coerceIn(0f, 1f)
    )
    // produceState remembers its value WITHOUT keys, so an async redaction would
    // keep painting the previous (unredacted) text and only swap it once the
    // coroutine lands — every link bubble flashes its URL when the option is
    // turned on. Hiding removes content, so resolve it before the first paint;
    // hideUrls memoizes, so this is a cache hit on recomposition.
    val base = if (hide) {
        remember(body) {
            styledBody(hideUrls(body), linkColor, emptyMap(), null)
        }
    } else {
        produceState(AnnotatedString(body), body, highlight, textColor, linkColor) {
            value = withContext(Dispatchers.Default) {
                val urls = if (highlight) {
                    val spanned = SpannableStringBuilder(body)
                    Linkify.addLinks(spanned, Linkify.WEB_URLS)
                    spanned.getSpans(0, spanned.length, URLSpan::class.java)
                        .associate {
                            (spanned.getSpanStart(it)..spanned.getSpanEnd(it) - 1) to it.url
                        }
                } else emptyMap()
                styledBody(body, linkColor, urls, onLinkClick)
            }
        }.value
    }
    if (searchQuery == null) return base
    // The search tint is layered on the finished text: it is the only style that
    // animates, and re-running Linkify every animation frame would be wasteful.
    return remember(base, searchQuery, searchBackground) {
        val builder = AnnotatedString.Builder(base)
        MessageSearch.ranges(base.text, searchQuery).forEach { r ->
            builder.addStyle(SpanStyle(background = searchBackground), r.first, r.last + 1)
        }
        builder.toAnnotatedString()
    }
}

/** Builds the styled bubble body, isolating number runs so they keep LTR order
 *  inside RTL messages while links/OTP styling offsets are remapped. */
private fun styledBody(
    body: String,
    linkColor: Color,
    urls: Map<IntRange, String>,
    onLinkClick: ((String) -> Unit)?
): AnnotatedString {
    val iso = BidiText.isolateNumberRuns(body, urls.keys.toList())
    val out = AnnotatedString.Builder(iso.text)
    urls.forEach { (original, url) ->
        val range = iso.remap(original)
        out.addLink(
            LinkAnnotation.Url(
                url = url,
                linkInteractionListener = { link ->
                    onLinkClick?.invoke((link as LinkAnnotation.Url).url)
                }
            ),
            range.first, range.last + 1
        )
        out.addStyle(SpanStyle(color = linkColor), range.first, range.last + 1)
        out.addStyle(SpanStyle(textDecoration = TextDecoration.Underline), range.first, range.last + 1)
    }
    OtpDetector.findRanges(body)
        .filter { r -> urls.keys.none { s -> r.first >= s.first && r.last <= s.last } }
        .forEach { r ->
            val range = iso.remap(r)
            out.addStyle(SpanStyle(color = linkColor), range.first, range.last + 1)
            out.addStyle(SpanStyle(textDecoration = TextDecoration.Underline), range.first, range.last + 1)
        }
    return out.toAnnotatedString()
}


@Composable
internal fun LinkWarningDialog(url: String, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
        title = { Text(stringResource(R.string.chat_link_caution)) },
        text = {
            Column {
                Text(stringResource(R.string.chat_link_warning))
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        url,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.chat_open)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.chat_link_label), url))
                    Toast.makeText(context, context.getString(R.string.chat_link_copied), Toast.LENGTH_SHORT).show()
                    onDismiss()
                }) { Text(stringResource(R.string.chat_copy_link)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) }
            }
        }
    )
}

@Composable
internal fun MessageDetailsDialog(
    message: Message,
    address: String,
    onDismiss: () -> Unit
) {
    val kind = MessageDetails.kind(message.transport)
    val toSelf = MessageDetails.direction(message.isMe) == MessageDetails.Direction.TO
    val context = LocalContext.current
    val is24Hour = is24HourFormat(context)
    val statusLabel = if (kind == MessageDetails.Kind.MMS && message.status == "failed") {
        listOfNotNull(stringResource(smsFailureLabel(message)), MessageDetails.mmsFailureCodes(message)).joinToString("\n")
    } else if (message.isMe && message.status == "failed" && !message.hasGroupSendResults && message.smsError > 0) {
        stringResource(smsFailureLabel(message)) + "\nSMS ${message.smsError}"
    } else stringResource(MessageDetails.label(MessageDetails.status(message)))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.message_details_title)) },
        text = {
            Column {
                DetailRow(stringResource(R.string.message_detail_type), MessageDetails.kindLabel(kind))
                DetailRow(
                    stringResource(if (toSelf) R.string.message_detail_to else R.string.message_detail_from),
                    formatPhoneNumber(address)
                )
                DetailRow(stringResource(R.string.message_detail_sent), formatDateTime(message.timestamp, "MMM d, yyyy,", is24Hour))
                MessageDetails.deliveredAt(message)?.let {
                    DetailRow(stringResource(R.string.message_detail_delivered), formatDateTime(it, "MMM d, yyyy,", is24Hour))
                }
                DetailRow(stringResource(R.string.message_detail_status), statusLabel)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_close)) }
        }
    )
}

@Composable
internal fun ConversationDetailsDialog(
    address: String,
    name: String?,
    messageCount: Int,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_details_title)) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonAvatar(address, size = 48.dp)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        if (!name.isNullOrBlank() && name != address) {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            formatPhoneNumber(address),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                DetailRow(stringResource(R.string.detail_phone_number), formatPhoneNumber(address))
                DetailRow(stringResource(R.string.detail_messages), "$messageCount")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_close)) }
        }
    )
}

@Composable
internal fun DetailRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRow(
    msg: Message,
    showDividerBefore: Boolean,
    showStatus: Boolean,
    deliveryReports: Boolean,
    forwardingEnabled: Boolean = false,
    onRetry: () -> Unit = {},
    onSplit: (() -> Unit)? = null,
    onSmaller: (() -> Unit)? = null,
    onChooseSim: (() -> Unit)? = null,
    onLongPress: () -> Unit = {},
    highlightLinks: Boolean = false,
    linkWarningEnabled: Boolean = true,
    hideLinks: Boolean = false,
    onLockUnlock: (Boolean) -> Unit = {},
    onDelete: () -> Unit = {},
    isUnlocked: Boolean = false,
    showSimIndicator: Boolean = true,
    isSelected: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    val isLockedAndHidden = msg.locked && !isUnlocked
    val displayBody = if (isLockedAndHidden) "@Lock" else msg.body
    val bodyText = rememberLinkedText(
        displayBody,
        highlightLinks && !isLockedAndHidden,
        hideLinks && !isLockedAndHidden,
        onLinkClick = { pendingUrl = it },
        textColor = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface
    )

    // cache derived text/sim so an unlock doesn't recompute row allocations
    val dividerText = remember(msg.timestamp) { formatDividerTime(msg.timestamp, context) }
    val timeText = remember(msg.timestamp) { formatTimeOnly(msg.timestamp, is24HourFormat(context)) }
    val simLabel = remember(msg.subId, showSimIndicator) {
        if (showSimIndicator && msg.subId > 0) {
            try {
                val slotIndex = SubscriptionManager.getSlotIndex(msg.subId)
                if (slotIndex >= 0) String.format(context.getString(R.string.sim_slot_suffix), slotIndex + 1) else ""
            } catch (_: Exception) { "" }
        } else ""
    }

    if (showDividerBefore) {
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), Alignment.Center) {
            Text(
                dividerText,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant
            )
        }
    }

    pendingUrl?.let { url ->
        if (linkWarningEnabled) {
            LinkWarningDialog(
                url = url,
                onDismiss = { pendingUrl = null },
                onOpen = {
                    pendingUrl = null
                    openUrl(context, url)
                }
            )
        } else {
            pendingUrl = null
            openUrl(context, url)
        }
    }

    Column(
        horizontalAlignment = if (msg.isMe) Alignment.End else Alignment.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box {
            if (!isLockedAndHidden && (msg.photoUris.isNotEmpty() || msg.audioPartIds.isNotEmpty() || msg.richParts.isNotEmpty())) {
                Column(
                    horizontalAlignment = if (msg.isMe) Alignment.End else Alignment.Start,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { onLongPress() }
                    )
                ) {
                    msg.richParts.filter { it.kind != RichPart.AUDIO }.forEach { part -> key(part) { RichAttachment(part) } }
                    msg.audioUris.forEachIndexed { index, value -> key(index, value) { AudioAttachment(value, index + 1) } }
                    val photos = msg.photoUris
                    photos.forEachIndexed { index, uri ->
                        ImageBubble(uri = uri, isMe = msg.isMe,
                            description = if (photos.size == 1) stringResource(R.string.access_photo)
                                else stringResource(R.string.photo_position, index + 1, photos.size))
                    }
                    if (msg.body.isNotBlank()) {
                        Surface(
                            color = if (isSelected) cs.selectedBubble else if (msg.isMe) cs.outgoingBubble else cs.incomingBubble,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 260.dp).padding(top = 2.dp)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { onLongPress() }
                                )
                        ) {
                            Text(
                                text = bodyText,
                                style = MaterialTheme.typography.bodyLarge.merge(
                                    TextStyle(color = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface)
                                ),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            } else {
                Surface(
                    color = if (isSelected) cs.selectedBubble else if (msg.isMe) cs.outgoingBubble else cs.incomingBubble,
                    // Preview-only row; use the same rule the real bubble renders
                    // so a preview cannot drift from the app.
                    shape = bubbleCorners(BubblePosition.SINGLE, msg.isMe).toShape(),
                    modifier = Modifier.widthIn(max = 300.dp).combinedClickable(
                        onClick = {},
                        onLongClick = { onLongPress() }
                    )
                ) {
                    Column {
                        Text(
                            text = bodyText,
                            style = MaterialTheme.typography.bodyLarge.merge(
                                TextStyle(color = if (isSelected) cs.onSelectedBubble else if (msg.isMe) cs.onPrimaryContainer else cs.onSurface)
                            ),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                        if (msg.hasGroupSendResults && msg.isMe && !isLockedAndHidden) {
                            GroupSendActions(msg.recipientSends, onRetry, onChooseSim)
                        }
                    }
                }
            }
        }

        val simLabelFinal = simLabel

        if (!msg.hasGroupSendResults && msg.status == "failed" && msg.isMe) {
            FailedSendActions(onRetry, onChooseSim, smsFailureLabel(msg), onSplit, onSmaller)
        } else {
            val statusText = if (msg.isMe) {
                val label = if (showStatus) MessageDetails.bubbleStatusLabel(msg, deliveryReports) else null
                label?.let { stringResource(it) }
                    ?: com.anindra.messages.data.MmsSupport.outgoingKind(msg.mediaType, msg.transport)
            } else ""
            val prefix = if (statusText.isNotEmpty()) " • $statusText" else ""
            Text(
                text = timeText + prefix + simLabelFinal,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    top = 2.dp,
                    start = if (!msg.isMe) 4.dp else 0.dp,
                    end = if (msg.isMe) 4.dp else 0.dp
                )
            )
        }
    }
}

/**
 * Full-screen view of one image attachment, opened by tapping the bubble.
 *
 * The bubble crops to a fixed thumbnail, so anything readable in the original
 * is unreadable there — this is the only place the full frame is shown. It is
 * deliberately minimal: no chrome beyond a close control, because the only
 * question it answers is "what is in this picture". Back and a tap on the
 * backdrop both dismiss.
 */
@Composable
internal fun ImagePreview(
    uri: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSave: (() -> Unit)? = null,
    onForward: (() -> Unit)? = null
) {
    BackHandler(onBack = onDismiss)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            // The backdrop is the tap-anywhere-to-close surface, so it has to be
            // reachable too — including under the status bar, which is where a
            // user's thumb naturally lands to dismiss.
            .windowInsetsPadding(WindowInsets.statusBars)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        coil3.compose.AsyncImage(
            model = uri,
            contentDescription = stringResource(R.string.access_photo),
            // Fit, not Crop: the point is to see the whole frame.
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(8.dp)
        )
        if (onSave != null || onForward != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (onSave != null) FilledTonalButton(onClick = onSave) { Text(stringResource(R.string.chat_save_image)) }
                if (onForward != null) FilledTonalButton(onClick = onForward) { Text(stringResource(R.string.chat_forward)) }
            }
        }
        // The backdrop clickable lives on the Box above, which is declared
        // before this button and therefore hit-tests first.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                // Clear of the status bar, or the button renders but sits in
                // the inset where touches never arrive — it looked present and
                // did nothing. `align(TopEnd)` alone put it at y=21..147 with
                // the status bar covering everything above y=137.
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(8.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.chat_close),
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
internal fun ImageBubble(uri: String, isMe: Boolean, modifier: Modifier = Modifier,
    description: String = stringResource(R.string.access_photo)) {
    coil3.compose.AsyncImage(
        model = uri,
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .widthIn(max = 260.dp)
            .heightIn(max = 300.dp)
            .clip(RoundedCornerShape(16.dp))
    )
}

/** Google-Messages-like input bar: pill field with emoji toggle + circular send. */
@Composable
internal fun AlphanumericNotice(address: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.chat_alphanumeric_notice, address),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InputBar(
    draft: String,
    placeholder: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onSchedule: () -> Unit = {},
    schedulingEnabled: Boolean = true,
    onEmojiToggle: () -> Unit,
    onAttach: () -> Unit,
    showEmojiButton: Boolean = false,
    hasAttachments: Boolean = false,
    attachmentLoading: Boolean = false,
    groupMms: Boolean = false,
    longTextMms: Boolean = false,
    sims: List<SimCard> = emptyList(),
    currentSimId: Int = -1,
    onCycleSim: () -> Unit = {},
    sendCountdown: Int = 0,
    needsReview: Boolean = false,
    onSendNow: () -> Unit = {},
    onCancelSend: () -> Unit = {}
) {
    val context = LocalContext.current
    val segments = remember(context, draft, currentSimId, hasAttachments, groupMms) {
        multipartCount(draft, hasAttachments || groupMms) { text ->
            SmsSender.manager(context, currentSimId).divideMessage(text).size
        }
    }
    val showMms = longTextMms && segments != null
    val shorter = remember(draft, currentSimId, segments, context) {
        segments?.let { parts ->
            shorterSms(draft, parts) { SmsSender.manager(context, currentSimId).divideMessage(it).size }
        }
    }
    var previewShorter by remember(draft, currentSimId, shorter) { mutableStateOf(false) }
    val isPending = sendCountdown > 0
    if (previewShorter && shorter != null && !isPending) {
        AlertDialog(
            onDismissRequest = { previewShorter = false },
            title = { Text(stringResource(R.string.sms_shorter_offer, shorter.parts)) },
            text = { Text(shorter.text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { previewShorter = false; onDraftChange(shorter.text) }) {
                    Text(stringResource(R.string.sms_use_wording))
                }
            },
            dismissButton = {
                TextButton(onClick = { previewShorter = false }) { Text(stringResource(R.string.chat_cancel)) }
            }
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.inputPill,
            modifier = Modifier.weight(1f)
        ) {
            TextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = { Text(placeholder) },
                supportingText = segments?.let { count ->
                    {
                        Column {
                            Text(stringResource(R.string.sms_segment_count, count))
                            if (shorter != null && !isPending) {
                                TextButton(onClick = { previewShorter = true }) {
                                    Text(stringResource(R.string.sms_shorter_offer, shorter.parts))
                                }
                            }
                        }
                    }
                },
                leadingIcon = {
                    IconButton(onClick = onAttach, enabled = !isPending && !attachmentLoading) {
                        Icon(
                            Icons.Rounded.AddCircleOutline, stringResource(R.string.icon_attach),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Default,
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                ),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (SimSwitcher.shouldShowSwitch(sims.size)) {
                            val simLabel = when {
                                sims.size >= 3 -> "D"
                                else -> "${SimSwitcher.selectedIndex(currentSimId, sims) + 1}"
                            }
                            Box(
                                modifier = Modifier.size(40.dp).clickable(enabled = !isPending) { onCycleSim() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_sim_vector),
                                    stringResource(R.string.chat_switch_sim),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                                Text(
                                    text = simLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }
                        }
                        if (showEmojiButton) {
                            IconButton(onClick = onEmojiToggle, enabled = !isPending, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    Icons.Rounded.EmojiEmotions, stringResource(R.string.icon_emoji),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.width(8.dp))
        val canSchedule = schedulingEnabled && !attachmentLoading && !isPending && (hasAttachments || draft.isNotBlank())
        if (canSchedule) {
            IconButton(onClick = onSchedule) {
                Icon(Icons.Rounded.Schedule, stringResource(R.string.chat_schedule))
            }
        }
        if (isPending) {
            IconButton(onClick = onSendNow) {
                Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.chat_send_now))
            }
        }
        val canSend = !attachmentLoading && (isPending || draft.isNotBlank() || hasAttachments)
        val actionLabel = stringResource(when {
            isPending -> R.string.chat_cancel
            needsReview -> R.string.review_message
            showMms -> R.string.send_as_mms
            else -> R.string.icon_send
        })
        val countdownLabel = if (isPending) stringResource(R.string.chat_sending_countdown, sendCountdown) else ""
        val actionSize = if (isPending || needsReview) Modifier.heightIn(min = 48.dp) else Modifier.size(48.dp)
        Box(
            actionSize
                .clip(CircleShape)
                .background(
                    if (canSend) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.38f),
                    CircleShape
                )
                .combinedClickable(
                    enabled = canSend,
                    role = Role.Button,
                    onClickLabel = actionLabel,
                    onClick = if (isPending) onCancelSend else onSend,
                    onLongClickLabel = if (canSchedule) stringResource(R.string.chat_schedule) else null,
                    onLongClick = if (canSchedule) onSchedule else null
                )
                .semantics {
                    contentDescription = actionLabel
                    if (isPending) stateDescription = countdownLabel
                },
            contentAlignment = Alignment.Center
        ) {
            if (isPending || needsReview) {
                Text(
                    if (isPending) stringResource(R.string.cancel_send_seconds, actionLabel, sendCountdown) else actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            } else if (showMms) {
                Text("MMS", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
            } else {
                Icon(
                    Icons.AutoMirrored.Rounded.Send, null,
                    tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = if (canSend) 1f else 0.38f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachSheet(
    onContact: () -> Unit,
    onGallery: () -> Unit,
    onVideo: () -> Unit,
    onCamera: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                stringResource(R.string.chat_share),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            Row(
                Modifier.fillMaxWidth().clickable { onContact() }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Person, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.mms_contact_card), style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                Modifier.fillMaxWidth().clickable { onGallery() }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.chat_media_gallery), style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                Modifier.fillMaxWidth().clickable { onVideo() }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.video_message), style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                Modifier.fillMaxWidth().clickable { onCamera() }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.chat_media_camera), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun SimPickerDialog(
    sims: List<SimCard>,
    currentSimId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableIntStateOf(currentSimId) }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_retry_sim)) },
        text = {
            Column {
                sims.forEach { sub ->
                    val carrier = sub.carrierName?.ifBlank { null }
                    val label =
                        if (carrier != null) String.format("%s · SIM %s", carrier, sub.slotIndex + 1) else String.format(context.getString(R.string.settings_sim_label), sub.slotIndex + 1)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { selected = sub.subscriptionId }
                    ) {
                        RadioButton(
                            selected = selected == sub.subscriptionId,
                            onClick = { selected = sub.subscriptionId }
                        )
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = sims.any { it.subscriptionId == selected }, onClick = { onSelect(selected) }) { Text(stringResource(R.string.chat_retry)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) }
        }
    )
}

@Composable
internal fun ForwardPicker(
    contacts: List<Contact>,
    conversations: List<Conversation>,
    onPick: (ForwardTarget) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val targets = remember(contacts, conversations, query) {
        ForwardTargets.build(contacts, conversations, query)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_forward_to)) },
        text = {
            Column {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.chat_search_contacts)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(targets, key = { it.conversationId ?: it.number }) { target ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(target) }
                                .padding(vertical = 8.dp)
                        ) {
                            PersonAvatar(target.number, size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    target.name ?: target.number,
                                    fontWeight = FontWeight.Medium
                                )
                                if (target.recipientCount > 1 || target.name != null) {
                                    Text(
                                        if (target.recipientCount > 1) stringResource(R.string.contact_people_count, target.recipientCount)
                                        else target.number,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) }
        }
    )
}
