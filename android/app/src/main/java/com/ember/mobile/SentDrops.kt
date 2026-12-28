package com.ember.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Ember knows about a drop after sending it. Each state is only as strong as its source,
 * and no state means "unopened": for a drop that can be opened many times, nobody can tell.
 */
enum class DropState {
    /** Not asked yet, or the relay could not be reached. */
    NotChecked,

    /** Still on the relay. */
    Waiting,

    /** Someone has started opening a one-time drop. */
    Opening,

    /**
     * An opening was reported, and the relay passed that on. Whoever claims the drop can report
     * it. It proves neither who that was nor that the content was decrypted.
     */
    Opened,

    /** Someone started opening it and never confirmed. The relay then deleted it. */
    OpeningLapsed,
    Expired,
    Revoked,

    /** The relay's operator removed it. */
    Removed,

    /** The relay no longer has it and gave no reason. */
    GoneUnexplained,
    ;

    val isOver: Boolean get() = this !in listOf(NotChecked, Waiting, Opening)
}

/**
 * [confirmed] is false only for an expiry that the phone worked out by itself. [openingStarted]
 * is true when a drop was cancelled, expired or removed after someone had begun to open it: they
 * may have part or all of it.
 */
data class DropReceipt(val state: DropState, val endedAt: Long? = null, val confirmed: Boolean = true, val openingStarted: Boolean = false)

/**
 * A drop sent from this device: enough to show it in a list, check on it, or cancel it.
 * It never holds the link key or the content.
 */
data class SentDrop(
    val host: String,
    val blobId: String,
    val deleteToken: String,
    val expiresAt: Long,
    val opensOnce: Boolean,
    val isFile: Boolean,
    val name: String = "",
    val size: Long = 0,
    /** The whole time limit, to show how much of it is left. */
    val limitSeconds: Long = 0,
    val receipt: DropReceipt = DropReceipt(DropState.NotChecked),
    /** How many files, or 0 for a message. */
    val files: Int = if (isFile) 1 else 0,
    /** When the relay last answered. Null until it has. */
    val checkedAt: Long? = null,
) {
    /** The receipt, adjusted for the one thing the phone can tell by itself: time ran out. */
    fun receiptAt(nowSeconds: Long): DropReceipt =
        if (!receipt.state.isOver && nowSeconds >= expiresAt) {
            DropReceipt(DropState.Expired, expiresAt, confirmed = false, openingStarted = receipt.state == DropState.Opening)
        } else {
            receipt
        }
}

/**
 * Drops sent from this device, kept until an hour after they expire. Names and small pictures
 * stay on this device. A picture goes as soon as its transfer has ended, the name with the entry.
 * Both also happen when the app is not opened again: see [SentDropsCleanup].
 */
