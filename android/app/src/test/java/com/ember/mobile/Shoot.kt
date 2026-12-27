package com.ember.mobile

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import java.io.File

/** Saves what is on screen when EMBER_SCREENSHOT_DIR is set, so a person can look at it. */
fun shoot(compose: ComposeTestRule, name: String, settle: Boolean = true) {
    if (settle) compose.waitForIdle()
    val dir = System.getenv("EMBER_SCREENSHOT_DIR") ?: return
    val image = compose.onRoot().captureToImage().asAndroidBitmap()
    File(dir).mkdirs()
    File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
