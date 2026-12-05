---
nama: Keyboard
ringkas: A light Android keyboard with a Ctrl key, clipboard history, a personal dictionary, and backup to a folder you choose.
ikon: ikon.png
urutan: 1
---

# Keyboard Guide

Keyboard is a light, fast Android keyboard. It has a Ctrl key on the bottom row, clipboard history, a personal dictionary, and a backup of your dictionary to your device.

## Turn on Keyboard

1. Open the Keyboard app and go to Settings.
2. Enable Keyboard in your Android language and input settings, then switch it on.
3. Go back to the app and choose Keyboard as your default keyboard.
4. Try typing in the test field in Settings.

## Personal dictionary

- Eight main folders always appear at the top: pw, kred, aut, frasa, num, prib, bc, and tras. Main folders cannot be renamed or deleted.
- Deleting an entry moves it to tras. You can restore it from there. Entries in tras are deleted automatically 7 days after they arrive.
- Word suggestions appear after you type at least 3 characters.
- Suggestions up to 15 characters show on one line. Suggestions longer than 20 characters show the first 10 characters on the first line, then … and the last 5 characters on the second line. The inserted text is always complete.

**Shortcuts** are short typed prefixes that bring up an entry in the suggestion bar:

- Passwords in the pw folder: type pw, then the first letter of the entry. Entries that start with the same letter share the shortcut.
- Numbers in the num folder: type num to see all numbers. Type num and the last digit of a number (e.g. num6) to filter numbers ending in 6. New numbers need at least 10 digits.
- Credentials in the kred folder: type kred, then the site's main domain, then the first letter of the email. Example: kredgithubb for an email starting with b on github.com. Type kred alone to see all credentials.
- Accounts in the aut folder: the same pattern, starting with aut. Example: autgooglea.

Shortcuts do not replace text automatically. The entry appears in the suggestion bar, and you tap it to insert it. Passwords and credentials do not show up when the field is empty.

## Clipboard

Text you copy is kept in the Clipboard panel. The history lives in memory only. It is not cleared when the app closes, and it is removed automatically 2 hours after the text was copied. It is lost if Android stops the keyboard's process, for example when the phone is low on memory.

## Ctrl key

1. Tap Ctrl once. Ctrl is active for one key combination.
2. Tap one letter:
   - A: select all
   - C: copy
   - X: cut
   - V: paste
   - Z: undo
3. Ctrl turns off automatically after one letter, Delete, Space, or Enter. Tap Ctrl again to turn it off right away.

## Symbols

Tap Ω to open the symbol panel. Panel 1 has numbers, math signs, and cursor arrows. Tap 1/2 to move to Panel 2.

Slide the Space key left or right to move the cursor. Hold Delete to keep deleting.

## Floating mode

Tap the floating mode icon in the top bar. The keyboard gets smaller and can be moved anywhere on the screen. Drag its handle to change its position.

## Device backup

The backup stores your personal dictionary and A2F accounts in one encrypted file. The backup works entirely on your device.

1. Open Settings, then Device backup.
2. Choose a folder in your device storage. Keyboard creates a subfolder named keyboard_backup_vxenc inside it.
3. Enter your backup password, then tap Open and sync.

The backup file is named keyboard.vxenc. To restore on another device, put that file in the same folder, choose that folder, and enter the same password.

- Entries on the device are merged with the file. Local entries that are not in the file are kept.
- Automatic sync runs while the backup is open. Tap Lock backup to stop it.
- Spaces at the start and end of the password are ignored. Spaces in the middle are kept.
- Store your backup password somewhere safe. Without it, the backup file cannot be opened.

## If something goes wrong

- **"Wrong password or damaged file"**: check the password again, including uppercase and lowercase letters.
- **"Folder cannot be read"**: choose the backup folder again in Settings.
- **Keyboard does not appear**: make sure Keyboard is enabled and selected as your default keyboard.
