// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Log;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * What the user entered so that the app may use their account. It is no part of the APK. On the phone
 * it is encrypted with a key that Android's keystore keeps and never hands out, so a copy of the
 * app's files is worth nothing on another device.
 */
public enum Secret {
  /** For dictation. Google's keys are one long word that begins with AIza or AQ. */
  GOOGLE("key", "(AIza|AQ\\.)[A-Za-z0-9_-]{25,200}"),
  /** For the updates of the developer beta; the released app never asks for one. */
  GITHUB("beta_token", "github_pat_[A-Za-z0-9_]{40,250}|gh[a-z]_[A-Za-z0-9]{30,250}");

  private static final String TAG = "Secret", KEYSTORE = "AndroidKeyStore", ALIAS = "secrets";
  /** Before an encrypted value; without it the value is from version 1.4.1, which kept it as it was. */
  private static final String SEALED = "v1:";
  private static final int TAG_BITS = 128;
  /** How long to leave a busy keystore alone. The main thread waits meanwhile. */
  private static final int PAUSE_MS = 60;
  /** What keys and tokens are made of. One that is a piece of a longer word is none. */
  private static final String LETTER = "[A-Za-z0-9_-]";
  /** What may stand before one: anything else, or the end of a sign that is encoded in an address, as in "key%3D". */
  private static final String BEFORE = "(?:(?<!" + LETTER + ")|(?<=%[0-9A-Fa-f]{2}))";
  /** Read once; the keyboard needs the key at every tap on the microphone. Its lock is that of what is stored, too. */
  private static final Map<Secret, String> READ = new EnumMap<>(Secret.class);

  private final String name;
  private final Pattern shape;

  Secret(String name, String shape) {
    this.name = name;
    this.shape = Pattern.compile(BEFORE + "(?:" + shape + ")(?!" + LETTER + ")");
  }

  private static SharedPreferences store(Context context) {
    return context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
  }

  /** Empty when there is none, or when this phone cannot read it for now. */
  public String read(Context context) {
    synchronized (READ) {
      String known = READ.get(this);
      if (known != null) return known;
      String value = store(context).getString(name, "");
      if (value.startsWith(SEALED)) {
        String sealed = value;
        value = patiently(() -> open(sealed));
        // The next question may find it: only a value that was read is remembered.
        if (value.isEmpty()) return value;
      } else if (!value.isEmpty()) {
        // If the keystore cannot encrypt it now, it stays as it was for the next start. Taking it away would lose it.
        String plain = value, sealed = patiently(() -> seal(plain));
        if (!sealed.isEmpty()) store(context).edit().putString(name, sealed).apply();
      }
      READ.put(this, value);
      return value;
    }
  }

  /** A busy keystore may turn down a question that it answers a moment later. */
  private static String patiently(Supplier<String> question) {
    String answer = question.get();
    if (!answer.isEmpty()) return answer;
    SystemClock.sleep(PAUSE_MS);
    return question.get();
  }

  /** Encrypting takes a moment. Whoever removes the key meanwhile waits for that, or it would come back. */
  public void save(Context context, String secret) {
    synchronized (READ) {
      READ.put(this, secret);
      String sealed = patiently(() -> seal(secret));
      // Without a keystore it is forgotten when the app ends; it is never written as it is.
      if (sealed.isEmpty()) store(context).edit().remove(name).apply();
      else store(context).edit().putString(name, sealed).apply();
    }
  }

  public void forget(Context context) {
    synchronized (READ) {
      READ.put(this, "");
      store(context).edit().remove(name).apply();
    }
  }

  /** Updates took a GitHub token from version 1.4.2 to 1.5.4. One that is still here goes. */
  public static void dropToken(Context context) {
    SharedPreferences store = store(context);
    if (store.contains("github")) store.edit().remove("github").apply();
  }

  /** As if the app had just started, for tests. */
  public static void restart() {
    synchronized (READ) {
      READ.clear();
    }
  }

  /** One at a time: two that both find no key yet would each make one, and what the first encrypted be lost. */
  private static synchronized SecretKey key() throws GeneralSecurityException, java.io.IOException {
    KeyStore keys = KeyStore.getInstance(KEYSTORE);
    keys.load(null);
    if (keys.getKey(ALIAS, null) instanceof SecretKey there) return there;
    KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
    generator.init(
        new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build());
    return generator.generateKey();
  }

  /** Encrypts a text for a file of the app; "" where the keystore does not work. */
  public static String seal(String secret) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key());
      byte[] sealed = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8)), start = cipher.getIV();
      byte[] all = Arrays.copyOf(start, start.length + sealed.length);
      System.arraycopy(sealed, 0, all, start.length, sealed.length);
      return SEALED + start.length + ":" + Base64.getEncoder().encodeToString(all);
    } catch (GeneralSecurityException | java.io.IOException | RuntimeException unavailable) {
      Log.w(TAG, "Cannot encrypt: " + unavailable.getClass().getSimpleName());
      return "";
    }
  }

  /** The text that {@link #seal} encrypted, or "" where this phone cannot read it. */
  public static String open(String value) {
    try {
      String[] parts = value.split(":", 3);
      int start = Integer.parseInt(parts[1]);
      byte[] all = Base64.getDecoder().decode(parts[2]);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, all, 0, start));
      return new String(cipher.doFinal(all, start, all.length - start), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | java.io.IOException | RuntimeException unreadable) {
      Log.w(TAG, "Cannot decrypt: " + unreadable.getClass().getSimpleName());
      return "";
    }
  }

  // ---- What they look like ----

  /** The secret in what the user entered, which may have more around it; empty if there is none. */
  String find(String text) {
    Matcher found = shape.matcher(text);
    return found.find() ? found.group() : "";
  }

  /** Whether a text holds a key or token, which nobody else may see in the clipboard list either. */
  public static boolean in(String text) {
    for (Secret one : values()) if (!one.find(text).isEmpty()) return true;
    return false;
  }
}
