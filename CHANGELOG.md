# Changelog

## 1.10.1-beta.7 — 2027-01-02

- **Chinese in fields without suggestions.** Some apps and web pages, search boxes among them, ask keyboards for no suggestions. There a swipe in Chinese wrote a single letter and taps wrote only letters. Now pinyin, its answers and swipes work there as anywhere else. Nothing is learned there.
- **Key areas that grow, in Chinese too.** The keys that fit next in the pinyin take more room, also in the middle of a sentence.
- **Key areas in all languages without suggestions.** With suggestions and auto-correct off, or in such a field, only Vietnamese had them. Now the other languages have them from the second letter of a word on.

## 1.10.1-beta.6 — 2027-01-02

- **Slide to type in Chinese.** Swipe the pinyin of a word, such as `nihao`, and go on with the next word or with taps. One Backspace takes the last swipe back. In a test with generated swipes the pinyin was right for about 92 of 100 words. Nobody has tried it with real Chinese swipes yet.
- **Chinese right after the globe key.** At the start of a text Shift stayed on, so the first letter was written as a capital and the strip had nothing to offer for the rest.
- **Words learned in other languages stay there.** Spanish, French, German, Portuguese and Italian offered names and slang from English and Vietnamese chats, and a swipe could write them: `va` became "bả". Each of these languages now keeps to the words that you typed in it. What was learned before counts as English or Vietnamese.
- **Swiping English on an AZERTY keyboard** no longer mixes up A and Q: `machine` came out as "mqchine".

## 1.10.1-beta.5 — 2027-01-02

- **Landscape keyboard,** as in the stable app since 1.10.0. The keys and panels have equal side margins, and the keyboard surface fills the width with square top corners.
- **Chinese in landscape.** The characters in the strip are no longer cut off at the top and bottom.

## 1.10.1-beta.4 — 2027-01-02

- **Vietnamese with VNI,** as in the stable app since 1.10.0. Choose it under **Settings → Languages and layout → Vietnamese input** and type the marks with digits: `xin chao2` gives **xin chào**. The number row shows by itself while you type Vietnamese, and the same digit again writes the digit: `a44` gives **a4**. Suggestions, auto-correct and the emoji search work with it; the keys do not grow and the word before is not looked at again. Telex stays the default.

## 1.10.1-beta.3 — 2027-01-01

- **A tidier strip for Chinese.** The first answer no longer runs into the round corner of the keyboard, and has round ends itself. The list behind the arrow stands in even columns with more room, and the arrow that closes it is where the one was that opened it.

## 1.10.1-beta.2 — 2027-01-01

- **Chinese, a first trial.** Turn on 简体中文 under **Settings → Languages and layout** and type whole sentences in pinyin, without spaces or tones and without the Internet. Space takes the first answer, a tap takes another one, and the arrow shows all of them. The first letters are enough for common words (`nh` → 你好), Return keeps the letters, and Backspace right after a choice brings the pinyin back. The keys for signs have the Chinese ones.
- **How good it is.** On 3,000 test sentences the first answer was right for about 75 of 100, and one of the first five for 87. Nobody who types Chinese every day has tried it yet, so reports are welcome.
- **It learns what you choose,** with the same switch as the other languages, on the phone only.
- **Not there yet:** slide to type, traditional characters, correction of slips and text replacement in Chinese.
- The other languages work as before.

## 1.10.1-beta.1 — 2027-01-01

- **Fast typing no longer turns into a swipe.** A thumb that slips, or leaves for the next key a moment too early, types its letter instead of a whole word, also when both thumbs are down at once, and a quick slip leaves no trail. Words can still be swiped right after a tap.
- **Text replacement on Android 13** also works in the app's own text fields while suggestions and auto-correct are off, and in e-mail fields there.

## 1.10.0-beta.1 — 2027-01-01

- **Text replacement.** Add your own shortcuts under **Settings → Keyboard → Text replacement**, or import and export the list. A space, punctuation or Return expands a shortcut. Backspace restores it after a space or punctuation. The shortcuts are stored on the device.

## 1.9.0-beta.1 — 2026-12-30

The multilingual beta is an app of its own, **Keyboard iOS Multilingual**, next to the stable Keyboard iOS.

- **Five new typing languages.** Spanish, French, German, Portuguese and Italian have offline autocorrect, accent restoration, next-word suggestions, slide to type, and emoji search and suggestions. Spanish starts with a dedicated Ñ key, French with AZERTY and German with QWERTZ.
- **Settings and dictation in seven languages.** Set the interface language separately from your typing languages. Dictation understands local punctuation commands. Spoken corrections through Gemini are available in English and Vietnamese.
- **Smoother keyboard opening:** Reuses the keyboard view in place when opening letters, caches the window blur/outline state, avoids duplicate strip refreshes and window theme passes in `onStartInputView`, and hides the Android 15+ caption bar once per window session to stop the opening stutter and jump.
- **Everyday words are corrected like others.** The source of the word lists marks German `kommen`, Portuguese `crianças`, Spanish `perro` or Italian `ragazze` as possibly offensive, so no typo ever became one of them. Swear words stay out as before.
- **Portuguese is spelled as today.** `voo`, `ideia` and `cinquenta` are no longer changed into the spelling from before the reform.
- **Rare words stay as typed.** Each new language knows up to 110,000 more words, such as `rangeaient` or `volevate`. The keyboard leaves them alone and offers none of them.
- **Apostrophes in French and Italian.** `ce ne` is no longer kept as `c'è ne`, and `l'Etat` becomes `l'État` with its capital.
- **Three or more typing languages.** The one in use stays in memory, so swiping in it does not have to wait after a change.
- **Dictation** takes `a capo di` and `à la ligne de départ` for words, not for a new line.

## 1.9.0 — 2026-12-30

- **The stable release.** English and Vietnamese work just as in 1.8.3, which has settled. Nothing else has changed, and your settings and learned words stay.
- **A multilingual beta to try.** Spanish, French, German, Portuguese and Italian come in an app of their own, Keyboard iOS Multilingual. It installs next to this one and shares nothing with it.

## 1.8.3 — 2026-12-29

