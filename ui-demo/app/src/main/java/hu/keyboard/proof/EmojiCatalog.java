// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.graphics.Typeface;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import org.json.*;

/**
 * Complete versioned Unicode data with keywords in English and Vietnamese, including variants. Search goes by
 * whole words first: of the typing language with their marks, then without them, then of English.
 */
public final class EmojiCatalog {
  public static final class Entry {
    public final String emoji, name, keywords, key;
    public final int group;
    private final Map<String, String> kw;
    /** The code of a flag's country, "us", and a short name that people use for it, "usa"; else "". */
    private final String country, nickname;
    /**
     * The keywords as "|one|two words|", as written and plain: the English ones, and those of the last other language
     * that was searched. They are kept, as a search may go from one language to the other at every key.
     */
    private String english, englishPlain, ownLanguage, own, ownPlain;

    Entry(JSONObject value) {
      this(
          value.optString("emoji"),
          value.optString("name"),
          languages(value.optJSONObject("kw")),
          value.optInt("group"), value.optString("subgroup"));
    }

    Entry(String emoji, String name, Map<String, String> kw, int group) {
      this(emoji, name, kw, group, "");
    }

    Entry(String emoji, String name, Map<String, String> kw, int group, String subgroup) {
      this.emoji = emoji;
      this.name = name;
      this.kw = kw;
      keywords = keywords("en");
      this.group = "heart".equals(subgroup) ? 7 : group;
      String base = emoji.replaceAll("[\\x{1F3FB}-\\x{1F3FF}]", "");
      key = base.isEmpty() ? emoji : base;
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
      return ("|" + keywords.toLowerCase(Locale.ROOT).replace(" | ", "|") + "|")
          .replace("|flag: ", "|").replace("|cờ: ", "|");
    }

