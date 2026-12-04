package runee.`fun`.keyboard.ui.screens

import androidx.compose.ui.res.stringResource
import runee.`fun`.keyboard.R

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import runee.`fun`.keyboard.data.Bip39
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.data.TotpGenerator
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import android.widget.Toast
import androidx.compose.ui.text.input.PasswordVisualTransformation
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

@Composable
internal fun DictionaryEntryDialog(
    initialEntry: PersonalDictionaryEntry?,
    defaultFolderPath: String,
    isA2f: Boolean = false,
    isKred: Boolean = false,
    usedShortcuts: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (word: String, shortcut: String, language: String, folder: String, secretPlain: String?, email: String, website: String, frasaPhrase: String?) -> Unit,
    onRestore: (() -> Unit)? = null,
    /** Frasa tersimpan: tampilkan frasa lewat [FrasaPhraseDialog] (hanya dipanggil di luar tras). */
    onViewPhrase: (() -> Unit)? = null
) {
    val inTrash = initialEntry != null &&
        SettingsRepository.normalizeFolderPath(initialEntry.folder) == SettingsRepository.FOLDER_SAMPAH
    val folder = SettingsRepository.normalizeFolderPath(initialEntry?.folder ?: defaultFolderPath)
    val isNew = initialEntry == null
    // Frasa BIP39: judul = kata pertama (tetap), field yang bisa diubah hanya label. Frasa penuh tidak pernah ditampilkan di sini.
    val origin = SettingsRepository.normalizeFolderPath(initialEntry?.trashedFrom)
    val isFrasa = folder == SettingsRepository.FOLDER_FRASA ||
        (inTrash && origin == SettingsRepository.FOLDER_FRASA)
    val frasaLabel = if (isFrasa) initialEntry?.word?.substringAfter('\n', "").orEmpty() else ""
    // Tempel diizinkan di kolom frasa baru (tanpa salin), supaya frasa dari pengelola kata sandi bisa ditempel.
    val originalToolbar = LocalTextToolbar.current
    val language = initialEntry?.language ?: "id-ID"
    // Entri A2F menyimpan "email\nwebsite" di kolom kata.
    val a2fParts = initialEntry?.word?.split('\n').orEmpty()
    // Entri kredensial menyimpan "kata\nwebsite" di kolom kata.
    val kredParts = if (isKred) initialEntry?.word?.split('\n').orEmpty() else emptyList()

    var email by remember(initialEntry) {
        mutableStateOf(
            when {
                isA2f -> a2fParts.getOrElse(0) { "" }
                isKred -> kredParts.getOrElse(2) { "" }
                else -> ""
            }
        )
    }
    var website by remember(initialEntry) {
        mutableStateOf(
            when {
                isA2f -> a2fParts.getOrElse(1) { "" }
                isKred -> kredParts.getOrElse(1) { "" }
                else -> ""
            }
        )
    }
    var word by remember(initialEntry) {
        mutableStateOf(
            when {
                isA2f -> ""
                isKred -> kredParts.getOrElse(0) { "" }
                isFrasa -> frasaLabel
                else -> initialEntry?.word.orEmpty()
            }
        )
    }
    var shortcut by remember(initialEntry) { mutableStateOf(initialEntry?.shortcut.orEmpty()) }
    var seed by remember(initialEntry) { mutableStateOf("") }
    var phrase by remember(initialEntry) { mutableStateOf("") }

    // Email dan seed A2F tetap terkunci setelah entri disimpan.
    val seedEditable = !inTrash && isNew
    // Folder umum (num, prib, bc): semua field bisa diubah, termasuk kata.
    val openFolder = SettingsRepository.normalizeFolderPath(folder) in SettingsRepository.OPEN_FIELD_FOLDERS
    val fieldsLocked = !isNew && !openFolder
    // Folder pw/aut/kred: pintasan otomatis.
    val shortcutLockedFolder = SettingsRepository.isShortcutLockedFolder(folder)
    // Folder site: hanya kolom kata, tanpa pintasan.
    val siteFolder = SettingsRepository.normalizeFolderPath(folder) == SettingsRepository.FOLDER_SITUS
    val shortcutHidden = shortcutLockedFolder || siteFolder
    val savedLockedFolder = !isNew && shortcutLockedFolder && !isA2f && !isFrasa
    // A2F (aut): website hanya bisa diisi selama masih kosong; setelah tersimpan terkunci.
    val a2fSavedWebsiteBlank = isA2f && !isNew &&
        SettingsRepository.normalizeWebsiteDomain(a2fParts.getOrElse(1) { "" }).isBlank()
    val websiteEditable = !inTrash && (if (isA2f) isNew || a2fSavedWebsiteBlank else !fieldsLocked)

    val emailRegex = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    // Field wajib kosong: menonaktifkan Simpan, tanpa pesan dan tanpa warna merah.
    val emailMissing = (isA2f || isKred) && isNew && email.isBlank()
    val siteMissing = (isA2f || (isKred && isNew)) &&
        SettingsRepository.normalizeWebsiteDomain(website).isBlank()
    val seedMissing = isA2f && isNew && seed.isBlank()
    // Pintasan A2F dibuat otomatis dari website saat simpan.
    val shortcutMissing = false
    val wordMissing = !isA2f && !isFrasa && isNew && word.isBlank()
    // Frasa baru wajib valid (minimal 12 kata BIP39). Label frasa opsional.
    val frasaMissing = isFrasa && isNew && !Bip39.isValidPhrase(phrase)

    // Pesan format (bukan kosong) tetap ditampilkan.
    val emailError = when {
        !(isA2f || isKred) || !isNew -> null
        !email.trim().matches(emailRegex) -> stringResource(R.string.email_invalid)
        else -> null
    }
    val seedError = when {
        !isA2f || !seedEditable -> null
        seed.isBlank() -> null
        !TotpGenerator.isValidBase32Secret(seed) -> stringResource(R.string.seed_invalid)
        else -> null
    }
    val shortcutError = when {
        shortcutMissing -> null
        shortcutLockedFolder -> null
        shortcut.isNotBlank() && usedShortcuts.any { it.equals(shortcut.trim(), true) } -> stringResource(R.string.shortcut_used)
        else -> null
    }
    val wordError = when {
        isA2f || !isNew -> null
        wordMissing -> null
        else -> null
    }
    val phraseError = when {
        !isFrasa || !isNew || phrase.isBlank() -> null
        !Bip39.isValidPhrase(phrase) -> stringResource(R.string.phrase_min_words, Bip39.MIN_PHRASE_WORDS)
        else -> null
    }
    val canSave = !inTrash && shortcutError == null && emailError == null &&
        seedError == null && wordError == null && phraseError == null &&
        !emailMissing && !siteMissing && !seedMissing && !shortcutMissing && !wordMissing && !frasaMissing

    NoCopyProvider {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    inTrash -> stringResource(R.string.trash_entry)
                    isA2f && isNew -> stringResource(R.string.add_a2f_account)
                    isA2f -> stringResource(R.string.a2f_account)
                    isKred && isNew -> stringResource(R.string.add_credential)
                    isFrasa && isNew -> stringResource(R.string.add_phrase)
                    isFrasa -> stringResource(R.string.bip39_phrase)
                    isNew -> stringResource(R.string.add_to_dictionary)
                    savedLockedFolder -> stringResource(R.string.locked_entry)
                    else -> stringResource(R.string.edit_shortcut)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Website selalu paling atas untuk A2F dan kred (termasuk pratinjau baca).
                if (isA2f || isKred) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = website,
                        onValueChange = { website = it },
                        enabled = websiteEditable,
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.website_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag(
                            when {
                                isA2f -> "a2f_website_input"
                                else -> "kred_website_input"
                            }
                        )
                    )
                    }
                }
                if (isA2f) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        enabled = !(fieldsLocked),
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.email_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("a2f_email_input")
                    )
                    }
                    // Seed hanya ditampilkan saat membuat akun baru. Seed tidak pernah ditampilkan dalam mode baca.
                    if (seedEditable) {
                        // Seed A2F tidak bisa disalin: tidak ada overlay salin.
                        OutlinedTextField(
                            value = seed,
                            onValueChange = { seed = it },
                            colors = dictFieldColors(),
                            label = { Text(stringResource(R.string.seed_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("a2f_secret_input")
                        )
                    }
                } else if (isFrasa) {
                    if (isNew) {
                        // Frasa baru: boleh ditempel, tidak boleh disalin dari kolom ini.
                        CompositionLocalProvider(LocalTextToolbar provides remember(originalToolbar) { PasteOnlyTextToolbar(originalToolbar) }) {
                            OutlinedTextField(
                                value = phrase,
                                onValueChange = { phrase = it },
                                colors = dictFieldColors(),
                                label = { Text(stringResource(R.string.phrase_label, Bip39.MIN_PHRASE_WORDS)) },
                                minLines = 3,
                                isError = phraseError != null,
                                supportingText = { phraseError?.let { Text(it) } },
                                modifier = Modifier.fillMaxWidth().testTag("frasa_phrase_input")
                            )
                        }
                        Text(
                            text = stringResource(R.string.phrase_preview, Bip39.firstWord(phrase).ifEmpty { "-" }, "frasa" + (Bip39.firstWord(phrase).firstOrNull()?.toString() ?: "")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        if (onViewPhrase != null && !inTrash) {
                            OutlinedButton(
                                onClick = onViewPhrase,
                                modifier = Modifier.fillMaxWidth().testTag("frasa_view_button")
                            ) { Text(stringResource(R.string.view_phrase)) }
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = word,
                        onValueChange = { word = it },
                        enabled = !inTrash,
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.label_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("frasa_label_input")
                    )
                    }
                } else {
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = word,
                        onValueChange = { word = it },
                        enabled = !(fieldsLocked),
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.word)) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().testTag("dictionary_word_input")
                    )
                    }
                }
                // Email kred wajib saat membuat entri baru, dan terkunci setelah disimpan.
                if (isKred) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        enabled = !(fieldsLocked),
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.email_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("kred_email_input")
                    )
                    }
                }
                // Pintasan otomatis (pw, aut, kred) tidak menampilkan kolom pintasan. Hanya folder lain yang punya kolom pintasan.
                if (!shortcutHidden) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = shortcut,
                        onValueChange = { shortcut = it },
                        enabled = !inTrash,
                        colors = dictFieldColors(),
                        label = { Text(stringResource(R.string.shortcut_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dictionary_shortcut_input")
                    )
                    }
                }
                if (inTrash) {
                    Text(
                        text = stringResource(R.string.trash_restore_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (inTrash) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { onRestore?.invoke() },
                        enabled = onRestore != null,
                        modifier = Modifier.testTag("restore_dictionary_button")
                    ) {
                        Text(stringResource(R.string.restore))
                    }
                }
            } else if (savedLockedFolder) {
                // Entri tersimpan di folder terkunci: tidak ada yang bisa disimpan ulang.
                Spacer(Modifier.width(0.dp))
            } else {
                Button(
                    onClick = {
                        onSave(
                            word,
                            shortcut,
                            language,
                            folder,
                            if (isA2f && seedEditable && seed.isNotBlank()) TotpGenerator.normalizeBase32(seed) else null,
                            email,
                            website,
                            if (isFrasa && isNew) Bip39.normalizePhrase(phrase) else null
                        )
                    },
                    enabled = canSave,
                    modifier = Modifier.testTag("save_dictionary_button")
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
    }
}


