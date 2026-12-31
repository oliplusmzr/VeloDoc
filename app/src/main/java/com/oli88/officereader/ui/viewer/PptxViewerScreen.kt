package com.oli88.officereader.ui.viewer

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import com.oli88.officereader.data.parser.PptxParser
import com.oli88.officereader.data.parser.PptxSlide
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.ui.viewer.components.RememberReadingPositionEffect
import com.oli88.officereader.ui.viewer.components.SearchMatch
import com.oli88.officereader.ui.viewer.components.ViewerSearchBar
import com.oli88.officereader.ui.viewer.components.buildHighlightedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SLIDE_TITLE_SUB_INDEX = -1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PptxViewerScreen(
    document: DocumentFile,
    preferencesRepository: UserPreferencesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val listState = rememberLazyListState()

    var parseResult by remember(document.uriString) {
        mutableStateOf<Result<List<PptxSlide>>?>(null)
    }
    var isSearchOpen by remember(document.uriString) { mutableStateOf(false) }
    var searchQuery by remember(document.uriString) { mutableStateOf("") }
    var searchMatches by remember(document.uriString) { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var activeMatchIdx by remember(document.uriString) { mutableIntStateOf(0) }

    LaunchedEffect(document.uriString) {
        parseResult = PptxParser.parse(
            contentResolver = appContext.contentResolver,
            uri = Uri.parse(document.uriString)
        )
    }

    val slides = parseResult?.getOrNull().orEmpty()

    RememberReadingPositionEffect(
        documentKey = document.uriString,
        listState = listState,
        itemCount = slides.size,
        isContentReady = parseResult?.isSuccess == true && slides.isNotEmpty(),
        preferencesRepository = preferencesRepository
    )

    LaunchedEffect(searchQuery, slides) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty() || slides.isEmpty()) {
            searchMatches = emptyList()
            activeMatchIdx = 0
        } else {
            val found = withContext(Dispatchers.Default) {
                val results = ArrayList<SearchMatch>()
                val qLen = trimmed.length
                slides.forEachIndexed { slideIdx, slide ->
                    val title = slide.title
                    if (!title.isNullOrEmpty()) {
                        var start = 0
                        while (start <= title.length - qLen) {
                            val pos = title.indexOf(trimmed, startIndex = start, ignoreCase = true)
                            if (pos < 0) break
                            results.add(
                                SearchMatch(
                                    itemIndex = slideIdx,
                                    subIndex = SLIDE_TITLE_SUB_INDEX,
                                    charStart = pos
                                )
                            )
                            start = pos + qLen
                        }
                    }
                    slide.bodyParagraphs.forEachIndexed { paragraphIdx, paragraph ->
                        var start = 0
                        while (start <= paragraph.length - qLen) {
                            val pos = paragraph.indexOf(trimmed, startIndex = start, ignoreCase = true)
                            if (pos < 0) break
                            results.add(
                                SearchMatch(
                                    itemIndex = slideIdx,
                                    subIndex = paragraphIdx,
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

    val highlightBg = MaterialTheme.colorScheme.tertiaryContainer
    val highlightFg = MaterialTheme.colorScheme.onTertiaryContainer
    val activeBg = MaterialTheme.colorScheme.primary
    val activeFg = MaterialTheme.colorScheme.onPrimary

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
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

                        if (slides.isNotEmpty()) {
                            PptxSlideIndicatorPill(
                                listState = listState,
                                totalSlides = slides.size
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
                        text = stringResource(R.string.pptx_error_load_failed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp)
                    )
                }
                slides.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.pptx_empty_presentation),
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
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(
                                items = slides,
                                key = { _, slide -> slide.slideNumber },
                                contentType = { _, _ -> "pptx_slide" }
                            ) { index, slide ->
                                val slideActiveMatch = if (activeMatch?.itemIndex == index) activeMatch else null
                                SlideCard(
                                    slide = slide,
                                    displayIndex = index + 1,
                                    totalSlides = slides.size,
                                    searchQuery = activeQuery,
                                    activeMatch = slideActiveMatch,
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
private fun PptxSlideIndicatorPill(
    listState: LazyListState,
    totalSlides: Int
) {
    val currentSlidePosition by remember(totalSlides) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, totalSlides)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.padding(end = 12.dp)
    ) {
        Text(
            text = stringResource(
                R.string.pptx_slide_indicator,
                currentSlidePosition,
                totalSlides
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SlideCard(
    slide: PptxSlide,
    displayIndex: Int,
    totalSlides: Int,
    searchQuery: String,
    activeMatch: SearchMatch?,
    highlightBg: Color,
    highlightFg: Color,
    activeBg: Color,
    activeFg: Color
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.pptx_slide_indicator, displayIndex, totalSlides),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (!slide.title.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                val titleActiveStart = if (activeMatch?.subIndex == SLIDE_TITLE_SUB_INDEX) {
                    activeMatch.charStart
                } else {
                    -1
                }
                val highlightedTitle = remember(slide.title, searchQuery, titleActiveStart, highlightBg, activeBg) {
                    buildHighlightedText(
                        text = slide.title,
                        query = searchQuery,
                        highlightBackground = highlightBg,
                        highlightForeground = highlightFg,
                        activeBackground = activeBg,
                        activeForeground = activeFg,
                        activeMatchCharStart = titleActiveStart
                    )
                }
                Text(
                    text = highlightedTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (slide.bodyParagraphs.isNotEmpty()) {
                if (!slide.title.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    slide.bodyParagraphs.forEachIndexed { paragraphIdx, paragraph ->
                        val paraActiveStart = if (activeMatch?.subIndex == paragraphIdx) {
                            activeMatch.charStart
                        } else {
                            -1
                        }
                        val highlightedBody = remember(paragraph, searchQuery, paraActiveStart, highlightBg, activeBg) {
                            buildHighlightedText(
                                text = paragraph,
                                query = searchQuery,
                                highlightBackground = highlightBg,
                                highlightForeground = highlightFg,
                                activeBackground = activeBg,
                                activeForeground = activeFg,
                                activeMatchCharStart = paraActiveStart
                            )
                        }
                        Text(
                            text = highlightedBody,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (slide.title.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.pptx_empty_slide),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}
