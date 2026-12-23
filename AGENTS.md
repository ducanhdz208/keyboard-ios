# Working on this keyboard

- Read README.md, docs/BUILD.md and docs/ARCHITECTURE.md first.
- Keep the GPL license, the component notices and the source inventories. THIRD_PARTY_NOTICES.md must
  also be in `ui-demo/app/src/main/assets/licenses/NOTICE.txt`, word for word.
- The INTERNET permission is for dictation only. `OnlineDictation` is the only class that may use the
  network (`NetworkBoundaryTest`), and what is typed must never leave the phone.
- Keep private text, clipboard contents, signing keys, captures of conversations and machine-specific
  paths out of Git. Test with invented text.
- Reproduce an editor or gesture problem before fixing it. Run the unit tests, lint and source checks,
  and the emulator tests for anything that changes typing. Never run those on a physical phone.
- Keep all ten interface languages and their format arguments in sync. Typing language, interface
  language and layout are independent settings.
- The globe changes language; holding the space bar moves the cursor; the emoji panel scrolls as one
  strip. Gestures must not insert a stray emoji or space.
- Generated assets must reproduce from the checked-in data.
- Describe changes in CHANGELOG.md. Keep no test logs or dated reports in the repository.
