package com.ember.mobile

/**
 * What this build offers. A feature that is not finished or reviewed stays off here, and its
 * screens can only be seen in the demo, which exists in debug builds alone.
 */
object Features {
    /** Receive requests need a new encryption design and an outside review. */
    const val ASK_FOR_FILES = false

    /** Several files in one transfer need version 2 of the drop format. */
    const val MULTIPLE_FILES = false

    /** Works on the device today. Off in release builds until it is tested on real phones. */
    val COVER_AND_STAMP = BuildConfig.DEBUG

    /** Complete, and hidden for launch until the legal questions are answered. */
    const val CHAT = false
}
