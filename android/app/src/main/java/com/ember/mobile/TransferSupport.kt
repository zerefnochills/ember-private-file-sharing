package com.ember.mobile

import java.io.InputStream
import java.io.OutputStream

internal fun copyAndWipe(source: InputStream, sink: OutputStream) {
    val buffer = ByteArray(64 * 1024)
    try {
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            sink.write(buffer, 0, count)
        }
    } finally {
        buffer.fill(0)
    }
}

fun shareEmberLink(context: android.content.Context, link: String) {
    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, link)
    }
    context.startActivity(android.content.Intent.createChooser(sendIntent, context.getString(R.string.chooser_share_link)))
}

internal fun transferErrorMessage(resources: android.content.res.Resources, error: Throwable): String = when (error) {
    is RelayHttpException -> when (error.status) {
        404, 410 -> resources.getString(R.string.error_missing_drop)
        409 -> resources.getString(R.string.error_already_claimed)
        429 -> {
            val minutes = ((error.retryAfterSeconds ?: 0) + 59) / 60
            if (minutes <= 1) resources.getString(R.string.error_rate_limited)
            else resources.getQuantityString(R.plurals.error_rate_limited_minutes, minutes.toInt(), minutes.toInt())
        }
        else -> resources.getString(R.string.error_http, error.status)
    }
    is RelayProtocolException -> resources.getString(R.string.error_integrity)
    is TransferTooLarge -> resources.getString(R.string.error_too_large)
    is NoRoom -> resources.getString(R.string.error_no_room)
    is UnknownFileSize -> resources.getString(R.string.error_unknown_size)
    is IllegalArgumentException -> resources.getString(R.string.error_check_inputs)
    else -> resources.getString(R.string.error_generic)
}

/** How far a transfer is, from 0 to 1, or null for steps without a measure. */
internal fun progressFraction(stage: String): Float? =
    Regex("part (\\d+) of (\\d+)").find(stage)?.let { (it.groupValues[1].toFloat() - 1) / it.groupValues[2].toFloat() }

internal fun progressMessage(resources: android.content.res.Resources, stage: String): String {
    val indexed = Regex("(Uploading final|Uploading|Downloading|Encrypting and uploading|Downloading and verifying) part (\\d+) of (\\d+)…").matchEntire(stage)
    if (indexed != null) {
        val percent = (progressFraction(stage)!! * 100).toInt()
        return resources.getString(if (indexed.groupValues[1].startsWith("Download")) R.string.progress_downloading else R.string.progress_uploading, percent)
    }
    val resource = when (stage) {
        "Requesting proof-of-work challenge…" -> R.string.progress_request_pow
        "Solving proof of work…" -> R.string.progress_solve_pow
        "Creating encrypted drop…" -> R.string.progress_create_text_drop
        "Creating encrypted file drop…" -> R.string.progress_create_file_drop
        "Finalizing upload…" -> R.string.progress_finalize_upload
        "Finalizing encrypted upload…" -> R.string.progress_finalize_file_upload
        "Building secure share link…" -> R.string.progress_build_link
        "Resuming claimed download…" -> R.string.progress_resume_text
        "Resuming claimed file download…" -> R.string.progress_resume_file
        "Claiming one-view drop…" -> R.string.progress_claim_text
        "Claiming one-view file…" -> R.string.progress_claim_file
        "Starting download…" -> R.string.progress_start_download
        "Starting file download…" -> R.string.progress_start_file_download
        "Authenticating encrypted text…" -> R.string.progress_authenticate_text
        "Authenticating final file chunk…" -> R.string.progress_authenticate_file
        "Finishing verified download…" -> R.string.progress_finish_download
        else -> R.string.busy_working
    }
    return resources.getString(resource)
}

internal fun metadataSummaryMessage(
    resources: android.content.res.Resources,
    summary: MetadataStripSummary,
): String = when (summary.status) {
    "stripped" -> resources.getString(
        R.string.metadata_removed,
        summary.format,
        summary.fieldsRemoved.joinToString(),
    )
    "clean" -> resources.getString(R.string.metadata_clean, summary.format)
    "skipped" -> resources.getString(R.string.metadata_skipped)
    else -> resources.getString(R.string.metadata_not_stripped, summary.format)
}

internal data class PickedFile(val name: String, val mime: String, val size: Long)

/** Neither the file nor the app that offers it says how large it is, or it is empty. */
internal class UnknownFileSize : IllegalArgumentException()

internal fun queryPickedFile(context: android.content.Context, uri: android.net.Uri): PickedFile {
    var name: String? = null
    var size: Long? = null
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameColumn = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (nameColumn >= 0) name = cursor.getString(nameColumn)
            if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
        }
    }
    val safeName = name.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        .filterNot(Char::isISOControl).takeIf(String::isNotBlank) ?: "ember-file.bin"
    // The open file knows its size best. The listing can be behind, for example for a photo
    // that was taken a moment ago, and some apps leave it out.
    val measured = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull()
    val fileSize = listOf(measured, size).firstOrNull { it != null && it > 0 } ?: throw UnknownFileSize()
    return PickedFile(safeName, context.contentResolver.getType(uri) ?: "application/octet-stream", fileSize)
}

internal fun fileNameOf(context: android.content.Context, uri: android.net.Uri): String? =
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }

internal fun String.safeSuggestedFileName(): String = substringAfterLast('/').substringAfterLast('\\')
    .filterNot(Char::isISOControl).takeIf(String::isNotBlank)?.take(180) ?: "ember-file.bin"
