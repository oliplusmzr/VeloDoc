package com.oli88.officereader.ui.viewer.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.util.IoCleanupScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val SCROLL_SAVE_DEBOUNCE_MS = 500L

/**
 * Restores a document's last reading position once content is ready, persists updates
 * after scroll settles (debounced to minimize disk I/O), and flushes the final index on dispose.
 */
@Composable
fun RememberReadingPositionEffect(
    documentKey: String,
    listState: LazyListState,
    itemCount: Int,
    isContentReady: Boolean,
    preferencesRepository: UserPreferencesRepository
) {
    var hasRestored by remember(documentKey) { mutableStateOf(false) }
    var lastSavedIndex by remember(documentKey) { mutableIntStateOf(-1) }

    LaunchedEffect(documentKey, isContentReady, itemCount) {
        if (isContentReady && !hasRestored && itemCount > 0) {
            val savedIndex = preferencesRepository.getReadingPosition(documentKey)
            val targetIndex = savedIndex.coerceIn(0, itemCount - 1)
            lastSavedIndex = targetIndex
            if (targetIndex > 0) {
                listState.scrollToItem(targetIndex)
            }
            hasRestored = true
        }
    }

    LaunchedEffect(documentKey, hasRestored) {
        if (!hasRestored) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collectLatest { (isScrolling, currentIndex) ->
                if (!isScrolling && currentIndex != lastSavedIndex) {
                    delay(SCROLL_SAVE_DEBOUNCE_MS)
                    preferencesRepository.saveReadingPosition(documentKey, currentIndex)
                    lastSavedIndex = currentIndex
                }
            }
    }

    DisposableEffect(documentKey) {
        onDispose {
            if (hasRestored) {
                val finalIndex = listState.firstVisibleItemIndex
                if (finalIndex != lastSavedIndex) {
                    IoCleanupScope.scope.launch {
                        preferencesRepository.saveReadingPosition(documentKey, finalIndex)
                    }
                }
            }
        }
    }
}
