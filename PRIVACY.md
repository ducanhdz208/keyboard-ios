# Privacy and data handling

**Typing is local. Optional dictation uses an external service.** This distinction
applies to the reviewed source version; it is not a promise that every APK using
the project name is trustworthy or that the software has no bugs.

| Feature | Processing and destination |
| --- | --- |
| Typing, accent choices, correction, next-word predictions and emoji search | On the device; text is committed to the app in which you are typing |
| Settings, recent emoji, copied dictionaries, optional imported font | Private application storage |
| Learning from your typing | Words that no dictionary has and tap positions, in private app storage on the device; on by default, turning it off deletes them |
| Clipboard history | Keeps copied text in private app storage on the device until you delete it; on by default, turning it off deletes it |
| Optional dictation | Installed speech-recognition provider, usually Google; audio may be uploaded after separate approval |
| GitHub repository | Hosts source code and project documentation; it is not a keyboard backend |

There is no developer-operated API, login, analytics service, advertising SDK,
automatic dictionary download, remote configuration or background GitHub
connection in the application. Reading source code or opening a license/source
link in a browser is separate from typing. The GitHub build workflow uses network
access to fetch development dependencies; that does not run on an installed phone.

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
the APK source and the build/signature information. No production signing identity
or independently audited safety guarantee is claimed for the current preview.

## Typing

The keyboard application declares no `INTERNET` permission. Offline correction
runs locally using bundled read-only dictionaries. The application has no
analytics or account system. It does not intentionally persist a typing history,
passwords, audio or recognized speech. Text necessarily passes through memory and
the Android editor connection; the host application receives committed text and
has its own privacy practices.

Private/sensitive editors disable correction and the clipboard list. These
guards depend on the editor correctly declaring its input type and options.
Compatibility with every editor has not been established.

## Stored on the device

Preferences store settings and recent emoji. Dictionary assets are copied into
private app storage for native access. An optional imported emoji font is also
stored there.

**Learning.** It is on by default and can be turned off under Settings → Keyboard, which
deletes everything it learned. Two small files in private, no-backup app storage hold it:

- Words that you typed and no dictionary has, such as names and slang, and words you kept by
  undoing a correction, each with how often you typed it: at most 1,500 single words. There
  are no sentences, times, apps or neighboring words.
- How far your taps land from the middle of each letter key and how much they scatter, as
  running averages with a count per key. The single taps are not kept.

Nothing is learned in password, email, web address and number fields, in fields that ask for
no suggestions, or in apps that ask keyboards not to learn, as private browsing does. A
name you type in an ordinary field can be learned. Nothing of it leaves the device.

**Clipboard history.** It is on by default and can be turned off in settings. While
this keyboard is the selected input method, it reads plain text from the system
clipboard when the clipboard changes (also while the keyboard is hidden) and keeps
it in a file in private, no-backup app storage: at most 50 items, longest 10,000
characters, until you delete an item (swipe left), turn the history off (which
deletes the file), clear the app's storage or uninstall. Pinned items are not pushed
out by newer ones. Clips marked sensitive by the copying app (as password managers
do) are never read, and text copied while the keyboard is in a password or
no-learning field is not added. The list is opened from the middle of the
suggestion strip and is not shown in such fields. Nothing in it leaves the device.
Android application
backup is disabled in the manifest. Clearing application storage or uninstalling
removes the application's private files and preferences.

## Optional speech recognition

Tapping the microphone invokes an installed Android speech recognizer, preferring
Google Speech Services or the Google application and otherwise using the system
default. Microphone permission and a separate first-use approval are required.
The first-use screen explains this before requesting microphone permission; accepting
the screen does not start a recording automatically. Tap the microphone again to
start. **The recognizer may record and upload
audio for processing.** The absence of `INTERNET` on the keyboard does not prevent
another application or service from sending audio. The recognizer provider's
privacy policy applies. Disable dictation in settings to avoid invoking it.
Approval can also be revoked in dictation settings, which stops an active
recognition session. If approval is declined, ordinary typing continues locally.
No offline speech recognition guarantee is made. See the Android
[SpeechRecognizer documentation](https://developer.android.com/reference/android/speech/SpeechRecognizer),
which explicitly describes remote audio processing as a possible implementation.

## Development and reports

The debug build has a synthetic engine benchmark receiver protected by Android's
`DUMP` permission; it is excluded from release builds. Reports should use invented
text. Do not attach private conversations, passwords, clipboard contents or audio
to public issues. See [SECURITY.md](SECURITY.md) for vulnerability reporting.
