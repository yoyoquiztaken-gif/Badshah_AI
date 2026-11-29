package com.badshah.ai

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.badshah.ai.core.Assistant
import com.badshah.ai.ui.BadshahApp
import com.badshah.ai.ui.BadshahTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        Assistant.init(this)
        route(intent)
        setContent { BadshahTheme { BadshahApp() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    override fun onResume() {
        super.onResume()
        Assistant.tick++
    }

    private fun route(i: Intent?) {
        i?.getStringExtra("screen")?.let { Assistant.screen = it }
    }
}
