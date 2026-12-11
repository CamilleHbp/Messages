package com.anindra.messages.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport

internal fun deliveryIcon(status: MessageDetails.Status?) = when (status) {
    MessageDetails.Status.SENDING -> Icons.Rounded.Schedule
    MessageDetails.Status.AWAITING_REPORT -> Icons.Rounded.Check
    MessageDetails.Status.DELIVERED -> Icons.Rounded.DoneAll
    else -> null
}

@Composable
internal fun MessageTimestamp(
    message: Message,
    status: MessageDetails.Status?,
    time: String,
    simLabel: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = deliveryIcon(status)
        if (icon != null && status != null) {
            Icon(icon, stringResource(MessageDetails.label(status)), Modifier.size(16.dp), tint = color)
        }
        val suffix = when {
            !message.isMe || icon != null -> ""
            status != null -> " • " + stringResource(MessageDetails.label(status))
            else -> " • " + MmsSupport.outgoingKind(message.mediaType, message.transport)
        }
        Text(time + suffix + simLabel, style = style, color = color)
    }
}
