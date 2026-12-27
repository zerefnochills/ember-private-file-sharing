package com.ember.mobile.demo

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.EmberTheme

/**
 * The whole interface with sample data. It has no relay client, no encryption and no file
 * access, and it is compiled into debug builds only.
 */
class DemoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { EmberTheme { DemoStrip { DemoApp(onLeave = ::finish) } } }
    }
}
