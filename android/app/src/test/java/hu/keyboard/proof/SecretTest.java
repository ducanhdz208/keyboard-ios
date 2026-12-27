// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import org.junit.Test;
import hu.keyboard.proof.clipboard.ClipboardHistory;
import hu.keyboard.proof.update.Updates;

/** All of these are made up. */
public final class SecretTest {
  private static final String OLD = "AIza" + "x".repeat(35), NEW = "AQ." + "Ab8-_z".repeat(8);
  private static final String TOKEN = "github_pat_" + "Ab1_".repeat(20), CLASSIC = "ghp_" + "a1".repeat(18);

  @Test
  public void findsTheKeyInWhatWasCopied() {
    assertEquals(OLD, Secret.GOOGLE.find(OLD));
    assertEquals(NEW, Secret.GOOGLE.find("  this is my API key: " + NEW + "\n"));
    assertEquals(NEW, Secret.GOOGLE.find("\"" + NEW + "\","));
  }

  @Test
  public void takesNothingElse() {
    for (String text : new String[] {"", "Mai mình đi học nhé", "AQ.short", TOKEN, "https://example.com/" + "a".repeat(60)})
      assertEquals("", Secret.GOOGLE.find(text));
  }

  @Test
  public void theClipboardListKnowsKeysAndTokens() {
    ClipboardHistory history = new ClipboardHistory();
    for (String text : new String[] {OLD, "my key is " + NEW, TOKEN, CLASSIC}) {
      history.add(text, 1, false);
      assertTrue(text, history.items().get(0).secret());
    }
    history.add("Mai mình đi học nhé, github_pat_short", 2, false);
    assertFalse(history.items().get(0).secret());
  }

  @Test
  public void onlyHigherNumbersAreNewer() {
    assertTrue(Updates.newer("1.4.3", "1.4.2"));
    assertTrue(Updates.newer("1.10.0", "1.9.9"));
    assertTrue(Updates.newer("2.0", "1.99.99"));
    for (String same : new String[] {"1.4.2", "1.4.1", "1.3.9", "1.4", "", "latest", "0.99.99"})
      assertFalse(same, Updates.newer(same, "1.4.2"));
    assertFalse(Updates.newer("1.4.2-beta", "1.4.2"));
    assertTrue("The beta gets the next beta", Updates.newer("1.7.0-beta.10", "1.7.0-beta.9"));
    assertFalse(Updates.newer("1.7.0-beta.9", "1.7.0-beta.9"));
    assertTrue("And one of a later version", Updates.newer("1.8.0-beta.1", "1.7.0-beta.12"));
    assertTrue(Updates.newer("1.7.0", "1.7.0-beta.12"));
    assertFalse(Updates.newer("1.7.0-beta.12", "1.7.0"));
  }
}
