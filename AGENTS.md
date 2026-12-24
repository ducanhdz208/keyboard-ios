# Working on this keyboard

- Read README.md, docs/BUILD.md and docs/ARCHITECTURE.md first.
- Keep the GPL license, the component notices and the source inventories. THIRD_PARTY_NOTICES.md must
  also be in `ui-demo/app/src/main/assets/licenses/NOTICE.txt`, word for word.
- The INTERNET permission is for dictation and the app's own updates. Only `OnlineDictation` and `Updates`
  may use the network (`NetworkBoundaryTest`), and what is typed must never leave the phone.
- Other apps may open `SettingsActivity` alone (`PrivacyBoundaryTest`). While the phone is locked, every field is a
  private one: no clipboard, no learned words (`KeyboardService.locked`).
- The API key is the user's own, entered on the phone and kept in `Secret`. Never put a key or token in the APK or in Git.
- Keep private text, clipboard contents, signing keys, captures of conversations and machine-specific
  paths out of Git. Test with invented text.
- Reproduce an editor or gesture problem before fixing it. Run the unit tests, lint and source checks,
  and the emulator tests for anything that changes typing. Never run those on a physical phone.
- Keep the English and Vietnamese interface texts and their format arguments in sync. Typing language,
  interface language and layout are independent settings.
- The globe changes language; holding the space bar moves the cursor; the emoji panel scrolls as one
  strip. Gestures must not insert a stray emoji or space.
- The labels in the settings speak for themselves. Under a section goes at most one short sentence, and only
  for what the rows cannot say. No row that does nothing, and nothing said twice.
- Generated assets must reproduce from the checked-in data, except those in `data/auto_correct/` and
  `data/swipe/`, whose sources are too large to check in.
- Describe changes in CHANGELOG.md. Keep no test logs or dated reports in the repository.
- What changes in the app also changes in README.md, PRIVACY.md, docs/ and the pictures there, which
  `tools/readme_pictures.sh` takes again. Look through all of them, not only at the part you worked on.
