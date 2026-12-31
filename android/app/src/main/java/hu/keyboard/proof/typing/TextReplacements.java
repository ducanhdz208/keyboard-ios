// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import hu.keyboard.proof.KeyboardSettings;

/**
 * The user's shortcuts and the phrases they stand for. A list never changes: a change makes another one, so the
 * keyboard can read the one it has while the next is written. Its file is read and written on one thread of its own,
 * and stays on this phone.
 */
public final class TextReplacements {
  public record Entry(String shortcut, String phrase) {}

  /** The list with what was imported, and how many rows of the import are in it. */
  public record ImportResult(TextReplacements merged, int imported) {}

  public static final int MAX_SHORTCUT = 64, MAX_PHRASE = 2000, MAX_ENTRIES = 5000;
  public static final long MAX_IMPORT_BYTES = 2L << 20;
  /** A number in the settings that goes up with each change, so that whoever listens reads the list again. */
  public static final String CHANGED_KEY = "text_replacements_changed";

  private static final String FILE = "text_replacements.json";
  private static final String SHORTCUT = "shortcut", PHRASE = "phrase";
  /** An address such as example.com, rather than the end of a sentence. */
  private static final Pattern DOTTED = Pattern.compile("\\p{L}\\.\\p{L}");
  private static final ExecutorService WORK =
      Executors.newSingleThreadExecutor(task -> new Thread(task, "replacements"));
  private static final TextReplacements EMPTY = new TextReplacements(new TreeMap<>());

  /** By the shortcut without regard to case, which is also the order of the list. */
  private final TreeMap<String, Entry> entries;

  private TextReplacements(TreeMap<String, Entry> entries) {
    this.entries = entries;
  }

  public static TextReplacements empty() {
    return EMPTY;
  }

  public boolean isEmpty() {
    return entries.isEmpty();
  }

  public int size() {
    return entries.size();
  }

  public List<Entry> entries() {
    return List.copyOf(entries.values());
  }

  /** The phrase for what was typed, in the case that goes with it, or null if it is no shortcut. */
  public String expand(String token) {
    if (token == null || token.isEmpty() || entries.isEmpty()) return null;
    String typed = nfc(token);
    Entry entry = entries.get(key(typed));
    return entry == null ? null : cased(entry.phrase(), typed);
  }

  /**
   * Only a phrase that is plain lowercase words follows the case of the shortcut. Any other has a case of its own:
   * the capital that the keyboard set by itself must not turn me@example.com into Me@example.com.
   */
  private static String cased(String phrase, String typed) {
    if (hasOwnCase(phrase)) return phrase;
    int[] letters = typed.codePoints().filter(Character::isLetter).toArray();
    if (letters.length == 0 || !Character.isUpperCase(letters[0])) return phrase;
    if (letters.length > 1 && Arrays.stream(letters).allMatch(Character::isUpperCase)) {
      return phrase.toUpperCase(Locale.ROOT);
    }
    int first = phrase.codePointAt(0);
    return new StringBuilder()
        .appendCodePoint(Character.toTitleCase(first))
        .append(phrase.substring(Character.charCount(first)))
        .toString();
  }

  private static boolean hasOwnCase(String phrase) {
    String text = nfc(phrase);
    return !Character.isLetter(text.codePointAt(0))
        || text.codePoints()
            .anyMatch(c -> Character.isUpperCase(c) || Character.isDigit(c) || "@/\\_:".indexOf(c) >= 0)
        || DOTTED.matcher(text).find();
  }

  /**
   * The list with this entry, in place of one whose shortcut differs at most in case.
   *
   * @throws IllegalArgumentException if the entry cannot be used, or is one more than the list holds
   */
  public TextReplacements put(String shortcut, String phrase) {
    if (!usable(shortcut, phrase)) throw new IllegalArgumentException("Unusable shortcut or phrase");
    TreeMap<String, Entry> next = new TreeMap<>(entries);
    if (!add(next, shortcut, phrase)) throw new IllegalArgumentException("The list is full");
    return new TextReplacements(next);
  }

