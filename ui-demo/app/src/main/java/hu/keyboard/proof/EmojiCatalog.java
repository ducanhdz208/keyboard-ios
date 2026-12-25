// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.graphics.Typeface;
import java.io.File;
import java.nio.charset.StandardCharsets;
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
    /** The keywords as "|one|two words|", in the language they were last searched in: as written, and plain. */
    private String searchLanguage, own, ownPlain, english;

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
    int rank(Search search, String language) {
      if (!language.equals(searchLanguage)) {
        String code = language.split("[-_]")[0].toLowerCase(Locale.ROOT);
        english = normalize("|" + name + "|" + kw.getOrDefault("en", "").replace(" | ", "|") + "|");
        own = code.equals("en") ? english : "|" + kw.getOrDefault(code, "").replace(" | ", "|") + "|";
        ownPlain = normalize(own);
        searchLanguage = language;
      }
      if (search.text.isEmpty() || emoji.equals(search.text) || name.equalsIgnoreCase(search.text)) return 0;
      int rank = fit(own, search.text);
      if (rank < NO || search.marked) return rank;
      rank = Math.min(rank, FITS + fit(ownPlain, search.plain));
      rank = Math.min(rank, 2 * FITS + fit(english, search.plain));
      return Math.min(rank, NO);
    }

    /** Whether the letters stand anywhere in the keywords, also inside a word. */
    boolean holds(Search search) {
      return ownPlain.contains(search.plain) || english.contains(search.plain);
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

  /** The number of ways to fit the keywords of one kind, and the rank of no fit at all. */
  private static final int FITS = 7, NO = 100;

  /** A search as typed and without marks. Marks say which word is meant, so then only those count. */
  static final class Search {
    final String text, plain;
    final boolean marked;

    Search(String typed) {
      StringBuilder words = new StringBuilder();
      // The bar parts the keywords from each other.
      for (String word : typed.replace('|', ' ').trim().toLowerCase(Locale.ROOT).split("\\s+"))
        words.append(words.length() == 0 ? "" : " ").append(VietnameseModel.normalize(word));
      text = words.toString();
      plain = normalize(text);
      marked = !plain.equals(text);
    }
  }

  private static EmojiCatalog instance;
  private final List<Entry> all = new ArrayList<>();
  private final LinkedHashMap<String, List<Entry>> families = new LinkedHashMap<>();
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

  public List<Entry> display(KeyboardSettings settings) {
    List<Entry> result = new ArrayList<>();
    String skin = settings.text("skin", "");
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
    return result;
  }

  public List<Entry> variants(Entry item) {
    return families.get(item.key);
  }

  public List<Entry> filter(KeyboardSettings settings, int group, String query) {
    return filter(settings, group, query, settings.language());
  }

  public List<Entry> filter(KeyboardSettings settings, int group, String query, String language) {
    if (!query.isBlank()) return search(display(settings), query, language, settings.languages());
    List<Entry> result = new ArrayList<>();
    if (group == 0) {
      for (String recent : settings.text("emoji_recent", "").split("\\|"))
        if (!recent.isEmpty()) {
          for (Entry item : all)
            if (item.emoji.equals(recent)) {
              result.add(item);
              break;
            }
        }
      return result;
    }
    for (Entry item : display(settings)) if (item.group == group) result.add(item);
    return result;
  }

  /** What a search finds in the typing language, or else in another one that the user types in. */
  static List<Entry> search(List<Entry> among, String query, String language, List<String> languages) {
    List<Entry> found = search(among, query, language);
    for (String other : languages)
      if (found.isEmpty() && !other.equals(language)) found = search(among, query, other);
    return found;
  }

  /** The emoji that a search is for, the best first and otherwise in their usual order. */
  static List<Entry> search(List<Entry> among, String query, String language) {
    Search search = new Search(query);
    List<List<Entry>> ranks = new ArrayList<>();
    for (int i = 0; i < 3 * FITS; i++) ranks.add(new ArrayList<>());
    for (Entry item : among) {
      int rank = item.rank(search, language);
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
    return java.text.Normalizer.normalize(
            text.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .replace('đ', 'd');
  }

  // Keep the full catalog for other devices and imported fonts. Avoid empty boxes in the IME.
  private final android.graphics.Paint glyphPaint = new android.graphics.Paint();
  private final Map<String, Boolean> supported = new HashMap<>();

  List<Entry> renderable(Context context, List<Entry> entries) {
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

  private static Typeface cachedFont;
  private static long fontStamp;

  public static synchronized Typeface font(Context context) {
    File file = new File(context.getFilesDir(), "emoji-font.ttf");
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
