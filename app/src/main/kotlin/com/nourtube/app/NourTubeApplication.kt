package com.nourtube.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import de.blinkt.openvpn.core.OpenVPNService
import javax.inject.Inject

/**
 * [Configuration.Provider] wires WorkManager to build its [androidx.work.ListenableWorker]s
 * (e.g. `DownloadWorker` in `:feature-downloads`) through Hilt's [HiltWorkerFactory], so
 * `@HiltWorker`-annotated Workers can receive constructor-injected dependencies the same way
 * `@HiltViewModel`s do.
 *
 * WorkManager's default `androidx.startup` auto-initializer must be removed from the manifest
 * (see `AndroidManifest.xml`) for this to take effect: the default initializer runs as part of
 * app-startup `ContentProvider.onCreate()`, which executes before this `Application`'s Hilt field
 * injection has happened, so it would otherwise call `WorkManager.initialize()` with a default
 * `Configuration` (no custom worker factory) before `workManagerConfiguration` below is ever
 * consulted. With the default initializer removed, WorkManager instead lazily initializes itself
 * from this `Configuration.Provider` the first time `WorkManager.getInstance(context)` is called
 * (i.e. well after `onCreate()`, when a download is actually enqueued).
 */
@HiltAndroidApp
class NourTubeApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var playQueuePersistence: PlayQueuePersistence

    @Inject lateinit var appSettingsStore: AppSettingsStore

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // First thing, before anything can crash: the app is sideloaded with no adb and no crash
        // service, so without this a crash leaves nothing behind but "the app closed".
        CrashReporter.install(this)
        initOpenVpn()
        // Round 15: bring back the play queue saved by the previous run, then keep mirroring it.
        playQueuePersistence.start()
        // Round 25: register the new-videos notification channel and (re)apply the periodic check
        // from the persisted toggle. PERF (0.19.2): done OFF the main thread — applyNewVideosSchedule
        // calls WorkManager.getInstance(), which eagerly initializes WorkManager (opens its Room DB
        // on disk). Doing that in onCreate on the main thread added measurable cold-start jank (the
        // manifest deliberately removed WorkManager's default startup initializer so it stays lazy;
        // this brought the cost back). The schedule is idempotent (ExistingPeriodicWorkPolicy.KEEP),
        // so applying it a beat later on a background thread is equivalent and keeps startup snappy.
        val notificationsEnabled = appSettingsStore.newVideoNotifications.value
        Thread {
            com.nourtube.app.notify.createNewVideosNotificationChannel(this)
            com.nourtube.app.notify.applyNewVideosSchedule(this, notificationsEnabled)
        }.start()
    }

    /**
     * ics-openvpn's own Application class isn't used (NourTube has its own), so replicate the pieces
     * of its startup that `OpenVPNService` needs at runtime (B6): the three notification channels it
     * posts its foreground/status notifications on -- without them, `startForeground` crashes on
     * Android O+. Connection status is read in-process via `VpnStatus`'s static listeners (see
     * `IcsOpenVpnEngine`), so the library's cross-process status listener isn't needed here. Wrapped
     * so a change in the library can never break app startup.
     */
    private fun initOpenVpn() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager = getSystemService(NotificationManager::class.java)
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_BG_ID, "VPN (background)", NotificationManager.IMPORTANCE_MIN),
                )
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_NEWSTATUS_ID, "VPN status", NotificationManager.IMPORTANCE_LOW),
                )
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_USERREQ_ID, "VPN action needed", NotificationManager.IMPORTANCE_HIGH),
                )
            }
        }
    }
}
