package com.oli88.officereader.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Shared process-wide IO scope strictly for short, deterministic resource cleanup
 * (closing PdfRenderer, ZipFile, BufferedReader, and flushing final reading positions)
 * after a composable leaves composition.
 */
object IoCleanupScope {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