    /** Active language keywords, then English ones, then the Unicode name. */
    public String keywords(String language) {
      language = language.split("[-_]")[0].toLowerCase(Locale.ROOT);
      String own = kw.getOrDefault(language, ""), en = kw.getOrDefault("en", "");
      return (own.isEmpty() || language.equals("en") ? "" : own + " | ")
          + (en.isEmpty() ? "" : en + " | ")
          + name;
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
      int rank = fit(search.english ? english : own, search.text);
      if (rank < NO) return rank;
      if (search.marked) {
        // Who types in English writes "cafe" as well as "café". The beginning of a word is not enough: "chó" is no
        // chocolate, but a word of another language.
        int plain = search.english && search.typed ? fit(englishPlain, search.plain) : NO;
        return plain <= WHOLE ? plain : NO;
      }
      if (!search.english) rank = Math.min(rank, FITS + fit(ownPlain, search.plain));
      rank = Math.min(rank, 2 * FITS + fit(englishPlain, search.plain));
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
    private static int fit(String keywords, String text) {
      int best = NO, place = -1, from = 0;
      for (int at = keywords.indexOf(text); at >= 0; at = keywords.indexOf(text, at + 1)) {
        for (; from < at; from++) if (keywords.charAt(from) == '|') place++;
        char before = at == 0 ? 0 : keywords.charAt(at - 1), after = keywords.charAt(at + text.length());
        boolean first = before == '|', whole = after == '|' || after == ' ';
        // "không vui" is not what someone looks for who types "vui".
        boolean not = keywords.startsWith("không ", at - 6) || keywords.startsWith("khong ", at - 6);
        if (not || (!first && before != ' ')) continue;
        best = Math.min(best, first && after == '|' ? Math.min(place, 3) : whole ? 4 : first ? 5 : 6);
      }
      return best;
    }

    private static Map<String, String> languages(JSONObject value) {
      Map<String, String> result = new HashMap<>();
      if (value != null)
        for (Iterator<String> it = value.keys(); it.hasNext(); ) {
          String lang = it.next();
          result.put(lang, value.optString(lang));
        }
      return result;
    }
  }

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
      typed = own;
      StringBuilder words = new StringBuilder();
      // The bar parts the keywords from each other.
      for (String word : query.replace('|', ' ').trim().toLowerCase(Locale.ROOT).split("\\s+"))
        words
            .append(words.length() == 0 ? "" : " ")
            // Only Vietnamese moves a tone to its usual place: "réunion" is no "reúnion".
            .append(english ? Normalizer.normalize(word, Normalizer.Form.NFC) : VietnameseModel.normalize(word));
      text = words.toString();
      plain = normalize(text);
      marked = !plain.equals(text);
    }
  }

  private static EmojiCatalog instance;
  private final List<Entry> all = new ArrayList<>();
  private final LinkedHashMap<String, List<Entry>> families = new LinkedHashMap<>();
  private final Map<String, Entry> byEmoji = new HashMap<>();
  public final String version;

  private EmojiCatalog(Context context) {
    try {
      JSONObject data =
          new JSONObject(
              new String(
                  context.getAssets().open("emoji/catalog.json").readAllBytes(),
                  StandardCharsets.UTF_8));
      version = data.getString("version");
      JSONArray entries = data.getJSONArray("entries");
      for (int i = 0; i < entries.length(); i++) {
        Entry item = new Entry(entries.getJSONObject(i));
        all.add(item);
        byEmoji.put(item.emoji, item);
        families.computeIfAbsent(item.key, key -> new ArrayList<>()).add(item);
      }
    } catch (Exception ex) {
      throw new IllegalStateException("Invalid emoji catalog", ex);
    }
  }

  public static synchronized EmojiCatalog get(Context context) {
    if (instance == null) instance = new EmojiCatalog(context);
    return instance;
  }

  public int count() {
    return all.size();
  }

  /** One emoji of each family, in the skin tone last asked for. */
  private List<Entry> displayed;
  private String displayedSkin;

  public synchronized List<Entry> display(KeyboardSettings settings) {
    String skin = settings.text("skin", "");
    if (skin.equals(displayedSkin)) return displayed;
    List<Entry> result = new ArrayList<>();
    for (List<Entry> variants : families.values()) {
      Entry selected = variants.get(0);
      // Skin modifiers are components, not standalone emoji.
      if (selected.group == 9) continue;
      if (!skin.isEmpty()) {
        for (Entry item : variants)
          if (item.emoji.contains(skin)
              && item.emoji
                  .codePoints()
                  .filter(cp -> cp >= 0x1f3fb && cp <= 0x1f3ff)
                  .allMatch(cp -> cp == skin.codePointAt(0))) {
            selected = item;
            break;
          }
      }
      result.add(selected);
    }
    displayedSkin = skin;
    return displayed = Collections.unmodifiableList(result);
  }

  public List<Entry> variants(Entry item) {
    return families.get(item.key);
  }

  public List<Entry> filter(KeyboardSettings settings, int group, String query) {
    return filter(settings, group, query, settings.language());
  }

  /** What a search shows, and for which text. */
  record Found(String text, List<Entry> emoji) {}

  /**
   * Searches for a text, or for its keys where only they find something, as Telex makes "heảt" of "heart". Without
   * a text it is the recent emoji.
   */
  synchronized Found find(Context context, KeyboardSettings settings, String text, String typed) {
    List<Entry> found = renderable(context, filter(settings, text.isBlank() ? 0 : 1, text));
    if (!found.isEmpty()) return new Found(text, found);
    if (text.isBlank()) return new Found(text, renderable(context, filter(settings, 1, "")));
    List<Entry> byKeys = typed.equals(text) ? List.of() : renderable(context, filter(settings, 1, typed));
    return byKeys.isEmpty() ? new Found(text, found) : new Found(typed, byKeys);
  }

  /** Gets everything ready that the first search and the panel need, which takes a while. */
  synchronized void prepare(Context context, KeyboardSettings settings) {
    renderable(context, display(settings));
    for (String language : settings.languages()) search(display(settings), "a", language);
  }

  public synchronized List<Entry> filter(KeyboardSettings settings, int group, String query, String language) {
    if (!query.isBlank()) return search(display(settings), query, language, settings.languages());
    List<Entry> result = new ArrayList<>();
    if (group == 0) {
      for (String recent : settings.text("emoji_recent", "").split("\\|"))
        if (byEmoji.containsKey(recent)) result.add(byEmoji.get(recent));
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

  public void remember(KeyboardSettings settings, String emoji) {
    LinkedHashSet<String> recent = new LinkedHashSet<>();
    recent.add(emoji);
    recent.addAll(Arrays.asList(settings.text("emoji_recent", "").split("\\|")));
    recent.remove("");
    List<String> list = new ArrayList<>(recent);
    settings
        .prefs
        .edit()
        .putString("emoji_recent", String.join("|", list.subList(0, Math.min(60, list.size()))))
        .apply();
  }

  public String[][] legacy(KeyboardSettings settings) {
    List<Entry> entries = display(settings);
    String[][] values = new String[entries.size()][];
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      values[i] = new String[] {e.emoji, e.keywords(settings.language()), String.valueOf(e.group)};
    }
    return values;
  }

  /** Small letters without marks, and đ as d. */
  public static String normalize(String text) {
    String small = text.toLowerCase(Locale.ROOT);
    int plain = 0;
    while (plain < small.length() && small.charAt(plain) < 128) plain++;
    return plain == small.length() ? small : VietnameseModel.fold(small);
  }

  // Keep the full catalog for other devices and imported fonts. Avoid empty boxes in the IME.
  private final android.graphics.Paint glyphPaint = new android.graphics.Paint();
  private final Map<String, Boolean> supported = new HashMap<>();

  synchronized List<Entry> renderable(Context context, List<Entry> entries) {
    Typeface face = font(context);
    if (glyphPaint.getTypeface() != face) {
      supported.clear();
      glyphPaint.setTypeface(face);
    }
    List<Entry> visible = new ArrayList<>();
    for (Entry entry : entries)
      if (supported.computeIfAbsent(entry.emoji, glyphPaint::hasGlyph)) visible.add(entry);
    return visible;
  }

  static boolean isFont(File file) {
    return new Typeface.Builder(file).build() != null;
  }

  /** Guards the font on its own: the keyboard asks for it while the catalog may still be loading. */
  private static final Object FONT = new Object();
  private static Typeface cachedFont;
  private static long fontStamp;
  /** Which of the emoji in the strip can be drawn, and with which font. */
  private static final android.graphics.Paint STRIP = new android.graphics.Paint();
  private static final Map<String, Boolean> DRAWN = new HashMap<>();

  public static Typeface font(Context context) {
    File file = new File(context.getFilesDir(), "emoji-font.ttf");
    synchronized (FONT) {
      if (!file.exists()) {
        cachedFont = null;
        fontStamp = 0;
        return Typeface.DEFAULT;
      }
      try {
        if (cachedFont == null || fontStamp != file.lastModified()) {
          cachedFont = new Typeface.Builder(file).setFallback("sans-serif").build();
          fontStamp = file.lastModified();
        }
        return cachedFont;
      } catch (Exception ex) {
        return Typeface.DEFAULT;
      }
    }
  }

  /** Whether the phone can draw an emoji, without the catalog. */
  static boolean draws(Context context, String emoji) {
    Typeface face = font(context);
    synchronized (FONT) {
      if (STRIP.getTypeface() != face) {
        DRAWN.clear();
        STRIP.setTypeface(face);
      }
      return DRAWN.computeIfAbsent(emoji, STRIP::hasGlyph);
    }
  }
}
