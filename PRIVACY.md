# Privacy

**What you type stays on your phone.** Only two things use the Internet: dictation, which is optional and
asks first, and the search for new versions of the app. This is about the source in this repository and the
releases built from it, not about every APK that uses the project's name.

| Feature | Processing and destination |
| --- | --- |
| Typing, swiping, accent choices, correction, next-word predictions, emoji suggestions and emoji search | On the device; text is committed to the app in which you are typing |
| Settings, recent emoji, optional imported font | Private application storage |
| Learning from your typing | Words that no dictionary has, tap positions and a typing score in numbers, in private app storage on the device; on by default, turning it off deletes them |
| Clipboard history | Keeps copied text in private app storage on the device, encrypted, until you delete it; on by default, turning it off deletes it |
| Optional dictation with your own API key | Google's Gemini API: your voice while the microphone is on, and the dictated text to correct it, after separate approval |
| Optional dictation without a key | Installed speech-recognition provider, usually Google; audio may be uploaded after separate approval |
| Updates | GitHub: a request for the newest version when you open the settings, once a day at most; can be turned off |

Apart from that there is no connection of any kind: no server of the developer, login, analytics,
advertising, automatic dictionary download, remote configuration or connection in the background.
Links in the settings open in your browser.

## Android warnings: what they mean

Android displays a warning when enabling a third-party input method because a
keyboard can receive the text entered through it, potentially including sensitive
text. This is a warning about the capability being granted, not by itself a
malware finding. The local-only typing design and the source code can be inspected;
neither open source nor a repository name guarantees that an arbitrary downloaded
APK is safe.

An installation-from-unknown-sources prompt, an unrecognized/debug publisher,
a signature mismatch and a Play Protect malware warning are different issues.
Do not dismiss all of them as the normal keyboard warning. Check the exact message,
where the APK came from and its signature: [docs/RELEASE.md](docs/RELEASE.md) has the certificate
of the official releases. Nobody has independently audited the app.

## Typing

The app declares the `INTERNET` permission for dictation and its own
updates: two classes use the network, and a test keeps it that way. Offline correction
runs locally using bundled read-only dictionaries. The application has no
analytics or account system. It does not intentionally persist a typing history,
passwords that you type, audio or recognized speech. To give a word back that it changed, it remembers the
last 40 changed words of a text field in memory until another field opens, each with a checksum of the word
before it. Text necessarily passes through memory and the Android editor connection; the host application
receives committed text and has its own privacy practices.

Swipes are read on the phone, by a model that never changes; their paths are not stored.

Password fields have no suggestions, correction, emoji, microphone or clipboard list.
While the phone is locked, every field counts as one of them, as when an app shows
a field over the lock screen to answer a call. Where an app asks keyboards not to learn, as private
browsing does, words and emoji are suggested and corrected as usual, but nothing that you type,
choose or copy there is kept, and the clipboard list is not shown. These
guards depend on the editor correctly declaring its input type and options.
Compatibility with every editor has not been established.

## Stored on the device

Preferences store settings and recent emoji. An optional imported emoji font is stored
in private app storage too, and so is a copy of the English fallback dictionary, should the
app's own word lists ever be unreadable.

**Learning.** It is on by default and can be turned off under Settings → Keyboard, which
deletes everything it learned. Three small files in private, no-backup app storage hold it:

- Words that you typed and no dictionary has, such as names and slang, and words you kept by
  undoing a correction, each with how often you typed it: at most 1,500 single words. There
  are no sentences, times, apps or neighboring words.
- How far your taps land from the middle of each letter key and how much they scatter, as
  running averages with a count per key. The single taps are not kept.
- The typing score: for each of the last three versions of the app how many words you typed, how many
  of them the keyboard fixed, how many fixes you took back and how often you pressed Backspace. Those
  are four numbers for each version, without any words.

Nothing is learned in password, email, web address and number fields, in fields that ask for
no suggestions, in apps that ask keyboards not to learn, as private browsing does, or while the phone is locked. An
emoji chosen in such an app does not become a recent one. A
name you type in an ordinary field can be learned. Nothing of it leaves the device.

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
authenticators do) or that looks like a key or token. Text copied while the keyboard is in a password or
no-learning field is not added. The list is opened from the middle of the
suggestion strip and is not shown in such fields or while the phone is locked. Nothing in it leaves the device.
If the keystore cannot open the file for a moment, the file stays as it is until it can.

**Backups.** The app tells Android to leave all of its data out of backups in the cloud and out of the copy that is
made when you set up a new phone from this one. There you start with the default settings, and without the clipboard
list, what was learned and your API key. Clearing application storage or uninstalling removes the application's
private files and preferences.

## Optional speech recognition

**With your own API key.** Once you have entered a Gemini API key in the dictation settings, the
keyboard sends the sound of the microphone to Google's live transcription model while dictation is
on, together with the languages you type in. Dictated text that may hold a spoken correction goes to
a Google text model, also with what was recognized just before. If you go on dictating right after
an earlier dictation, that text is included. Nothing that you type is sent. Google's terms for the
Gemini API apply; with a free key, Google may use the data to improve its products. The key is sent to
Google alone and kept as described under "Your API key"; you can remove it in the same place. The app forgets the
sound as soon as the dictation ends, unless the phone's recognizer has to go on with it.

**Without a key or a connection**, tapping the microphone invokes an installed Android speech
recognizer: Google Speech Services if present, unless you installed and chose another one, otherwise
the system default. An app counts as Google's only if it came with the phone or is signed like the Google app or the Play Store that did. Microphone permission and a separate first-use approval are required.
The first-use screen explains this before requesting microphone permission; accepting
the screen does not start a recording automatically. Tap the microphone again to
start. **The recognizer may record and upload
audio for processing.** The recognizer provider's
privacy policy applies. Disable dictation in settings to avoid invoking it.
Approval can also be revoked in dictation settings, which stops an active
recognition session. If approval is declined, ordinary typing continues locally.
No offline speech recognition guarantee is made. See the Android
[SpeechRecognizer documentation](https://developer.android.com/reference/android/speech/SpeechRecognizer),
which explicitly describes remote audio processing as a possible implementation.

## Updates

When you open the settings, once a day at most, and when you tap **Check for updates**, the app reads a
small file of the newest [release](https://github.com/ducanhdz208/keyboard-ios/releases) of this project from GitHub. **Settings →
Updates → Check automatically** turns the first of the two off. GitHub sees your IP address, as with any
visit, and nothing else about you. The app never installs anything on its own: you tap the update, it
compares the APK with the SHA-256 checksum in that file, and Android checks the signature and asks you.

## Your API key

Your API key is not part of the APK. It is encrypted with AES-GCM in private app storage that is not backed
up; the encryption key is kept by Android's keystore and cannot be exported. A key that you copied also
stays in the clipboard history until you delete it there. Somebody who controls the unlocked or rooted phone
could still use the key, so delete it at Google if the phone is lost.

Versions 1.4.2 to 1.5.4 took a GitHub token for updates. Now none is needed, and one that you had entered is
deleted from the phone when you open the settings. Delete it on GitHub too.

## Development and reports

The debug build has a synthetic engine benchmark receiver protected by Android's
`DUMP` permission; it is excluded from release builds. Reports should use invented
text. Do not attach private conversations, passwords, clipboard contents or audio
to issues.
