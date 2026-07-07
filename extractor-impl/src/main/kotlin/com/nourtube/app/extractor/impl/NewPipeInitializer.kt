package com.nourtube.app.extractor.impl

import org.schabi.newpipe.extractor.NewPipe
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ensures `NewPipe.init(...)` -- NewPipeExtractor's required one-time global setup, registering
 * the [org.schabi.newpipe.extractor.downloader.Downloader] implementation every extraction call
 * goes through -- happens exactly once per process.
 *
 * Hilt guarantees a `@Singleton`-scoped class is constructed at most once per process, so taking
 * this class as a constructor dependency gives exactly-once initialization for free, with no
 * manual `AtomicBoolean`/double-checked-locking needed. [NewPipeContentSource] and
 * [NewPipeStreamResolver] both depend on this class (without calling any method on it) purely to
 * force Hilt to construct it -- and thus run this `init` block -- before either is used.
 */
@Singleton
class NewPipeInitializer @Inject constructor() {
    init {
        NewPipe.init(OkHttpNewPipeDownloader())
    }
}