internal class SentDrops(private val context: Context) {
    val previews = SentPreviews(context)
    private val preferences = context.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE)

    fun read(nowSeconds: Long): List<SentDrop> {
        val stored = preferences.getString(KEY, null) ?: return emptyList()
        val all = runCatching { decode(stored) }.getOrDefault(emptyList())
        val live = all.filter { it.expiresAt + KEEP_AFTER_EXPIRY_SECONDS > nowSeconds }
        if (live.size != all.size || all.isEmpty()) write(live, nowSeconds)
        else previews.keepOnly(withPicture(live, nowSeconds))
        return live
    }

    fun add(drop: SentDrop, nowSeconds: Long): List<SentDrop> =
        (listOf(drop) + read(nowSeconds).filterNot { it.blobId == drop.blobId }).also { write(it, nowSeconds) }

    fun remove(blobId: String, nowSeconds: Long): List<SentDrop> =
        read(nowSeconds).filterNot { it.blobId == blobId }.also { write(it, nowSeconds) }

    /** Stores new receipts. A final state is never replaced, because the relay forgets it later. */
    fun update(receipts: Map<String, DropReceipt>, nowSeconds: Long): List<SentDrop> =
        read(nowSeconds).map { drop ->
            val next = receipts[drop.blobId]
            if (next == null || drop.receipt.state.isOver || next.state == DropState.NotChecked) drop else drop.copy(receipt = next, checkedAt = nowSeconds)
        }.also { write(it, nowSeconds) }

    /** Removes what is too old and plans the next removal, for example after a restart of the phone. */
    fun plan() {
        val now = System.currentTimeMillis() / 1_000
        planNext(read(now), now)
    }

    private fun withPicture(drops: List<SentDrop>, nowSeconds: Long) =
        drops.filterNot { it.receiptAt(nowSeconds).state.isOver }.map { it.blobId }

    /** The next moment when a picture or an entry has to go. */
    private fun planNext(drops: List<SentDrop>, nowSeconds: Long) {
        val active = withPicture(drops, nowSeconds)
        SentDropsCleanup.schedule(
            context, drops.minOfOrNull { if (it.blobId in active) it.expiresAt else it.expiresAt + KEEP_AFTER_EXPIRY_SECONDS },
        )
    }

    private fun write(drops: List<SentDrop>, nowSeconds: Long) {
        preferences.edit().apply {
            if (drops.isEmpty()) remove(KEY) else putString(KEY, encode(drops))
        }.apply()
        previews.keepOnly(withPicture(drops, nowSeconds))
        planNext(drops, nowSeconds)
    }

    internal companion object {
        private const val KEY = "drops"
        private const val KEEP_AFTER_EXPIRY_SECONDS = 3_600L

        fun encode(drops: List<SentDrop>): String = JSONArray().apply {
            drops.forEach { drop ->
                put(
                    JSONObject()
                        .put("host", drop.host)
                        .put("id", drop.blobId)
                        .put("token", drop.deleteToken)
                        .put("expires", drop.expiresAt)
                        .put("once", drop.opensOnce)
                        .put("file", drop.isFile)
                        .put("name", drop.name)
                        .put("size", drop.size)
                        .put("limit", drop.limitSeconds)
                        .put("state", drop.receipt.state.name)
                        .put("ended", drop.receipt.endedAt ?: 0)
                        .put("started", drop.receipt.openingStarted)
                        .put("files", drop.files)
                        .put("checked", drop.checkedAt ?: 0),
                )
            }
        }.toString()

        fun decode(stored: String): List<SentDrop> {
            val array = JSONArray(stored)
            return List(array.length()) { index ->
                val item = array.getJSONObject(index)
                SentDrop(
                    host = item.getString("host"),
                    blobId = item.getString("id"),
                    deleteToken = item.getString("token"),
                    expiresAt = item.getLong("expires"),
                    opensOnce = item.getBoolean("once"),
                    isFile = item.getBoolean("file"),
                    name = item.optString("name"),
                    size = item.optLong("size"),
                    limitSeconds = item.optLong("limit"),
                    receipt = DropReceipt(
                        DropState.entries.firstOrNull { it.name == item.optString("state") } ?: DropState.NotChecked,
                        item.optLong("ended").takeIf { it > 0 },
                        openingStarted = item.optBoolean("started"),
                    ),
                    files = item.optInt("files", if (item.getBoolean("file")) 1 else 0),
                    checkedAt = item.optLong("checked").takeIf { it > 0 },
                )
            }
        }

        /** Run on a worker thread. Checking never opens or uses up a drop. */
        fun check(drop: SentDrop, relay: RelayClient = RelayClient.fromRelayHost(drop.host)): DropReceipt = try {
            relay.getReceipt(drop.blobId, drop.deleteToken)
        } catch (error: RelayHttpException) {
            when (error.status) {
                410 -> DropReceipt(DropState.GoneUnexplained)
                404 -> checkWithoutReceipt(drop, relay)
                else -> DropReceipt(DropState.NotChecked)
            }
        } catch (_: Exception) {
            DropReceipt(DropState.NotChecked)
        }

        /** For relays without receipts, and drops whose record is already gone. */
        private fun checkWithoutReceipt(drop: SentDrop, relay: RelayClient): DropReceipt = try {
            relay.getBlob(drop.blobId)
            DropReceipt(DropState.Waiting)
        } catch (error: RelayHttpException) {
            val gone = error.status == 404 || error.status == 410
            DropReceipt(if (gone) DropState.GoneUnexplained else DropState.NotChecked)
        } catch (_: Exception) {
            DropReceipt(DropState.NotChecked)
        }

        /** Run on a worker thread. When it was too late, the result says what happened instead. */
        fun takeBack(
            drop: SentDrop,
            nowSeconds: Long,
            relay: RelayClient = RelayClient.fromRelayHost(drop.host),
        ): DropReceipt = try {
            relay.deleteBlob(drop.blobId, drop.deleteToken)
            // The relay also knows whether someone had begun to open it.
            check(drop, relay).takeIf { it.state == DropState.Revoked }
                ?: DropReceipt(DropState.Revoked, nowSeconds, openingStarted = drop.receipt.state == DropState.Opening)
        } catch (error: RelayHttpException) {
            if (error.status != 404 && error.status != 410) throw error
            check(drop, relay)
        }
    }
}
