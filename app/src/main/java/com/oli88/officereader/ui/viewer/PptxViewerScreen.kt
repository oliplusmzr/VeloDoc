package com.oli88.officereader.ui.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oli88.officereader.R
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.data.parser.PptxSession
import com.oli88.officereader.data.parser.PptxSlide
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
import kotlin.math.absoluteValue

private const val SLIDE_TITLE_SUB_INDEX = -1
private val PresentationCanvasColor = Color(0xFF0E0E12)
private val PresentationCardColor = Color(0xFF1A1B22)
private val PresentationTextPrimary = Color(0xFFF1F1F6)
private val PresentationTextSecondary = Color(0xFFC4C6D0)
private val PresentationOverlayPill = Color(0xCC1E1F26)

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

    var sessionResult by remember(document.uriString) {
        mutableStateOf<Result<PptxSession>?>(null)
    }
    var isSearchOpen by remember(document.uriString) { mutableStateOf(false) }
    var searchQuery by remember(document.uriString) { mutableStateOf("") }
    var searchMatches by remember(document.uriString) { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var activeMatchIdx by remember(document.uriString) { mutableIntStateOf(0) }
    var isPresentationMode by remember(document.uriString) { mutableStateOf(false) }

    LaunchedEffect(document.uriString) {
        val opened = PptxSession.open(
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
    val slides = activeSession?.slides.orEmpty()

    DisposableEffect(activeSession) {
        onDispose {
            if (activeSession != null) {
                IoCleanupScope.scope.launch {
                    activeSession.close()
                }
            }
        }
    }

    RememberReadingPositionEffect(
        documentKey = document.uriString,
        listState = listState,
        itemCount = slides.size,
        isContentReady = activeSession != null && slides.isNotEmpty() && !isPresentationMode,
        preferencesRepository = preferencesRepository
    )

    LaunchedEffect(searchQuery, slides, isPresentationMode) {
        val trimmed = searchQuery.trim()
        if (isPresentationMode || trimmed.isEmpty() || slides.isEmpty()) {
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
        if (activeMatch != null && !isPresentationMode) {
            listState.animateScrollToItem(activeMatch.itemIndex)
        }
    }

    if (isPresentationMode && activeSession != null && slides.isNotEmpty()) {
        BackHandler {
            isPresentationMode = false
        }
        PptxPresentationView(
            session = activeSession,
            slides = slides,
            initialPage = listState.firstVisibleItemIndex.coerceIn(0, slides.lastIndex),
            onExit = { lastPage ->
                isPresentationMode = false
                if (lastPage in slides.indices) {
                    IoCleanupScope.scope.launch {
                        preferencesRepository.saveReadingPosition(document.uriString, lastPage)
                    }
                }
            },
            modifier = modifier
        )
        return
    }

    val highlightBg = ChromeHighlightBackground
    val highlightFg = ChromeHighlightForeground
    val activeBg = ChromeActiveHighlightBackground
    val activeFg = ChromeActiveHighlightForeground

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
                        if (slides.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    isSearchOpen = false
                                    searchQuery = ""
                                    isPresentationMode = true
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.pptx_presentation_mode_enter)
                                )
                            }
                        }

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
            val result = sessionResult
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
                slides.isEmpty() || activeSession == null -> {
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
                                    session = activeSession,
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
private fun PptxPresentationView(
    session: PptxSession,
    slides: List<PptxSlide>,
    initialPage: Int,
    onExit: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { slides.size }
    )
    val coroutineScope = rememberCoroutineScope()
    var showOverlay by remember { mutableStateOf(true) }
    val tapInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PresentationCanvasColor)
            .clickable(
                interactionSource = tapInteraction,
                indication = null,
                onClick = { showOverlay = !showOverlay }
            )
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) { pageIndex ->
            val slide = slides[pageIndex]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val pageOffset = (
                            (pagerState.currentPage - pageIndex) +
                                pagerState.currentPageOffsetFraction
                            ).absoluteValue.coerceIn(0f, 1f)
                        val scale = 1f - (0.06f * pageOffset)
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - (0.35f * pageOffset)
                    }
                    .padding(horizontal = 20.dp, vertical = 56.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = PresentationCardColor,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (!slide.title.isNullOrBlank()) {
                            Text(
                                text = slide.title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = PresentationTextPrimary
                            )
                        }

                        if (slide.imageEntryPaths.isNotEmpty()) {
                            slide.imageEntryPaths.forEach { imagePath ->
                                SlideEmbeddedImage(
                                    session = session,
                                    entryPath = imagePath,
                                    maxHeightDp = 280
                                )
                            }
                        }

                        if (slide.bodyParagraphs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                slide.bodyParagraphs.forEach { paragraph ->
                                    Text(
                                        text = paragraph,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = PresentationTextSecondary
                                    )
                                }
                            }
                        } else if (slide.title.isNullOrBlank() && slide.imageEntryPaths.isEmpty()) {
                            Text(
                                text = stringResource(R.string.pptx_empty_slide),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PresentationTextSecondary.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Top overlay: Exit button + slide counter pill
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = PresentationOverlayPill
                ) {
                    IconButton(onClick = { onExit(pagerState.currentPage) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.pptx_presentation_mode_exit),
                            tint = PresentationTextPrimary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = PresentationOverlayPill
                ) {
                    Text(
                        text = stringResource(
                            R.string.pptx_slide_indicator,
                            pagerState.currentPage + 1,
                            slides.size
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = PresentationTextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Bottom overlay: Previous / Next slide controls
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 16.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = PresentationOverlayPill
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = pagerState.currentPage > 0,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(
                                    (pagerState.currentPage - 1).coerceAtLeast(0)
                                )
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.pptx_previous_slide),
                            tint = if (pagerState.currentPage > 0) {
                                PresentationTextPrimary
                            } else {
                                PresentationTextSecondary.copy(alpha = 0.35f)
                            }
                        )
                    }

                    IconButton(
                        enabled = pagerState.currentPage < slides.lastIndex,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(
                                    (pagerState.currentPage + 1).coerceAtMost(slides.lastIndex)
                                )
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.pptx_next_slide),
                            tint = if (pagerState.currentPage < slides.lastIndex) {
                                PresentationTextPrimary
                            } else {
                                PresentationTextSecondary.copy(alpha = 0.35f)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideEmbeddedImage(
    session: PptxSession,
    entryPath: String,
    maxHeightDp: Int = 220
) {
    var bitmap by remember(session, entryPath) {
        mutableStateOf<Bitmap?>(session.getCachedImage(entryPath))
    }

    LaunchedEffect(session, entryPath) {
        if (bitmap == null) {
            bitmap = session.loadImage(entryPath)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.pptx_slide_image_content_description),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeightDp.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp
            )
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
    session: PptxSession,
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

            if (slide.imageEntryPaths.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    slide.imageEntryPaths.forEach { imagePath ->
                        SlideEmbeddedImage(
                            session = session,
                            entryPath = imagePath
                        )
                    }
                }
            }

            if (slide.bodyParagraphs.isNotEmpty()) {
                if (!slide.title.isNullOrBlank() || slide.imageEntryPaths.isNotEmpty()) {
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
            } else if (slide.title.isNullOrBlank() && slide.imageEntryPaths.isEmpty()) {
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
