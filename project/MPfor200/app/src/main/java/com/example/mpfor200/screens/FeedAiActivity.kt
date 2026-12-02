package com.example.mpfor200.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.mpfor200.screens.ai.AiEditScreen
import com.example.mpfor200.ui.theme.NegativeSpaceTheme

/** AI Tab 的宿主：内容在 [AiEditScreen]（Material 3 / Gemini 风格的"一句话修图"页） */
class FeedAiActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IMAGE_URI = "image_uri"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                AiEditScreen(
                initialUri = intent.getStringExtra(EXTRA_IMAGE_URI)
                    ?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() },
                onBack = { finish() }
            )
            }
        }
    }
}