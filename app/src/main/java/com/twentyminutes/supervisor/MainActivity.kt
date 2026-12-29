package com.twentyminutes.supervisor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.twentyminutes.supervisor.ui.SupervisorRoot
import com.twentyminutes.supervisor.ui.ClearMomentTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ClearMomentTheme {
                SupervisorRoot()
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_LATEST_REMINDER = "open_latest_reminder"
    }
}
