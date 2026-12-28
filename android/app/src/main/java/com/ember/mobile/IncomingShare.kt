package com.ember.mobile

import android.net.Uri

/** What another app, a tapped link or the share sheet handed to Ember. */
sealed interface IncomingShare {
    data class Link(val link: String) : IncomingShare
    data class Message(val text: String) : IncomingShare
    data class SharedFiles(val uris: List<Uri>) : IncomingShare

    companion object {
        private val emberLink = Regex("""https://[^\s/#]+/d/[A-Za-z0-9_-]+#[A-Za-z0-9_-]+""")

        /** Finds an Ember link inside surrounding text, such as a forwarded chat message. */
        fun findLink(text: String): String? = emberLink.find(text)?.value

        fun fromText(text: String): IncomingShare = findLink(text)?.let(::Link) ?: Message(text)
    }
}
