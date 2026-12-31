package com.oli88.officereader.ui.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oli88.officereader.R
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.ui.viewer.components.RememberReadingPositionEffect
import com.oli88.officereader.util.IoCleanupScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2.25f

// GPU-composited inversion matrix: maps white (255) -> OLED black (0) and black (0) -> soft gray (224).
private val OledNightModeColorFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -0.88f, 0f, 0f, 0f, 224f,
            0f, -0.88f, 0f, 0f, 224f,
            0f, 0f, -0.88f, 0f, 224f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private val OledViewportBackground = Color(0xFF0A0A0A)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    document: DocumentFile,
    preferencesRepository: UserPreferencesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val isNightMode by preferencesRepository.isPdfNightModeEnabled.collectAsStateWithLifecycle(
        initialValue = false
    )

    var openResult by remember(document.uriString) { mutableStateOf<PdfOpenResult?>(null) }

    LaunchedEffect(document.uriString) {
        val result = PdfDocumentSession.open(
            contentResolver = appContext.contentResolver,
            uri = Uri.parse(document.uriString)
        )
        if (!coroutineContext.isActive) {
            if (result is PdfOpenResult.Success) {
                withContext(NonCancellable) { result.session.close() }
            }
            return@LaunchedEffect
        }
        openResult = result
    }

    val activeSession = (openResult as? PdfOpenResult.Success)?.session

    RememberReadingPositionEffect(
        documentKey = document.uriString,
        listState = listState,
        itemCount = activeSession?.pageCount ?: 0,
        isContentReady = activeSession != null && activeSession.pageCount > 0,
        preferencesRepository = preferencesRepository
    )

    DisposableEffect(activeSession) {
        onDispose {
            if (activeSession != null) {
                IoCleanupScope.scope.launch {
                    activeSession.close()
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (isNightMode) OledViewportBackground else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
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
                            coroutineScope.launch {
                                preferencesRepository.setPdfNightModeEnabled(!isNightMode)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (isNightMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = stringResource(
                                if (isNightMode) R.string.pdf_night_mode_disable
                                else R.string.pdf_night_mode_enable
                            )
                        )
                    }

                    val totalPages = activeSession?.pageCount ?: 0
                    if (totalPages > 0) {
                        PdfPageIndicatorPill(
                            listState = listState,
                            totalPages = totalPages
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(
                    if (isNightMode) OledViewportBackground
                    else MaterialTheme.colorScheme.surfaceContainerLow
                )
        ) {
            when (val state = openResult) {
                null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                PdfOpenResult.PasswordProtected -> {
                    PdfStatusMessage(
                        message = stringResource(R.string.pdf_error_protected),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                PdfOpenResult.Error -> {
                    PdfStatusMessage(
                        message = stringResource(R.string.pdf_error_load_failed),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                is PdfOpenResult.Success -> {
                    val session = state.session
                    if (session.pageCount == 0) {
                        PdfStatusMessage(
                            message = stringResource(R.string.pdf_empty_document),
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        ZoomablePdfPageList(
                            session = session,
                            listState = listState,
                            isNightMode = isNightMode,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePdfPageList(
    session: PdfDocumentSession,
    listState: LazyListState,
    isNightMode: Boolean,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(MIN_ZOOM) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var renderWidthPx by remember { mutableIntStateOf(0) }
    val isZoomed by remember { derivedStateOf { scale > MIN_ZOOM } }

    fun clampOffset(rawOffset: Offset, currentScale: Float): Offset {
        if (currentScale <= MIN_ZOOM || viewportSize == IntSize.Zero) return Offset.Zero
        val maxX = (viewportSize.width * (currentScale - 1f)) / 2f
        val maxY = (viewportSize.height * (currentScale - 1f)) / 2f
        return Offset(
            x = rawOffset.x.coerceIn(-maxX, maxX),
            y = rawOffset.y.coerceIn(-maxY, maxY)
        )
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { size ->
                viewportSize = size
                if (size.width > 0) {
                    // Render at 1.5x viewport width for crisp text when zooming, capped internally.
                    renderWidthPx = (size.width * 1.5f).toInt()
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > MIN_ZOOM) {
                            scale = MIN_ZOOM
                            offset = Offset.Zero
                        } else {
                            scale = DOUBLE_TAP_ZOOM
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > MIN_ZOOM) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()

                            val newScale = (scale * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val newOffset = clampOffset(offset + panChange, newScale)

                            if (newScale != scale || newOffset != offset) {
                                scale = newScale
                                offset = newOffset
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        LazyColumn(
            state = listState,
            userScrollEnabled = !isZoomed,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        ) {
            items(
                count = session.pageCount,
                key = { pageIndex -> pageIndex },
                contentType = { "pdf_page" }
            ) { pageIndex ->
                PdfPageItem(
                    session = session,
                    pageIndex = pageIndex,
                    targetWidthPx = renderWidthPx,
                    isNightMode = isNightMode
                )
            }
        }
    }
}

@Composable
private fun PdfPageItem(
    session: PdfDocumentSession,
    pageIndex: Int,
    targetWidthPx: Int,
    isNightMode: Boolean
) {
    var bitmap by remember(session, pageIndex) {
        mutableStateOf<Bitmap?>(session.getCachedPage(pageIndex))
    }
    var aspectRatio by remember(session, pageIndex) {
        mutableFloatStateOf(session.getAspectRatio(pageIndex))
    }

    LaunchedEffect(session, pageIndex, targetWidthPx) {
        if (targetWidthPx > 0 && bitmap == null) {
            val rendered = session.renderPage(pageIndex, targetWidthPx)
            if (rendered != null) {
                aspectRatio = session.getAspectRatio(pageIndex)
                bitmap = rendered
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio),
        shape = RoundedCornerShape(4.dp),
        color = if (isNightMode) Color.Black else Color.White,
        shadowElevation = if (isNightMode) 0.dp else 2.dp
    ) {
        val currentBitmap = bitmap
        if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.pdf_page_content_description, pageIndex + 1),
                contentScale = ContentScale.FillWidth,
                colorFilter = if (isNightMode) OledNightModeColorFilter else null,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
            }
        }
    }
}

@Composable
private fun PdfPageIndicatorPill(
    listState: LazyListState,
    totalPages: Int
) {
    val currentPageNumber by remember(totalPages) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.padding(end = 12.dp)
    ) {
        Text(
            text = stringResource(
                R.string.pdf_page_indicator,
                currentPageNumber,
                totalPages
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PdfStatusMessage(
    message: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.padding(horizontal = 32.dp)
    )
}
