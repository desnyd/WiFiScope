package com.wifiscope.app.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs blocking IO and calls [release] (close a socket, destroy a process) as soon as the coroutine
 * is cancelled, so the blocked call returns. [release] is also called after normal completion.
 */
internal suspend fun <T> cancellableBlocking(release: () -> Unit, block: () -> T): T = coroutineScope {
    val watcher = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            runCatching { release() }
        }
    }
    try {
        withContext(Dispatchers.IO) { block() }
    } finally {
        watcher.cancel()
    }
}
