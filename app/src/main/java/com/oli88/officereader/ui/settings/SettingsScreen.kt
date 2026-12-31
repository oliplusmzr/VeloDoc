package com.oli88.officereader.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oli88.officereader.BuildConfig
import com.oli88.officereader.R
import com.oli88.officereader.data.CacheManager
import com.oli88.officereader.model.ThemeMode
import com.oli88.officereader.util.AppLogger
import com.oli88.officereader.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    isDynamicColorEnabled: Boolean,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var cacheSizeBytes by remember { mutableLongStateOf(0L) }
    val appVersionName = remember(context) { resolveAppVersionName(context) }

    var showLogsDialog by remember { mutableStateOf(false) }
    var debugLogsContent by remember { mutableStateOf("") }

    val exportLogsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { targetUri ->
        if (targetUri != null) {
            coroutineScope.launch {
                val exported = withContext(Dispatchers.IO) {
                    try {
                        val content = AppLogger.readLogs().ifBlank {
                            appContext.getString(R.string.settings_logs_empty)
                        }
                        appContext.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                            OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                                writer.write(content)
                                writer.flush()
                            }
                        } != null
                    } catch (e: Exception) {
                        AppLogger.e("SettingsScreen", "Failed to export debug logs", e)
                        false
                    }
                }
                snackbarHostState.showSnackbar(
                    appContext.getString(
                        if (exported) R.string.settings_logs_exported_snackbar
                        else R.string.settings_logs_export_error_snackbar
                    )
                )
            }
        }
    }

    if (BuildConfig.DEBUG && showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = { Text(text = stringResource(R.string.settings_view_logs_title)) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    val displayText = debugLogsContent.ifBlank {
                        stringResource(R.string.settings_logs_empty)
                    }
                    SelectionContainer {
                        Text(
                            text = displayText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                if (debugLogsContent.isNotBlank()) {
                    TextButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(debugLogsContent))
                            showLogsDialog = false
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(
                                    appContext.getString(R.string.settings_logs_copied_snackbar)
                                )
                            }
                        }
                    ) {
                        Text(text = stringResource(R.string.settings_logs_copy_action))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogsDialog = false }) {
                    Text(text = stringResource(R.string.settings_logs_close_action))
                }
            }
        )
    }

    LaunchedEffect(Unit) {
        cacheSizeBytes = CacheManager.calculateCacheSizeBytes(context)
    }

    val formattedCacheSize = remember(cacheSizeBytes) {
        FileFormatters.formatFileSize(cacheSizeBytes)
    }

    val listItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            // Section 1: Appearance
            SettingsSectionHeader(title = stringResource(R.string.settings_section_appearance))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                val themeOptions = remember {
                    listOf(
                        ThemeMode.SYSTEM to R.string.settings_theme_system,
                        ThemeMode.LIGHT to R.string.settings_theme_light,
                        ThemeMode.DARK to R.string.settings_theme_dark
                    )
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { index, (mode, labelRes) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeSelected(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = themeOptions.size
                            )
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = {
                        Text(text = stringResource(R.string.settings_dynamic_color_title))
                    },
                    supportingContent = {
                        Text(text = stringResource(R.string.settings_dynamic_color_subtitle))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = isDynamicColorEnabled,
                            onCheckedChange = onDynamicColorToggled
                        )
                    },
                    colors = listItemColors,
                    modifier = Modifier.clickable {
                        onDynamicColorToggled(!isDynamicColorEnabled)
                    }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )

            // Section 2: Storage
            SettingsSectionHeader(title = stringResource(R.string.settings_section_storage))

            ListItem(
                headlineContent = {
                    Text(text = stringResource(R.string.settings_clear_cache_title))
                },
                supportingContent = {
                    Text(text = formattedCacheSize)
                },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                colors = listItemColors,
                modifier = Modifier.clickable {
                    coroutineScope.launch {
                        cacheSizeBytes = CacheManager.clearCache(context)
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.settings_cache_cleared_snackbar)
                        )
                    }
                }
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )

            // Section 3: About
            SettingsSectionHeader(title = stringResource(R.string.settings_section_about))

            ListItem(
                headlineContent = {
                    Text(text = stringResource(R.string.app_name))
                },
                supportingContent = {
                    Text(text = stringResource(R.string.settings_version_format, appVersionName))
                },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                colors = listItemColors
            )

            ListItem(
                headlineContent = {
                    Text(
                        text = stringResource(R.string.settings_privacy_badge),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                colors = listItemColors
            )

            // Section 4: Developer / Debug Logs (strictly Debug builds only)
            if (BuildConfig.DEBUG) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                SettingsSectionHeader(title = stringResource(R.string.settings_section_debug_logs))

                ListItem(
                    headlineContent = {
                        Text(text = stringResource(R.string.settings_view_logs_title))
                    },
                    supportingContent = {
                        Text(text = stringResource(R.string.settings_view_logs_subtitle))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    colors = listItemColors,
                    modifier = Modifier.clickable {
                        coroutineScope.launch {
                            debugLogsContent = AppLogger.readLogs()
                            showLogsDialog = true
                        }
                    }
                )

                ListItem(
                    headlineContent = {
                        Text(text = stringResource(R.string.settings_export_logs_title))
                    },
                    supportingContent = {
                        Text(text = stringResource(R.string.settings_export_logs_subtitle))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    colors = listItemColors,
                    modifier = Modifier.clickable {
                        exportLogsLauncher.launch(AppLogger.LOG_FILE_NAME)
                    }
                )

                ListItem(
                    headlineContent = {
                        Text(text = stringResource(R.string.settings_clear_logs_title))
                    },
                    supportingContent = {
                        Text(text = stringResource(R.string.settings_clear_logs_subtitle))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    colors = listItemColors,
                    modifier = Modifier.clickable {
                        coroutineScope.launch {
                            AppLogger.clearLogs()
                            debugLogsContent = ""
                            cacheSizeBytes = CacheManager.calculateCacheSizeBytes(appContext)
                            snackbarHostState.showSnackbar(
                                appContext.getString(R.string.settings_logs_cleared_snackbar)
                            )
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
    )
}

private fun resolveAppVersionName(context: Context): String {
    return try {
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        packageInfo.versionName ?: "1.0.0"
    } catch (_: Exception) {
        "1.0.0"
    }
}
