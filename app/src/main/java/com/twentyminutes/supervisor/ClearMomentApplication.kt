package com.twentyminutes.supervisor

import android.app.Application
import com.twentyminutes.supervisor.notifications.ReminderNotifier

class ClearMomentApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        ReminderNotifier.createChannels(this)
    }
}

val android.content.Context.appGraph: AppGraph
    get() = (applicationContext as ClearMomentApplication).graph
