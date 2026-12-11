package com.hexeditor

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import com.hexeditor.ui.HexEditorScreen
import com.hexeditor.ui.HexEditorViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val vm = ViewModelProvider(this)[HexEditorViewModel::class.java]

        intent?.let { consumeViewIntent(it, vm) }

        // Theme is applied from inside HexEditorScreen so the ViewModel's
        // chosen ThemeMode can drive it reactively.
        setContent {
            Surface(Modifier.fillMaxSize()) {
                HexEditorScreen(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val vm = ViewModelProvider(this)[HexEditorViewModel::class.java]
        consumeViewIntent(intent, vm)
    }

    private fun consumeViewIntent(intent: Intent, vm: HexEditorViewModel) {
        if (intent.action == Intent.ACTION_VIEW) {
            val data: Uri? = intent.data
            if (data != null) vm.open(data)
        }
    }
}
