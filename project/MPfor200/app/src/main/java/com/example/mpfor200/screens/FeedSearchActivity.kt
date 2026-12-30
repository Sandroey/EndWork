package com.example.mpfor200.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.effects.AuthCelebrationHost

class FeedSearchActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                AuthCelebrationHost(ownerActivity = this@FeedSearchActivity) {
                    FeedSearchScreen(
                        initialQuery = intent.getStringExtra("query").orEmpty().trim().take(100),
                        onBack = { finish() }
                    )
                }
            }
        }
    }
}
