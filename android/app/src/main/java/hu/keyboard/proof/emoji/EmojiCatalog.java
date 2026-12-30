// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import org.json.*;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * Complete versioned Unicode data with keywords across all seven typing languages, including variants. Search goes by
 * whole words first: of the typing language with their marks, then without them, then of English.
 */
public final class EmojiCatalog {
  /** An emoji. With a skin tone it is one of its own. */
  public static final class Entry {
    public final String emoji, name;
    /** The emoji without skin tones, by which its variants belong together. */
    public final String key;
    /** The category of the panel that it is in, from 1 on. */
    public final int group;
    /** For each language "one | two words". */
    private final Map<String, String> kw;
    /** The code of a flag's country, "us", and a short name that people use for it, "usa"; else "". */
    private final String country, nickname;
    /**
     * The keywords as "|one|two words|", as written and plain: the English ones, and those of the last other language
     * that was searched. They are kept, as a search may go from one language to the other at every key.
     */
    private String english, englishPlain, ownLanguage, own, ownPlain;

    /** Unicode has the hearts among the smileys. On a phone people look for them with the symbols. */
    Entry(String emoji, String name, Map<String, String> kw, int group, String subgroup) {
      this(emoji, name, kw, subgroup.equals("heart") ? SYMBOLS : group);
    }

    Entry(String emoji, String name, Map<String, String> kw, int group) {
      this.emoji = emoji;
      this.name = name;
      this.kw = kw;
      this.group = group;
      StringBuilder plain = new StringBuilder();
      emoji.codePoints().filter(cp -> !isTone(cp)).forEach(plain::appendCodePoint);
      key = plain.toString();
      country = country(emoji);
      nickname = NICKNAMES.getOrDefault(country, "");
    }

    /** A flag is written as the two letters of its country, in letters of their own. */
    private static String country(String emoji) {
      int[] letters = emoji.codePoints().map(cp -> cp - 0x1f1e6 + 'a').toArray();
      return letters.length == 2 && letters[0] >= 'a' && letters[0] <= 'z' && letters[1] >= 'a' && letters[1] <= 'z'
          ? new String(letters, 0, 2)
          : "";
    }

    /** Keywords ready to search. The flag of Japan is as much "japan" as "flag". */
    private static String listed(String keywords) {
      return ("|" + keywords.toLowerCase(Locale.ROOT).replace('\u2019', '\'').replace(" | ", "|") + "|")
          .replace("|flag: ", "|")
          .replace("|cờ: ", "|")
          .replace("|bandera: ", "|")
          .replace("|drapeau\u202f: ", "|")
          .replace("|drapeau: ", "|")
          .replace("|flagge: ", "|")
          .replace("|bandeira: ", "|")
          .replace("|bandiera: ", "|");
    }

    /** Whether everyone in the emoji has this skin tone, of those who have any. */
    private boolean allIn(String tone) {
      return emoji.contains(tone) && emoji.codePoints().filter(EmojiCatalog::isTone).allMatch(cp -> cp == tone.codePointAt(0));
    }

    /** All words for the emoji, "one | two words": those of a language, the English ones and its name. */
    public String keywords(String language) {
      String code = language.split("[-_]")[0];
      StringJoiner all = new StringJoiner(" | ");
      if (!code.equals("en") && kw.containsKey(code)) all.add(kw.get(code));
      if (kw.containsKey("en")) all.add(kw.get("en"));
      return all.add(name).toString();
    }

    /** How well the keywords fit a search, 0 best, or {@link #NO}. */
    int rank(Search search) {
      if (english == null) {
        english = listed(name + " | " + kw.getOrDefault("en", ""));
        englishPlain = normalize(english);
      }
      if (!search.english && !search.language.equals(ownLanguage)) {
        own = listed(kw.getOrDefault(search.language, ""));
        ownPlain = normalize(own);
        ownLanguage = search.language;
      }
      if (search.text.isEmpty() || emoji.equals(search.text) || name.equalsIgnoreCase(search.text)
          || search.text.equals(nickname)) return 0;
      if (search.plain.isEmpty()) return NO; // Nothing but marks, and no word is made of those.
      int rank = fit(search.english ? english : own, search.text, search.language);
      if (rank < NO) return rank;
      if (search.marked) {
        // Who types in English writes "cafe" as well as "café". The beginning of a word is not enough: "chó" is no
        // chocolate, but a word of another language.
        int plain = search.english && search.typed ? fit(englishPlain, search.plain, "en") : NO;
        return plain <= WHOLE ? plain : NO;
      }
      if (!search.english) rank = Math.min(rank, FITS + fit(ownPlain, search.plain, search.language));
      rank = Math.min(rank, 2 * FITS + fit(englishPlain, search.plain, "en"));
      // Behind all words that begin so: "do" is for dogs before it is for the Dominican Republic.
      if (search.plain.equals(country)) rank = Math.min(rank, 3 * FITS - 1);
      return Math.min(rank, NO);
    }

