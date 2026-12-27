// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.function.UnaryOperator;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts a text that may be long and is written often, such as the clipboard list. Android's keystore takes its
 * time over every piece that it is handed, so it only encrypts a random key, and only once; that key encrypts the
 * text, within the app. Without the keystore of this phone neither of them can be read.
 */
public final class Envelope {
  private static final int KEY_BYTES = 32, START_BYTES = 12, TAG_BITS = 128;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final UnaryOperator<String> seal, open;
  /** The key in use, and the same as the keystore has encrypted it; null before the first text. */
  private byte[] key;
  private String sealedKey;

  /** @param seal the keystore, which encrypts a short text or gives "", and {@code open}, which undoes that */
  public Envelope(UnaryOperator<String> seal, UnaryOperator<String> open) {
    this.seal = seal;
    this.open = open;
  }

  /** The encrypted key and the encrypted text, one line each; "" where the keystore does not work. */
  synchronized String seal(String text) {
    try {
      if (key == null) {
        byte[] made = random(KEY_BYTES);
        String sealed = seal.apply(Base64.getEncoder().encodeToString(made));
        if (sealed.isEmpty()) return "";
        key = made;
        sealedKey = sealed;
      }
      byte[] start = random(START_BYTES);
      byte[] sealed = cipher(Cipher.ENCRYPT_MODE, key, start).doFinal(text.getBytes(StandardCharsets.UTF_8));
      byte[] all = Arrays.copyOf(start, start.length + sealed.length);
      System.arraycopy(sealed, 0, all, start.length, sealed.length);
      return sealedKey + "\n" + Base64.getEncoder().encodeToString(all);
    } catch (GeneralSecurityException impossible) {
      return "";
    }
  }

  /** The text that {@link #seal} encrypted, or null where it cannot be read. */
  synchronized String open(String sealed) {
    String[] lines = sealed.split("\n");
    if (lines.length != 2) return null;
    try {
      byte[] used = lines[0].equals(sealedKey) ? key : Base64.getDecoder().decode(open.apply(lines[0]));
      byte[] all = Base64.getDecoder().decode(lines[1]);
      if (used.length != KEY_BYTES || all.length < START_BYTES) return null;
      Cipher cipher = cipher(Cipher.DECRYPT_MODE, used, Arrays.copyOf(all, START_BYTES));
      byte[] text = cipher.doFinal(all, START_BYTES, all.length - START_BYTES);
      key = used;
      sealedKey = lines[0];
      return new String(text, StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException unreadable) {
      return null;
    }
  }

  private static byte[] random(int length) {
    byte[] bytes = new byte[length];
    RANDOM.nextBytes(bytes);
    return bytes;
  }

  private static Cipher cipher(int mode, byte[] key, byte[] start) throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, start));
    return cipher;
  }
}
