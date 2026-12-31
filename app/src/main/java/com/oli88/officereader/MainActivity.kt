package com.oli88.officereader

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oli88.officereader.data.FileRepository
import com.oli88.officereader.data.UserPreferencesRepository
import com.oli88.officereader.model.DocumentFile
import com.oli88.officereader.model.DocumentType
import com.oli88.officereader.model.ThemeMode
import com.oli88.officereader.ui.creator.PhotoToPdfScreen
import com.oli88.officereader.ui.home.HomeScreen
import com.oli88.officereader.ui.home.HomeViewModel
import com.oli88.officereader.ui.settings.SettingsScreen
import com.oli88.officereader.ui.theme.VeloDocTheme
import com.oli88.officereader.ui.viewer.DocxViewerScreen
import com.oli88.officereader.ui.viewer.OfficePlaceholderScreen
import com.oli88.officereader.ui.viewer.PdfViewerScreen
import com.oli88.officereader.ui.viewer.PptxViewerScreen
import com.oli88.officereader.ui.viewer.TextViewerScreen
import com.oli88.officereader.ui.viewer.XlsxViewerScreen
import com.oli88.officereader.util.AppLogger
import com.oli88.officereader.util.DocumentMimeTypes
import com.oli88.officereader.util.StoragePermissionHelper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var fileRepository: FileRepository
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var homeViewModel: HomeViewModel

    private var pendingExternalUri by mutableStateOf<Uri?>(null)
    private var activeDocument by mutableStateOf<DocumentFile?>(null)
    private var showSettings by mutableStateOf(false)
    private var showPhotoToPdf by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (BuildConfig.DEBUG) {
            AppLogger.installCrashHandler(applicationContext)
        }

        fileRepository = FileRepository(applicationContext)
        preferencesRepository = UserPreferencesRepository(applicationContext)
        homeViewModel = ViewModelProvider(
            this,
            HomeViewModel.Factory(fileRepository, preferencesRepository)
        )[HomeViewModel::class.java]

        homeViewModel.onPermissionStateChanged(
            StoragePermissionHelper.hasAllFilesAccess(this)
        )
        handleIncomingIntent(intent)

        setContent {
            val themeMode by preferencesRepository.themeMode.collectAsStateWithLifecycle(
                initialValue = ThemeMode.SYSTEM
            )
            val isDynamicColorEnabled by preferencesRepository.isDynamicColorEnabled
                .collectAsStateWithLifecycle(initialValue = true)

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT
                    ) { useDarkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT
                    ) { useDarkTheme }
                )
                onDispose {}
            }

            VeloDocTheme(
                darkTheme = useDarkTheme,
                dynamicColor = isDynamicColorEnabled
            ) {
                val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                val coroutineScope = rememberCoroutineScope()

                val legacyPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    homeViewModel.onPermissionStateChanged(granted)
                }

                val documentPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { selectedUri ->
                    if (selectedUri != null) {
                        coroutineScope.launch {
                            try {
                                showSettings = false
                                showPhotoToPdf = false
                                activeDocument = fileRepository.resolveDocumentFromUri(selectedUri)
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(
                                    getString(R.string.error_unable_to_open_file)
                                )
                            }
                        }
                    }
                }

                val externalUri = pendingExternalUri
                LaunchedEffect(externalUri) {
                    if (externalUri != null) {
                        try {
                            showSettings = false
                            showPhotoToPdf = false
                            activeDocument = fileRepository.resolveDocumentFromUri(externalUri)
                        } catch (_: Exception) {
                            snackbarHostState.showSnackbar(
                                getString(R.string.error_unable_to_open_file)
                            )
                        } finally {
                            pendingExternalUri = null
                        }
                    }
                }

                val openedDocument = activeDocument
                BackHandler(enabled = openedDocument != null || showSettings || showPhotoToPdf) {
                    when {
                        openedDocument != null -> activeDocument = null
                        showPhotoToPdf -> showPhotoToPdf = false
                        showSettings -> showSettings = false
                    }
                }

                when {
                    openedDocument != null -> {
                        val onBack = { activeDocument = null }
                        val isLegacy = DocumentMimeTypes.isLegacyOfficeFormat(openedDocument)

                        when (openedDocument.type) {
                            DocumentType.PDF -> PdfViewerScreen(
                                document = openedDocument,
                                preferencesRepository = preferencesRepository,
                                onNavigateBack = onBack
                            )
                            DocumentType.TEXT -> TextViewerScreen(
                                document = openedDocument,
                                preferencesRepository = preferencesRepository,
                                onNavigateBack = onBack
                            )
                            DocumentType.WORD -> if (isLegacy) {
                                OfficePlaceholderScreen(
                                    document = openedDocument,
                                    onNavigateBack = onBack
                                )
                            } else {
                                DocxViewerScreen(
                                    document = openedDocument,
                                    preferencesRepository = preferencesRepository,
                                    onNavigateBack = onBack
                                )
                            }
                            DocumentType.EXCEL -> if (isLegacy) {
                                OfficePlaceholderScreen(
                                    document = openedDocument,
                                    onNavigateBack = onBack
                                )
                            } else {
                                XlsxViewerScreen(
                                    document = openedDocument,
                                    preferencesRepository = preferencesRepository,
                                    onNavigateBack = onBack
                                )
                            }
                            DocumentType.POWERPOINT -> if (isLegacy) {
                                OfficePlaceholderScreen(
                                    document = openedDocument,
                                    onNavigateBack = onBack
                                )
                            } else {
                                PptxViewerScreen(
                                    document = openedDocument,
                                    preferencesRepository = preferencesRepository,
                                    onNavigateBack = onBack
                                )
                            }
                        }
                    }
                    showPhotoToPdf -> {
                        PhotoToPdfScreen(
                            onNavigateBack = { showPhotoToPdf = false },
                            onPdfCreatedAndOpen = { createdPdf ->
                                showPhotoToPdf = false
                                activeDocument = createdPdf
                            },
                            onRefreshLibrary = { homeViewModel.refresh(isPullToRefresh = false) }
                        )
                    }
                    showSettings -> {
                        SettingsScreen(
                            themeMode = themeMode,
                            isDynamicColorEnabled = isDynamicColorEnabled,
                            onThemeModeSelected = { mode ->
                                coroutineScope.launch {
                                    preferencesRepository.setThemeMode(mode)
                                }
                            },
                            onDynamicColorToggled = { enabled ->
                                coroutineScope.launch {
                                    preferencesRepository.setDynamicColorEnabled(enabled)
                                }
                            },
                            onNavigateBack = { showSettings = false }
                        )
                    }
                    else -> {
                        HomeScreen(
                            uiState = uiState,
                            snackbarHostState = snackbarHostState,
                            onSearchQueryChange = homeViewModel::onSearchQueryChange,
                            onFilterSelected = homeViewModel::onFilterSelected,
                            onResetFilters = homeViewModel::resetFilters,
                            onRefresh = { homeViewModel.refresh(isPullToRefresh = true) },
                            onRequestStoragePermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    startActivity(
                                        StoragePermissionHelper.createManageAllFilesIntent(this@MainActivity)
                                    )
                                } else {
                                    legacyPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                                }
                            },
                            onDocumentClick = { document ->
                                activeDocument = document
                            },
                            onTogglePin = homeViewModel::onTogglePin,
                            onOpenDocumentPicker = {
                                documentPickerLauncher.launch(DocumentMimeTypes.SUPPORTED_PICKER_MIME_TYPES)
                            },
                            onOpenPhotoToPdf = { showPhotoToPdf = true },
                            onOpenSettings = { showSettings = true }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::homeViewModel.isInitialized) {
            homeViewModel.onPermissionStateChanged(
                StoragePermissionHelper.hasAllFilesAccess(this)
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                pendingExternalUri = uri
            }
        }
    }
}