@Composable
internal fun FolderNameDialog(
    title: String,
    initialValue: String,
    confirmLabel: String,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialValue) { mutableStateOf(initialValue) }
    NoCopyProvider {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(hint) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("folder_name_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_folder_name_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
    }
}

@Composable
internal fun ConfirmDeleteItemsDialog(
    entryCount: Int,
    folderCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val summary = buildList {
        if (folderCount > 0) add(stringResource(R.string.summary_folders, folderCount))
        if (entryCount > 0) add(stringResource(R.string.summary_words, entryCount))
    }.joinToString(stringResource(R.string.list_separator))

    NoCopyProvider {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.move_to_trash_title)) },
        text = { Text(stringResource(R.string.move_to_trash_message, summary)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_delete_items_button")
            ) {
                Text(stringResource(R.string.move))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
    }
}


/** Hanya tempel: salin, potong, dan pilih semua dimatikan. Dipakai di kolom frasa baru. */
private class PasteOnlyTextToolbar(private val delegate: TextToolbar) : TextToolbar {
    override val status: TextToolbarStatus get() = delegate.status
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) = delegate.showMenu(rect, null, onPasteRequested, null, null)
    override fun hide() = delegate.hide()
}

/**
 * Frasa BIP39 dalam bentuk kisi bernomor. Hanya tombol Salin Semua yang bisa menyalin; teks tidak bisa dipilih.
 */
