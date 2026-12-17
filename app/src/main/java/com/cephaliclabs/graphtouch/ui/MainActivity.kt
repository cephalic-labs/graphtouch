package com.cephaliclabs.graphtouch.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.cephaliclabs.graphtouch.ui.theme.GraphTouchTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GraphTouchTheme {
                GraphTouchApp()
            }
        }
    }
}