- **Holding a symbol or digit now selects its first alternate right away,** without repeating the key itself in the popup: holding `-` opens `_ – — •` with `_` pre-selected so releasing types `_` immediately (and the same for `0` → `°`, `/` → `\`, `”` → `"`, `’` → `'`, `€` → `₫`/`$`, `.` → `…`/`.com`, `?` → `¿`, `!` → `¡`, `=` → `≠`, etc.).

## 1.8.2 — 2026-12-29

- **Holding symbols and digits now opens their alternates,** just like letters: `-` offers `_`, `–`, `—` and `•` (and `_` offers `-`, `–`, `—`, `•`), `0` offers `°` (also on the optional number row), `/` and `\` switch to each other, `(` and `)` offer brackets, `”` and `’` offer straight `"`, `'`, `` ` `` and directional quotes, `€`/`$`/`£`/`¥` offer other currencies (including `₫`), `.` offers `…` (and `.com`, `.vn`, `.net`, `.org`, `.edu` in email fields), `?` and `!` offer `¿` and `¡`, `&` offers `§`, `%` offers `‰`, and `*`, `+`, `=`, `<`, `>` offer `×`, `±`, `≠`, `≈`, `≤`, `≥`. English `L` also offers `Ł`. Choosing a straight `'` from `’` returns to the letters, like `’`.

## 1.8.1 — 2026-12-28

A review of 1.8.0 turned these up.

- **The clipboard list leaves private copies out also while the keyboard is hidden.** What you copied after hiding the keyboard in a password field or a private window came into the list, and so did a link from the menu of such a window. Text copied over the lock screen came in once the phone was unlocked.
- **A locked phone uses nothing of its owner's words.** **Add marks** still acted there. Private windows no longer change what was learned before, or the category that the emoji panel opens with, and an emoji chosen in an address or where an app wants no suggestions is no recent one.
- **Keys and tokens are known inside a line as well,** such as `GEMINI_API_KEY=…` or an address. On Android 15 and later the clipboard list is then hidden from those who watch your shared screen, and now so is the page where you enter your own key. It forgets an unfinished key when you go back.
- **What you dictated stays with its text field.** If another one happened to end in the same words, the next online dictation went on from the last one and sent it to Google again.
- **A key that you remove stays away,** also if it was still being saved. A busy keystore no longer costs you a key from version 1.4.1.
- **Backspace no longer deletes everything.** With two thumbs in haste, the emoji key and then Backspace, it went on by itself until the text was gone.
- **Words drawn out in a chat,** such as twenty `ư` in a row, are learned like others, and then ended the keyboard at every start.
- **What the keyboard has learned is no longer lost** if you type and leave right after it has started, and stays deleted once you turn learning off.
- **English sentences on the Vietnamese keyboard** no longer get names with marks: `luyeb` became "Luyến". Between Vietnamese words it still does.
- **Backspace takes back the right word** in apps that do not tell where the cursor is, the words changed earlier or later in the text can still be brought back by a tap, and late autocorrect leaves file extensions after a dot alone.
- **Crashes and failures fixed:** a clipboard list full of pinned items when the keystore answers late, a null editor info at input start, a lone mark in the emoji search, Ñ after another word, learned words with letters of other languages, which stopped all swiping in Vietnamese, a change of the settings while the keyboard closes, and a sheet in the settings that stayed for good if you went back at once.
- Dictation without a key notices when the recognizer is gone, instead of waiting for it to take more sound, and a continued online dictation that fails right after you stop keeps the newly recorded audio for fallback.
- For those who build the app: the auto-correct data is only built from the files that `SOURCE.json` names, unless `--allow-mismatch` says otherwise, models are loaded without running code from them, and the checks of an APK and of the translations also count under `python3 -O`.

## 1.8.0 — 2026-12-28

- Rebuilt keyboard rendering and touch handling, the editor connection, emoji search, dictation,
  settings and the tools that generate the layout and emoji catalog. The existing keyboard selection
  and preferences carry over.
- Redrew the emoji controls and delete key and revised English interface text.
- Evened out the spacing and emoji size in emoji search results, and updated the Animals & Nature (paw) and Flags tab icons.
- Removed the bundled LatinIME decoder and binary dictionary. English correction uses the app’s
  own tables. If they fail to load, typing continues without English suggestions.
- Open-source licenses now lists each component with its source and license in a single column.
- Reworked the emulator tests for editor changes, gestures and rendering. The regular tests no longer
  save screenshots in shared storage.

## 1.7.5 — 2026-12-28

- **Fewer wrong taps on the microphone.** The keys sit a little lower, with less room below them. A tap just below the return key counts for that key now and no longer starts dictation, and one below the space bar makes a space. The microphone and the globe take only what lands on their picture.
- **The return key shows icons in place of words:** a magnifying glass for Search and Go, a check mark for Done, and arrows for Send, Next and Previous. Only a name that an app has chosen itself, such as "Post", stays a word.
- **Nothing covers the globe and the microphone any more.** On Android 15 and 16, phones with navigation buttons hid half of them, and Android 15 drew two buttons of its own over them.

## 1.7.4 — 2026-12-27

- **Letters are no longer lost when an app changes its text.** A chat empties its field once a message is sent, and some fields group a card number while you type. The key that your finger was on at that moment did not count, and neither did a word that you were swiping. Now your finger finishes what it began.
- **A swiped word gets its capital** also where an app is slow to say that a sentence begins.

## 1.7.3 — 2026-12-27

- **Nothing is copied to a new phone.** Setting one up from the old phone could take the app's settings and files along, although its backup was off. On a new phone you now choose your settings again.
- **The microphone is off once you break a dictation off,** also while the last word still comes in. A recognizer that no longer listens cannot keep it on, and the next recording waits until the last one has ended. Online dictation forgets the sound as soon as it is over.
- **What you delete stays deleted.** Turning **Learn from my typing** off right after the keyboard had started could bring back what it had learned.
- **A busy keystore costs nothing any more.** If Android could not encrypt or decrypt for a moment, the clipboard list was deleted or replaced by the next copy, with all pinned items, and the API key was gone until the app started again. Now the keyboard tries again and leaves the file alone until that works.
- **No letters from nowhere.** Sliding up from below the keys, from the microphone or from the strip could type the letter under your finger, and from the globe it could leave the accents open. A finger that leaves the globe no longer changes the language.
- **A swipe that Android breaks off** no longer finishes the word before it or leaves a space. Of two quick swipes while the word lists still load, only the first gets a capital, and the second is chosen to fit it.
- **Suggestions stay in their place.** A next word or an emoji that came late could replace text that you had selected meanwhile. Tapping a word offers what you had typed only for the word that was changed, not for the same one elsewhere.
- **A double space makes a period** only if nothing comes between the two spaces. A letter and a Backspace did not count.
- **The return key** also works where an app gives it nothing but a name, such as "Post", and says "Previous" where it goes back a field.
- **Emoji with accents in English.** The search finds `crêpe`, `café`, `piña`, `türkiye` and `réunion`, and `réunion` gets its flag in the strip.
- **The emoji panel** returns to where you were once you have chosen a skin tone, says when there are no recent emoji yet, and forgets the search when you tap a category. Backspace and the globe stop when your finger leaves them.
- **Dictation** no longer writes "null" or gives up a connection that took long to open. It puts a space before a bracket, a price or an emoji, and names such as Linh keep their capital. A word like `foo_bar` no longer costs you another one. If the phone's recognizer itself may not use the microphone, you see an error instead of the same page over and over.
- **Clipboard list.** A row that Android takes from your finger closes instead of being deleted, and quick deletions leave no loose line behind.
- **Updates** that are there already are not downloaded again, and if Android's question did not come up, another tap brings it back. If you have refused the microphone twice, **Settings → Dictation** opens Android's settings for it.
- **Fewer waits.** The clipboard list, the emoji panel after a search, importing a font and saving the QR code no longer hold up the screen.
- **Crashes fixed:** the emoji panel in a very low window, a change of language while accents are open, and a button in the settings that has no size yet. The native code checks what it is handed, and too little memory there no longer ends the app.
- TalkBack no longer moves a slider to its start. The typing score also counts words with suggestions and auto-correct turned off.

## 1.7.2 — 2026-12-26

- **Emoji while you type.** The right end of the strip offers the emoji for a word, as on iPhone: ❤️ for `tim` or `love`, 🎂 for `sinh nhật`, 🧋 for `trà sữa`. Tap it and it takes the place of the word. After a space it goes behind the word instead, and so it does after things you say: `mệt quá` stays and gets its 😫. It knows 1,500 words and phrases in Vietnamese, most of them also without marks, and 1,300 in English, countries besides, and uses your skin tone. `không vui` gets no smile. **Settings → Keyboard → Word and emoji suggestions** turns it off together with the words.
- **A crash is fixed.** On the Vietnamese keyboard, a letter right after ❤️, ☺️ and a quarter of all other emoji ended the keyboard, and so did one right after a word in Thai, Arabic, Hindi or Hebrew.
- **The microphone listens once you let go of it,** no longer as soon as you touch it. A swipe home that began there recorded for a moment, and one that you broke off left the microphone on.
- **The whole clipboard list is encrypted in its file.** Only what an app marked as sensitive or what looked like a key was before; other copied passwords were plain text there. A list from an earlier version is encrypted when the keyboard starts. Copying no longer holds up the keys either.
- **Fast typing with two thumbs** keeps the capital after `Hi. ` and the suggestion you tapped, also when the next key is down before the last finger has left.
- **Private windows keep their emoji, microphone and suggestions.** Where an app asks keyboards not to learn, the keyboard treated the field like a password. Now everything works there, but nothing is kept: no word, no recent emoji and no copy. The clipboard list stays away, as before.
- **Return on the number page** brings a capital along with the letters.
- **The return key** does what the app has a name of its own for, such as "Post", and shows that name.
- The settings no longer go blank when the search for updates ends in the middle of a back swipe.

## 1.7.1 — 2026-12-26

- **Telex leaves the marks in longer words alone.** Typing on after `HàNội` or `café` moved them: B made "HạNôib". `hòa` and N still make "hoàn".
- **The microphone stays off once you have stopped.** If Google's model failed right after that, the phone's recognizer began to listen again. Now it only writes what you had said until then.
- **Turning the clipboard history off deletes it at once,** also while the keyboard is not running. The file used to stay then, and the old list could come back. The same goes for what the keyboard has learned.
- **Addresses stay as typed.** **Add marks** no longer changes words in web addresses, where `ban` became "bạn", or in fields that ask for no suggestions, and no next words are offered there. Telex itself goes on.
- **Only a word that was changed offers what you had typed.** In `the cat teh`, tapping the first "the" offered "teh" as well.
- **Next words** no longer turn up after you delete the space, where "you" made "thankyou", and no longer vanish in apps that are slow to tell where the cursor is.
- **Backspace in the emoji search** goes back to what you had typed: `hearts` without its S finds hearts again, also on the Vietnamese keyboard. A search for `heart red` looks for both words as typed.
- **Updates** can be looked for again when the connection broke off in the middle of the answer. The page used to stay at "Checking…".
- A word that is fixed a moment after the space gets its line like any other. A swiped word that you take back no longer counts against the same swipe in the next text field. The end of one dictation can no longer end the next.
- On Android 13 and 14, screen readers read the emoji that a search has found, and no longer those from before. On Android 13, changed words get their line in the app's own fields, too.

## 1.7.0 — 2026-12-26

- **The keyboard looks at each word once more when the next one is there.** `their is` becomes "there is", `triều nay` "chiều nay", `better then me` "better than me", and `wh at` "what", whether the space came by itself or a thumb hit the space bar instead of a letter. Backspace right after it takes the change back, and the word then stays for good. Typed with the slips that real people make, 3.2% of the Vietnamese and 1.5% of the English test words still come out wrong, down from 4.2% and 1.9%.
- **Changed words show.** A word that the keyboard changed has a thin line under it until you write the next one, as on iPhone. Tap a changed word at any time and the strip offers what you had typed. Web pages and some apps show no line.
- **Typing without marks** (Settings → Keyboard → Add marks) gets 92% of the words right in the test sentences, up from 76%. The marks of each word are chosen together with those of the word before: `ban` is "bạn", but `ban dem` "ban đêm". It also works with auto-correct off.
- **A space bar that forgives.** A letter tapped a little too low, on the edge of the space bar, goes on with the word if it is not over yet: `khô` and N make "khôn" instead of "khô " and a new word. In simulated typing this catches about half of such slips, and none of 31,000 real spaces was lost. The keys next to the space bar do the same.
- **Swiped words** are looked at again as well. In simulated swipes 15 to 18% fewer words come out wrong.
- **Better next words in Vietnamese.** Suggestions look at the last two words instead of one: after `cảm ơn` they offer "anh", "bạn" and "các". In the test sentences the right word is now among the three 27% of the time, up from 12%. Words that you have begun and the key areas profit too. The app had these phrases already, but used them for auto-correction only.
- **What you write on purpose stays.** `iOS`, `GIF`, `SOS`, `US` and `WLAN` on the Vietnamese keyboard are no longer taken for "nó", "gì", "số", "ú" and "LAN", and neither are `ios`, `reset`, `lofi`, `esim` and `checkin` in small letters. In English, `child's` no longer becomes "children", `battery's` "batteries", `ID` "I'D" and `otp` "top". In 100,000 words of well-written English the keyboard now changes one in 3,500 that was right; it was one in 420.
- **A new icon** in graphite, with gray keys.
- **Typing score.** **Settings → Keyboard → Typing score** shows for each version how often you pressed Backspace, how many words the keyboard fixed and how many fixes you took back. It keeps numbers only, on the phone, and goes when you turn off **Learn from my typing**.
- **The clipboard list keeps passwords, one-time codes, API keys and tokens** like everything else you copy. They used to be left out. In its file they are encrypted with a key that this phone's keystore holds; whoever uses your unlocked phone can read them in the list. **Settings → Keyboard → Clipboard history** turns the list off and deletes it. On Android 15 and later the keyboard asks Android to hide a list with a secret in it from those who watch your shared screen.
- **Emoji search in Vietnamese.** Every emoji has Vietnamese words now, Telex works in the search field, and whole words come first: `chó` finds dogs, no longer chopsticks and a haircut.
- **The emoji search has the cursor.** It blinks in the search field now, no longer in the app's own field behind it. A word that your typing language does not know is looked up in your other one, and Backspace under the emoji goes on while you hold it. The keys no longer wait for the search. Flags are found by their country: `us`, `usa`, `uk`, `vn`, `Mỹ`, `Nhật Bản`.
- **As on iPhone,** the letters come back after an apostrophe from the number page, a double space makes no period in web addresses and terminals, and Return brings a capital only where a sentence begins.
- **Updates** no longer fail with "Try again later" because other people on the same mobile network or VPN asked GitHub too often.
- **Five crashes are fixed:** switching to another keyboard in the middle of a word that this one does not know, typing `|` in the emoji search, two kinds of answers from online dictation, and importing an emoji font on a phone without a file picker.
- **Tidier inside.** The sound of a dictation is forgotten as soon as it is written, the microphone is let go of when the recognizer hangs, and downloaded updates that were never installed are deleted.

## 1.6.2 — 2026-12-25

- **Chat words stay after "ok" and other English words.** On the Vietnamese keyboard, one such word was enough to take the next one for English, so `ok ko` became "ok ok", `ok bt` "ok but" and `dc ib` "dc in". Chat words and common Vietnamese words without marks, as in `sorry tao`, now only give way when the whole sentence is clearly English. Typos in English sentences are fixed as before; right after a lone "ok" or "hello", a few more are left as typed.

## 1.6.1 — 2026-12-25

- **Chat words get no capitals on the Vietnamese keyboard.** `nyc` and `dc` stay as typed instead of turning into NYC and DC, and so do `uk`, `ms`, `hong` and the others. It happened after a word that also starts an English sentence, such as "ok", "hello" or "facebook". Names such as London still get their capital in an English sentence, and the English keyboard still writes NYC.

## 1.6.0 — 2026-12-25

**Major security fix. Please update.** The whole app, its engine and its updates were reviewed and attacked on purpose. These holes are closed; nobody is known to have used any of them.

- **Clipboard history on a locked phone.** Some apps show a text field over the lock screen, for example to answer a call. There the keyboard offered the clipboard list as anywhere else, so whoever held the phone could read and paste what its owner had copied, without the PIN. While the phone is locked, the keyboard now offers no clipboard, suggestions, emoji or microphone and neither uses nor learns any words. Telex goes on, and everything is back once the phone is unlocked.
- **Dictation without an API key** went to any app with the name of Google's recognizer. On a phone without Google's own, another app could take that name and get the sound, even without permission to use the microphone. Now the app must have come with the phone or be signed like the Google app or the Play Store that did.
- **Your API key** goes to Google's server and nowhere else. Had that server redirected a request, the key would have gone along to the next one.
- **Other apps** can open the settings and nothing else. The page to try the keyboard and an old preview page were open to them too; the preview is gone.
- **A crash.** The English fallback dictionary read outside its memory at a tap without a place on the board, such as an apostrophe. It is only used if the app's own word lists cannot be read.
- A file that is not a font is no longer taken for one when you import an emoji font.

## 1.5.6 — 2026-12-25

- **Liquid Glass is the default style.** New installs start with it. If you had the app before and never chose a style, yours stays as it was; **Settings → Keyboard → Theme & Style** switches it. Where Android does not blur windows, as in battery saver, the keyboard uses opaque colors by itself, as before.
- Two notes in the keyboard settings are down to one line.

## 1.5.5 — 2026-12-25

- **Updates need no GitHub token any more.** The project is public now, and **Settings → Updates** finds new versions among its releases. As before, the app looks once a day at most, when you open the settings; **Check automatically** turns that off. A token that you entered in an earlier version is deleted from the phone. Delete it on GitHub too.
- **Settings are tidier.** Most of the small print is gone, and what is left is one short line. Telex is a small table, the privacy page is four short parts with a link to the full policy, and rows that did nothing are gone.
- **Settings → Dictation** shows where to get a free API key.
- On Android 13, dictation no longer stops after the first sentence on the app's own **Try the keyboard** page.
- **Support the developer** has a better-looking bank name and an evenly drawn QR code, also in the saved picture.

## 1.5.4 — 2026-12-25

- Vietnamese no longer jumps back to English by itself after you switch to another keyboard and return. Android then sometimes repeated the language it has on file for this keyboard, which the globe key does not change, and the keyboard took it for your choice. Now only another language than before counts as one, so picking a language in Android's own keyboard list still works while this keyboard is open.
- **Settings → Privacy and Android warnings** no longer says that the app has no signing identity: every release is signed with the same certificate.

## 1.5.3 — 2026-12-24

- **Show key areas** has a new look. Thin blue lines follow the borders exactly, instead of red ones in steps with blue bits wherever a letter took over part of a neighbor. The areas themselves are the same.
- Hold a letter for its accents: the highlight now keeps the same distance to the edge of the popup all around, also in the corners, and its own edge is as smooth as the popup's.

## 1.5.1 — 2026-12-24

Fixes a crash in 1.5.0.

- Going back and forth between this keyboard and another one several times could crash it. Since 1.5.0 the keyboard loads its words as soon as it starts, and each start loaded a new copy, about 45 MB, while old ones were still in memory. Where Android gives an app 192 MB, that was full after about four. All starts now share one copy, and a keyboard that is closed lets go of it.
- The memory of the swipe model, about 4 MB for each start, was never given back. Now it is.
- Should there still be no room for the words, the keyboard goes on without swiping and suggestions instead of crashing.

## 1.5.0 — 2026-12-24

**Big update: now with swipe.** Slide across the letters to type, in Vietnamese and English. The keyboard reads swipes with a model of its own, trained for this app, that runs on the phone.

### Swipe typing

- Slide from letter to letter and lift your finger at the end of the word. The strip shows the best guess while you slide, and what else it may have been once the word is written. Words bring their own spaces, and one Backspace takes a swiped word back; the same swipe right after that gives the next best word.
- Vietnamese swipes need no shape marks, only the Telex key of the tone. It may come last or, as many type it, before the last letter: `khong` gives "không", `chaof` and `chafo` "chào", `duocj` and `duojc` "được", `guir`, `guri` and `gwri` "gửi". A tone key tapped right after a swipe still changes the tone.
- A trail follows the finger as on iOS: widest under it, thinning to a point within half a second.
- A swiped word is never auto-corrected. **Settings → Keyboard → Slide to Type** turns swiping off.

### How good it is

FUTO publishes real swipes of English sentences for tests like this one, and what the big keyboards make of the first 20,000 of them that are longer than a letter:

| Keyboard | First word wrong | Right word not among the first four |
| --- | --- | --- |
| **Keyboard iOS 1.5.0** | **7.83%** | **3.72%** |
| FUTO Swipe | 7.38% | 4.19% |
| iOS | 10.82% | 7.14% |
| Gboard | 11.05% | 5.66% |

The other three rows are [FUTO's own](https://github.com/futo-org/android-keyboard/releases/tag/0.1.29), measured in the keyboards themselves. The first row is this app's model and word search on the same swipes, run on a computer with the words before each swipe known; swipes for words with digits, which it cannot write, count as wrong. FUTO does not say how it treats those or the words before, so take differences of a few tenths as a draw. Without the words before, the first row reads 9.59% and 3.87%.

So the first word is wrong about as often as with FUTO Swipe and over a quarter less often than with Gboard or iOS.

There is no public collection of Vietnamese swipes, so the Vietnamese numbers below come from swipes put together from pieces of real ones. How real people's Vietnamese swipes fare has not been measured, nor has the speed on a phone; in an emulator a swipe takes 4 to 8 ms to read.

### How the model was trained

- It is a small convolution net with 1.09 million weights (2.2 MB). From the path of the finger it tells for 32 moments which key was meant. It knows no words: the app weighs the path against its word lists and the two words before.
- **First round:** 20 passes over 895,512 real swipes from [swipe.futo.org](https://swipe.futo.org) (MIT license). Half of them are mirrored, reversed and bent together with their keys, so that the net learns to read paths instead of expecting English.
- **Second round:** English has hardly any two-letter words and no tone keys, so after the first round "đc" was not read right once in 40 tries. Now 400,000 swipes over Vietnamese syllables, teencode and random keys were glued together from pieces of the real ones, with the tone last or before the last letter and with or without `w` for ư, ơ and ă. The net made 5 more passes with a quarter of them mixed in.

| First word right | After the first round | 1.5.0 |
| --- | --- | --- |
| Vietnamese sentences, tone last (`chaof`) | 87.2% | 93.3% |
| Vietnamese sentences, tone before the last letter (`chafo`) | 87.2% | 91.4% |
| Vietnamese words with ư, ơ or ă, swiped over `w` (`gwri`) | 91.8% | 97.6% |
| Teencode and other short words | 82.2% | 96.1% |
| English, the 20,000 swipes above | 92.1% | 92.2% |

- Training takes about 75 minutes on a MacBook with an M1 Max. [data/swipe](data/swipe/README.md) has the sources and every step.

### Teencode

- The keyboard knows about 590 chat words, such as "vcl", "bic", "mò", "khum" and "hỉu". A swipe over their keys gives them as they are. Where a usual word has nearly the same path, as "họ" has for "hok", that word may come first and the chat word waits in the strip.
- Typed ones stay too: auto-correct used to turn "hỉu" into "hiểu", "lém" into "ném" and "gòi" into "gì". Where Telex leaves the keys as they are, a space makes the chat word: `sddt` gives "sđt", `vdd` "vđ", `zaayj` "zậy".

### Also new

- The highlight in the accent popup is grey with a black letter, as on iOS 26, instead of blue with a white one.
- **Settings → Updates** shows in a few lines what is new, also before an update.
- Only English and Vietnamese are left, for typing and in the settings. Hungarian, German, French, Spanish, Italian, Portuguese, Polish and Dutch are gone with their dictionaries.
- The English word list loads faster when the keyboard starts.

## 1.4.2 — 2026-12-23

The app updates itself.

- **Settings → Updates** finds new versions in the private repository `keyboard-ios-releases`, downloads them and hands them to Android, which asks you before it installs. It needs a GitHub token of your own that can read this one repository. The app looks once a day at most, when you open the settings.
- An update is only installed if its checksum is the published one and its signature is the same as before.
- The token and the API key for dictation are now encrypted with a key that never leaves the phone's keystore. A key saved by 1.4.1 is encrypted when it is next used.
- API keys and access tokens no longer enter the clipboard list; those already in it are removed.
- **Settings → Dictation → API key** is a text field with a Save button; it no longer takes the key from the clipboard by itself. Below it stands whether the key is valid.

## 1.4.1 — 2026-12-23

Online dictation, with Internet access for it.

- Dictation can use Google's live model with your own Gemini API key: copy the key, then tap **Settings → Dictation → API key**. Words appear while you speak, with Vietnamese and English mixed.
- With the live model, what you correct aloud is carried out: "Jimmy, not Gemini", "à nhầm, 8 giờ", "xóa câu vừa rồi", also after the microphone was off. You can turn this off.
- Without a key or a connection the phone's recognizer takes over, and Google's now comes before the one that the phone's maker preset. Until now the preset one was used even where it did not work. A recognizer that you installed and chose yourself still comes first.
- The app now has the Internet permission. Only dictation uses it: it sends your voice and the dictated text to Google while the microphone is on. What you type never leaves the phone.

## 1.4.0 — 2026-12-23

A major upgrade for dictation. It uses the phone's speech recognizer as before, and the app still has no Internet permission.

- Dictation keeps listening through pauses and stops after four seconds of silence or a tap on the microphone. It used to end at the first short pause, because the recognizer never got the setting for it.
- Dictation tries again after a network or recognizer error, and with the phone's other recognizer if the first one fails. It used to give up, sometimes without a word.
- Google's recognizer now gets the sound from the keyboard itself. With its own recording it often lost what was said after a pause.
- Dictation writes only the marks that you speak: "phẩy", "dấu chấm", "chấm than", "xuống dòng", "comma", "question mark" and so on. Only the question mark still comes by itself.
- While dictation listens, its status is plain text in the middle of the strip, and the microphone stands on a large disc as on iOS 26, dark grey or white in dark mode.
- Dictation starts as soon as you have allowed the microphone, goes on in the case of the sentence it continues, and ends when you send the message or move the cursor. Its text is no longer underlined.
- Vietnamese: a mark taken back by typing its key twice stays away in abbreviations too: `offc` stays "ofc" after a space; it used to turn back into "offc".
- The letters and icons on the keys are slightly lighter. The globe and microphone below them are a little larger, and black or white instead of grey.
- Drawing a key press takes about a third of the work it used to.

## 1.3.1 — 2026-12-22

- Vietnamese: common words stay Vietnamese unless the sentence is clearly English. `did` at the start of a message gives "đi" again; 1.3.0 turned it into "did".
- Vietnamese: typing a mark key twice gives the plain word and auto-correct leaves it alone: `didd` → "did", `ass` → "as", `dadd` → "dad".
- English: words with marks that the keyboard learned while typing Vietnamese no longer turn up on the English keyboard.

## 1.3.0 — 2026-12-22

A major upgrade for auto-correct, in English and Vietnamese. In simulated sloppy typing of sentences it had never seen, wrong words fell from 6.8% to 2.8% in English, from 3.9% to 2.1% in Vietnamese, and from 8.4% to 3.2% for English typed on the Vietnamese keyboard.

- English auto-correct knows common misspellings ("falculty" → "faculty"), run-together words ("alot" → "a lot"), and missing apostrophes and capitals, and chooses words by the two before them.
- Vietnamese auto-correct also chooses by the two words before, tells apart syllables that sound alike (hỏi/ngã, s/x, d/gi, ch/tr) and adds forgotten marks in text that has marks. Text typed wholly without marks stays as it is.
- English sentences typed on the Vietnamese keyboard stay English and get the English corrections.
- "Learn from my typing" no longer learns misspellings of usual English words ("falculty"), however often they are typed or taken back with Backspace, and forgets those it had learned. To keep such a word, choose it in the suggestion strip; choosing the correction makes the keyboard forget the word again.
- Taking back a correction and then deleting the word no longer teaches the word.
- Word data loads as soon as a text field opens, not at the first letter.
- The clipboard list has more room: the grey bar above its title, which did nothing, and the ABC and delete buttons below it are gone. The ✕ closes the list.

## 1.2.3 — 2026-12-21

- More room between the letters of 123, ABC, Search and the language name on the space bar, about as on iOS. They used to be squeezed together as soon as the strip had shown a word.

## 1.2.2 — 2026-12-21

- The letter callout is shaped like the iPhone's: its head stands higher above the key, with softer shoulders and a smooth outline, and the letter sits in its middle. It is brighter than the keys in dark mode and has no shadow there.
- Liquid Glass style: the callout and the accent popup are see-through like the keys, so the app's color shows in them. They used to be almost solid white or grey with a bright rim.
- The letters, numbers and icons on the keys are bolder, about as heavy as on iOS, and capitals slightly smaller.
- Tapping the space bar still inserts a space when the device is busy and the release arrives after the trackpad hold timer fires.

## 1.2.1 — 2026-12-20

- Vietnamese: an O typed after "ươ" now gives "uô" ("cưới" + O → "cuối", "mướn" + O → "muốn"). It used to give "cưối".
- Typing takes about a quarter less processor time for people who never chose a typing language: the keyboard asked Android for the phone's language again for every key it drew.

## 1.2.0 — 2026-12-20

- Dynamic key areas, as on iOS: the drawn keys stay put, but a tap between two letters goes to the one that fits the word so far (after "ther", the gap between W and E types E). The middle of a key always types that key, so names and slang still work. English and Vietnamese look at every word of their dictionary, weighted by how often people use it, and at the word before; the other typing languages use the last few letters. Off in passwords and wherever words are not composed. Switch: Settings → Keyboard → Dynamic key areas.
- "Show key areas" draws each letter's live area over the keys, with blue where it took over part of a neighbor.
- Vietnamese: typos are fixed at the space ("khpng" → "không", "tieegns" → "tiếng", "khoongbieets" → "không biết"), as long as the taps were close to the other word. Slang and abbreviations ("ko", "dc", "ntn"), names and words without marks stay as typed.
- Vietnamese: English words that Telex changed come back at the space ("tét" → "test", "ừii" → "wifi"), and typos in them are fixed. Everyday syllables stay Vietnamese ("mã", not "max").
- English: fixes swapped and doubled keys and a missed space ("atlk" → "talk", "seeyou" → "see you"), and no longer turns names and new words into other words ("numpy" → "bumpy").
- The keyboard learns where your taps land and the words only you use, on the phone only and never in password, email, address or private fields. Undoing a correction with Backspace keeps that word from then on. Switch: Settings → Keyboard → Learn from my typing; turning it off deletes what was learned. See PRIVACY.md.
- "Đắk" and "Lắk" can be typed with the tone last ("ddawks").
- The app grows by about 1.1 MB for the word data.

## 1.1.1 — 2026-12-20

- Holding the space bar now turns the keyboard into a trackpad, as on iOS: the keys go blank and sliding moves the cursor by characters and lines. It no longer switches language; the globe does that.
- The cursor stops at either end of the text instead of jumping to another field.
- The accent popup is more compact, and a blue pill glides to the chosen letter with a light tick. In the Liquid Glass style, the popup and the key callout are now glass that bends and frosts the keys behind them.
- With the suggestion strip shown, the keyboard window no longer resizes when an accent popup opens.
- Languages: Vietnamese comes right below English, and the globe follows the order shown in Settings.

## 1.1.0 — 2026-12-20

- Settings restyled on iOS 26 Liquid Glass; the keyboard itself is unchanged. The back button, sheet buttons and pop-up menu are now glass that bends and blurs what scrolls behind it, and switches, the height slider and the segmented tabs turn into a clear lens while held. The shaders are adapted from Kyant0/AndroidLiquidGlass (Apache-2.0).
- Settings pages slide in and out with parallax, the back gesture drags the page along with the finger (Android 14+), and going back returns to the same scroll position. Page titles fade into a blurred top edge instead of a solid bar.
- "Try the keyboard" lies on a soft blue-to-violet wallpaper with light and dark versions and frosted text fields, so the translucent keyboard styles have something to show.
- Theme & Style shows a small live keyboard preview above the tabs. Skin tone is picked from a row of hands, keyboard height has a "Default" button and a tick at 100 %, and the emoji font opens a menu in place.
- "Support the developer" is a bottom sheet that can be swiped away; its buttons show the result themselves instead of a toast. Privacy and Open-source licenses open as Settings pages.
- The Keyboard page starts with Appearance, followed by the suggestion strip, text, emoji and feedback.
- Long explanations under settings are split so each one sits under the group it describes, in all ten languages.

## 1.0.4 — 2026-12-19

- Turning off "Show suggestions above keys" keeps the clipboard button above the keys, also while typing. The strip goes away only when Clipboard history is off too.

## 1.0.3 — 2026-12-19

- Tablets (600 dp and wider) keep the full keyboard in landscape: the emoji key, globe, microphone and suggestion/clipboard strip no longer disappear. The compact landscape layout is now for phones only.
- Holding the space bar switches language even when the device is busy; a late hold timer could type a space instead.
- Clipboard: deleting the last item shows "No Copied Text" right away; the list used to stay blank until it was opened again. Deleting the last pinned or last recent item also drops its section header.
- Clipboard: leaving the list while a deleted row is still collapsing no longer crashes the keyboard.

## 1.0.2 — 2026-12-19

- Clipboard: changed pinned item badges and pin glyphs from orange to iOS blue (`#007AFF` light / `#0A84FF` dark).
- Clipboard: replaced horizontal swipe-off deletion with a gentle vertical collapse animation (`260 ms` ease-out height shrink and fade synced with Liquid Glass cards).

## 1.0.1 — 2026-12-19

- Liquid Glass cut-through (`PorterDuff.Mode.SRC`) now applies to clipboard item cards and bottom `ABC` / delete pills, the emoji panel and emoji search input fields, and suggestion strip highlights instead of stacking over the board tint into flat grey.
- Standard style now honors live cross-window blur translucency consistently across the clipboard sheet (board and cards), emoji panel, and emoji search bar, and refreshes open clipboard or emoji panels when system cross-window blur toggles.
- Added pixel-level rendering regression coverage in `KeyboardRenderingTest` for Liquid Glass cut-through alpha and Standard blurred/unblurred board tints.

## 1.0.0 — 2026-12-19

- Keyboard iOS is now its own app: application ID `io.github.ducanhdz208.keyboardios` (debug `io.github.ducanhdz208.keyboardios.debug`), so it installs beside the original iOS Keyboard for Android instead of updating it, published at https://github.com/ducanhdz208/keyboard-ios with credit to Yxonyx's original in the README and the bundled notice.
- Added a Liquid Glass keyboard style (Settings → Keyboard → Appearance → Style): a translucent board over a slightly lighter window blur, also on the emoji panel, emoji search and clipboard sheet. Each key replaces the board under it instead of stacking on it, so keys take on the colour of the app behind (deep purple over a purple chat) rather than turning flat grey. Dark glass is a near-black veil with dim grey keys; light glass stays light over dark apps, with softer keys and darker globe and microphone glyphs. Suggestion highlights, the emoji search fields, clipboard cards and pills use the same tints. It keeps the blur on while an accent popup is open, so the board never flashes opaque. Standard stays the default and is unchanged, and Liquid Glass falls back to it when Android turns cross-window blur off (for example in battery saver). Debug builds add a backdrop screen (`hu.keyboard.proof.debug.GlassBackdropActivity`, with `--es scene stripes|purple|dark|resize`) for checking the blur over colour; `resize` shows an app that paints black under the keyboard, which is what shows in the top corners there (for example in Chrome's dark address-bar suggestions).
- Dark keyboard: replaced the rose-plum palette with neutral greys of the same brightness (board, keys, strip, popups, emoji panel, emoji search and clipboard sheet).
- Clipboard: the red delete action now shows only where a row has slid away, instead of sitting under the whole row.
- Renamed the app and keyboard to "Keyboard iOS" (launcher, input method list, Settings and setup text in all ten languages, now including a full Vietnamese interface translation; the licence notice keeps the upstream project name). New app icon: a frosted mini keyboard with violet keys and a blue space bar on a deep purple gradient, also shown on the Settings card, with a matching themed-icon layer.
- Settings: Theme and Style share one "Theme & Style" page. The active typing language and the space-bar cycle list became a single "Typing languages" checklist, with a layout row for each checked language that has more than one layout; English and Vietnamese are on by default. Added full Vietnamese interface localization (`values-vi`) in Settings and Android per-app language settings, plus an offline VietQR support dialog (`Settings → Support the developer`, with one-time prompt after setup, QR image export and account-number copy). Back now walks back through sub-pages across Android 13 to 16 and OEM gesture skins such as OriginOS (via both a sub-page-scoped `OnBackInvokedCallback` that preserves predictive back-to-home at the root screen and an `onBackPressed()` fallback when system predictive back is off), instead of closing Settings. Restyled toward iOS 26: a round glass back button holding only the chevron, rounder groups, capsule switch and slider knobs, and redrawn filled row icons (keyboard, microphone, lock, sparkles, globe, heart) on softly shaded tiles.

## 1.0.2 (pre-rename fork) — 2026-12-18

- Fixed intermittent Vietnamese Telex typing failures: enabled Telex in browser address/search bars (`TYPE_TEXT_VARIATION_URI`) and `TYPE_NULL` custom/WebView inputs while keeping password and email fields literal; synchronized `CompositionSession` synchronously on language switches, `onStartInputView`, preference changes and emoji-search exits; wrapped tail pickup + compose in atomic `InputConnection` batch edits with a commit fallback when editors reject composing spans; preserved active composition across stale pre-compose `onUpdateSelection` callbacks; and handled NFD combining marks and active selections cleanly.
- Tightened letter spacing (`-0.039em`) on suggestion strip words for a more compact iOS-like look.
- Redesigned landscape layout: removed the bottom microphone and globe bar below the fourth row so key rows grow ~20% taller while clearing the gesture navigation bar, and placed the language-switch globe key in the emoji key's slot (tap for next language, hold for keyboard picker) across letters, numbers and symbols pages.

## 1.0.1 (pre-rename fork) — 2026-12-18

- Fixed landscape rendering proportions: scaled key glyphs, icons, corner radii and cross-window blur outline cleanly to landscape heights, raised landscape board height to ~54% of the screen, updated layout immediately on orientation changes (`onConfigurationChanged`) and hid the idle/clipboard strip in landscape.
- Redesigned numeric, phone and date/time fields into an iOS-style 3×4 numpad (`1–9` with T9 sub-labels in portrait including `JIM` under `1`, centered `0`, frameless bottom-right `delete` and bottom-left punctuation, no bottom globe/mic controls, and thicker symmetric side margins).
- Tuned the space-bar language code (`EN`, `VI`) to a slightly shorter, bolder style.

## 1.0.0 (pre-rename fork) — 2026-12-17

- Recalibrated the keyboard height scale so the former 113% height is now the 100% default
  (previously saved height values migrate once to preserve their physical height).
- Smooth, curvature-continuous (G2) top-left and top-right corners across the keyboard,
  emoji, emoji-search and clipboard surfaces, un-stretched at every keyboard height and
  matched to the window's cross-window blur outline so no square blur bleeds past the curve.
- Dark theme palette tuned to a deep rose-plum charcoal gradient (`#372533` to `#2d1f2c`)
  with warm plum-grey keys (`#554957`) across the keyboard, emoji, emoji-search and
  clipboard panels.
- Fixed top-row key preview callouts so top-row keys (`Q`–`P`, `1`–`0`) always pop up
  cleanly inside the available headroom with optically centered labels.
- Fixed standard extended Vietnamese Telex rules: lone `w` after `gi-` (`giwx` → `giữ`,
  `giwax` → `giữa`, `giwongf` → `giường`), extended `w`-as-`ư` inside `ươ` compounds
  (`ngwoif` → `người`, `ddwocj` → `được`, `twong` → `tương`), open `uơ` vs closed `ươ`
  (`huow` → `huơ`, `thuowr` → `thuở`, `thuowng` → `thương`) and horn on the first `u` of
  `ưu` (`luuw` → `lưu`, `cuuws` → `cứu`).
- Redesigned the clipboard panel as an iOS modal inset-grouped sheet: top grabber pill,
  centered title with circular dismiss button, scroll-triggered header hairline, elevated
  16 dp cards, soft orange pin badges, swipe-left trash icon action and symmetrical
  translucent `ABC` / delete pill controls at the bottom.
- Redrawn the Return arrow as a bolder, cleaner iOS return-left symbol (`↵`) with heavier
  medium action labels (`Go`, `Search`, `Send`, `Done`), harmonized Shift/Delete/Emoji
  stroke weights and crisper emoji category icons (still drawn in code, with no Apple font
  or proprietary SF Symbols bundled).
- Redesigned the emoji panel to match iOS: 4 rows of smaller, evenly spaced emoji (~7
  columns with a peek of the next column), an iOS category bar with `ABC` on the left,
  compact category icons with a circular selection highlight in the middle and delete on
  the right, plus bottom-left globe (tap for next language, hold for keyboard picker) and
  bottom-right microphone aligned to the main keyboard's bottom row.
- Vietnamese suggestions from a syllable model built from subtitle and Wikipedia counts
  (CC BY-SA 4.0, see `data/vietnamese/`): typing without marks offers the marked forms
  (tieng → tiếng, khong → không), a started syllable is completed, the marks you typed are
  kept, and the previous syllable decides the order (tiếng → việt).
- Next-word predictions after a space, as on iOS: three words from the dictionary's word
  pairs (the Vietnamese model for Vietnamese). Tap one to insert it with a space and get
  the next three. Backspace or moving the cursor clears them; the clipboard symbol shows
  only when there is nothing to predict.
- New setting, Vietnamese tone marks at space (off by default): when on, a word typed
  without marks takes the most likely ones at the space; the first Backspace restores it.
  When off, the word is kept as typed and the marked forms are only suggested.
- The emoji panel scrolls as one continuous strip through every category, as on iOS:
  columns fill top to bottom, each category's title stays at the left edge while it
  passes, a swipe keeps gliding, the category bar follows the scroll and a category tap
  glides to it. Page numbers are gone. Each visible emoji stays an accessibility button.
- A lower suggestion strip (about three quarters of its former height).
- Settings reduced to three screens: languages and layout, one Keyboard screen
  (suggestions, text, appearance, feedback, emoji skin tone and font) and dictation, plus
  privacy and the licenses. The timing sliders, emoji panel options, the in-development
  list, clearing recent emoji and the full reset are gone; their defaults stay.
- Keep the suggestion strip for the whole field, as on iOS, so the keyboard no longer
  jumps between words. It always has three cells; before typing, the middle one opens
  the clipboard history.
- Clipboard history, on by default: the clipboard symbol in the middle of the idle strip
  opens an iOS-style list in place of the keys. Tap an item to paste it, hold it to pin it,
  swipe it left to delete it. Up to 50 items are kept in private, no-backup storage until
  deleted; pinned items stay on top. Turning the history off deletes it. Sensitive-marked
  clips and copies made in password or no-learning fields are not kept. This replaces the
  single clipboard offer.
- Fill the keyboard to the screen's bottom edge and corners instead of drawing its own
  rounded bottom.
- iPhone-style bottom row: 123, emoji, space and return in the key row; a globe (tap for
  the next language, hold for other keyboards) and the microphone below. Key labels and
  icons keep their shape at every keyboard height.
- Heavier key labels. Emoji, globe, microphone, shift, Caps Lock, delete and return
  symbols redrawn to the proportions of the iOS keyboard; the globe and microphone are grey.
- Show the typing language's short code (EN, VI…) in the space bar's lower right corner,
  in tall, narrow letters as on iOS.
- iOS light colours: a light grey-blue board, white keys without shadow and dark grey
  suggestions.
- Optional number row above the letters, in square keys as wide as the letter keys and
  with smaller digits; the 123 and #+= pages fill the same height.
- Key vibration is off by default; it can be turned on under Settings → Keyboard.
- Vietnamese typing with extended Telex (aa â, aw ă, ee ê, oo ô, ow/[ ơ, uw/w/] ư, dd đ,
  s f r x j tones, z to remove them, marks anywhere in the word, double key to undo),
  classic tone placement (hòa, thúy). The strip offers the keys as typed. There is no
  Vietnamese interface translation yet.
- Settings redesigned in the iOS style: grouped lists, collapsing large titles, coloured
  row icons, iOS switches and checkmark choice lists, in light and dark.

## Earlier previews

The [original changelog through 0.8.4-preview](https://github.com/Yxonyx/ios-keyboard-for-android/blob/cd43c10eb016a180f7a117d112812d07b7b78a98/CHANGELOG.md)
covers the versions before the fork. The same history is in Git at `cd43c10`.
