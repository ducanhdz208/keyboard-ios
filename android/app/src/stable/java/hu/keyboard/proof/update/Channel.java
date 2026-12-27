// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import android.content.Context;
import hu.keyboard.proof.SettingsActivity;
import hu.keyboard.proof.ui.IosPage;

/** Where this app gets its updates: the public releases, when the user asks for them. The beta has a Channel of its own. */
public final class Channel {
  private static final String RELEASES = "https://github.com/ducanhdz208/keyboard-ios/releases/";

  private Channel() {}

  static Updates.Source source(Context context) {
    // tools/update_file.py writes this file for every release.
    return new Updates.Source(RELEASES + "latest/download/update.json", RELEASES + "download/", null);
  }

  /** The keyboard has started. */
  public static void start(Context context) {}

  /** Adds what else there is to set to the page of updates. */
  public static void settings(SettingsActivity activity, IosPage page) {}
}
