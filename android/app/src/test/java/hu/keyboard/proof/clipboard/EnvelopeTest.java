// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.Test;

public final class EnvelopeTest {
  /** Stands for the keystore of a phone. */
  private static final class Keystore {
    final String phone;
    int asked;
    boolean broken;

    Keystore(String phone) {
      this.phone = phone;
    }

    String seal(String text) {
      asked++;
      return broken ? "" : phone + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    String open(String sealed) {
      asked++;
      if (broken || !sealed.startsWith(phone)) return "";
      return new String(Base64.getDecoder().decode(sealed.substring(phone.length())), StandardCharsets.UTF_8);
    }

    /** What the app has after a start. */
    Envelope envelope() {
      return new Envelope(this::seal, this::open);
    }
  }

  private static final String TEXT = "MyBankPass2026\n\tmật khẩu 🔑 " + "synthetic ".repeat(50_000);

  @Test
  public void whatIsSealedOpensAgainAndIsNotReadable() {
    Keystore keystore = new Keystore("a:");
    Envelope envelope = keystore.envelope();
    for (String text : new String[] {"", "123 456", TEXT}) {
      String sealed = envelope.seal(text);
      assertFalse(sealed.contains("MyBankPass2026") || sealed.contains("123 456"));
      assertNotEquals("Never the same twice", sealed, envelope.seal(text));
      assertEquals(text, envelope.open(sealed));
      assertEquals("After the next start", text, keystore.envelope().open(sealed));
    }
  }

  @Test
  public void theKeystoreIsAskedOnce() {
    Keystore keystore = new Keystore("a:");
    Envelope envelope = keystore.envelope();
    String sealed = "";
    for (int i = 0; i < 20; i++) sealed = envelope.seal(TEXT + i);
    assertEquals(TEXT + 19, envelope.open(sealed));
    assertEquals(1, keystore.asked);

    Envelope next = keystore.envelope();
    next.open(sealed);
    next.open(next.seal("more"));
    assertEquals("Once for the next start", 2, keystore.asked);
  }

  @Test
  public void nobodyElseOpensIt() {
    String sealed = new Keystore("a:").envelope().seal("123 456");
    assertNull("Another phone", new Keystore("b:").envelope().open(sealed));
    Keystore keystore = new Keystore("a:");
    int middle = sealed.length() - 12;
    char other = sealed.charAt(middle) == 'A' ? 'B' : 'A';
    for (String damaged :
        new String[] {
          "", "\n", sealed.replace("\n", ""), sealed.substring(0, sealed.length() - 8), sealed + "\nmore",
          sealed.substring(0, middle) + other + sealed.substring(middle + 1)
        }) assertNull(damaged, keystore.envelope().open(damaged));
  }

  @Test
  public void withoutAKeystoreNothingIsSealed() {
    Keystore keystore = new Keystore("a:");
    keystore.broken = true;
    Envelope envelope = keystore.envelope();
    assertEquals("", envelope.seal("123 456"));
    keystore.broken = false;
    assertEquals("It may come back", "123 456", envelope.open(envelope.seal("123 456")));
  }
}
