package com.pokerlivemaster

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.pokerlivemaster.engine.PokerGameEngine
import com.pokerlivemaster.server.LocalServerManager
import com.pokerlivemaster.ui.PokerLiveMasterApp
import com.pokerlivemaster.ui.PokerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val engine = remember { PokerGameEngine() }
            val serverManager = remember { LocalServerManager(engine) }

            DisposableEffect(Unit) {
                onDispose { serverManager.stop() }
            }

            PokerTheme {
                PokerLiveMasterApp(
                    engine = engine,
                    serverManager = serverManager
                )
            }
        }
    }
}
