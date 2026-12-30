package com.example.ui.sheets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GrowzerThemeTokens
import com.example.ui.theme.JetBrainsMono
import com.example.userscripts.PendingUserscriptInstall
import com.example.userscripts.UserscriptMenuCommand
import com.example.userscripts.UserscriptParser
import com.example.userscripts.UserscriptPermission
import com.example.userscripts.UserscriptRecord
import com.example.userscripts.UserscriptRepoPreset
import com.example.userscripts.UserscriptSettings
import com.example.userscripts.UserscriptSourceType

private val USERSCRIPT_TABS = listOf(
    "Installed", "Discover", "Create/Edit", "Import", "Permissions", "Settings", "Updates"
)

@Composable
fun UserscriptsSheet(
    scripts: List<UserscriptRecord>,
    settings: UserscriptSettings,
    menuCommands: List<UserscriptMenuCommand>,
    isCheckingUpdates: Boolean,
    canNavigateBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onToggleScript: (String, Boolean) -> Unit,
    onDeleteScript: (String) -> Unit,
    onClearScriptStorage: (String) -> Unit,
    onExportScript: (UserscriptRecord) -> Unit,
    onSaveEditorScript: (editingId: String?, code: String) -> Unit,
    onImportFromUrl: (String) -> Unit,
    onImportRawCode: (String, UserscriptSourceType, String?) -> Unit,
    onOpenRepoUrl: (String) -> Unit,
    onTogglePermission: (scriptId: String, perm: UserscriptPermission, granted: Boolean) -> Unit,
    onUpdateSettings: ((UserscriptSettings) -> UserscriptSettings) -> Unit,
    onAddGlobalDisabledHost: (String) -> Unit,
    onRemoveGlobalDisabledHost: (String) -> Unit,
    onCheckAllUpdates: () -> Unit,
    onDownloadScriptUpdate: (UserscriptRecord) -> Unit,
    onRunMenuCommand: (UserscriptMenuCommand) -> Unit,
    onClose: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorCode by rememberSaveable { mutableStateOf(UserscriptParser.formatMetadataTemplate()) }
    var urlInput by rememberSaveable { mutableStateOf("") }
    var pasteInput by rememberSaveable { mutableStateOf("") }
    var disabledHostInput by rememberSaveable { mutableStateOf("") }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!content.isNullOrBlank()) {
                onImportRawCode(content, UserscriptSourceType.LOCAL_FILE, uri.lastPathSegment)
            }
        }
    }

    val filteredScripts = remember(scripts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) scripts
        else scripts.filter {
            it.metadata.name.lowercase().contains(q) ||
                it.metadata.description.lowercase().contains(q) ||
                it.metadata.matches.any { m -> m.lowercase().contains(q) }
        }
    }

    GrowzerOverlayScreen(
        title = "Userscripts",
        subtitle = "${scripts.count { it.enabled }} active · ${scripts.size} installed",
        canNavigateBack = canNavigateBack,
        onBack = onBack,
        onClose = onClose
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(USERSCRIPT_TABS.indices.toList()) { idx ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    label = { Text(USERSCRIPT_TABS[idx]) },
                    modifier = Modifier.testTag("userscripts_tab_$idx")
                )
            }
        }
        HorizontalDivider(color = colors.border.copy(alpha = 0.45f))

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                // 0. Installed
                0 -> {
                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Search installed scripts") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (menuCommands.isNotEmpty()) {
                        item {
                            GrowzerCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Active Page Script Commands", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                    menuCommands.forEach { cmd ->
                                        OutlinedButton(
                                            onClick = { onRunMenuCommand(cmd) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("${cmd.scriptName}: ${cmd.caption}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (filteredScripts.isEmpty()) {
                        item {
                            GrowzerCard {
                                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.Code, contentDescription = null, tint = colors.accent)
                                    Text("No Userscripts Installed", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                    Text(
                                        "Discover scripts on Greasy Fork, OpenUserJS, or ScriptCat, import a .user.js file, or create your own in the editor.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredScripts, key = { it.id }) { script ->
                            GrowzerCard(isHighlighted = script.enabled && script.lastError == null) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                script.metadata.name,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "v${script.metadata.version} · ${script.sourceType.label} · ${script.metadata.runAt.label}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                color = colors.textSecondary
                                            )
                                        }
                                        Switch(
                                            checked = script.enabled,
                                            onCheckedChange = { en -> onToggleScript(script.id, en) }
                                        )
                                    }
                                    if (script.metadata.description.isNotBlank()) {
                                        Text(script.metadata.description, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (!script.lastError.isNullOrBlank()) {
                                        Text("Last error: ${script.lastError}", style = MaterialTheme.typography.labelSmall, color = colors.danger)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(onClick = {
                                            editingId = script.id
                                            editorCode = script.code
                                            selectedTab = 2
                                        }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = "Edit script", tint = colors.accent)
                                        }
                                        IconButton(onClick = { onExportScript(script) }) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy script", tint = colors.textSecondary)
                                        }
                                        IconButton(onClick = { onClearScriptStorage(script.id) }) {
                                            Icon(Icons.Outlined.Storage, contentDescription = "Clear script storage", tint = colors.textSecondary)
                                        }
                                        IconButton(onClick = { onDeleteScript(script.id) }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete script", tint = colors.danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Discover
                1 -> {
                    item {
                        Text(
                            "Browse trusted repositories. Opening a .user.js link always prompts for permission review before installation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    items(UserscriptRepoPreset.ALL, key = { it.id }) { repo ->
                        GrowzerCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(repo.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                                    Text(repo.description, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = { onOpenRepoUrl(repo.url) }) {
                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Browse")
                                }
                            }
                        }
                    }
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Install from Direct .user.js URL", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                OutlinedTextField(
                                    value = urlInput,
                                    onValueChange = { urlInput = it },
                                    label = { Text("https://example.com/script.user.js") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        if (urlInput.isNotBlank()) {
                                            onImportFromUrl(urlInput)
                                            urlInput = ""
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("userscript_fetch_url_button")
                                ) {
                                    Text("Fetch & Review Script")
                                }
                            }
                        }
                    }
                }

                // 2. Create / Edit
                2 -> {
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        if (editingId == null) "Create New Script" else "Edit Installed Script",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.accent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = {
                                        editingId = null
                                        editorCode = UserscriptParser.formatMetadataTemplate()
                                    }) {
                                        Text("New Template")
                                    }
                                }
                                OutlinedTextField(
                                    value = editorCode,
                                    onValueChange = { editorCode = it },
                                    label = { Text("JavaScript (.user.js)") },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp)
                                )
                                Button(
                                    onClick = {
                                        onSaveEditorScript(editingId, editorCode)
                                        selectedTab = 0
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("userscript_save_editor_button")
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (editingId == null) "Review & Install Script" else "Save Changes")
                                }
                            }
                        }
                    }
                }

                // 3. Import
                3 -> {
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Import Local .user.js File", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                OutlinedButton(
                                    onClick = { openDocLauncher.launch(arrayOf("*/*")) },
                                    modifier = Modifier.fillMaxWidth().testTag("userscript_open_file_button")
                                ) {
                                    Icon(Icons.Outlined.FileOpen, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Choose .user.js from Device")
                                }
                            }
                        }
                    }
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Paste Raw Script", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                OutlinedTextField(
                                    value = pasteInput,
                                    onValueChange = { pasteInput = it },
                                    label = { Text("Paste // ==UserScript== code here") },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp)
                                )
                                Button(
                                    onClick = {
                                        if (pasteInput.isNotBlank()) {
                                            onImportRawCode(pasteInput, UserscriptSourceType.MANUAL, null)
                                            pasteInput = ""
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Parse & Review Permissions")
                                }
                            }
                        }
                    }
                }

                // 4. Permissions
                4 -> {
                    if (scripts.isEmpty()) {
                        item {
                            Text("Install a userscript to manage its granted permissions.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                    } else {
                        items(scripts, key = { it.id }) { script ->
                            GrowzerCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Security, contentDescription = null, tint = colors.accent)
                                        Spacer(Modifier.width(8.dp))
                                        Text(script.metadata.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                                    }
                                    val requested = script.metadata.permissions
                                    if (requested.isEmpty()) {
                                        Text("No special GM permissions requested.", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    } else {
                                        requested.forEach { perm ->
                                            val granted = perm in script.grantedPermissions
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                                Checkbox(
                                                    checked = granted,
                                                    onCheckedChange = { v -> onTogglePermission(script.id, perm, v) }
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        perm.label + if (perm.riskHigh) " (Sensitive)" else "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = if (perm.riskHigh) colors.warning else colors.textPrimary
                                                    )
                                                    Text(perm.description, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Global Execution Settings
                5 -> {
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Global Execution Controls", style = MaterialTheme.typography.titleSmall, color = colors.accent)
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Enable Userscripts Engine", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                        Text("Master toggle for all installed scripts", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    }
                                    Switch(
                                        checked = settings.globalEnabled,
                                        onCheckedChange = { v -> onUpdateSettings { it.copy(globalEnabled = v) } }
                                    )
                                }
                                HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Strict Permission Checks", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                        Text("Block GM API calls not explicitly granted", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    }
                                    Switch(
                                        checked = settings.strictPermissionChecks,
                                        onCheckedChange = { v -> onUpdateSettings { it.copy(strictPermissionChecks = v) } }
                                    )
                                }
                                HorizontalDivider(color = colors.border.copy(alpha = 0.45f))
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Allow on Internal Pages", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                        Text("Keep off unless debugging local pages", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    }
                                    Switch(
                                        checked = settings.allowOnInternalPages,
                                        onCheckedChange = { v -> onUpdateSettings { it.copy(allowOnInternalPages = v) } }
                                    )
                                }
                            }
                        }
                    }
                    item {
                        GrowzerCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Global Disabled Hosts", style = MaterialTheme.typography.titleSmall, color = colors.warning)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = disabledHostInput,
                                        onValueChange = { disabledHostInput = it },
                                        label = { Text("bank.example.com") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(onClick = {
                                        if (disabledHostInput.isNotBlank()) {
                                            onAddGlobalDisabledHost(disabledHostInput)
                                            disabledHostInput = ""
                                        }
                                    }) { Text("Add") }
                                }
                                settings.disabledHosts.sorted().forEach { host ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text(host, style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono), modifier = Modifier.weight(1f))
                                        IconButton(onClick = { onRemoveGlobalDisabledHost(host) }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove $host")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Updates
                6 -> {
                    item {
                        Button(
                            onClick = onCheckAllUpdates,
                            enabled = !isCheckingUpdates && scripts.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().testTag("userscript_check_updates_button")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isCheckingUpdates) "Checking..." else "Check All Scripts for Updates")
                        }
                    }
                    items(scripts, key = { it.id }) { script ->
                        GrowzerCard(isHighlighted = script.availableVersion != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(script.metadata.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                                    Text(
                                        if (script.availableVersion != null) {
                                            "Installed v${script.metadata.version} → Available v${script.availableVersion}"
                                        } else {
                                            "Installed v${script.metadata.version} · Up to date"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = if (script.availableVersion != null) colors.accent else colors.textSecondary
                                    )
                                }
                                if (script.availableVersion != null) {
                                    Button(onClick = { onDownloadScriptUpdate(script) }) {
                                        Text("Update")
                                    }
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
fun UserscriptInstallDialog(
    pending: PendingUserscriptInstall,
    onConfirm: (Set<UserscriptPermission>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = GrowzerThemeTokens.colors
    val requested = pending.metadata.permissions
    var selectedPerms by remember(pending) { mutableStateOf(requested) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = colors.warning) },
        title = { Text(if (pending.isUpdateForScriptId != null) "Review Script Update" else "Install Userscript?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pending.metadata.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                Text(
                    "v${pending.metadata.version} · ${pending.sourceType.label} · ${pending.metadata.runAt.label}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = colors.textSecondary
                )
                if (pending.metadata.description.isNotBlank()) {
                    Text(pending.metadata.description, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
                Text(
                    "Matches: ${(pending.metadata.matches + pending.metadata.includes).take(3).joinToString(", ").ifBlank { "None" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                if (requested.isNotEmpty()) {
                    Text("Approve Permissions:", style = MaterialTheme.typography.labelMedium, color = colors.warning)
                    requested.forEach { perm ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = perm in selectedPerms,
                                onCheckedChange = { checked ->
                                    selectedPerms = if (checked) selectedPerms + perm else selectedPerms - perm
                                }
                            )
                            Text(perm.label, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                        }
                    }
                }
                Text(
                    "Only install scripts from authors you trust.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.warning
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedPerms) },
                modifier = Modifier.testTag("userscript_confirm_install")
            ) {
                Text(if (pending.isUpdateForScriptId != null) "Apply Update" else "Install & Enable")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
