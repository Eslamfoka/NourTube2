package com.nourtube.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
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

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
