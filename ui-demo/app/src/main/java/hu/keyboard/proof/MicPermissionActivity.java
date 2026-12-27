// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

/** Explicitly disclose the external recognizer before requesting microphone access. */
public final class MicPermissionActivity extends Activity {
  static final String CONSENT_KEY = "external_speech_consent_v1";

  private AlertDialog consent;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    KeyboardSettings settings = new KeyboardSettings(this);
    if (!settings.enabled(CONSENT_KEY, false)) {
      consent = new AlertDialog.Builder(this, dialogTheme())
          .setTitle(R.string.speech_consent_title)
          .setMessage(R.string.speech_consent_message)
          .setPositiveButton(R.string.speech_consent_allow, (dialog, which) -> {
            settings.prefs.edit().putBoolean(CONSENT_KEY, true).apply();
            askPermission();
          })
          .setNegativeButton(R.string.speech_consent_decline, (dialog, which) -> finish())
          .setOnCancelListener(dialog -> finish())
          .show();
    } else if (state == null) askPermission();
  }

  /** A dialog must not outlive its activity, as when the phone is turned. The next one asks again. */
  @Override
  protected void onDestroy() {
    if (consent != null) consent.dismiss();
    super.onDestroy();
  }

  /** The phone's own dialog style; the translucent host activity would otherwise give a legacy look. */
  private int dialogTheme() {
    boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
    return night
        ? android.R.style.Theme_DeviceDefault_Dialog_Alert
        : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
  }

  private void askPermission() {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
      ready();
    else requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
  }

  private static long allowedAt;

  /** True once after the user has allowed dictation, if the keyboard is back soon. */
  static boolean justAllowed() {
    boolean just = allowedAt != 0 && SystemClock.elapsedRealtime() - allowedAt < 5000;
    allowedAt = 0;
    return just;
  }

  private void ready() {
    allowedAt = SystemClock.elapsedRealtime();
    finish();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
      ready();
      return;
    }
    Toast.makeText(this, R.string.microphone_denied, Toast.LENGTH_SHORT).show();
    finish();
  }
}
