package com.hy.hyrj

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.hy.hyrj.ui.ChatShell
import com.hy.hyrj.ui.theme.RjTheme

class MainActivity : ComponentActivity() {
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val openPeer = intent?.getStringExtra("open_peer")
        setContent {
            RjTheme { ChatShell(initialPeer = openPeer) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val peer = intent.getStringExtra("open_peer") ?: return
        setIntent(intent)
        // 复用同一 Activity：把外部进会话请求交给 Compose 状态
        pendingPeer = peer
    }

    companion object {
        @Volatile var pendingPeer: String? = null
    }
}
