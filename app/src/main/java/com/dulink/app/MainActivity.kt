package com.dulink.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.data.ThemeMode
import com.dulink.designsystem.DuLinkTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
            (application as DuLinkApplication).systemLogger.interaction("屏幕触摸", "触摸抬起", mapOf("x" to event.x.toInt().toString(), "y" to event.y.toInt().toString()))
        }
        return super.dispatchTouchEvent(event)
    }
    override fun onStart() {
        super.onStart()
        val app = application as DuLinkApplication
        app.systemLogger.user("应用", "进入前台", mapOf("activity" to javaClass.simpleName))
    }

    override fun onStop() {
        val app = application as DuLinkApplication
        app.systemLogger.user("应用", "进入后台", mapOf("activity" to javaClass.simpleName))
        app.applicationScope.launch { app.systemLogger.flush() }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        val container = application as DuLinkApplication
        setContent {
            val mode by container.preferences.theme.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
            val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
            SideEffect {
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            DuLinkTheme(darkTheme = dark) { DuLinkApp(container.connectionRepository) }
        }
    }
}
