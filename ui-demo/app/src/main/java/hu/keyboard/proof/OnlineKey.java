// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;

/** The user's own Google API key. It stays in the app's private storage, apart from the settings. */
final class OnlineKey {
  private OnlineKey() {}

  private static SharedPreferences store(Context context) {
    return context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
  }

  /** Empty without a key. */
  static String read(Context context) {
    return store(context).getString("key", "");
  }

  static void save(Context context, String key) {
    store(context).edit().putString("key", key).apply();
  }

  static void forget(Context context) {
    store(context).edit().remove("key").apply();
  }

  /** The key on the clipboard; empty if there is something else. */
  static String copied(Context context) {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
    if (clip == null || clip.getItemCount() == 0) return "";
    CharSequence text = clip.getItemAt(0).coerceToText(context);
    return text == null ? "" : find(text.toString());
  }

  /** Google's keys are one long word that begins with AIza or AQ. */
  static String find(String text) {
    for (String word : text.split("[\\s\"'`<>,;]+"))
      if (word.matches("(AIza|AQ\\.)[A-Za-z0-9_-]{25,200}")) return word;
    return "";
  }
}
