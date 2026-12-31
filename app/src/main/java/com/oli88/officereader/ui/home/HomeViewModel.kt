package com.oli88.officereader.ui.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.oli88.officereader.data.FileRepository
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class HomeUiState(
    val documents: List<DocumentFile> = emptyList(),
    val pinnedUris: Set<String> = emptySet(),
    val totalDocumentCount: Int = 0,
    val searchQuery: String = "",
    val selectedFilter: DocumentFilter = DocumentFilter.ALL,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val hasStoragePermission: Boolean = false
)

class HomeViewModel(
    private val fileRepository: FileRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val allDocuments = MutableStateFlow<List<DocumentFile>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    private val selectedFilter = MutableStateFlow(DocumentFilter.ALL)
    private val isLoading = MutableStateFlow(true)
    private val isRefreshing = MutableStateFlow(false)
    private val hasStoragePermission = MutableStateFlow(false)

    private var loadJob: Job? = null

    private val filteredDocuments = combine(
        allDocuments,
        preferencesRepository.pinnedDocumentUris,
        searchQuery,
        selectedFilter
    ) { docs, pinnedUris, query, filter ->
        val trimmedQuery = query.trim()
        val targetType = filter.documentType
        val matching = if (trimmedQuery.isEmpty() && targetType == null) {
            docs
        } else {
            docs.filter { doc ->
                val matchesType = targetType == null || doc.type == targetType
                val matchesQuery = trimmedQuery.isEmpty() ||
                    doc.name.contains(trimmedQuery, ignoreCase = true)
                matchesType && matchesQuery
            }
        }

        if (pinnedUris.isEmpty()) {
            matching
        } else {
            val (pinned, unpinned) = matching.partition { it.uriString in pinnedUris }
            pinned + unpinned
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<HomeUiState> = combine(
        filteredDocuments,
        preferencesRepository.pinnedDocumentUris,
        allDocuments,
        searchQuery,
        selectedFilter,
        isLoading,
        isRefreshing,
        hasStoragePermission
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val filtered = values[0] as List<DocumentFile>
        @Suppress("UNCHECKED_CAST")
        val pinned = values[1] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val total = (values[2] as List<DocumentFile>).size
        val query = values[3] as String
        val filter = values[4] as DocumentFilter
        val loading = values[5] as Boolean
        val refreshing = values[6] as Boolean
        val permissionGranted = values[7] as Boolean

        HomeUiState(
            documents = filtered,
            pinnedUris = pinned,
            totalDocumentCount = total,
            searchQuery = query,
            selectedFilter = filter,
            isLoading = loading,
            isRefreshing = refreshing,
            hasStoragePermission = permissionGranted
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    fun onPermissionStateChanged(granted: Boolean) {
        val previouslyGranted = hasStoragePermission.value
        hasStoragePermission.value = granted
        if (granted && (!previouslyGranted || allDocuments.value.isEmpty())) {
            refresh(isPullToRefresh = false)
        } else if (!granted && isLoading.value) {
            refresh(isPullToRefresh = false)
        }
    }

    fun refresh(isPullToRefresh: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (isPullToRefresh) {
                isRefreshing.value = true
            } else if (allDocuments.value.isEmpty()) {
                isLoading.value = true
            }

            try {
                allDocuments.value = fileRepository.loadDocuments()
            } finally {
                isLoading.value = false
                isRefreshing.value = false
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun onFilterSelected(filter: DocumentFilter) {
        selectedFilter.value = filter
    }

    fun resetFilters() {
        searchQuery.value = ""
        selectedFilter.value = DocumentFilter.ALL
    }

    fun onTogglePin(document: DocumentFile) {
        viewModelScope.launch {
            preferencesRepository.togglePinnedDocument(document.uriString)
        }
    }

    override fun onCleared() {
        loadJob?.cancel()
        loadJob = null
        super.onCleared()
    }

    class Factory(
        private val fileRepository: FileRepository,
        private val preferencesRepository: UserPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                return HomeViewModel(fileRepository, preferencesRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
