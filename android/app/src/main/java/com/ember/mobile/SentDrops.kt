package com.ember.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Enough to check on a drop or take it back. It never holds the link key, the content or a file name. */
data class SentDrop(
    val host: String,
    val blobId: String,
    val deleteToken: String,
    val expiresAt: Long,
    val opensOnce: Boolean,
    val isFile: Boolean,
)

enum class SentDropState { Unknown, Waiting, Gone }

/** Drops sent from this device, kept until they expire (12 hours at most). */
internal class SentDrops(context: Context) {
    private val preferences = context.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE)

    fun read(nowSeconds: Long): List<SentDrop> {
        val stored = preferences.getString(KEY, null) ?: return emptyList()
        val all = runCatching { decode(stored) }.getOrDefault(emptyList())
        val live = all.filter { it.expiresAt > nowSeconds }
        if (live.size != all.size || all.isEmpty()) write(live)
        return live
    }

    fun add(drop: SentDrop, nowSeconds: Long): List<SentDrop> =
        (listOf(drop) + read(nowSeconds).filterNot { it.blobId == drop.blobId }).also(::write)

    fun remove(blobId: String, nowSeconds: Long): List<SentDrop> =
        read(nowSeconds).filterNot { it.blobId == blobId }.also(::write)

    private fun write(drops: List<SentDrop>) {
        preferences.edit().apply {
            if (drops.isEmpty()) remove(KEY) else putString(KEY, encode(drops))
        }.apply()
    }

    internal companion object {
        private const val KEY = "drops"

        fun encode(drops: List<SentDrop>): String = JSONArray().apply {
            drops.forEach { drop ->
                put(
                    JSONObject()
                        .put("host", drop.host)
                        .put("id", drop.blobId)
                        .put("token", drop.deleteToken)
                        .put("expires", drop.expiresAt)
                        .put("once", drop.opensOnce)
                        .put("file", drop.isFile),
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
                )
            }
        }

        /** Run on a worker thread. A plain status request never opens or uses up a drop. */
        fun check(drop: SentDrop, relay: RelayClient = RelayClient.fromRelayHost(drop.host)): SentDropState = try {
            relay.getBlob(drop.blobId)
            SentDropState.Waiting
        } catch (error: RelayHttpException) {
            if (error.status == 404 || error.status == 410) SentDropState.Gone else SentDropState.Unknown
        } catch (_: Exception) {
            SentDropState.Unknown
        }

        /** Run on a worker thread. Returns false when the drop was already gone. */
        fun takeBack(drop: SentDrop, relay: RelayClient = RelayClient.fromRelayHost(drop.host)): Boolean = try {
            relay.deleteBlob(drop.blobId, drop.deleteToken)
            true
        } catch (error: RelayHttpException) {
            if (error.status != 404 && error.status != 410) throw error
            false
        }
    }
}