  public TextReplacements remove(String shortcut) {
    if (shortcut == null || !entries.containsKey(key(shortcut))) return this;
    TreeMap<String, Entry> next = new TreeMap<>(entries);
    next.remove(key(shortcut));
    return new TextReplacements(next);
  }

  /** The list as it is stored and exported. */
  public String toJson() {
    try {
      JSONArray array = new JSONArray();
      for (Entry entry : entries.values()) {
        array.put(new JSONObject().put(SHORTCUT, entry.shortcut()).put(PHRASE, entry.phrase()));
      }
      return array.toString(2);
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /**
   * Reads what {@link #toJson} wrote. Unlike an import it skips nothing, so that a damaged file is not taken for a
   * shorter one.
   *
   * @throws IllegalArgumentException if this is anything else
   */
  public static TextReplacements fromJson(String json) {
    if (json == null || !(parse(json) instanceof JSONArray array)) {
      throw new IllegalArgumentException("Not a list of shortcuts");
    }
    TreeMap<String, Entry> read = new TreeMap<>();
    for (Entry row : rows(array)) {
      if (!usable(row.shortcut(), row.phrase()) || !add(read, row.shortcut(), row.phrase())) {
        throw new IllegalArgumentException("Unusable entry");
      }
    }
    return new TextReplacements(read);
  }

  /**
   * Adds what a file holds: the JSON of an export, a JSON object from shortcut to phrase, or lines with a tab between
   * the two. Rows that cannot be used are skipped, and so are new shortcuts for which there is no room.
   *
   * @throws IllegalArgumentException if no row can be used, or the text is too long
   */
  public ImportResult mergeImport(String rawText) {
    if (rawText == null || rawText.length() > MAX_IMPORT_BYTES) {
      throw new IllegalArgumentException("Nothing to import");
    }
    String text = rawText.startsWith("\ufeff") ? rawText.substring(1) : rawText;
    TreeMap<String, Entry> next = new TreeMap<>(entries);
    int usable = 0, imported = 0;
    for (Entry row : importRows(text)) {
      if (!usable(row.shortcut(), row.phrase())) continue;
      usable++;
      if (add(next, row.shortcut(), row.phrase())) imported++;
    }
    if (usable == 0) throw new IllegalArgumentException("No shortcuts found");
    return new ImportResult(new TextReplacements(next), imported);
  }

  /** What may be entries; each still has to be checked. */
  private static List<Entry> importRows(String text) {
    String start = text.strip();
    if (start.startsWith("{") || start.startsWith("[")) {
      Object json = parse(text);
      if (json instanceof JSONArray array) return rows(array);
      if (json instanceof JSONObject object) return rows(object);
      // A shortcut may begin with a bracket too; then its line has the tab.
      if (start.lines().findFirst().orElse("").indexOf('\t') < 0) return List.of();
    }
    List<Entry> rows = new ArrayList<>();
    for (String line : text.split("\r\n|\r|\n")) {
      int tab = line.indexOf('\t');
      if (tab >= 0) rows.add(new Entry(line.substring(0, tab).strip(), line.substring(tab + 1)));
    }
    return rows;
  }

  private static List<Entry> rows(JSONArray array) {
    List<Entry> rows = new ArrayList<>();
    for (int i = 0; i < array.length(); i++) {
      JSONObject row = array.optJSONObject(i);
      rows.add(
          row == null ? new Entry(null, null) : new Entry(string(row.opt(SHORTCUT)), string(row.opt(PHRASE))));
    }
    return rows;
  }

  private static List<Entry> rows(JSONObject object) {
    List<Entry> rows = new ArrayList<>();
    for (Iterator<String> keys = object.keys(); keys.hasNext(); ) {
      String shortcut = keys.next();
      rows.add(new Entry(shortcut, string(object.opt(shortcut))));
    }
    return rows;
  }

  /** A number is not taken for text: it may have lost a leading zero already. */
  private static String string(Object value) {
    return value instanceof String text ? text : null;
  }

  /** The JSON array or object that is the whole of this text, or null. */
  private static Object parse(String text) {
    try {
      JSONTokener tokener = new JSONTokener(text);
      Object value = tokener.nextValue();
      boolean whole = tokener.nextClean() == 0;
      return whole && (value instanceof JSONArray || value instanceof JSONObject) ? value : null;
    } catch (JSONException | StackOverflowError broken) {
      return null;
    }
  }

  private static boolean usable(String shortcut, String phrase) {
    if (shortcut == null || phrase == null) return false;
    String word = nfc(shortcut);
    return !word.isEmpty()
        && word.length() <= MAX_SHORTCUT
        && word.codePoints()
            .noneMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c))
        && !phrase.isBlank()
        && phrase.length() <= MAX_PHRASE;
  }

