package com.oli88.officereader.ui.viewer

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oli88.officereader.R
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightForeground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightForeground
import com.oli88.officereader.ui.viewer.components.RememberReadingPositionEffect
import com.oli88.officereader.ui.viewer.components.SearchMatch
import com.oli88.officereader.ui.viewer.components.ViewerSearchBar
import com.oli88.officereader.ui.viewer.components.buildHighlightedText
import com.oli88.officereader.util.AppLogger
import com.oli88.officereader.util.DocumentMimeTypes
import com.oli88.officereader.util.IoCleanupScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter

private const val INITIAL_CHUNK_LINES = 400
private const val NEXT_CHUNK_LINES = 400
private const val PREFETCH_THRESHOLD_LINES = 80
private const val STREAM_BUFFER_BYTES = 16 * 1024
private const val MAX_EDITABLE_BYTES = 2L * 1024L * 1024L
private const val MAX_EDITABLE_CHARS = 2_000_000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(
    document: DocumentFile,
    preferencesRepository: UserPreferencesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val lines = remember(document.uriString) { mutableStateListOf<String>() }
    var readerSession by remember(document.uriString) { mutableStateOf<StreamingTextSession?>(null) }
    var isInitialLoading by remember(document.uriString) { mutableStateOf(true) }
    var isLoadingChunk by remember(document.uriString) { mutableStateOf(false) }
    var hasMoreLines by remember(document.uriString) { mutableStateOf(false) }
    var loadError by remember(document.uriString) { mutableStateOf(false) }

    // Search state (read-only mode)
    var isSearchOpen by remember(document.uriString) { mutableStateOf(false) }
    var searchQuery by remember(document.uriString) { mutableStateOf("") }
    var searchMatches by remember(document.uriString) { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var activeMatchIdx by remember(document.uriString) { mutableIntStateOf(0) }

    // Editor state
    var isEditMode by remember(document.uriString) { mutableStateOf(false) }
    var isLoadingEditor by remember(document.uriString) { mutableStateOf(false) }
    var isSaving by remember(document.uriString) { mutableStateOf(false) }
    var originalText by remember(document.uriString) { mutableStateOf("") }
    var editableText by remember(document.uriString) { mutableStateOf("") }
    var showDiscardDialog by remember(document.uriString) { mutableStateOf(false) }
    var pendingExitAfterDiscard by remember(document.uriString) { mutableStateOf(false) }

    val isDirty by remember {
        derivedStateOf { isEditMode && editableText != originalText }
    }

    val saveAsMimeType = remember(document.mimeType) {
        document.mimeType.ifBlank { DocumentMimeTypes.TEXT_PLAIN }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(saveAsMimeType)
    ) { targetUri ->
        if (targetUri != null) {
            val contentToSave = editableText
            isSaving = true
            coroutineScope.launch {
                val saved = writeTextToUri(appContext.contentResolver, targetUri, contentToSave)
                isSaving = false
                if (saved) {
                    originalText = contentToSave
                    lines.clear()
                    lines.addAll(contentToSave.split('\n'))
                    hasMoreLines = false
                    snackbarHostState.showSnackbar(
                        appContext.getString(R.string.text_saved_as_snackbar)
                    )
                } else {
                    snackbarHostState.showSnackbar(
                        appContext.getString(R.string.text_save_error_snackbar)
                    )
                }
            }
        }
    }

    fun handleBackAction() {
        if (isDirty) {
            pendingExitAfterDiscard = true
            showDiscardDialog = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler(enabled = isDirty) {
        handleBackAction()
    }

    LaunchedEffect(document.uriString) {
        isInitialLoading = true
        loadError = false
        lines.clear()

        val opened = StreamingTextSession.open(
            contentResolver = appContext.contentResolver,
            uri = Uri.parse(document.uriString)
        )
        if (opened == null) {
            loadError = true
            isInitialLoading = false
            return@LaunchedEffect
        }
        if (!coroutineContext.isActive) {
            withContext(NonCancellable) { opened.close() }
            return@LaunchedEffect
        }

        readerSession = opened
        val savedIndex = preferencesRepository.getReadingPosition(document.uriString)
        val firstChunk = opened.readNextChunk(INITIAL_CHUNK_LINES)
        lines.addAll(firstChunk.lines)
        var more = firstChunk.hasMore

        // Pre-stream enough lines to reach the saved reading position if resuming deep in the file.
        while (more && lines.size <= savedIndex) {
            val chunk = opened.readNextChunk(NEXT_CHUNK_LINES)
            lines.addAll(chunk.lines)
            more = chunk.hasMore
        }

        hasMoreLines = more
        isInitialLoading = false
    }

    RememberReadingPositionEffect(
        documentKey = document.uriString,
        listState = listState,
        itemCount = lines.size,
        isContentReady = !isInitialLoading && !loadError && !isEditMode && lines.isNotEmpty(),
        preferencesRepository = preferencesRepository
    )

    DisposableEffect(readerSession) {
        onDispose {
            val session = readerSession
            if (session != null) {
                IoCleanupScope.scope.launch {
                    session.close()
                }
            }
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            if (isEditMode || !hasMoreLines || isLoadingChunk || lines.isEmpty()) {
                false
            } else {
                val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisibleIndex >= lines.size - PREFETCH_THRESHOLD_LINES
            }
        }
    }

    LaunchedEffect(shouldLoadMore) {
        val session = readerSession ?: return@LaunchedEffect
        if (shouldLoadMore && !isLoadingChunk) {
            isLoadingChunk = true
            try {
                val nextChunk = session.readNextChunk(NEXT_CHUNK_LINES)
                if (nextChunk.lines.isNotEmpty()) {
                    lines.addAll(nextChunk.lines)
                }
                hasMoreLines = nextChunk.hasMore
            } finally {
                isLoadingChunk = false
            }
        }
    }

    // Run case-insensitive search asynchronously on Dispatchers.Default.
    LaunchedEffect(searchQuery, lines.size, isEditMode) {
        val trimmed = searchQuery.trim()
        if (isEditMode || trimmed.isEmpty()) {
            searchMatches = emptyList()
            activeMatchIdx = 0
        } else {
            val snapshot = lines.toList()
            val found = withContext(Dispatchers.Default) {
                val results = ArrayList<SearchMatch>()
                val qLen = trimmed.length
                for (lineIdx in snapshot.indices) {
                    val line = snapshot[lineIdx]
                    var start = 0
                    while (start <= line.length - qLen) {
                        val pos = line.indexOf(trimmed, startIndex = start, ignoreCase = true)
                        if (pos < 0) break
                        results.add(SearchMatch(itemIndex = lineIdx, charStart = pos))
                        start = pos + qLen
                    }
                }
                results
            }
            searchMatches = found
            activeMatchIdx = if (found.isNotEmpty()) {
                activeMatchIdx.coerceIn(0, found.lastIndex)
            } else {
                0
            }
        }
    }

    val activeMatch = searchMatches.getOrNull(activeMatchIdx)
    LaunchedEffect(activeMatch) {
        if (activeMatch != null && !isEditMode) {
            listState.animateScrollToItem(activeMatch.itemIndex)
        }
    }

    val codeTextStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 20.sp
        )
    }

    val highlightBg = ChromeHighlightBackground
    val highlightFg = ChromeHighlightForeground
    val activeBg = ChromeActiveHighlightBackground
    val activeFg = ChromeActiveHighlightForeground

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(text = stringResource(R.string.text_discard_dialog_title)) },
            text = { Text(text = stringResource(R.string.text_discard_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        editableText = originalText
                        isEditMode = false
                        if (pendingExitAfterDiscard) {
                            pendingExitAfterDiscard = false
                            onNavigateBack()
                        }
                    }
                ) {
                    Text(text = stringResource(R.string.text_discard_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        pendingExitAfterDiscard = false
                    }
                ) {
                    Text(text = stringResource(R.string.text_discard_dialog_cancel))
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = document.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = ::handleBackAction) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.navigate_back_content_description)
                            )
                        }
                    },
                    actions = {
                        if (!isEditMode) {
                            IconButton(
                                onClick = {
                                    if (isSearchOpen) {
                                        isSearchOpen = false
                                        searchQuery = ""
                                    } else {
                                        isSearchOpen = true
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.viewer_search_content_description)
                                )
                            }

                            IconButton(
                                enabled = !isInitialLoading && !loadError && !isLoadingEditor,
                                onClick = {
                                    if (document.sizeBytes > MAX_EDITABLE_BYTES) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(
                                                appContext.getString(R.string.text_file_too_large_for_edit)
                                            )
                                        }
                                        return@IconButton
                                    }
                                    isLoadingEditor = true
                                    isSearchOpen = false
                                    searchQuery = ""
                                    coroutineScope.launch {
                                        val loaded = loadFullEditableText(
                                            contentResolver = appContext.contentResolver,
                                            uri = Uri.parse(document.uriString)
                                        )
                                        isLoadingEditor = false
                                        when (loaded) {
                                            EditableLoadResult.TooLarge -> {
                                                snackbarHostState.showSnackbar(
                                                    appContext.getString(R.string.text_file_too_large_for_edit)
                                                )
                                            }
                                            EditableLoadResult.Error -> {
                                                snackbarHostState.showSnackbar(
                                                    appContext.getString(R.string.text_error_load_failed)
                                                )
                                            }
                                            is EditableLoadResult.Success -> {
                                                originalText = loaded.content
                                                editableText = loaded.content
                                                isEditMode = true
                                            }
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = stringResource(R.string.text_edit_content_description)
                                )
                            }
                        } else {
                            IconButton(
                                enabled = !isSaving,
                                onClick = {
                                    val contentToSave = editableText
                                    isSaving = true
                                    coroutineScope.launch {
                                        val savedInPlace = writeTextToUri(
                                            contentResolver = appContext.contentResolver,
                                            uri = Uri.parse(document.uriString),
                                            content = contentToSave
                                        )
                                        isSaving = false
                                        if (savedInPlace) {
                                            originalText = contentToSave
                                            lines.clear()
                                            lines.addAll(contentToSave.split('\n'))
                                            hasMoreLines = false
                                            snackbarHostState.showSnackbar(
                                                appContext.getString(R.string.text_saved_snackbar)
                                            )
                                        } else {
                                            // Read-only URI fallback: prompt user to Save As.
                                            saveAsLauncher.launch(document.name)
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = stringResource(R.string.text_save_content_description),
                                    tint = if (isDirty) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (isDirty) {
                                        pendingExitAfterDiscard = false
                                        showDiscardDialog = true
                                    } else {
                                        isEditMode = false
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = stringResource(R.string.text_read_mode_content_description)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )

                if (isSearchOpen && !isEditMode) {
                    ViewerSearchBar(
                        query = searchQuery,
                        onQueryChange = {
                            searchQuery = it
                            activeMatchIdx = 0
                        },
                        currentMatchIndex = activeMatchIdx,
                        totalMatches = searchMatches.size,
                        onPreviousMatch = {
                            if (searchMatches.isNotEmpty()) {
                                activeMatchIdx = if (activeMatchIdx == 0) {
                                    searchMatches.lastIndex
                                } else {
                                    activeMatchIdx - 1
                                }
                            }
                        },
                        onNextMatch = {
                            if (searchMatches.isNotEmpty()) {
                                activeMatchIdx = (activeMatchIdx + 1) % searchMatches.size
                            }
                        },
                        onClose = {
                            isSearchOpen = false
                            searchQuery = ""
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            when {
                isInitialLoading || isLoadingEditor -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                loadError -> {
                    Text(
                        text = stringResource(R.string.text_error_load_failed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp)
                    )
                }
                isEditMode -> {
                    val editorScrollState = rememberScrollState()
                    val editorTextStyle = codeTextStyle.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    BasicTextField(
                        value = editableText,
                        onValueChange = { editableText = it },
                        textStyle = editorTextStyle,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(editorScrollState)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
                lines.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.text_empty_document),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp)
                    )
                }
                else -> {
                    val activeQuery = searchQuery.trim()
                    SelectionContainer(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            itemsIndexed(
                                items = lines,
                                key = { index, _ -> index },
                                contentType = { _, _ -> "text_line" }
                            ) { index, line ->
                                val activeCharStart = if (activeMatch?.itemIndex == index) {
                                    activeMatch.charStart
                                } else {
                                    -1
                                }
                                TextLineRow(
                                    lineNumber = index + 1,
                                    text = line,
                                    textStyle = codeTextStyle,
                                    searchQuery = activeQuery,
                                    activeMatchCharStart = activeCharStart,
                                    highlightBg = highlightBg,
                                    highlightFg = highlightFg,
                                    activeBg = activeBg,
                                    activeFg = activeFg
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextLineRow(
    lineNumber: Int,
    text: String,
    textStyle: TextStyle,
    searchQuery: String,
    activeMatchCharStart: Int,
    highlightBg: Color,
    highlightFg: Color,
    activeBg: Color,
    activeFg: Color
) {
    val displayText = remember(text, searchQuery, activeMatchCharStart, highlightBg, activeBg) {
        buildHighlightedText(
            text = text,
            query = searchQuery,
            highlightBackground = highlightBg,
            highlightForeground = highlightFg,
            activeBackground = activeBg,
            activeForeground = activeFg,
            activeMatchCharStart = activeMatchCharStart
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    ) {
        DisableSelection {
            Text(
                text = lineNumber.toString(),
                style = textStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 36.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = displayText,
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

private sealed interface EditableLoadResult {
    data class Success(val content: String) : EditableLoadResult
    data object TooLarge : EditableLoadResult
    data object Error : EditableLoadResult
}

private suspend fun loadFullEditableText(
    contentResolver: ContentResolver,
    uri: Uri
): EditableLoadResult = withContext(Dispatchers.IO) {
    try {
        val stream = contentResolver.openInputStream(uri) ?: return@withContext EditableLoadResult.Error
        stream.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8), STREAM_BUFFER_BYTES).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count <= 0) break
                    if (builder.length + count > MAX_EDITABLE_CHARS) {
                        return@withContext EditableLoadResult.TooLarge
                    }
                    builder.append(buffer, 0, count)
                }
                EditableLoadResult.Success(builder.toString())
            }
        }
    } catch (_: Exception) {
        EditableLoadResult.Error
    }
}

private suspend fun writeTextToUri(
    contentResolver: ContentResolver,
    uri: Uri,
    content: String
): Boolean = withContext(Dispatchers.IO) {
    val modes = arrayOf("wt", "rwt")
    for (mode in modes) {
        try {
            val stream = contentResolver.openOutputStream(uri, mode) ?: continue
            stream.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.write(content)
                    writer.flush()
                }
            }
            return@withContext true
        } catch (e: SecurityException) {
            AppLogger.w("TextViewerScreen", "Read-only URI on save: $uri", e)
            return@withContext false
        } catch (e: Exception) {
            AppLogger.w("TextViewerScreen", "Write attempt ($mode) failed for $uri", e)
        }
    }
    false
}

private data class TextChunkResult(
    val lines: List<String>,
    val hasMore: Boolean
)

/**
 * Lazily streams lines from a [BufferedReader] on [Dispatchers.IO] to avoid OOM on large text files.
 */
private class StreamingTextSession private constructor(
    private val reader: BufferedReader
) {
    private val mutex = Mutex()

    @Volatile
    private var isClosed = false

    suspend fun readNextChunk(maxLines: Int): TextChunkResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isClosed) {
                return@withLock TextChunkResult(emptyList(), hasMore = false)
            }

            val chunk = ArrayList<String>(maxLines)
            var reachedEof = false

            try {
                while (chunk.size < maxLines) {
                    val line = reader.readLine()
                    if (line == null) {
                        reachedEof = true
                        break
                    }
                    chunk.add(line)
                }
            } catch (_: Exception) {
                reachedEof = true
            }

            if (reachedEof) {
                isClosed = true
                runCatching { reader.close() }
            }

            TextChunkResult(lines = chunk, hasMore = !reachedEof)
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isClosed) return@withLock
            isClosed = true
            runCatching { reader.close() }
        }
    }

    companion object {
        suspend fun open(contentResolver: ContentResolver, uri: Uri): StreamingTextSession? =
            withContext(Dispatchers.IO) {
                try {
                    val inputStream = contentResolver.openInputStream(uri) ?: return@withContext null
                    val bufferedReader = BufferedReader(
                        InputStreamReader(inputStream, Charsets.UTF_8),
                        STREAM_BUFFER_BYTES
                    )
                    StreamingTextSession(bufferedReader)
                } catch (e: Exception) {
                    AppLogger.e("TextViewerScreen", "Failed to open text stream: $uri", e)
                    null
                }
            }
    }
}
