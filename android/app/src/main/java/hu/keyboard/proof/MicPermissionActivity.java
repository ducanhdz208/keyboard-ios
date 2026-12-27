// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

/**
 * Asks for the two things that dictation needs, as a keyboard has no window for that: that the user agrees to a
 * speech service, which may send the sound away, and then the microphone.
 */
public final class MicPermissionActivity extends Activity {
  /** The setting that says that the user has agreed. */
  public static final String CONSENT_KEY = "external_speech_consent_v1";

  private AlertDialog consent;

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    KeyboardSettings kept = new KeyboardSettings(this);
    if (kept.enabled(CONSENT_KEY, false)) {
      askForMicrophone();
      return;
    }
    AlertDialog.Builder question = new AlertDialog.Builder(this, dialogTheme());
    question.setTitle(R.string.speech_consent_title).setMessage(R.string.speech_consent_message);
    question.setNegativeButton(R.string.speech_consent_decline, (dialog, button) -> finish());
    question.setOnCancelListener(dialog -> finish());
    question.setPositiveButton(
        R.string.speech_consent_allow,
        (dialog, button) -> {
          kept.prefs.edit().putBoolean(CONSENT_KEY, true).apply();
          askForMicrophone();
        });
    consent = question.show();
  }

  /** A dialog must not outlive its activity, as when the phone is turned. The next one asks again. */
  @Override
  protected void onDestroy() {
    if (consent != null) consent.dismiss();
    super.onDestroy();
  }

  /** The activity itself is see-through and has no light or dark of its own. */
  private int dialogTheme() {
    if (getResources().getConfiguration().isNightModeActive()) return android.R.style.Theme_DeviceDefault_Dialog_Alert;
    return android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
  }

  /** Throws unless the user has agreed. The keyboard asks before it listens, so this only finds mistakes in the app. */
  public static void requireConsent(Context context) {
    boolean agreed = new KeyboardSettings(context).enabled(CONSENT_KEY, false);
    if (!agreed) throw new IllegalStateException("The user has not agreed to speech recognition");
  }

  private void askForMicrophone() {
    String microphone = Manifest.permission.RECORD_AUDIO;
    if (checkSelfPermission(microphone) == PackageManager.PERMISSION_GRANTED) ready();
    else requestPermissions(new String[] {microphone}, 1);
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
  public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(request, permissions, results);
    if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
      ready();
      return;
    }
    Toast.makeText(this, R.string.microphone_denied, Toast.LENGTH_SHORT).show();
    finish();
  }
}
