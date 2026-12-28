package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.ArminVpnApp
import com.example.ui.MainViewModel
import com.example.ui.theme.ArminVpnTheme
import com.example.ui.util.ProvideAppLocale

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val container = (application as ArminVpnApplication).container
        MainViewModel.Factory(
            serverRepository = container.serverRepository,
            settingsDataStore = container.settingsDataStore,
            engineRegistry = container.engineRegistry
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            ProvideAppLocale(language = uiState.settings.language) {
                ArminVpnTheme(themeMode = uiState.settings.themeMode) {
                    ArminVpnApp(
                        uiState = uiState,
                        viewModel = viewModel
                    )
                }
            }
        }
    }
}