    /** Whether the letters stand anywhere in the keywords, also inside a word. */
    boolean holds(Search search) {
      return (!search.english && ownPlain.contains(search.plain)) || englishPlain.contains(search.plain);
    }

    /**
     * 0 to 3 for a whole keyword, as the more fitting ones come first, 4 for whole words of one, 5 and 6 where
     * its first or another word starts so.
     */
    private static int fit(String keywords, String text, String language) {
      if (text.isEmpty()) return NO;
      int best = NO, place = -1, from = 0;
      for (int at = keywords.indexOf(text); at >= 0; at = keywords.indexOf(text, at + 1)) {
        for (; from < at; from++) if (keywords.charAt(from) == '|') place++;
        char before = at == 0 ? 0 : keywords.charAt(at - 1), after = keywords.charAt(at + text.length());
        boolean first = before == '|', whole = after == '|' || after == ' ';
        // "không vui" / "pas content" / "não está feliz" are not what someone looks for when typing the positive word.
        if (!first && (before != ' ' || negated(keywords, at, language))) continue;
        best = Math.min(best, first && after == '|' ? Math.min(place, 3) : whole ? 4 : first ? 5 : 6);
      }
      return best;
    }

    private static boolean negated(String keywords, int at, String language) {
      Set<String> negations = CATALOG_NEGATIONS.getOrDefault(language, Set.of());
      if (negations.isEmpty()) return false;
      int start = keywords.lastIndexOf('|', at - 1) + 1;
      for (int i = start; i < at; ) {
        while (i < at && keywords.charAt(i) == ' ') i++;
        int end = i;
        while (end < at && keywords.charAt(end) != ' ') end++;
        if (end > i && negations.contains(keywords.substring(i, end))) return true;
        i = end;
      }
      return false;
    }
  }

  private static final Map<String, Set<String>> CATALOG_NEGATIONS =
      Map.of(
          "en", Set.of("not"),
          "vi", Set.of("không", "khong"),
          "es", Set.of("no", "nunca", "sin", "jamás", "jamas", "tampoco"),
          "fr", Set.of("ne", "pas", "jamais", "sans", "aucun", "aucune"),
          "de", Set.of("nicht", "kein", "keine", "keinen", "keinem", "keiner", "nie", "ohne"),
          "pt", Set.of("não", "nao", "nunca", "sem", "jamais"),
          "it", Set.of("non", "mai", "senza", "nessun", "nessuno", "nessuna", "no"));

  /** Countries that go by other letters than those of their flags. */
  private static final Map<String, String> NICKNAMES = Map.of("us", "usa", "gb", "uk", "ae", "uae");

  /** The number of ways to fit the keywords of one kind, the last of them for whole words, and the rank of no fit. */
  private static final int FITS = 7, WHOLE = 4, NO = 100;

  /** A search as typed and without marks. Marks say which word is meant, so then only those count. */
  static final class Search {
    final String text, plain, language;
    final boolean marked, english, typed;

    /** @param own whether it was typed in this language. In another one Telex may have made "heảt" of "heart". */
    Search(String query, String language, boolean own) {
      this.language = language.split("[-_]")[0].toLowerCase(Locale.ROOT);
      english = this.language.equals("en");
      boolean vietnamese = this.language.equals("vi");
      typed = own;
      StringBuilder words = new StringBuilder();
      // The bar parts the keywords from each other.
      for (String word : query.replace('|', ' ').trim().toLowerCase(Locale.ROOT).split("\\s+"))
        words
            .append(words.length() == 0 ? "" : " ")
            // Only Vietnamese moves a tone to its usual place: "réunion" is no "reúnion".
            .append(vietnamese ? VietnameseModel.normalize(word) : Normalizer.normalize(word, Normalizer.Form.NFC));
      text = words.toString().replace('\u2019', '\'');
      plain = normalize(text);
      marked = !plain.equals(text);
    }
  }

  /** Where the settings keep the recent emoji, the last one first and with bars between them, and how many. */
  private static final String RECENT = "emoji_recent";
  private static final int RECENTS = 60;
  /** The group of the symbols, and of skin tones and hair on their own: parts of emoji that nobody picks. */
  private static final int SYMBOLS = 7, PARTS = 9;

