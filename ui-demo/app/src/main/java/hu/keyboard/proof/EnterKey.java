// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.view.inputmethod.EditorInfo;

/** What the return key does for an editor, and how it looks, following the iOS convention. */
final class EnterKey {
  /** What the key shows for the actions of Android. The keyboard draws an icon of its own for each. */
  static final String SEARCH = "🔍", SEND = "↑", DONE = "✓", NEXT = "→", PREVIOUS = "←";

  private EnterKey() {}

  /** Whether the key asks the editor to do something, rather than starting a new line. */
  static boolean acts(EditorInfo info) {
    int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
    return named(info)
        || !plain(info.imeOptions)
            && action != EditorInfo.IME_ACTION_NONE
            && action != EditorInfo.IME_ACTION_UNSPECIFIED;
  }

  /**
   * What it asks for: one of Android's actions, or one that the app has a name and a number of its own for. With a
   * name alone the app only calls one of Android's differently.
   */
  static int action(EditorInfo info) {
    return named(info) && info.actionId != 0 ? info.actionId : info.imeOptions & EditorInfo.IME_MASK_ACTION;
  }

  /** What the key shows: an icon, the name that the app has for it, or nothing for a new line. */
  static String label(EditorInfo info, boolean searching) {
    if (searching) return SEARCH;
    if (info == null || plain(info.imeOptions)) return "";
    if (named(info)) return info.actionLabel.toString().strip();
    switch (info.imeOptions & EditorInfo.IME_MASK_ACTION) {
      case EditorInfo.IME_ACTION_SEARCH:
      case EditorInfo.IME_ACTION_GO:
        return SEARCH;
      case EditorInfo.IME_ACTION_SEND:
        return SEND;
      case EditorInfo.IME_ACTION_DONE:
        return DONE;
      case EditorInfo.IME_ACTION_NEXT:
        return NEXT;
      case EditorInfo.IME_ACTION_PREVIOUS:
        return PREVIOUS;
      default:
        return "";
    }
  }

  /** Whether the app gives the key a label of its own. */
  static boolean named(EditorInfo info) {
    return !plain(info.imeOptions) && info.actionLabel != null && !info.actionLabel.toString().isBlank();
  }

  private static boolean plain(int imeOptions) {
    return (imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
  }

  /**
   * True when the return key performs a primary action (Search, Go, Send, Done, or one that the app names), which
   * iOS draws as a blue key with a white label or icon. Next and a plain return keep the ordinary key colour.
   */
  static boolean primary(EditorInfo info, boolean searching) {
    if (searching || info == null) return searching;
    int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
    if (named(info)) return action != EditorInfo.IME_ACTION_NEXT && action != EditorInfo.IME_ACTION_PREVIOUS;
    if (plain(info.imeOptions)) return false;
    switch (action) {
      case EditorInfo.IME_ACTION_SEARCH:
      case EditorInfo.IME_ACTION_GO:
      case EditorInfo.IME_ACTION_SEND:
      case EditorInfo.IME_ACTION_DONE:
        return true;
      default:
        return false;
    }
  }
}
