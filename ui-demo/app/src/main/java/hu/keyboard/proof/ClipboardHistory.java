// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * The keyboard's clipboard list: copied text kept in private app storage until the user deletes
 * it. Pinned items stay at the top and are never pushed out; at most {@link #LIMIT} items are kept,
 * the oldest unpinned one leaving first. Passwords, codes, API keys and tokens are kept like the rest, but
 * encrypted in the file. The last seen clip is remembered by its key (the system clip's timestamp, or a
 * hash), so an item the user deleted is not added again while it is still on the clipboard.
 */
final class ClipboardHistory {
  static final int LIMIT = 50;
  /** Longer copies are not kept; Android still pastes them normally. */
  static final int MAX_CHARS = 10_000;

  /** @param secret whether the app that copied it says so, or it looks like a key or token */
  record Item(String text, long time, boolean pinned, boolean secret) {
    private Item with(long newTime, boolean pin) {
      return new Item(text, newTime, pin, secret);
    }
  }

  /** Display order: pinned items first, then the rest, each newest first. */
  private final List<Item> items = new ArrayList<>();
  private String lastKey = "";

  List<Item> items() {
    return Collections.unmodifiableList(items);
  }

  int pinnedCount() {
    int count = 0;
    for (Item item : items) if (item.pinned()) count++;
    return count;
  }

  /**
   * Returns whether this clip was already seen, and remembers it otherwise. A clip copied in a
   * private field is marked seen without being added, so it is not added later either.
   */
  boolean seen(String key) {
    if (key.equals(lastKey)) return true;
    lastKey = key;
    return false;
  }

  /** Adds copied text at the top of its group; copying an item again moves it up. */
  void add(String text, long now, boolean secret) {
    if (text == null || text.isBlank() || text.length() > MAX_CHARS) return;
    int existing = indexOf(text);
    Item before = existing < 0 ? new Item(text, now, false, false) : items.remove(existing);
    boolean pinned = before.pinned();
    items.add(pinned ? 0 : pinnedCount(), new Item(text, now, pinned, secret || before.secret() || Secret.in(text)));
    while (items.size() > LIMIT) items.remove(lastUnpinnedOrLast());
  }

  void remove(String text) {
    int index = indexOf(text);
    if (index >= 0) items.remove(index);
  }

  /** Pinning moves an item to the top; unpinning puts it at the top of the recent items. */
  void togglePin(String text) {
    int index = indexOf(text);
    if (index < 0) return;
    Item item = items.remove(index);
    boolean pinned = !item.pinned();
    items.add(pinned ? 0 : pinnedCount(), item.with(item.time(), pinned));
  }

  void clear() {
    items.clear();
  }

  private int indexOf(String text) {
    for (int i = 0; i < items.size(); i++) if (items.get(i).text().equals(text)) return i;
    return -1;
  }

  private int lastUnpinnedOrLast() {
    for (int i = items.size() - 1; i >= 0; i--) if (!items.get(i).pinned()) return i;
    return items.size() - 1;
  }

  private static final int PINNED = 1, SECRET = 2;

  /**
   * A small line-based format: a version, the last seen key, the text of all secret items together, then one
   * item per line. A secret one has its place in the list, but no text there.
   *
   * @param seal encrypts a text, or gives "" where that is not possible; the secrets are then left out
   */
  String encode(UnaryOperator<String> seal) {
    StringBuilder out = new StringBuilder(), secrets = new StringBuilder();
    for (Item item : items) {
      if (item.secret()) secrets.append(escape(item.text())).append('\n');
      out.append(item.time())
          .append('\t')
          .append((item.pinned() ? PINNED : 0) + (item.secret() ? SECRET : 0))
          .append('\t')
          .append(item.secret() ? "" : escape(item.text()))
          .append('\n');
    }
    String sealed = secrets.length() == 0 ? "" : seal.apply(secrets.toString());
    return "clipboard-v2\n" + escape(lastKey) + "\n" + sealed + "\n" + out;
  }

  /**
   * Reads {@link #encode} output; unreadable data gives an empty list rather than an error.
   *
   * @param open undoes what {@code seal} did, or gives ""
   */
  static ClipboardHistory decode(String data, UnaryOperator<String> open) {
    ClipboardHistory history = new ClipboardHistory();
    if (data == null) return history;
    String[] lines = data.split("\n", -1);
    // The first version had no secrets.
    int first = lines[0].equals("clipboard-v2") ? 3 : lines[0].equals("clipboard-v1") ? 2 : Integer.MAX_VALUE;
    if (lines.length < first) return history;
    history.lastKey = unescape(lines[1]);
    String[] secrets = first < 3 || lines[2].isEmpty() ? new String[0] : open.apply(lines[2]).split("\n");
    int next = 0;
    List<Item> pinned = new ArrayList<>(), recent = new ArrayList<>();
    for (int i = first; i < lines.length; i++) {
      String[] parts = lines[i].split("\t", 3);
      if (parts.length != 3) continue;
      try {
        int kind = Integer.parseInt(parts[1]);
        boolean secret = (kind & SECRET) != 0;
        String text = !secret ? unescape(parts[2]) : next < secrets.length ? unescape(secrets[next++]) : "";
        if (text.isBlank() || text.length() > MAX_CHARS) continue;
        Item item = new Item(text, Long.parseLong(parts[0]), (kind & PINNED) != 0, secret || Secret.in(text));
        (item.pinned() ? pinned : recent).add(item);
      } catch (NumberFormatException skipped) {
        // A damaged line is dropped; the rest of the list stays usable.
      }
    }
    history.items.addAll(pinned);
    history.items.addAll(recent);
    while (history.items.size() > LIMIT) history.items.remove(history.lastUnpinnedOrLast());
    return history;
  }

  static String escape(String value) {
    StringBuilder out = new StringBuilder(value.length() + 8);
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      switch (ch) {
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> out.append(ch);
      }
    }
    return out.toString();
  }

  static String unescape(String value) {
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch != '\\' || i + 1 == value.length()) {
        out.append(ch);
        continue;
      }
      char next = value.charAt(++i);
      out.append(next == 'n' ? '\n' : next == 'r' ? '\r' : next == 't' ? '\t' : next);
    }
    return out.toString();
  }
}
