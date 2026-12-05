package runee.`fun`.keyboard.ui.screens

import androidx.compose.ui.res.stringResource
import runee.`fun`.keyboard.R

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.data.DictionaryEngine
import runee.`fun`.keyboard.data.SecretVault
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import runee.`fun`.keyboard.data.TotpGenerator
import kotlinx.coroutines.delay
import runee.`fun`.keyboard.model.KeyboardSettings
import runee.`fun`.keyboard.model.PersonalDictionaryEntry

@Composable
fun DictionaryScreen(
    settings: KeyboardSettings,
    dictionary: List<PersonalDictionaryEntry>,
    folders: List<String> = emptyList(),
    onUpsertEntry: (word: String, shortcut: String, language: String, existingId: String?, folder: String, secretCipher: String?, email: String, website: String, frasaPhrase: String?) -> Unit,
    onRestoreEntries: (entryIds: Set<String>) -> Unit = {},
    onRegenerateShortcuts: () -> Unit = {},
    onCreateFolder: (folderPath: String) -> Unit = {},
    onRenameFolder: (oldPath: String, newName: String) -> Unit = { _, _ -> },
    onDeleteItems: (entryIds: Set<String>, folderPaths: Set<String>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var dictSearchQuery by rememberSaveable { mutableStateOf("") }
    var currentFolderPath by rememberSaveable { mutableStateOf("") }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedEntryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showAddDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<PersonalDictionaryEntry?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renamingFolderPath by remember { mutableStateOf<String?>(null) }
    var deleteRequest by remember { mutableStateOf<Pair<Set<String>, Set<String>>?>(null) }
    // Frasa yang sedang dilihat: judul (kata pertama) + frasa penuh. Null jika dialog tertutup.
    var viewingPhrase by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun clearSelection() {
        selectionMode = false
        selectedEntryIds = emptySet()
        selectedFolderPaths = emptySet()
    }

    BackHandler(enabled = selectionMode || currentFolderPath.isNotEmpty()) {
        when {
            selectionMode -> clearSelection()
            currentFolderPath.isNotEmpty() -> {
                currentFolderPath = ""
            }
        }
    }

    val allOrderedFolders = remember(folders, dictionary) {
        SettingsRepository.normalizeOrderedFolders(folders, dictionary)
    }
    val activeEntriesAll = remember(dictionary) {
        dictionary.filter { !it.deleted }
    }
    val inTrashFolder = currentFolderPath == SettingsRepository.FOLDER_SAMPAH

    val q = dictSearchQuery.trim().lowercase()
    val isSearching = q.isNotEmpty()

    // Flat folders only: shown at Utama (root) or during global search; never nested inside another folder
    val visibleFolders = remember(allOrderedFolders, currentFolderPath, q, isSearching) {
        when {
            isSearching -> allOrderedFolders.filter { it.lowercase().contains(q) }
            currentFolderPath.isEmpty() -> allOrderedFolders
            else -> emptyList()
        }
    }

    // Entries visible in current folder (or global search across all folders), shortcut-bearing entries first.
    // Entri A2F/Kredensial dengan website diurutkan menurut domain utama (google.com -> "google"), lalu kata.
    val visibleEntries = remember(activeEntriesAll, currentFolderPath, q, isSearching) {
        val comparator = compareByDescending<PersonalDictionaryEntry> { it.shortcut.isNotBlank() }
            .thenBy { if (SettingsRepository.mainDomainSortKey(it).isEmpty()) 1 else 0 }
            .thenBy { SettingsRepository.mainDomainSortKey(it) }
            .thenBy { it.word.lowercase() }
        if (isSearching) {
            // Mengetik nama folder persis (mis. "num") menampilkan semua entri folder itu.
            val exactFolder = allOrderedFolders.firstOrNull { it.lowercase() == q }
            activeEntriesAll
                .filter { entry ->
                    val norm = SettingsRepository.normalizeFolderPath(entry.folder)
                    norm != SettingsRepository.FOLDER_SAMPAH && (
                        (exactFolder != null && norm == exactFolder) ||
                            entry.word.lowercase().contains(q) ||
                            entry.shortcut.lowercase().contains(q) ||
                            entry.folder.lowercase().contains(q)
                        )
                }
                .sortedWith(comparator)
        } else {
            activeEntriesAll
                .filter { entry ->
                    SettingsRepository.normalizeFolderPath(entry.folder) == currentFolderPath
                }
                .sortedWith(comparator)
        }
    }

    val frasaGridMode = !isSearching && SettingsRepository.normalizeFolderPath(currentFolderPath) == SettingsRepository.FOLDER_FRASA

    val folderEntryCountMap = remember(allOrderedFolders, activeEntriesAll) {
        allOrderedFolders.associateWith { folderName ->
            activeEntriesAll.count {
                SettingsRepository.normalizeFolderPath(it.folder) == folderName
            }
        }
    }

    val selectableFolders = remember(visibleFolders) {
        visibleFolders.filterNot { SettingsRepository.isPrimaryFolder(it) }
    }
    val totalCount = activeEntriesAll.size
    val totalSelectedCount = selectedEntryIds.size + selectedFolderPaths.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .testTag("dictionary_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = dictSearchQuery,
                    onValueChange = { dictSearchQuery = it },
                    placeholder = { Text(stringResource(R.string.dictionary_search_placeholder)) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_dictionary))
                    },
                    trailingIcon = {
                        if (dictSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { dictSearchQuery = "" },
                                modifier = Modifier.testTag("clear_dictionary_search_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear_dictionary_search))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dictionary_search_input")
                )
            }

            if (currentFolderPath.isNotEmpty() && !isSearching) {
                item {
                    FolderBreadcrumbBar(
                        currentFolderPath = currentFolderPath,
                        onNavigateToFolder = { target ->
                            clearSelection()
                            currentFolderPath = target
                        }
                    )
                }
            }

            if (selectionMode) {
                item {
                    SelectionActionBar(
                        selectedCount = totalSelectedCount,
                        inTrash = inTrashFolder,
                        onRestoreSelected = {
                            if (selectedEntryIds.isNotEmpty()) {
                                onRestoreEntries(selectedEntryIds)
                                clearSelection()
                            }
                        },
                        onSelectAll = {
                            selectedFolderPaths = selectableFolders.toSet()
                            selectedEntryIds = visibleEntries.map { it.id }.toSet()
                        },
                        onDeleteSelected = {
                            if (totalSelectedCount > 0) {
                                deleteRequest = selectedEntryIds to selectedFolderPaths
                            }
                        },
                        onClose = { clearSelection() }
                    )
                }
            } else if (currentFolderPath.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentFolderPath.isEmpty()) {
                                    stringResource(R.string.dict_summary, totalCount, allOrderedFolders.size)
                                } else {
                                    stringResource(R.string.word_count, visibleEntries.size)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.hold_item_hint),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (currentFolderPath.isEmpty()) {
                            OutlinedButton(
                                onClick = { showNewFolderDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("add_folder_button")
                            ) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.folder))
                            }
                        }

                        if (!inTrashFolder) Button(
                            onClick = { showAddDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("add_dictionary_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.word))
                        }
                    }
                }
            }

            if (visibleFolders.isEmpty() && visibleEntries.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (currentFolderPath.isNotEmpty()) Icons.Default.Folder else Icons.Default.Book,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = when {
                                    isSearching -> stringResource(R.string.dict_no_match, dictSearchQuery)
                                    currentFolderPath.isNotEmpty() -> stringResource(R.string.dict_folder_empty, currentFolderPath)
                                    else -> stringResource(R.string.dict_empty)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // 1. Folder rows (Utama: 8 permanent primary folders -> Custom folders newest-first, single-level only)
                items(visibleFolders, key = { "folder:$it" }) { folderName ->
                    val entryCount = folderEntryCountMap[folderName] ?: 0
                    val isPrimary = SettingsRepository.isPrimaryFolder(folderName)
                    val isSelected = !isPrimary && folderName in selectedFolderPaths
                    FolderRowCard(
                        folderName = folderName,
                        entryCount = entryCount,
                        selectionMode = selectionMode,
                        selected = isSelected,
                        onTap = {
                            if (selectionMode) {
                                if (!isPrimary) {
                                    selectedFolderPaths = if (isSelected) {
                                        selectedFolderPaths - folderName
                                    } else {
                                        selectedFolderPaths + folderName
                                    }
                                }
                            } else {
                                dictSearchQuery = ""
                                currentFolderPath = folderName
                            }
                        },
                        onLongPress = {
                            if (!isPrimary) {
                                selectionMode = true
                                selectedFolderPaths = selectedFolderPaths + folderName
                            }
                        },
                        onRename = {
                            if (!isPrimary) {
                                renamingFolderPath = folderName
                            }
                        }
                    )
                }

                // 2. Entry rows (unfoldered entries below folders at Utama, or entries inside currentFolderPath)
                // Folder frasa (tanpa pencarian): dua kartu per baris. Folder lain tetap satu kolom.
                val entryCard: @Composable (PersonalDictionaryEntry, Modifier) -> Unit = { entry, cardModifier ->
                    val isSelected = entry.id in selectedEntryIds
                    DictionaryItemCard(
                        entry = entry,
                        showFolderBadge = isSearching,
                        selectionMode = selectionMode,
                        selected = isSelected,
                        onTap = {
                            if (selectionMode) {
                                selectedEntryIds = if (isSelected) {
                                    selectedEntryIds - entry.id
                                } else {
                                    selectedEntryIds + entry.id
                                }
                            } else {
                                editingEntry = entry
                            }
                        },
                        onLongPress = {
                            selectionMode = true
                            selectedEntryIds = selectedEntryIds + entry.id
                        },
                        modifier = cardModifier
                    )
                }
                if (frasaGridMode) {
                    items(visibleEntries.chunked(2), key = { row -> "entryrow:${row.first().id}" }) { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { entry -> entryCard(entry, Modifier.weight(1f)) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    items(visibleEntries, key = { "entry:${it.id}" }) { entry ->
                        entryCard(entry, Modifier)
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    val dialogFolder = SettingsRepository.normalizeFolderPath(editingEntry?.folder ?: currentFolderPath)
    if (showAddDialog || editingEntry != null) {
        val current = editingEntry
        DictionaryEntryDialog(
            initialEntry = current,
            defaultFolderPath = currentFolderPath,
            isA2f = dialogFolder == SettingsRepository.FOLDER_A2F,
            isKred = dialogFolder == SettingsRepository.FOLDER_KREDENSIAL,
            usedShortcuts = dictionary.filter {
                !it.deleted && it.id != current?.id && SettingsRepository.normalizeFolderPath(it.folder) != SettingsRepository.FOLDER_SAMPAH
            }.map { it.shortcut },
            onDismiss = {
                showAddDialog = false
                editingEntry = null
            },
            onSave = { word, shortcut, lang, folder, secretPlain, email, website, frasaPhrase ->
                runCatching {
                    val cipher = secretPlain?.let { SecretVault.encrypt(it) }
                    onUpsertEntry(word, shortcut, lang, current?.id, folder, cipher, email, website, frasaPhrase)
                }.onSuccess {
                    showAddDialog = false
                    editingEntry = null
                }.onFailure {
                    Toast.makeText(context, it.message ?: context.getString(R.string.save_failed), Toast.LENGTH_LONG).show()
                }
            },
            onViewPhrase = if (current != null && dialogFolder == SettingsRepository.FOLDER_FRASA) {
                {
                    val phrase = SettingsRepository.frasaPhraseOf(current)
                    if (phrase == null) {
                        Toast.makeText(context, context.getString(R.string.phrase_unreadable), Toast.LENGTH_LONG).show()
                    } else {
                        viewingPhrase = current.word.substringBefore('\n') to phrase
                    }
                }
            } else null,
            onRestore = if (current != null) {
                {
                    onRestoreEntries(setOf(current.id))
                    showAddDialog = false
                    editingEntry = null
                }
            } else null
        )
    }

    if (showNewFolderDialog) {
        FolderNameDialog(
            title = stringResource(R.string.create_new_folder),
            initialValue = "",
            confirmLabel = stringResource(R.string.create),
            hint = stringResource(R.string.folder_name_hint),
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { rawName ->
                val norm = SettingsRepository.normalizeFolderPath(rawName)
                if (norm.isNotEmpty()) {
                    onCreateFolder(norm)
                }
                showNewFolderDialog = false
            }
        )
    }

    viewingPhrase?.let { (title, phrase) ->
        FrasaPhraseDialog(
            title = title,
            phrase = phrase,
            onDismiss = { viewingPhrase = null }
        )
    }

    renamingFolderPath?.let { targetOldPath ->
        FolderNameDialog(
            title = stringResource(R.string.rename_folder),
            initialValue = targetOldPath,
            confirmLabel = stringResource(R.string.save),
            hint = stringResource(R.string.folder_new_name_hint),
            onDismiss = { renamingFolderPath = null },
            onConfirm = { newName ->
                onRenameFolder(targetOldPath, newName)
                val normalizedNew = SettingsRepository.normalizeFolderPath(newName)
                if (currentFolderPath == targetOldPath && normalizedNew.isNotEmpty()) {
                    currentFolderPath = normalizedNew
                }
                renamingFolderPath = null
            }
        )
    }

    deleteRequest?.let { (entryIds, folderPaths) ->
        ConfirmDeleteItemsDialog(
            entryCount = entryIds.size,
            folderCount = folderPaths.size,
            onDismiss = { deleteRequest = null },
            onConfirm = {
                onDeleteItems(entryIds, folderPaths)
                if (folderPaths.any { SettingsRepository.isSameOrDescendantFolder(currentFolderPath, it) }) {
                    currentFolderPath = ""
                }
                deleteRequest = null
                clearSelection()
            }
        )
    }
}

@Composable
private fun FolderBreadcrumbBar(
    currentFolderPath: String,
    onNavigateToFolder: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("folder_breadcrumb_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { onNavigateToFolder("") }
                .testTag("breadcrumb_root")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Home,
                    contentDescription = stringResource(R.string.main_folder),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.main_folder),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.clip(RoundedCornerShape(10.dp))
        ) {
            Text(
                text = currentFolderPath,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    inTrash: Boolean,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onRestoreSelected: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .testTag("selection_action_bar")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("exit_selection_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.exit_select_mode))
            }
            Text(
                text = stringResource(R.string.selected_count, selectedCount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onSelectAll,
                modifier = Modifier.testTag("select_all_items_button")
            ) {
                Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.select_all))
            }
            if (inTrash) {
                IconButton(
                    onClick = onRestoreSelected,
                    enabled = selectedCount > 0,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("restore_selected_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = stringResource(R.string.restore_selected),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (!inTrash) IconButton(
                onClick = onDeleteSelected,
                enabled = selectedCount > 0,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("delete_selected_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.delete_selected),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRowCard(
    folderName: String,
    entryCount: Int,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRename: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isPrimary = SettingsRepository.isPrimaryFolder(folderName)
    val folderIcon = when (folderName) {
        SettingsRepository.FOLDER_NOMOR -> Icons.Default.Phone
        SettingsRepository.FOLDER_PRIBADI -> Icons.Default.Person
        SettingsRepository.FOLDER_KATA_SANDI -> Icons.Default.Lock
        SettingsRepository.FOLDER_KREDENSIAL -> Icons.Default.Key
        SettingsRepository.FOLDER_A2F -> Icons.Default.Shield
        SettingsRepository.FOLDER_BALASAN_CEPAT -> Icons.Default.Bolt
        SettingsRepository.FOLDER_FRASA -> Icons.Default.Bookmark
        else -> Icons.Default.Folder
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onTap,
                onLongClick = { if (!isPrimary) onLongPress() }
            )
            .testTag("folder_item_${folderName.replace('/', '_')}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectionMode && !isPrimary) {
                Icon(
                    imageVector = if (selected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                    contentDescription = if (selected) stringResource(R.string.selected) else stringResource(R.string.not_selected),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = folderIcon,
                        contentDescription = stringResource(R.string.folder_named, folderName),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folderName,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.4.sp, lineHeight = 22.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.word_count, entryCount),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.2.sp, lineHeight = 17.6.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!selectionMode && !isPrimary) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("folder_menu_${folderName.replace('/', '_')}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.folder_options_named, folderName),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Kode 6 digit A2F di pojok kanan kartu. Seed tidak pernah ditampilkan. Diperbarui tiap periode TOTP. */
@Composable
private fun RowScope.A2fCodeText(entry: PersonalDictionaryEntry) {
    var code by remember(entry.id, entry.secretCipher) { mutableStateOf<String?>(null) }
    LaunchedEffect(entry.id, entry.secretCipher) {
        while (true) {
            code = SecretVault.decryptOrNull(entry.secretCipher)?.let { TotpGenerator.currentCodeFromBase32(it) }
            delay(TotpGenerator.millisUntilNextPeriod() + 50L)
        }
    }
    Text(
        text = code?.chunked(3)?.joinToString(" ") ?: "--- ---",
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        modifier = Modifier.align(Alignment.Top).testTag("a2f_code_text")
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DictionaryItemCard(
    entry: PersonalDictionaryEntry,
    showFolderBadge: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(16.dp)
            )
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .testTag("dictionary_item_${entry.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectionMode) {
                Icon(
                    imageVector = if (selected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                    contentDescription = if (selected) stringResource(R.string.selected) else stringResource(R.string.not_selected),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Totp: "email\nwebsite". Env: "kata\nwebsite". Website selalu jadi baris utama.
                val folderNorm = SettingsRepository.normalizeFolderPath(entry.folder)
                val parts = entry.word.split('\n')
                val isA2fCard = folderNorm == SettingsRepository.FOLDER_A2F
                val isKredCard = folderNorm == SettingsRepository.FOLDER_KREDENSIAL
                // Frasa (juga yang ada di Sampah dari frasa): judul = kata pertama, label opsional di bawahnya.
                val isFrasaCard = folderNorm == SettingsRepository.FOLDER_FRASA ||
                    (folderNorm == SettingsRepository.FOLDER_SAMPAH &&
                        SettingsRepository.normalizeFolderPath(entry.trashedFrom) == SettingsRepository.FOLDER_FRASA)
                val primaryText: String
                val secondaryText: String?
                when {
                    isA2fCard -> {
                        val email = parts.getOrElse(0) { "" }.trim()
                        val site = parts.getOrElse(1) { "" }.trim()
                        primaryText = site.ifBlank { email }
                        secondaryText = email.takeIf { site.isNotBlank() && it.isNotBlank() }
                    }
                    isKredCard -> {
                        val site = parts.getOrElse(1) { "" }.trim()
                        val kata = DictionaryEngine.displayWord(entry)
                        primaryText = site.ifBlank { kata }
                        secondaryText = kata.takeIf { site.isNotBlank() && it.isNotBlank() }
                    }
                    isFrasaCard -> {
                        primaryText = DictionaryEngine.displayWord(entry)
                        secondaryText = parts.getOrElse(1) { "" }.trim().takeIf { it.isNotBlank() }
                    }
                    else -> {
                        primaryText = entry.word
                        secondaryText = null
                    }
                }
                Text(
                    text = primaryText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (secondaryText != null) {
                    Text(
                        text = secondaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Pintasan otomatis (pwd, totp, env) tidak ditampilkan di kartu.
                    if (entry.shortcut.isNotBlank() && !SettingsRepository.isShortcutLockedFolder(entry.folder)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = entry.shortcut,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (showFolderBadge && entry.folder.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = entry.folder,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            // Kode A2F di pojok kanan kartu: akun totp (atau yang ada di Sampah) yang belum mengisi website.
            val a2fWebsiteBlank = entry.word.split('\n').getOrElse(1) { "" }.isBlank()
            if (a2fWebsiteBlank && (SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_A2F ||
                SettingsRepository.normalizeFolderPath(entry.trashedFrom) == SettingsRepository.FOLDER_A2F)
            ) {
                A2fCodeText(entry)
            }
        }
    }
}