  private static EmojiCatalog instance;

  /** The version of Unicode's emoji. */
  public final String version;
  private final Map<String, Entry> byEmoji = new HashMap<>();
  /** An emoji and its skin tones, by {@link Entry#key} and in the order of Unicode. */
  private final Map<String, List<Entry>> families = new LinkedHashMap<>();
  private final Glyphs glyphs = new Glyphs();

  private EmojiCatalog(Context context) {
    try (InputStream file = context.getAssets().open("emoji/catalog.json")) {
      JSONObject catalog = new JSONObject(new String(file.readAllBytes(), StandardCharsets.UTF_8));
      version = catalog.getString("version");
      JSONArray entries = catalog.getJSONArray("entries");
      for (int i = 0; i < entries.length(); i++) {
        Entry entry = read(entries.getJSONObject(i));
        byEmoji.put(entry.emoji, entry);
        if (entry.group != PARTS) families.computeIfAbsent(entry.key, key -> new ArrayList<>()).add(entry);
      }
    } catch (IOException | JSONException broken) {
      throw new IllegalStateException("No emoji catalog", broken);
    }
  }

  private static Entry read(JSONObject item) throws JSONException {
    JSONObject keywords = item.getJSONObject("kw");
    Map<String, String> byLanguage = new HashMap<>();
    for (Iterator<String> languages = keywords.keys(); languages.hasNext(); ) {
      String language = languages.next();
      byLanguage.put(language, keywords.getString(language));
    }
    return new Entry(
        item.getString("emoji"), item.getString("name"), byLanguage, item.getInt("group"), item.getString("subgroup"));
  }

  /** Reads the catalog the first time, which takes a while. */
  public static synchronized EmojiCatalog get(Context context) {
    if (instance == null) instance = new EmojiCatalog(context);
    return instance;
  }

  private static boolean isTone(int codePoint) {
    return codePoint >= 0x1f3fb && codePoint <= 0x1f3ff;
  }

  /** How many emoji there are, each skin tone counted. */
  public int count() {
    return byEmoji.size();
  }

  /** One emoji of each family, in the skin tone last asked for. */
  private List<Entry> displayed;
  private String displayedSkin;

  public synchronized List<Entry> display(KeyboardSettings settings) {
    String skin = settings.text("skin", "");
    if (skin.equals(displayedSkin)) return displayed;
    List<Entry> result = new ArrayList<>(families.size());
    for (List<Entry> family : families.values()) {
      Entry shown = family.get(0);
      if (!skin.isEmpty()) shown = family.stream().filter(entry -> entry.allIn(skin)).findFirst().orElse(shown);
      result.add(shown);
    }
    displayedSkin = skin;
    return displayed = Collections.unmodifiableList(result);
  }

  /** An emoji in all its skin tones, first without any. */
  public List<Entry> variants(Entry entry) {
    return families.getOrDefault(entry.key, List.of(entry));
  }

  public List<Entry> filter(KeyboardSettings settings, int group, String query) {
    return filter(settings, group, query, settings.language());
  }

  /** What a search shows, and for which text. */
  public record Found(String text, List<Entry> emoji) {}

  /**
   * Searches for a text, or for its keys where only they find something, as Telex makes "heảt" of "heart". Without
   * a text it is the recent emoji.
   */
  public synchronized Found find(Context context, KeyboardSettings settings, String text, String typed) {
    List<Entry> found = renderable(context, filter(settings, text.isBlank() ? 0 : 1, text));
    if (!found.isEmpty()) return new Found(text, found);
    if (text.isBlank()) return new Found(text, renderable(context, filter(settings, 1, "")));
    List<Entry> byKeys = typed.equals(text) ? List.of() : renderable(context, filter(settings, 1, typed));
    return byKeys.isEmpty() ? new Found(text, found) : new Found(typed, byKeys);
  }

  /** Gets everything ready that the first search and the panel need, which takes a while. */
  public synchronized void prepare(Context context, KeyboardSettings settings) {
    renderable(context, display(settings));
    for (String language : settings.languages()) search(display(settings), "a", language);
  }

  /** What a search finds, or without one the emoji of a group, where 0 is for the recent ones. */
  public synchronized List<Entry> filter(KeyboardSettings settings, int group, String query, String language) {
    if (!query.isBlank()) return search(display(settings), query, language, settings.languages());
    List<Entry> result = new ArrayList<>();
    if (group == 0) {
      for (String recent : recent(settings)) if (byEmoji.containsKey(recent)) result.add(byEmoji.get(recent));
      return result;
    }
    for (Entry item : display(settings)) if (item.group == group) result.add(item);
    return result;
  }

