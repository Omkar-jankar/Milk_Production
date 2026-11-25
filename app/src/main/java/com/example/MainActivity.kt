package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.omkar.dairy.OmkarDairyApplication
import com.omkar.dairy.presentation.navigation.OmkarDairyAppRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as OmkarDairyApplication).container
        setContent {
            OmkarDairyAppRoot(container = appContainer)
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        val appContainer = (application as? OmkarDairyApplication)?.container ?: return
        lifecycleScope.launch {
            appContainer.ownerRepository.recordUserActivity()
        }
    }
}
