package com.oli88.officereader.ui.home

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.oli88.officereader.R
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentFilter
import com.oli88.officereader.model.DocumentType
import com.oli88.officereader.ui.home.components.DocumentListItem
import com.oli88.officereader.ui.home.components.DocumentSearchBar
import com.oli88.officereader.ui.home.components.EmptyDocumentsState
import com.oli88.officereader.ui.home.components.FilterChipRow
import com.oli88.officereader.ui.home.components.StoragePermissionCard
import com.oli88.officereader.ui.theme.VeloDocTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    snackbarHostState: SnackbarHostState,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (DocumentFilter) -> Unit,
    onResetFilters: () -> Unit,
    onRefresh: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onDocumentClick: (DocumentFile) -> Unit,
    onTogglePin: (DocumentFile) -> Unit,
    onOpenDocumentPicker: () -> Unit,
    onOpenPhotoToPdf: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = onOpenPhotoToPdf,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.photo_to_pdf_fab_content_description)
                    )
                }

                FloatingActionButton(
                    onClick = onOpenDocumentPicker,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.fab_open_document_content_description)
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )

                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.settings_content_description),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            DocumentSearchBar(
                query = uiState.searchQuery,
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            FilterChipRow(
                selectedFilter = uiState.selectedFilter,
                onFilterSelected = onFilterSelected
            )

            if (!uiState.hasStoragePermission) {
                Spacer(modifier = Modifier.height(10.dp))
                StoragePermissionCard(
                    onGrantClick = onRequestStoragePermission,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            if (uiState.isLoading && uiState.totalDocumentCount == 0) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(4.dp))
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (!uiState.isLoading && uiState.documents.isEmpty()) {
                    EmptyDocumentsState(
                        hasActiveFilter = uiState.searchQuery.isNotBlank() ||
                            uiState.selectedFilter != DocumentFilter.ALL,
                        onResetFilters = onResetFilters,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 140.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.documents,
                            key = { _, document -> document.id },
                            contentType = { _, document -> document.type }
                        ) { index, document ->
                            DocumentListItem(
                                document = document,
                                isPinned = document.uriString in uiState.pinnedUris,
                                onClick = onDocumentClick,
                                onTogglePin = onTogglePin
                            )
                            if (index < uiState.documents.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    val sampleDocs = remember {
        listOf(
            DocumentFile(
                id = "1",
                name = "Annual_Report_2026.pdf",
                sizeBytes = 3_450_000L,
                lastModifiedMillis = System.currentTimeMillis(),
                type = DocumentType.PDF,
                uriString = "content://media/external/file/1"
            ),
            DocumentFile(
                id = "2",
                name = "Notes.txt",
                sizeBytes = 12_400L,
                lastModifiedMillis = System.currentTimeMillis() - 86_400_000L,
                type = DocumentType.TEXT,
                uriString = "content://media/external/file/2"
            )
        )
    }
    VeloDocTheme(darkTheme = false, dynamicColor = false) {
        HomeScreen(
            uiState = HomeUiState(
                documents = sampleDocs,
                pinnedUris = setOf("content://media/external/file/1"),
                totalDocumentCount = sampleDocs.size,
                isLoading = false,
                hasStoragePermission = false
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onSearchQueryChange = {},
            onFilterSelected = {},
            onResetFilters = {},
            onRefresh = {},
            onRequestStoragePermission = {},
            onDocumentClick = {},
            onTogglePin = {},
            onOpenDocumentPicker = {},
            onOpenPhotoToPdf = {},
            onOpenSettings = {}
        )
    }
}
