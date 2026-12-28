// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;
import hu.keyboard.proof.Secret;

/**
 * The keyboard's clipboard list: copied text kept in private app storage until the user deletes
 * it. Pinned items stay at the top and are never pushed out; at most {@link #LIMIT} items are kept,
 * the oldest unpinned one leaving first. Passwords, codes, API keys and tokens are kept like the rest;
 * {@link ClipboardFile} encrypts them all. The last seen clip is remembered by its key (the system clip's timestamp,
 * or a hash), so an item the user deleted is not added again while it is still on the clipboard.
 */
public final class ClipboardHistory {
  static final int LIMIT = 50;
  /** Longer copies are not kept; Android still pastes them normally. */
  public static final int MAX_CHARS = 10_000;

  /** @param secret whether the app that copied it says so, or it looks like a key or token: nobody else may see it */
  public record Item(String text, long time, boolean pinned, boolean secret) {
    private Item with(long newTime, boolean pin) {
      return new Item(text, newTime, pin, secret);
    }
  }

  /** Display order: pinned items first, then the rest, each newest first. */
  private final List<Item> items = new ArrayList<>();
  private String lastKey = "";
  /** Whether the file has a list that could not be read: it is not here, and nothing may be written over it. */
  private boolean unread;

  /** An empty list in place of one that is there but cannot be read for now. */
  static ClipboardHistory unreadable() {
    ClipboardHistory history = new ClipboardHistory();
    history.unread = true;
    return history;
  }

  public boolean unread() {
    return unread;
  }

  /**
   * Takes in the list of the file, which could be read after all. What was copied since then goes on top, as far as the
   * pinned items there leave room for it.
   */
  void recover(ClipboardHistory saved) {
    if (!unread) return;
    unread = false;
    List<Item> since = List.copyOf(items);
    items.clear();
    items.addAll(saved.items);
    if (lastKey.isEmpty()) lastKey = saved.lastKey;
    // The clip that was the last one then is no new copy: it may have been deleted, or not be meant for the list.
    else if (lastKey.equals(saved.lastKey)) return;
    for (int i = since.size() - 1; i >= 0; i--) {
      Item item = since.get(i);
      add(item.text(), item.time(), item.secret());
      int index = indexOf(item.text());
      if (index >= 0 && item.pinned() && !items.get(index).pinned()) togglePin(item.text());
    }
  }

  public List<Item> items() {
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
  public boolean seen(String key) {
    if (key.equals(lastKey)) return true;
    lastKey = key;
    return false;
  }

  /** Adds copied text at the top of its group; copying an item again moves it up. */
  public void add(String text, long now, boolean secret) {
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
  public void togglePin(String text) {
    int index = indexOf(text);
    if (index < 0) return;
    Item item = items.remove(index);
    boolean pinned = !item.pinned();
    items.add(pinned ? 0 : pinnedCount(), item.with(item.time(), pinned));
  }

  public void clear() {
    items.clear();
    unread = false;
  }

  private int indexOf(String text) {
    for (int i = 0; i < items.size(); i++) if (items.get(i).text().equals(text)) return i;
    return -1;
  }

  private int lastUnpinnedOrLast() {
    for (int i = items.size() - 1; i >= 0; i--) if (!items.get(i).pinned()) return i;
    return items.size() - 1;
  }

  /** The list as it is now, for another thread to write. */
  ClipboardHistory copy() {
    ClipboardHistory copy = new ClipboardHistory();
    copy.items.addAll(items);
    copy.lastKey = lastKey;
    copy.unread = unread;
    return copy;
  }

  private static final int PINNED = 1, SECRET = 2;

  /** A small line-based format: a version, the last seen key, then one item per line. */
  String encode() {
    StringBuilder out = new StringBuilder("clipboard-v3\n").append(escape(lastKey)).append('\n');
    for (Item item : items)
      out.append(item.time())
          .append('\t')
          .append((item.pinned() ? PINNED : 0) + (item.secret() ? SECRET : 0))
          .append('\t')
          .append(escape(item.text()))
          .append('\n');
    return out.toString();
  }

  /**
   * Reads {@link #encode} output; unreadable data gives an empty list rather than an error.
   *
   * @param open decrypts the secrets of the second version, which had them apart from the list, or gives ""
   */
  static ClipboardHistory decode(String data, UnaryOperator<String> open) {
    ClipboardHistory history = new ClipboardHistory();
    if (data == null) return history;
    String[] lines = data.split("\n", -1);
    boolean apart = lines[0].equals("clipboard-v2");
    int first = apart ? 3 : 2;
    if (!lines[0].matches("clipboard-v[123]") || lines.length < first) return history;
    history.lastKey = unescape(lines[1]);
    String[] secrets = !apart || lines[2].isEmpty() ? new String[0] : open.apply(lines[2]).split("\n");
    int next = 0;
    List<Item> pinned = new ArrayList<>(), recent = new ArrayList<>();
    for (int i = first; i < lines.length; i++) {
      String[] parts = lines[i].split("\t", 3);
      if (parts.length != 3) continue;
      try {
        int kind = Integer.parseInt(parts[1]);
        boolean secret = (kind & SECRET) != 0;
        String text = !(apart && secret) ? unescape(parts[2]) : next < secrets.length ? unescape(secrets[next++]) : "";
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