@Composable
internal fun FrasaPhraseDialog(
    title: String,
    phrase: String,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val words = Bip39.wordsOf(phrase)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()).testTag("frasa_grid")
            ) {
                // 2 kolom agar kata panjang muat utuh (tanpa maxLines, jadi bisa turun baris bila perlu).
                words.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEachIndexed { col, word ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "${rowIndex * 2 + col + 1}. $word",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                )
                            }
                        }
                        repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(words.joinToString(" ")))
                    Toast.makeText(context, context.getString(R.string.phrase_copied), Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.testTag("frasa_copy_all_button")
            ) {
                Text(stringResource(R.string.copy_all))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/** Menu salin/potong/tempel dimatikan: isi field di dialog Kamus Pribadi tidak bisa disalin. */
private object NoCopyTextToolbar : TextToolbar {
    override val status: TextToolbarStatus get() = TextToolbarStatus.Hidden
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {}
    override fun hide() {}
}

@Composable
private fun NoCopyProvider(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTextToolbar provides NoCopyTextToolbar, content = content)
}

/**
 * Field mode baca (disabled): tidak bisa diketuk, tidak bisa ditekan lama, dan tidak bisa disalin.
 * Warna disamakan dengan mode aktif supaya tampilannya tidak berubah jadi abu-abu.
 */
@Composable
private fun dictFieldColors() = OutlinedTextFieldDefaults.colors(
    disabledTextColor = MaterialTheme.colorScheme.onSurface,
    disabledBorderColor = MaterialTheme.colorScheme.outline,
    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledContainerColor = Color.Transparent,
)
