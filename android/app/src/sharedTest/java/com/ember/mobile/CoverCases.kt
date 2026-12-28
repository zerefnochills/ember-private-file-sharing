package com.ember.mobile

import org.json.JSONArray
import java.io.File

/** Takes the pictures of tools/cover-check through the same steps as the app. */
object CoverCases {
    fun export(from: File, to: File, cache: File) {
        val cases = JSONArray(File(from, "cases.json").readText())
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val box = case.getJSONArray("cover")
            val cover = Cover(box.getDouble(0).toFloat(), box.getDouble(1).toFloat(), box.getDouble(2).toFloat(), box.getDouble(3).toFloat())
            for (side in listOf("a", "b")) {
                val name = "${case.getString("name")}-$side"
                val original = File(from, "$name.${case.getString("file")}")
                val mime = if (original.extension == "png") "image/png" else "image/jpeg"
                fun staged(bytes: java.io.InputStream, size: Long, kind: String) = bytes.use { FileDropTransfer.prepareForSend(it, original.name, kind, size, cache) }
                staged(original.inputStream(), original.length(), mime).use { first ->
                    val made = ImagePreparer.toJpeg(ImagePreparer.render(checkNotNull(ImagePreparer.open(first.file)), listOf(cover), null))
                    staged(made.inputStream(), made.size.toLong(), "image/jpeg").use { it.file.copyTo(File(to, "$name.jpg"), overwrite = true) }
                }
            }
        }
    }
}
