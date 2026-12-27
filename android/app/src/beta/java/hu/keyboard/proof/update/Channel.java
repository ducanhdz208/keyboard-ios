// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import hu.keyboard.proof.R;
import hu.keyboard.proof.Secret;
import hu.keyboard.proof.SettingsActivity;
import hu.keyboard.proof.ui.IosPage;

/**
 * Where the developer beta gets its updates: a private repository, with a token that the tester enters. They
 * go in by themselves; see {@link BetaUpdates}.
 */
public final class Channel {
  private static final String REPOSITORY = "https://api.github.com/repos/ducanhdz208/keyboard-ios-beta/";
  /** GitHub fills in the form for a token that can do nothing but read. */
  private static final String NEW_TOKEN =
      "https://github.com/settings/personal-access-tokens/new?name=Keyboard%20iOS%20Beta"
          + "&description=Lets%20the%20beta%20app%20read%20its%20updates&target_name=ducanhdz208&expires_in=365&contents=read";

  private Channel() {}

  static Updates.Source source(Context context) {
    return new Updates.Source(
        REPOSITORY + "releases/latest", REPOSITORY + "releases/assets/", Secret.GITHUB.read(context));
  }

  public static void start(Context context) {
    BetaUpdates.start(context);
  }

  public static void settings(SettingsActivity activity, IosPage page) {
    page.section(null);
    activity.secret(
        new SettingsActivity.SecretEntry(
            Secret.GITHUB,
            R.string.beta_token,
            R.string.beta_token_hint,
            R.string.beta_token_wrong,
            R.string.beta_token_get,
            NEW_TOKEN,
            Updates.get(activity).refused() ? R.string.beta_token_refused : 0,
            activity::checkForUpdate,
            Updates.get(activity)::forgetRefusal));
    boolean allowed = activity.getPackageManager().canRequestPackageInstalls();
    page.row(
        activity.getString(R.string.beta_allow),
        activity.getString(allowed ? R.string.beta_allowed : R.string.beta_not_allowed),
        "",
        IosPage.Accessory.LEAVE,
        () ->
            activity.startActivity(
                new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.getPackageName()))));
    page.note(activity.getString(R.string.beta_note));
  }
}
