package com.ember.mobile

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Small pictures for the Activity list. They are in Ember's private storage, are never backed
 * up or sent, and are removed as soon as the transfer they belong to has ended.
 */
internal class SentPreviews(context: Context) {
    private val folder = File(context.noBackupFilesDir, "sent-previews")

    fun add(blobId: String, picture: Bitmap) {
        val scale = minOf(1f, SIDE / maxOf(picture.width, picture.height).toFloat())
        val small = Bitmap.createScaledBitmap(
            picture, (picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1), true,
        )
        runCatching {
            folder.mkdirs()
            fileFor(blobId)?.outputStream()?.use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
    }

    fun find(blobId: String): Bitmap? = fileFor(blobId)?.takeIf(File::exists)?.let { BitmapFactory.decodeFile(it.path) }

    fun keepOnly(blobIds: Collection<String>) {
        val wanted = blobIds.map { "$it.jpg" }.toSet()
        folder.listFiles().orEmpty().filterNot { it.name in wanted }.forEach(FileDropTransfer::wipeAndDelete)
    }

    /** The relay chooses the id, so it is only used when it has the expected form. */
    private fun fileFor(blobId: String): File? =
        if (Regex("[A-Za-z0-9_-]{1,64}").matches(blobId)) File(folder, "$blobId.jpg") else null

    private companion object {
        const val SIDE = 320f
    }
}

/** Removes names and pictures of finished transfers when their time is over, with the app closed. */
class SentDropsCleanup : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // Reading drops everything that is too old, and plans the next round.
        SentDrops(this).plan()
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB = 1

        /** Android may be up to 15 minutes late. Opening Ember also cleans up. */
        internal fun schedule(context: Context, atSeconds: Long?) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (atSeconds == null) return scheduler.cancel(JOB)
            val wait = (atSeconds * 1_000 - System.currentTimeMillis()).coerceAtLeast(0) + 1_000
            scheduler.schedule(
                JobInfo.Builder(JOB, ComponentName(context, SentDropsCleanup::class.java))
                    .setMinimumLatency(wait).setOverrideDeadline(wait + 15 * 60_000).build(),
            )
        }
    }
}
