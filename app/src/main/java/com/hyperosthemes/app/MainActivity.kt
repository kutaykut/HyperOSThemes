package com.hyperosthemes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.hyperosthemes.app.ui.HyperOSThemesApp
import com.hyperosthemes.app.ui.ThemeStoreViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: ThemeStoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HyperOSThemesApp(viewModel = viewModel)
        }
    }
}
