package com.anindra.messages.ui

import com.anindra.messages.data.Message

internal object ChatTranscript {
    fun format(messages: List<Message>, sender: (Message) -> String, time: (Long) -> String,
               visibleBody: (Message) -> String): String =
        messages.sortedWith(compareBy(Message::timestamp, Message::id)).mapNotNull { message ->
            visibleBody(message).takeIf { it.isNotBlank() }?.let { body ->
                "[${time(message.timestamp)}] ${sender(message)}: $body"
            }
        }.joinToString("\n\n")
}
