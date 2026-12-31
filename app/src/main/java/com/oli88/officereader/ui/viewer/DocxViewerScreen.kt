package com.oli88.officereader.ui.viewer

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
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
import com.oli88.officereader.data.parser.DocxBlock
import com.oli88.officereader.data.parser.DocxParser
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeActiveHighlightForeground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightBackground
import com.oli88.officereader.ui.viewer.components.ChromeHighlightForeground
import com.oli88.officereader.ui.viewer.components.RememberReadingPositionEffect
import com.oli88.officereader.ui.viewer.components.SearchMatch
import com.oli88.officereader.ui.viewer.components.ViewerSearchBar
import com.oli88.officereader.ui.viewer.components.buildHighlightedDocxParagraph
import com.oli88.officereader.ui.viewer.components.buildHighlightedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocxViewerScreen(
    document: DocumentFile,
    preferencesRepository: UserPreferencesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val listState = rememberLazyListState()

    var parseResult by remember(document.uriString) {
        mutableStateOf<Result<List<DocxBlock>>?>(null)
    }
    var isSearchOpen by remember(document.uriString) { mutableStateOf(false) }
    var searchQuery by remember(document.uriString) { mutableStateOf("") }
    var searchMatches by remember(document.uriString) { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var activeMatchIdx by remember(document.uriString) { mutableIntStateOf(0) }

    LaunchedEffect(document.uriString) {
        parseResult = DocxParser.parse(
            contentResolver = appContext.contentResolver,
            uri = Uri.parse(document.uriString)
        )
    }

    val blocks = parseResult?.getOrNull().orEmpty()

    RememberReadingPositionEffect(
        documentKey = document.uriString,
        listState = listState,
        itemCount = blocks.size,
        isContentReady = parseResult?.isSuccess == true && blocks.isNotEmpty(),
        preferencesRepository = preferencesRepository
    )

    LaunchedEffect(searchQuery, blocks) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty() || blocks.isEmpty()) {
            searchMatches = emptyList()
            activeMatchIdx = 0
        } else {
            val found = withContext(Dispatchers.Default) {
                val results = ArrayList<SearchMatch>()
                val qLen = trimmed.length
                blocks.forEachIndexed { blockIdx, block ->
                    when (block) {
                        is DocxBlock.Paragraph -> {
                            val fullText = buildString {
                                block.runs.forEach { append(it.text) }
                            }
                            var start = 0
                            while (start <= fullText.length - qLen) {
                                val pos = fullText.indexOf(trimmed, startIndex = start, ignoreCase = true)
                                if (pos < 0) break
                                results.add(SearchMatch(itemIndex = blockIdx, charStart = pos))
                                start = pos + qLen
                            }
                        }
                        is DocxBlock.Table -> {
                            var cellOrdinal = 0
                            for (row in block.rows) {
                                for (cell in row) {
                                    var start = 0
                                    while (start <= cell.length - qLen) {
                                        val pos = cell.indexOf(trimmed, startIndex = start, ignoreCase = true)
                                        if (pos < 0) break
                                        results.add(
                                            SearchMatch(
                                                itemIndex = blockIdx,
                                                subIndex = cellOrdinal,
                                                charStart = pos
                                            )
                                        )
                                        start = pos + qLen
                                    }
                                    cellOrdinal++
                                }
                            }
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

    val highlightBg = ChromeHighlightBackground
    val highlightFg = ChromeHighlightForeground
    val activeBg = ChromeActiveHighlightBackground
    val activeFg = ChromeActiveHighlightForeground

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val result = parseResult
            when {
                result == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                result.isFailure -> {
                    Text(
                        text = stringResource(R.string.docx_error_load_failed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp)
                    )
                }
                blocks.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.docx_empty_document),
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
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = blocks,
                                key = { _, block -> block.id },
                                contentType = { _, block ->
                                    when (block) {
                                        is DocxBlock.Paragraph -> "paragraph"
                                        is DocxBlock.Table -> "table"
                                    }
                                }
                            ) { index, block ->
                                val itemActiveMatch = if (activeMatch?.itemIndex == index) activeMatch else null
                                when (block) {
                                    is DocxBlock.Paragraph -> DocxParagraphItem(
                                        paragraph = block,
                                        searchQuery = activeQuery,
                                        activeMatchCharStart = itemActiveMatch?.charStart ?: -1,
                                        highlightBg = highlightBg,
                                        highlightFg = highlightFg,
                                        activeBg = activeBg,
                                        activeFg = activeFg
                                    )
                                    is DocxBlock.Table -> DocxTableItem(
                                        table = block,
                                        searchQuery = activeQuery,
                                        activeMatch = itemActiveMatch,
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
}

@Composable
private fun DocxParagraphItem(
    paragraph: DocxBlock.Paragraph,
    searchQuery: String,
    activeMatchCharStart: Int,
    highlightBg: Color,
    highlightFg: Color,
    activeBg: Color,
    activeFg: Color
) {
    val annotatedText = remember(paragraph, searchQuery, activeMatchCharStart, highlightBg, activeBg) {
        buildHighlightedDocxParagraph(
            runs = paragraph.runs,
            query = searchQuery,
            highlightBackground = highlightBg,
            highlightForeground = highlightFg,
            activeBackground = activeBg,
            activeForeground = activeFg,
            activeMatchCharStart = activeMatchCharStart
        )
    }

    val textStyle = when (paragraph.headingLevel) {
        1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
        2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
        3 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        else -> MaterialTheme.typography.bodyLarge
    }

    val topPadding = when (paragraph.headingLevel) {
        1 -> 10.dp
        2 -> 8.dp
        3 -> 6.dp
        else -> 0.dp
    }

    Text(
        text = annotatedText,
        style = textStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding)
    )
}

@Composable
private fun DocxTableItem(
    table: DocxBlock.Table,
    searchQuery: String,
    activeMatch: SearchMatch?,
    highlightBg: Color,
    highlightFg: Color,
    activeBg: Color,
    activeFg: Color
) {
    val horizontalScrollState = rememberScrollState()
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val columnCount = remember(table) { table.rows.maxOfOrNull { it.size } ?: 0 }

    if (columnCount == 0) return

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(0.5.dp, borderColor),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.horizontalScroll(horizontalScrollState)) {
            var runningCellOrdinal = 0
            table.rows.forEachIndexed { rowIndex, cells ->
                val isHeaderRow = rowIndex == 0
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .background(if (isHeaderRow) headerBg else MaterialTheme.colorScheme.surface)
                ) {
                    for (colIndex in 0 until columnCount) {
                        val hasRealCell = colIndex < cells.size
                        val cellText = if (hasRealCell) cells[colIndex] else ""
                        val cellActiveCharStart = if (
                            hasRealCell && activeMatch != null && activeMatch.subIndex == runningCellOrdinal
                        ) {
                            activeMatch.charStart
                        } else {
                            -1
                        }
                        if (hasRealCell) runningCellOrdinal++

                        val highlightedCell = remember(
                            cellText,
                            searchQuery,
                            cellActiveCharStart,
                            highlightBg,
                            activeBg
                        ) {
                            buildHighlightedText(
                                text = cellText,
                                query = searchQuery,
                                highlightBackground = highlightBg,
                                highlightForeground = highlightFg,
                                activeBackground = activeBg,
                                activeForeground = activeFg,
                                activeMatchCharStart = cellActiveCharStart
                            )
                        }

                        Text(
                            text = highlightedCell,
                            style = if (isHeaderRow) {
                                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .width(148.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                        if (colIndex < columnCount - 1) {
                            VerticalDivider(
                                modifier = Modifier.fillMaxHeight(),
                                thickness = 0.5.dp,
                                color = borderColor
                            )
                        }
                    }
                }
                if (rowIndex < table.rows.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = borderColor)
                }
            }
        }
    }
}
