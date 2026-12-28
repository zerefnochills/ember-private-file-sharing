package com.ember.mobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import com.ember.mobile.ui.EmberTheme

class MainActivity : AppCompatActivity() {
    private val incoming = mutableStateOf<IncomingShare?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        enableEdgeToEdge()
        // A rotated activity gets its old intent back; that share was already handled.
        incoming.value = if (savedInstanceState == null) takeIncoming(intent) else null
        setContent {
            EmberTheme {
                EmberApp(incoming.value, onIncomingHandled = { incoming.value = null }) { link -> shareEmberLink(this, link) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptIncomingIntent(intent)
    }

    internal fun acceptIncomingIntent(intent: Intent) {
        setIntent(intent)
        incoming.value = takeIncoming(intent)
    }

    private fun takeIncoming(source: Intent?): IncomingShare? {
        if (source?.action !in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE) || source == null) return null
        val received = readShare(source)
        source.data = null
        source.removeExtra(Intent.EXTRA_TEXT)
        source.removeExtra(Intent.EXTRA_STREAM)
        source.clipData = null
        setIntent(Intent())
        return received
    }

    private fun readShare(source: Intent): IncomingShare? {
        if (source.action == Intent.ACTION_VIEW) return source.dataString?.let(IncomingShare::Link)
        val files = if (source.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(source, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(source, Intent.EXTRA_STREAM, Uri::class.java))
        }
        if (files.isNotEmpty()) {
            // Only files that another app grants access to, never a path into Ember's own storage.
            return files.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true }
                .takeIf { it.isNotEmpty() }?.let(IncomingShare::SharedFiles)
        }
        return source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let(IncomingShare::fromText)
    }
}