  /** What a search finds in the typing language, or else in another one that the user types in. */
  static List<Entry> search(List<Entry> among, String query, String language, List<String> languages) {
    List<Entry> found = search(among, query, language);
    for (String other : languages)
      if (found.isEmpty() && !other.equals(language)) found = search(among, new Search(query, other, false));
    return found;
  }

  /** The emoji that a search is for, the best first and otherwise in their usual order. */
  static List<Entry> search(List<Entry> among, String query, String language) {
    return search(among, new Search(query, language, true));
  }

  private static List<Entry> search(List<Entry> among, Search search) {
    List<List<Entry>> ranks = new ArrayList<>();
    for (int i = 0; i < 3 * FITS; i++) ranks.add(new ArrayList<>());
    for (Entry item : among) {
      int rank = item.rank(search);
      if (rank < NO) ranks.get(rank).add(item);
    }
    List<Entry> found = new ArrayList<>();
    for (List<Entry> rank : ranks) found.addAll(rank);
    if (found.isEmpty() && !search.marked && search.plain.length() > 2)
      for (Entry item : among) if (item.holds(search)) found.add(item);
    return found;
  }

  private static List<String> recent(KeyboardSettings settings) {
    String kept = settings.text(RECENT, "");
    return kept.isEmpty() ? List.of() : List.of(kept.split("\\|"));
  }

  /** Puts an emoji in front of the recent ones. */
  public void remember(KeyboardSettings settings, String emoji) {
    List<String> recent = new ArrayList<>(recent(settings));
    recent.remove(emoji);
    recent.add(0, emoji);
    if (recent.size() > RECENTS) recent = recent.subList(0, RECENTS);
    settings.prefs.edit().putString(RECENT, String.join("|", recent)).apply();
  }

  /** Small letters without marks, folding đ, ß, œ, æ, and ø to plain Latin letters. */
  public static String normalize(String text) {
    String small = text.toLowerCase(Locale.ROOT);
    int plain = 0;
    while (plain < small.length() && small.charAt(plain) < 128) plain++;
    if (plain == small.length()) return small;
    String folded = VietnameseModel.fold(small);
    if (folded.indexOf('ß') < 0 && folded.indexOf('œ') < 0 && folded.indexOf('æ') < 0 && folded.indexOf('ø') < 0)
      return folded;
    return folded.replace("ß", "ss").replace("œ", "oe").replace("æ", "ae").replace("ø", "o");
  }

  /** Those of the emoji that this phone can draw: an older one lacks the newest. */
  synchronized List<Entry> renderable(Context context, List<Entry> entries) {
    Typeface font = font(context);
    List<Entry> drawn = new ArrayList<>(entries.size());
    for (Entry entry : entries) if (glyphs.has(font, entry.emoji)) drawn.add(entry);
    return drawn;
  }

  /** Which emoji a font can draw. Android takes its time to say so, and is asked only once about each. */
  private static final class Glyphs {
    private final Paint paint = new Paint();
    private final Map<String, Boolean> known = new HashMap<>();

    boolean has(Typeface font, String emoji) {
      if (paint.getTypeface() != font) {
        known.clear();
        paint.setTypeface(font);
      }
      return known.computeIfAbsent(emoji, paint::hasGlyph);
    }
  }

  public static boolean isFont(File file) {
    return new Typeface.Builder(file).build() != null;
  }

  /** Where the settings put the font that the user imports, in the app's own files. */
  private static final String IMPORTED = "emoji-font.ttf";
  /** Guards the font on its own: the keyboard asks for it while the catalog may still be loading. */
  private static final Object FONT = new Object();
  /** The font in use, and when its file was written, or 0 for the one of the phone. */
  private static Typeface font;
  private static long fontStamp;
  /** For the emoji in the strip. */
  private static final Glyphs STRIP = new Glyphs();

  /** The font for emoji: the one that the user imported, or else the one of the phone. */
  public static Typeface font(Context context) {
    File imported = new File(context.getFilesDir(), IMPORTED);
    synchronized (FONT) {
      long stamp = imported.lastModified();
      if (font == null || stamp != fontStamp) {
        font = stamp == 0 ? null : new Typeface.Builder(imported).build();
        if (font == null) font = Typeface.DEFAULT; // Nothing was imported, or it is broken.
        fontStamp = stamp;
      }
      return font;
    }
  }

  /** Whether the phone can draw an emoji, without the catalog. */
  public static boolean draws(Context context, String emoji) {
    Typeface face = font(context);
    synchronized (FONT) {
      return STRIP.has(face, emoji);
    }
  }
}
