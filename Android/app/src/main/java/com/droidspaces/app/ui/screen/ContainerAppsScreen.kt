// SPDX-License-Identifier: GPL-3.0-or-later
package com.droidspaces.app.ui.screen

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.droidspaces.app.R
import com.droidspaces.app.ui.component.DialogDismissButton
import com.droidspaces.app.ui.component.DialogFooterRow
import com.droidspaces.app.ui.component.DsDialog
import com.droidspaces.app.ui.component.DsMenuTheme
import com.droidspaces.app.ui.component.DsRadioRow
import com.droidspaces.app.ui.component.DsSearchBar
import com.droidspaces.app.ui.component.DsSnackbarHost
import com.droidspaces.app.ui.component.EmptyState
import com.droidspaces.app.ui.component.dsMenuBorder
import com.droidspaces.app.ui.theme.JetBrainsMono
import com.droidspaces.app.ui.util.FullScreenLoading
import com.droidspaces.app.ui.util.LoadingIndicator
import com.droidspaces.app.ui.util.LoadingSize
import com.droidspaces.app.ui.util.rememberClearFocus
import com.droidspaces.app.ui.util.showError
import com.droidspaces.app.ui.util.showSuccess
import com.droidspaces.app.util.AnlandUtils
import com.droidspaces.app.util.ContainerAppEntry
import com.droidspaces.app.util.ContainerAppsManager
import com.droidspaces.app.util.ContainerOSInfoManager
import com.droidspaces.app.util.ContainerUsersManager
import kotlinx.coroutines.launch

private enum class AppCategoryFilter(val labelRes: Int) {
    ALL(R.string.apps_filter_all),
    NETWORK_OFFICE(R.string.apps_filter_network),
    DEV_UTILITY(R.string.apps_filter_tools),
    SYSTEM(R.string.apps_filter_system),
}

private fun ContainerAppEntry.matchesFilter(filter: AppCategoryFilter): Boolean = when (filter) {
    AppCategoryFilter.ALL -> true
    AppCategoryFilter.NETWORK_OFFICE -> categories.any {
        it in setOf("Network", "WebBrowser", "Office", "AudioVideo", "Graphics", "Education")
    }
    AppCategoryFilter.DEV_UTILITY -> categories.any {
        it in setOf("Development", "Utility", "TextEditor", "Archiving", "Compression", "FileTools")
    }
    AppCategoryFilter.SYSTEM -> categories.any {
        it in setOf("System", "Settings", "TerminalEmulator", "FileManager", "Monitor")
    }
}

