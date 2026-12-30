// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import android.content.Context;
import hu.keyboard.proof.SettingsActivity;
import hu.keyboard.proof.ui.IosPage;

/** Where the multilingual beta gets its updates: the public releases, which name its APK in a file of its own. */
public final class Channel {
  private static final String RELEASES = "https://github.com/ducanhdz208/keyboard-ios/releases/";

  private Channel() {}

  static Updates.Source source(Context context) {
    // tools/multilingual.sh writes this file.
    return new Updates.Source(RELEASES + "latest/download/update-multilingual.json", RELEASES + "download/", null);
  }

  /** The keyboard has started. */
  public static void start(Context context) {}

  /** Adds what else there is to set to the page of updates. */
  public static void settings(SettingsActivity activity, IosPage page) {}
}
