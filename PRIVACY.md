# Privacy

Keyboard iOS processes typing and swiping on this device. Your text goes to the app where you
enter it. The public release uses the network for optional dictation and to check for updates.

| Feature | Where the data goes |
| --- | --- |
| Typing, swiping, accent choices, correction, next-word predictions, emoji suggestions and emoji search | On the device; text is committed to the app in which you are typing |
| Settings, recent emoji, optional imported font | Private application storage |
| Learning from your typing | Words that no dictionary has, the Chinese texts you choose by hand, tap positions and a typing score in numbers, in private app storage on the device; on by default, turning it off deletes them |
| Text replacement | Your shortcuts and phrases in private app storage on the device; a file of your choice when you import or export them |
| Clipboard history | Keeps copied text in private app storage on the device, encrypted, until you delete it; on by default, turning it off deletes it |
| Optional dictation with your own API key | Google's Gemini API: your voice while the microphone is on, and the dictated text to correct it, after separate approval |
| Optional dictation without a key | Installed speech-recognition provider, usually Google; audio may be uploaded after separate approval |
| Updates | GitHub: a request for the newest version when you open the settings, once a day at most; can be turned off |

The keyboard has no account system, analytics, ads or remote dictionary downloads. Links from
Settings open in your browser.

## Why Android shows a warning

An input method receives your keystrokes and can ask the editor about nearby text. Android warns
you about that access when you enable a keyboard. The receiving app controls the field and can
store or send the text you enter. Use a keyboard you trust, check the [release signature](docs/RELEASE.md)
and review the source for the version you're using. This project has had no independent privacy audit.

## Typing and correction

Only `OnlineDictation` and `Updates` use the app's Internet permission in the public build.
The app uses local word tables for corrections and predictions. To let you undo a correction, it
keeps up to 40 changes from the current field in memory, including a checksum of the preceding word.
Opening another field resets that history. In English and Vietnamese the last online dictation can stay in memory
until you leave the field so you can correct it by voice. Typing and dictation history are never saved to a transcript file.

Swipes are read on the phone, by a model that never changes; their paths are not stored.

Password fields have no suggestions, correction, text replacement, emoji, microphone or clipboard list.
While the phone is locked, every field counts as one of them, as when an app shows
a field over the lock screen to answer a call. Telex and VNI go on there, but no marks are added by themselves. Where an app asks
keyboards not to learn, as private browsing does, words and emoji are suggested and corrected as usual, but nothing
that you type, choose or copy there is kept, the words learned before are only read, and the clipboard list is not
shown.

The keyboard relies on the app to mark passwords and private fields correctly.
If an app presents a password as ordinary text, the usual typing rules apply.

## Stored on the device

Settings, recent emoji and an optional imported emoji font live in private app storage.
Word, phrase, letter and emoji tables for English, Vietnamese, Spanish, French, German, Portuguese, Italian and Chinese ship with the app.

**Learning.** It is on by default and can be turned off under Settings → Keyboard, which
deletes everything it learned. Four small files in private, no-backup app storage hold it:

- Words that you typed and no dictionary has, such as names and slang, and words you kept by
  undoing a correction, each with how often you typed it and, other than in English and Vietnamese, in
  which language: at most 1,500 single words. There
  are no sentences, times, apps or neighboring words.
- Chinese texts that you chose by hand in the strip, with the pinyin you typed for them and how often: at most 2,000,
  none for more than 30 letters. A whole sentence can be among them if you chose it as one.
- How far your taps land from the middle of each letter key and how much they scatter, as
  running averages with a count per key. The single taps are not kept.
- The typing score: for each of the last three versions of the app how many words you typed, how many
  of them the keyboard fixed, how many fixes you took back and how often you pressed Backspace. Those
  are four numbers for each version, without any words.

Nothing is learned in password, email, web address and number fields, in fields that ask for
no suggestions, in apps that ask keyboards not to learn, as private browsing does, or while the phone is locked. An
emoji chosen in such a field does not become a recent one either. A
name you type in an ordinary field can be learned. Nothing of it leaves the device.

**Text replacement.** The shortcuts and phrases that you add or import are kept in a file in private, no-backup app
storage until you delete them, clear the app's storage or uninstall. The file is not encrypted, so keep no passwords
in it. Should the app find the file damaged, it keeps it there under another name and starts a new list. A phrase
is written out at a space, punctuation or Return, also in e-mail and web address fields, never in password or number
fields or while the phone is locked. The app that you type in gets it as any other text. Nothing is learned from
it. The list leaves the phone only in a file that you export: that file lies where you saved it, which may be a cloud
drive that you picked, and whoever can open it can read it.

