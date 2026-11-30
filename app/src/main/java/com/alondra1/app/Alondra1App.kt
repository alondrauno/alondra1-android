package com.alondra1.app

import android.app.Application
import com.alondra1.app.data.notifications.Notifications
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

open class Alondra1App : Application() {
    /** Replaceable before first use (Robolectric tests install an in-memory container). */
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        if (!::container.isInitialized) container = AppContainer.create(this)
        Notifications.createChannels(this)
        container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.Launched(first = false)) // only with usage statistics on
        // Crashes (analytics spec §4 app quality): the last run's is counted now; this run's leaves a marker, then the
        // system's own handler runs as before.
        container.telemetry.recordPreviousCrash()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            container.telemetry.crashing()
            system?.uncaughtException(thread, error)
        }
        // Resume background sync after an app update or reboot, only if the user turned it on.
        container.cloud?.let { if (it.session.state.value.syncEnabled) it.onSyncConfigured(true) }
        // Attachments follow the space's plan, with or without Cloud Sync: asked again when the account or space changes.
        container.cloud?.let { cloud ->
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                cloud.session.state.map { it.signedIn to it.tenantId }.distinctUntilChanged().collect {
                    runCatching { cloud.engine.refreshAttachmentAccess() }
                }
            }
        }
        // Notes in Trash longer than 30 days are deleted for good (Notes spec §7).
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { container.notes.purgeTrash() }
            // Task files no task lists any more (removed attachments after their Undo window).
            runCatching { container.taskFiles.removeUnreferenced() }
        }
    }
}