private fun fallbackIconFor(app: ContainerAppEntry): ImageVector {
    val idLower = app.id.lowercase()
    return when {
        app.terminal || "konsole" in idLower || "terminal" in idLower || "TerminalEmulator" in app.categories ->
            Icons.Default.Terminal
        "chrome" in idLower || "firefox" in idLower || "WebBrowser" in app.categories || "Network" in app.categories ->
            Icons.Default.Language
        "dolphin" in idLower || "files" in idLower || "FileManager" in app.categories ->
            Icons.Default.Folder
        "kate" in idLower || "kwrite" in idLower || "TextEditor" in app.categories ->
            Icons.Default.Edit
        "Development" in app.categories ->
            Icons.Default.Code
        "Settings" in app.categories || "System" in app.categories ->
            Icons.Default.Settings
        else -> Icons.Default.Apps
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContainerAppsScreen(
    containerName: String,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clearFocus = rememberClearFocus()

    var users by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedUser by remember { mutableStateOf("") }
    var showUserDialog by remember { mutableStateOf(false) }

    var apps by remember { mutableStateOf<List<ContainerAppEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var launchingId by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(AppCategoryFilter.ALL) }
    var inspectApp by remember { mutableStateOf<ContainerAppEntry?>(null) }

    val osInfo = remember(containerName) { ContainerOSInfoManager.getCachedOSInfo(containerName, context) }
    val isAnlandV6 = osInfo?.anlandV6 == true

    fun loadApps(user: String, useCache: Boolean) {
        scope.launch {
            isLoading = true
            apps = ContainerAppsManager.listApps(containerName, user, useCache = useCache)
            isLoading = false
        }
    }

    LaunchedEffect(containerName) {
        isLoading = true
        val fetchedUsers = ContainerUsersManager.getUsers(containerName, useCache = true)
        users = fetchedUsers + "root"
        val defaultUser = fetchedUsers.firstOrNull() ?: "root"
        selectedUser = defaultUser
        apps = ContainerAppsManager.listApps(containerName, defaultUser, useCache = true)
        isLoading = false
    }

    fun launch(app: ContainerAppEntry) {
        if (launchingId != null) return
        clearFocus()
        launchingId = app.id
        scope.launch {
            val result = ContainerAppsManager.launchApp(
                containerName = containerName,
                user = selectedUser,
                exec = app.exec,
                terminal = app.terminal,
            )
            launchingId = null
            if (result.isSuccess) {
                scope.showSuccess(snackbarHostState, context.getString(R.string.apps_launched, app.name))
            } else {
                val msg = result.exceptionOrNull()?.message.orEmpty()
                scope.showError(
                    snackbarHostState,
                    if (msg.isNotBlank()) "${context.getString(R.string.apps_launch_failed, app.name)}: $msg"
                    else context.getString(R.string.apps_launch_failed, app.name)
                )
            }
        }
    }

    val counts = remember(apps) {
        AppCategoryFilter.entries.associateWith { filter -> apps.count { it.matchesFilter(filter) } }
    }

    val displayedApps = remember(apps, searchQuery, selectedFilter) {
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            apps.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.comment.contains(q, ignoreCase = true) ||
                    it.id.contains(q, ignoreCase = true) ||
                    it.exec.contains(q, ignoreCase = true)
            }
        } else {
            apps.filter { it.matchesFilter(selectedFilter) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = context.getString(R.string.apps_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = containerName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = context.getString(R.string.back))
                    }
                },
                actions = {
                    if (isAnlandV6) {
                        IconButton(onClick = {
                            if (!AnlandUtils.launchV6(context)) {
                                scope.showError(snackbarHostState, context.getString(R.string.anland_v6_not_installed))
                            }
                        }) {
                            Icon(
                                Icons.Default.DesktopWindows,
                                contentDescription = context.getString(R.string.anland_v6_option)
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (selectedUser.isNotEmpty()) loadApps(selectedUser, useCache = false) },
                        enabled = !isLoading
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = context.getString(R.string.refresh))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                )
            )
        },
        snackbarHost = { DsSnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (isLoading) {
                FullScreenLoading(message = context.getString(R.string.apps_loading))
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    DsSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = context.getString(R.string.apps_search_placeholder),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    )

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectedUser.isNotEmpty()) {
                            item(key = "user_selector") {
                                FilterChip(
                                    selected = true,
                                    onClick = { if (users.size > 1) showUserDialog = true },
                                    leadingIcon = {
                                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = {
                                        Text(selectedUser, style = MaterialTheme.typography.labelLarge)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        selected = true,
                                        enabled = true,
                                        selectedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                    )
                                )
                            }
                        }

                        items(AppCategoryFilter.entries) { filter ->
                            val isSelected = selectedFilter == filter && searchQuery.isBlank()
                            val count = counts[filter] ?: 0
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    clearFocus()
                                    selectedFilter = filter
                                },
                                label = {
                                    Text("${context.getString(filter.labelRes)} ($count)", style = MaterialTheme.typography.labelLarge)
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    selected = isSelected,
                                    enabled = true,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    selectedBorderColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    if (displayedApps.isEmpty()) {
                        EmptyState(
                            icon = Icons.Default.Apps,
                            title = context.getString(R.string.apps_empty_title),
                            description = context.getString(R.string.apps_empty_description),
                            modifier = Modifier.weight(1f),
                            onRetry = { if (selectedUser.isNotEmpty()) loadApps(selectedUser, useCache = false) }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(displayedApps, key = { it.id }) { app ->
                                ContainerAppCard(
                                    containerName = containerName,
                                    app = app,
                                    isLaunching = launchingId == app.id,
                                    onLaunch = { launch(app) },
                                    onPinShortcut = { bmp ->
                                        val ok = ContainerAppsManager.pinShortcut(context, containerName, selectedUser, app, bmp)
                                        if (ok) {
                                            scope.showSuccess(snackbarHostState, context.getString(R.string.apps_shortcut_requested, app.name))
                                        } else {
                                            scope.showError(snackbarHostState, context.getString(R.string.apps_shortcut_unsupported))
                                        }
                                    },
                                    onInspect = { inspectApp = app }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUserDialog) {
        DsDialog(
            onDismiss = { showUserDialog = false },
            footer = { DialogDismissButton(context.getString(R.string.close), onDismiss = { showUserDialog = false }) }
        ) {
            Text(
                text = context.getString(R.string.apps_select_user),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            users.forEach { user ->
                DsRadioRow(
                    label = user,
                    selected = user == selectedUser,
                    onClick = {
                        showUserDialog = false
                        if (user != selectedUser) {
                            selectedUser = user
                            loadApps(user, useCache = true)
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    inspectApp?.let { app ->
        DsDialog(
            onDismiss = { inspectApp = null },
            footer = {
                DialogFooterRow(
                    dismissLabel = context.getString(R.string.close),
                    confirmLabel = context.getString(R.string.launch_anland_window),
                    onDismiss = { inspectApp = null },
                    onConfirm = {
                        inspectApp = null
                        launch(app)
                    }
                )
            }
        ) {
            Text(
                text = app.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (app.comment.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = app.comment,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(Modifier.height(12.dp))
            Text(
                text = context.getString(R.string.apps_detail_command),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = app.exec,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMono,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = context.getString(R.string.apps_detail_file),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = app.desktopFile,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ContainerAppCard(
    containerName: String,
    app: ContainerAppEntry,
    isLaunching: Boolean,
    onLaunch: () -> Unit,
    onPinShortcut: (Bitmap?) -> Unit,
    onInspect: () -> Unit,
) {
    val context = LocalContext.current
    var iconBitmap by remember(containerName, app.iconName) { mutableStateOf<Bitmap?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(containerName, app.iconName) {
        if (app.iconName.isNotBlank()) {
            iconBitmap = ContainerAppsManager.loadIconBitmap(containerName, app.iconName)
        }
    }

    val cardShape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable(enabled = !isLaunching, onClick = onLaunch),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    val bmp = iconBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = app.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(30.dp)
                        )
                    } else {
                        Icon(
                            imageVector = fallbackIconFor(app),
                            contentDescription = app.name,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = app.comment.ifBlank { app.exec }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                onClick = onLaunch,
                enabled = !isLaunching,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.height(32.dp).clip(RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isLaunching) {
                        LoadingIndicator(size = LoadingSize.Small, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = context.getString(R.string.launch_anland_window),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = context.getString(R.string.apps_more_options),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DsMenuTheme {
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.dsMenuBorder(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        DropdownMenuItem(
                            text = { Text(context.getString(R.string.apps_pin_to_home)) },
                            leadingIcon = { Icon(Icons.Default.AddToHomeScreen, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onPinShortcut(iconBitmap)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(context.getString(R.string.apps_details)) },
                            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onInspect()
                            }
                        )
                    }
                }
            }
        }
    }
}