**Clipboard history.** It is on by default and can be turned off in settings. While
this keyboard is the selected input method, it reads plain text from the system
clipboard when the clipboard changes (also while the keyboard is hidden) and keeps
it in a file in private, no-backup app storage: at most 50 items, longest 10,000
characters, until you delete an item (swipe left), turn the history off (which
deletes the file), clear the app's storage or uninstall. Pinned items are not pushed
out by newer ones. This includes passwords, one-time codes, API keys and access tokens. The file is
encrypted as a whole with AES-GCM; its key is itself encrypted by one that Android's keystore holds.
Anybody who uses your unlocked
phone can still open the list and read it, so delete such an item or turn the history off if that
matters to you. On Android 15 and later the keyboard asks Android to hide the list from those who watch your
shared screen if it holds something that the copying app marks as sensitive (as password managers and
authenticators do) or that holds what looks like a key or token. Text copied while you are in a password or
no-learning field is not added, also if you have hidden the keyboard there. After a no-learning field that goes for the
menus and other pages of the same app as well, at most until you tap an ordinary field or go to another app.
Neither is text added that was copied while the phone is locked. The list is opened from the middle of the
suggestion strip and is not shown in such fields or while the phone is locked. Nothing in it leaves the device.
If the keystore cannot open the file for a moment, the file stays as it is until it can.

**Backups.** The app tells Android to leave all of its data out of backups in the cloud and out of the copy that is
made when you set up a new phone from this one. There you start with the default settings, and without the clipboard
list, your shortcuts, what was learned and your API key. A list of shortcuts that you exported can be imported there.
Clearing application storage or uninstalling removes the application's private files and preferences.

## Dictation

The app asks for consent separately from Android's microphone permission. You can use the keyboard
without granting either.

**With your own API key.** Once you have entered a Gemini API key in the dictation settings, the
keyboard sends the sound of the microphone to Google's live transcription model while dictation is
on, together with your enabled typing languages, with the current language first. When **Spoken corrections**
is enabled and the current language is English or Vietnamese, a possible correction can be sent to a Google text
model with the surrounding dictated text. This can include the previous dictation in the same field. Nothing that you type is sent. Google's terms for the
Gemini API apply; with a free key, Google may use the data to improve its products. The key is sent to
Google alone and kept as described under "Your API key"; you can remove it in the same place. The app forgets the
sound as soon as the dictation ends, unless the phone's recognizer has to go on with it.

**Without a key or a connection**, tapping the microphone invokes an installed Android speech
recognizer: Google Speech Services if present, unless you installed and chose another one, otherwise
the system default. An app counts as Google's only if it came with the phone or is signed like the Google app or the Play Store that did. Microphone permission and a separate first-use approval are required.
A recognizer can send audio to its provider even if the keyboard itself has no connection to Gemini.
The provider controls processing and retention. Check the recognizer selected in **Settings → Dictation**.
Turning dictation off ends the current session. You can also revoke microphone access in Android settings.

## Updates

When you open the settings, once a day at most, and when you tap **Check for updates**, the app reads a
small file of the newest [release](https://github.com/ducanhdz208/keyboard-ios/releases) of this project from GitHub. **Settings →
Updates → Check automatically** turns the first of the two off. GitHub receives the network request, including your IP address. The app never installs anything on its own: you tap the update, it
compares the APK with the SHA-256 checksum in that file, and Android checks the signature and asks you.

## Your API key

Your API key is not part of the APK. It is encrypted with AES-GCM in private app storage that is not backed
up; the encryption key is kept by Android's keystore and cannot be exported. A key that you copied also
stays in the clipboard history until you delete it there. On Android 15 and later the page where you enter it asks
Android to hide it from those who watch your shared screen. Somebody who controls the unlocked or rooted phone
could still use the key, so delete it at Google if the phone is lost.

Versions 1.4.2 to 1.5.4 took a GitHub token for updates. Now none is needed, and one that you had entered is
deleted from the phone when you open the settings. Delete it on GitHub too.

## Reporting a problem

Use invented text for examples and remove personal information from screenshots and logs. Keep
passwords, API keys, clipboard contents and conversations out of public issues. For confidential
reports, follow [SECURITY.md](SECURITY.md).
