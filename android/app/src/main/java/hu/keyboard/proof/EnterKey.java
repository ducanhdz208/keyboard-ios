// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.view.inputmethod.EditorInfo;

/** What the return key does for an editor, and how it looks, following the iOS convention. */
public final class EnterKey {
  /** What the key shows for the actions of Android. The keyboard draws an icon of its own for each. */
  public static final String SEARCH = "🔍", SEND = "↑", DONE = "✓", NEXT = "→", PREVIOUS = "←";

  private EnterKey() {}

  /** Whether the key asks the editor to do something, rather than starting a new line. */
  static boolean acts(EditorInfo info) {
    if (named(info)) return true;
    return !plain(info.imeOptions)
        && standard(info) != EditorInfo.IME_ACTION_NONE
        && standard(info) != EditorInfo.IME_ACTION_UNSPECIFIED;
  }

  /**
   * What it asks for: one of Android's actions, or one that the app has a name and a number of its own for. With a
   * name alone the app only calls one of Android's differently.
   */
  static int action(EditorInfo info) {
    return named(info) && info.actionId != 0 ? info.actionId : standard(info);
  }

  /** What the key shows: an icon, the name that the app has for it, or nothing for a new line. */
  static String label(EditorInfo info, boolean searching) {
    if (searching) return SEARCH;
    if (info == null || plain(info.imeOptions)) return "";
    if (named(info)) return info.actionLabel.toString().strip();
    return switch (standard(info)) {
      case EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO -> SEARCH;
      case EditorInfo.IME_ACTION_SEND -> SEND;
      case EditorInfo.IME_ACTION_DONE -> DONE;
      case EditorInfo.IME_ACTION_NEXT -> NEXT;
      case EditorInfo.IME_ACTION_PREVIOUS -> PREVIOUS;
      default -> "";
    };
  }

  /** Whether the app gives the key a label of its own. */
  static boolean named(EditorInfo info) {
    return !plain(info.imeOptions) && info.actionLabel != null && !info.actionLabel.toString().isBlank();
  }

  /** The app wants a new line, whatever else it says. */
  private static boolean plain(int imeOptions) {
    return (imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
  }

  /** The one of Android's actions that the app has set. */
  private static int standard(EditorInfo info) {
    return info.imeOptions & EditorInfo.IME_MASK_ACTION;
  }

  /**
   * True when the return key performs a primary action (Search, Go, Send, Done, or one that the app names), which
   * iOS draws as a blue key with a white label or icon. Next and a plain return keep the ordinary key colour.
   */
  static boolean primary(EditorInfo info, boolean searching) {
    if (searching || info == null) return searching;
    if (plain(info.imeOptions)) return false;
    return switch (standard(info)) {
      case EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND,
          EditorInfo.IME_ACTION_DONE -> true;
      case EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS -> false;
      default -> named(info);
    };
  }
}
