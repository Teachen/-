package com.twentyminutes.supervisor

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.twentyminutes.supervisor.ui.SupervisorRoot
import com.twentyminutes.supervisor.ui.ClearMomentTheme

class MainActivity : ComponentActivity() {
    private var openLatestReminder by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openLatestReminder = intent.getBooleanExtra(EXTRA_OPEN_LATEST_REMINDER, false)
        setContent {
            ClearMomentTheme {
                SupervisorRoot(
                    openLatestReminder = openLatestReminder,
                    onReminderOpenHandled = { openLatestReminder = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_LATEST_REMINDER, false)) {
            openLatestReminder = true
        }
    }

    companion object {
        const val EXTRA_OPEN_LATEST_REMINDER = "open_latest_reminder"
    }
}
