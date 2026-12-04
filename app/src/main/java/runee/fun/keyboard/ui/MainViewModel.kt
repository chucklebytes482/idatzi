package runee.`fun`.keyboard.ui

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import runee.`fun`.keyboard.KeyboardApp
import runee.`fun`.keyboard.R
import runee.`fun`.keyboard.data.DeviceDictionaryBackupManager
import runee.`fun`.keyboard.data.DeviceSyncResult
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.data.DictionaryEngine
import runee.`fun`.keyboard.data.SecretVault
import runee.`fun`.keyboard.ime.KeyboardController
import runee.`fun`.keyboard.ime.TextFieldImeTarget
import runee.`fun`.keyboard.model.ClipboardItem
import runee.`fun`.keyboard.model.KeyboardSettings
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import runee.`fun`.keyboard.model.SyncLocalState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ImeActivationStatus {
    DISABLED,
    ENABLED_NOT_DEFAULT,
    ACTIVE_DEFAULT
}

enum class DeviceSyncUiState { Locked, Syncing, Unlocked }

class MainViewModel(
    private val settingsRepository: SettingsRepository,
    private val deviceBackupManager: DeviceDictionaryBackupManager? = null
) : ViewModel() {

    val settings: StateFlow<KeyboardSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), KeyboardSettings())

    val dictionary: StateFlow<List<PersonalDictionaryEntry>> = settingsRepository.dictionaryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val folders: StateFlow<List<String>> = settingsRepository.foldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val clipboard: StateFlow<List<ClipboardItem>> = settingsRepository.clipboardFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val dismissedClipboardId: StateFlow<String?> = settingsRepository.dismissedClipboardIdFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val dismissedClipboardSignature: StateFlow<String?> = settingsRepository.dismissedClipboardSignatureFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val syncLocalState: StateFlow<SyncLocalState> = settingsRepository.syncLocalStateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SyncLocalState())

    private val _deviceSyncUiState = MutableStateFlow<DeviceSyncUiState>(DeviceSyncUiState.Locked)
    val deviceSyncUiState: StateFlow<DeviceSyncUiState> = _deviceSyncUiState.asStateFlow()

    private val messages = Channel<String>(Channel.CONFLATED)
    val uiMessages = messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(settingsRepository.syncLocalStateFlow, deviceSyncUiState) { local, state ->
                local.pendingChanges && state == DeviceSyncUiState.Unlocked
            }.distinctUntilChanged().collect { pending ->
                if (pending) syncDictionaryWithDevice()
            }
        }
        // Saat aplikasi dibuka: hapus otomatis entri Sampah yang sudah 10 hari.
        viewModelScope.launch {
            runCatching { settingsRepository.purgeExpiredTrash() }
        }
        // Saat aplikasi dibuka: buka cadangan otomatis memakai kata sandi tersimpan.
        viewModelScope.launch {
            val local = settingsRepository.getCurrentSyncLocalState()
            if (local.deviceBackupTreeUri.isNotEmpty() && local.hasSavedBackupPassword) {
                runBackupAction(notify = false) { it.autoUnlock() }
            }
        }
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _imeStatus = MutableStateFlow(ImeActivationStatus.DISABLED)
    val imeStatus: StateFlow<ImeActivationStatus> = _imeStatus.asStateFlow()

    var playgroundText by mutableStateOf(TextFieldValue(""))
        private set

    var onNavigateToSettings: () -> Unit = {}

    val playgroundController = KeyboardController(
        target = TextFieldImeTarget(
            getValue = { playgroundText },
            setValue = { updated -> playgroundText = updated },
            onOpenAppSettings = { onNavigateToSettings() }
        )
    )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updatePlaygroundText(value: TextFieldValue) {
        val textChanged = value.text != playgroundText.text
        playgroundText = value
        if (textChanged) {
            playgroundController.invalidateLocalWordCache()
            playgroundController.refreshState(settings.value, dictionary.value)
        } else {
            playgroundController.onSelectionUpdatedFromIme(
                hasSelection = !value.selection.collapsed,
                externalJump = true
            )
        }
    }

    fun clearPlaygroundText() {
        playgroundText = TextFieldValue("")
        playgroundController.invalidateLocalWordCache()
        playgroundController.refreshState(settings.value, dictionary.value)
    }

    fun refreshImeStatus(context: Context) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val pkg = context.packageName
        val enabled = imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        val defaultIme = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty()
        val isDefault = defaultIme.startsWith("$pkg/")
        _imeStatus.value = when {
            isDefault -> ImeActivationStatus.ACTIVE_DEFAULT
            enabled -> ImeActivationStatus.ENABLED_NOT_DEFAULT
            else -> ImeActivationStatus.DISABLED
        }
    }

    fun updateSettings(
        markPendingSync: Boolean = true,
        transform: (KeyboardSettings) -> KeyboardSettings
    ) {
        viewModelScope.launch {
            settingsRepository.updateSettings(markPendingSync = markPendingSync, transform = transform)
        }
    }

    fun toggleSerifMiring() {
        updateSettings { it.copy(serifMiringEnabled = !it.serifMiringEnabled) }
    }

    fun toggleFloatingMode() {
        updateSettings { it.copy(floatingModeEnabled = !it.floatingModeEnabled) }
    }

    fun saveFloatingPosition(posX: Float, posY: Float) {
        val clampedX = posX.coerceIn(0f, 1f)
        val clampedY = posY.coerceIn(0f, 1f)
        updateSettings(markPendingSync = false) {
            it.copy(
                floatingPosX = clampedX,
                floatingPosY = clampedY
            )
        }
    }

    fun upsertDictionaryEntry(
        word: String,
        shortcut: String,
        language: String,
        existingId: String? = null,
        folder: String = "",
        secretCipher: String? = null,
        email: String = "",
        website: String = "",
        frasaPhrase: String? = null
    ) {
        viewModelScope.launch {
            runCatching {
                settingsRepository.upsertDictionaryEntry(
                    word = word,
                    shortcut = shortcut,
                    language = language,
                    existingId = existingId,
                    folder = folder,
                    secretCipher = secretCipher,
                    email = email,
                    website = website,
                    frasaPhrase = frasaPhrase
                )
            }.onFailure {
                messages.trySend(it.message ?: KeyboardApp.getString(R.string.entry_not_saved))
            }
        }
    }

    fun regenerateDictionaryShortcuts() {
        viewModelScope.launch {
            runCatching {
                settingsRepository.regenerateAutoShortcuts()
            }.onFailure {
                messages.trySend(it.message ?: KeyboardApp.getString(R.string.shortcut_rebuild_failed))
            }
        }
    }

    fun restoreDictionaryEntries(entryIds: Set<String>) {
        viewModelScope.launch {
            settingsRepository.restoreFromTrash(entryIds)
        }
    }

    fun createDictionaryFolder(folderPath: String) {
        viewModelScope.launch {
            settingsRepository.createFolder(folderPath)
        }
    }

    fun renameDictionaryFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            settingsRepository.renameFolder(oldPath, newName)
        }
    }

    fun deleteDictionaryItems(entryIds: Set<String>, folderPaths: Set<String>) {
        viewModelScope.launch {
            settingsRepository.deleteEntriesAndFolders(entryIds, folderPaths)
        }
    }

    fun addClipboardText(text: String) {
        viewModelScope.launch {
            settingsRepository.addClipboardText(text)
                .onFailure { playgroundController.showClipboardStatus(KeyboardApp.getString(R.string.clip_save_failed)) }
        }
    }

    suspend fun loadClipboardFullText(clipboardId: String): String? {
        return settingsRepository.getClipboardFullText(clipboardId)
            .onFailure { playgroundController.showClipboardStatus(KeyboardApp.getString(R.string.clip_load_failed)) }
            .getOrNull()
    }

    suspend fun loadLatestClipboardFullText(): String? {
        return settingsRepository.getLatestClipboardFullText()
            .onFailure { playgroundController.showClipboardStatus(KeyboardApp.getString(R.string.clip_clipboard_load_failed)) }
            .getOrNull()
    }

    fun dismissRecentClipboard(clipboardId: String) {
        viewModelScope.launch {
            settingsRepository.dismissRecentClipboard(clipboardId)
        }
    }

    /** Kata sandi kosong berarti memakai kata sandi tersimpan di perangkat. */
    fun unlockDeviceBackup(password: String) = runBackupAction(notify = true) {
        if (password.isEmpty()) it.autoUnlock() else it.unlockAndSync(password)
    }

    fun forgetDeviceBackupPassword() = runBackupAction(notify = false) {
        it.forgetPassword()
        DeviceSyncResult.Locked
    }

    fun lockDeviceBackup() = runBackupAction(notify = false) {
        it.lock()
        DeviceSyncResult.Locked
    }

    fun syncDictionaryWithDevice(notify: Boolean = false) {
        if (_deviceSyncUiState.value == DeviceSyncUiState.Unlocked) runBackupAction(notify) { it.syncNow() }
    }

    fun onDeviceBackupFolderGranted(treeUri: String) {
        viewModelScope.launch {
            deviceSyncUiState.first { it != DeviceSyncUiState.Syncing }
            runBackupAction(notify = false) {
                it.selectFolder(treeUri)
                DeviceSyncResult.Locked
            }
        }
    }

    fun showBackupMessage(message: String) { messages.trySend(message) }

    private fun runBackupAction(notify: Boolean, action: suspend (DeviceDictionaryBackupManager) -> DeviceSyncResult) {
        val manager = deviceBackupManager ?: return
        if (_deviceSyncUiState.value == DeviceSyncUiState.Syncing) return
        _deviceSyncUiState.value = DeviceSyncUiState.Syncing
        viewModelScope.launch {
            val result = try {
                action(manager)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                DeviceSyncResult.Error(KeyboardApp.getString(R.string.err_backup_process))
            }
            _deviceSyncUiState.value = if (result is DeviceSyncResult.Synced) DeviceSyncUiState.Unlocked else DeviceSyncUiState.Locked
            when (result) {
                is DeviceSyncResult.Error -> messages.trySend(result.message)
                is DeviceSyncResult.Synced -> if (notify) messages.trySend(result.message) else Unit
                DeviceSyncResult.Locked -> Unit
            }
        }
    }
}