  /** Whether there was room for this entry, which {@link #usable} has passed. */
  private static boolean add(TreeMap<String, Entry> entries, String shortcut, String phrase) {
    String word = nfc(shortcut), key = key(word);
    if (entries.size() >= MAX_ENTRIES && !entries.containsKey(key)) return false;
    entries.put(key, new Entry(word, phrase));
    return true;
  }

  private static String key(String shortcut) {
    return nfc(shortcut).toLowerCase(Locale.ROOT);
  }

  /** One form for letters with marks, which can also be written as a letter followed by its marks. */
  private static String nfc(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFC);
  }

  private static File of(Context context) {
    return new File(context.getNoBackupFilesDir(), FILE);
  }

  /** The list in the file, or an empty one if there is none that can be read. */
  public static CompletableFuture<TextReplacements> load(Context context) {
    File file = of(context);
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return read(file);
          } catch (IOException failed) {
            warn(failed);
            return EMPTY;
          }
        },
        WORK);
  }

  /**
   * Changes the list that is in the file and writes it. All changes go through here, one after the other, so that an
   * edit made while an import is running is not lost.
   *
   * @param change makes the new list from the one in the file, on the thread of this class
   * @param after gets the new list on the main thread, or null if it could not be made or written
   */
  public static void update(
      Context context, UnaryOperator<TextReplacements> change, Consumer<TextReplacements> after) {
    Context app = context.getApplicationContext();
    File file = of(app);
    WORK.execute(
        () -> {
          TextReplacements next = null;
          try {
            TextReplacements changed = change.apply(read(file));
            write(file, changed);
            next = changed;
          } catch (IOException | RuntimeException failed) {
            warn(failed);
          }
          TextReplacements written = next;
          new Handler(Looper.getMainLooper())
              .post(
                  () -> {
                    after.accept(written);
                    if (written == null) return;
                    SharedPreferences prefs = new KeyboardSettings(app).prefs;
                    prefs.edit().putInt(CHANGED_KEY, prefs.getInt(CHANGED_KEY, 0) + 1).apply();
                  });
        });
  }

  /**
   * A file that cannot be understood is put aside, so that the next change does not overwrite it.
   *
   * @throws IOException if the file is there and cannot be read or put aside, and so must not be written
   */
  private static TextReplacements read(File file) throws IOException {
    try {
      return fromJson(new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8));
    } catch (FileNotFoundException none) {
      return EMPTY;
    } catch (IllegalArgumentException damaged) {
      warn(damaged);
      if (!file.renameTo(new File(file.getPath() + ".bad"))) throw new IOException("Cannot put the file aside");
      return EMPTY;
    }
  }

  private static void write(File file, TextReplacements value) throws IOException {
    AtomicFile target = new AtomicFile(file);
    FileOutputStream out = target.startWrite();
    try {
      out.write(value.toJson().getBytes(StandardCharsets.UTF_8));
      target.finishWrite(out);
    } catch (IOException failed) {
      target.failWrite(out);
      throw failed;
    }
  }

  /** Only the kind of failure: the message could quote what the user typed. */
  private static void warn(Exception failed) {
    Log.w("TextReplacements", "Failed: " + failed.getClass().getSimpleName());
  }
}
