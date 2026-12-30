package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.ui.BioSenseApp
import com.example.ui.BioSenseViewModel
import com.example.ui.theme.BioSenseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI, ViewModels, or AI calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            BioSenseTheme {
                val vm: BioSenseViewModel = viewModel()
                BioSenseApp(viewModel = vm)
            }
        }
    }
}
