// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

/** The app, but with settings that belong to a test, which so neither sees nor changes those of the user. */
public class OwnSettings extends ContextWrapper {
  private final SharedPreferences settings;

  public OwnSettings(Context app, SharedPreferences settings) {
    super(app);
    this.settings = settings;
  }

  /** Whichever file the app asks for. */
  @Override
  public SharedPreferences getSharedPreferences(String file, int mode) {
    return settings;
  }
}
