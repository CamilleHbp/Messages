package com.anindra.messages.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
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
import com.anindra.messages.R
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport

internal fun deliveryIcon(meta: MessageDetails.Meta, isMe: Boolean) = when {
    !isMe -> null
    meta == MessageDetails.Meta.SENDING -> Icons.Rounded.Schedule to R.string.message_status_sending
    meta == MessageDetails.Meta.DELIVERED -> Icons.Rounded.DoneAll to R.string.status_delivered
    else -> null
}

@Composable
internal fun MessageTimestamp(
    message: Message,
    meta: MessageDetails.Meta,
    time: String,
    simLabel: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val icon = deliveryIcon(meta, message.isMe)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon.first, stringResource(icon.second), Modifier.size(16.dp), tint = color)
        }
        val suffix = if (message.isMe && icon == null) {
            " • " + MmsSupport.outgoingKind(message.mediaType, message.transport)
        } else ""
        Text(time + suffix + simLabel, style = style, color = color)
    }
}
