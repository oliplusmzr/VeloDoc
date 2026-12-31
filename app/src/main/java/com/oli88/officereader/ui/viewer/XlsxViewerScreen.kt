package com.oli88.officereader.ui.viewer

import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oli88.officereader.R
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.data.parser.XlsxRow
import com.oli88.officereader.data.parser.XlsxSession
import com.oli88.officereader.data.parser.XlsxSheetData
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightForeground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightForeground
import com.oli88.officereader.ui.viewer.components.RememberReadingPositionEffect
import com.oli88.officereader.ui.viewer.components.SearchMatch
import com.oli88.officereader.ui.viewer.components.ViewerSearchBar
import com.oli88.officereader.ui.viewer.components.buildHighlightedText
import com.oli88.officereader.util.IoCleanupScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RowNumberWidth = 48.dp
private val CellWidth = 112.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XlsxViewerScreen(
    document: DocumentFile,
    preferencesRepository: UserPreferencesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext

    var sessionResult by remember(document.uriString) {
        mutableStateOf<Result<XlsxSession>?>(null)
    }
    var selectedSheetIndex by remember(document.uriString) { mutableIntStateOf(0) }
    var sheetDataResult by remember(document.uriString) {
        mutableStateOf<Result<XlsxSheetData>?>(null)
    }

    var isSearchOpen by remember(document.uriString) { mutableStateOf(false) }
    var searchQuery by remember(document.uriString) { mutableStateOf("") }
    var searchMatches by remember(document.uriString) { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var activeMatchIdx by remember(document.uriString) { mutableIntStateOf(0) }

    val listState = rememberLazyListState()

    LaunchedEffect(document.uriString) {
        selectedSheetIndex = 0
        sheetDataResult = null
        val opened = XlsxSession.open(
            context = appContext,
            uri = Uri.parse(document.uriString)
        )
        if (!coroutineContext.isActive) {
            opened.getOrNull()?.let { session ->
                withContext(NonCancellable) { session.close() }
            }
            return@LaunchedEffect
        }
        sessionResult = opened
    }

    val activeSession = sessionResult?.getOrNull()

    DisposableEffect(activeSession) {
        onDispose {
            if (activeSession != null) {
                IoCleanupScope.scope.launch {
                    activeSession.close()
                }
            }
        }
    }

    LaunchedEffect(activeSession, selectedSheetIndex) {
        if (activeSession != null && selectedSheetIndex in activeSession.sheets.indices) {
            sheetDataResult = null
            sheetDataResult = activeSession.loadSheet(activeSession.sheets[selectedSheetIndex])
        }
    }

    val activeSheetData = sheetDataResult?.getOrNull()

    RememberReadingPositionEffect(
        documentKey = "${document.uriString}#sheet_$selectedSheetIndex",
        listState = listState,
        itemCount = activeSheetData?.rows?.size ?: 0,
        isContentReady = activeSheetData != null && activeSheetData.rows.isNotEmpty(),
        preferencesRepository = preferencesRepository
    )

    LaunchedEffect(searchQuery, activeSheetData) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty() || activeSheetData == null) {
            searchMatches = emptyList()
            activeMatchIdx = 0
        } else {
            val rows = activeSheetData.rows
            val found = withContext(Dispatchers.Default) {
                val results = ArrayList<SearchMatch>()
                val qLen = trimmed.length
                rows.forEachIndexed { rowIdx, row ->
                    row.cells.forEachIndexed { colIdx, cell ->
                        var start = 0
                        while (start <= cell.length - qLen) {
                            val pos = cell.indexOf(trimmed, startIndex = start, ignoreCase = true)
                            if (pos < 0) break
                            results.add(
                                SearchMatch(
                                    itemIndex = rowIdx,
                                    subIndex = colIdx,
                                    charStart = pos
                                )
                            )
                            start = pos + qLen
                        }
                    }
                }
                results
            }
            searchMatches = found
            activeMatchIdx = 0
        }
    }

    val activeMatch = searchMatches.getOrNull(activeMatchIdx)
    LaunchedEffect(activeMatch) {
        if (activeMatch != null) {
            listState.animateScrollToItem(activeMatch.itemIndex)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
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
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.navigate_back_content_description)
                            )
                        }
                    },
                    actions = {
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
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )

                if (isSearchOpen) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val openResult = sessionResult
            when {
                openResult == null -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                }
                openResult.isFailure -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = stringResource(R.string.xlsx_error_load_failed),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 32.dp)
                        )
                    }
                }
                activeSession != null -> {
                    if (activeSession.sheets.isNotEmpty()) {
                        ScrollableTabRow(
                            selectedTabIndex = selectedSheetIndex.coerceIn(0, activeSession.sheets.lastIndex),
                            edgePadding = 12.dp,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            activeSession.sheets.forEachIndexed { index, sheet ->
                                Tab(
                                    selected = index == selectedSheetIndex,
                                    onClick = { selectedSheetIndex = index },
                                    text = {
                                        Text(
                                            text = sheet.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    val currentSheetResult = sheetDataResult
                    when {
                        activeSession.sheets.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Text(
                                    text = stringResource(R.string.xlsx_empty_sheet),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }
                        }
                        currentSheetResult == null -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                            }
                        }
                        currentSheetResult.isFailure -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Text(
                                    text = stringResource(R.string.xlsx_error_load_failed),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(horizontal = 32.dp)
                                )
                            }
                        }
                        else -> {
                            val sheetData = currentSheetResult.getOrNull()
                            if (sheetData == null || sheetData.rows.isEmpty() || sheetData.columnCount == 0) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = stringResource(R.string.xlsx_empty_sheet),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            } else {
                                if (sheetData.isTruncated) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.xlsx_truncated_notice,
                                                XlsxSession.MAX_ROWS
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                        )
                                    }
                                }

                                SpreadsheetGrid(
                                    sheetData = sheetData,
                                    listState = listState,
                                    searchQuery = searchQuery.trim(),
                                    activeMatch = activeMatch,
                                    modifier = Modifier.weight(1f)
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
private fun SpreadsheetGrid(
    sheetData: XlsxSheetData,
    listState: LazyListState,
    searchQuery: String,
    activeMatch: SearchMatch?,
    modifier: Modifier = Modifier
) {
    // Shared horizontal scroll state keeps column headers and all visible LazyColumn rows in sync.
    val horizontalScrollState = rememberScrollState()
    val columnLabels = remember(sheetData.columnCount) {
        List(sheetData.columnCount) { XlsxSession.columnIndexToLetter(it) }
    }

    val highlightBg = ChromeHighlightBackground
    val highlightFg = ChromeHighlightForeground
    val activeBg = ChromeActiveHighlightBackground
    val activeFg = ChromeActiveHighlightForeground

    Column(modifier = modifier.fillMaxSize()) {
        SpreadsheetHeaderRow(
            columnLabels = columnLabels,
            horizontalScrollState = horizontalScrollState
        )

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(
                items = sheetData.rows,
                key = { _, row -> row.rowNumber },
                contentType = { _, _ -> "xlsx_row" }
            ) { rowIdx, row ->
                val rowActiveMatch = if (activeMatch?.itemIndex == rowIdx) activeMatch else null
                SpreadsheetDataRow(
                    row = row,
                    columnCount = sheetData.columnCount,
                    horizontalScrollState = horizontalScrollState,
                    searchQuery = searchQuery,
                    activeMatch = rowActiveMatch,
                    highlightBg = highlightBg,
                    highlightFg = highlightFg,
                    activeBg = activeBg,
                    activeFg = activeFg
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
private fun SpreadsheetHeaderRow(
    columnLabels: List<String>,
    horizontalScrollState: ScrollState
) {
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(headerBg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(RowNumberWidth)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "#",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        VerticalDivider(thickness = 0.5.dp, color = borderColor)

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(horizontalScrollState)
        ) {
            columnLabels.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .width(CellWidth)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (index < columnLabels.lastIndex) {
                    VerticalDivider(thickness = 0.5.dp, color = borderColor)
                }
            }
        }
    }
}

@Composable
private fun SpreadsheetDataRow(
    row: XlsxRow,
    columnCount: Int,
    horizontalScrollState: ScrollState,
    searchQuery: String,
    activeMatch: SearchMatch?,
    highlightBg: Color,
    highlightFg: Color,
    activeBg: Color,
    activeFg: Color
) {
    val gutterBg = MaterialTheme.colorScheme.surfaceContainerLow
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(RowNumberWidth)
                .fillMaxHeight()
                .background(gutterBg)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = row.rowNumber.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        VerticalDivider(
            modifier = Modifier.fillMaxHeight(),
            thickness = 0.5.dp,
            color = borderColor
        )

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(horizontalScrollState)
        ) {
            for (colIndex in 0 until columnCount) {
                val cellText = row.cells.getOrElse(colIndex) { "" }
                val activeCharStart = if (activeMatch?.subIndex == colIndex) {
                    activeMatch.charStart
                } else {
                    -1
                }
                val displayText = remember(cellText, searchQuery, activeCharStart, highlightBg, activeBg) {
                    buildHighlightedText(
                        text = cellText,
                        query = searchQuery,
                        highlightBackground = highlightBg,
                        highlightForeground = highlightFg,
                        activeBackground = activeBg,
                        activeForeground = activeFg,
                        activeMatchCharStart = activeCharStart
                    )
                }

                Box(
                    modifier = Modifier
                        .width(CellWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = displayText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (colIndex < columnCount - 1) {
                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        thickness = 0.5.dp,
                        color = borderColor
                    )
                }
            }
        }
    }
}
