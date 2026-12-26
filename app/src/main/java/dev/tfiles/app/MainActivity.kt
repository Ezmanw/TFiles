package dev.tfiles.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.tfiles.app.data.Kind
import dev.tfiles.app.data.Settings
import dev.tfiles.app.ui.Root
import dev.tfiles.app.ui.TFilesTheme

class MainActivity : ComponentActivity() {
    private val model: BrowserViewModel by viewModels {
        viewModelFactory { initializer { BrowserViewModel(application as App) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            TFilesTheme(settings) { Root(model, settings) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        model.onResume()
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            "android.intent.action.VIEW_DOWNLOADS" -> model.jumpTo(Settings.defaultStartFolder)
            "dev.tfiles.app.VIEW_APKS" -> model.jumpTo(Settings.defaultStartFolder, Kind.Apk)
        }
    }
}
