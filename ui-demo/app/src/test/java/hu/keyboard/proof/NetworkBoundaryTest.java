// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.nio.file.*;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Test;

/** The network is for dictation and updates alone, so that what is typed cannot leave the phone. */
public final class NetworkBoundaryTest {
  private static final Pattern NETWORK =
      Pattern.compile("okhttp3|okio|java\\.net\\.|javax\\.net|android\\.net\\.(?!Uri)|HttpURLConnection|android\\.webkit");

  @Test
  public void onlyDictationAndUpdatesUseTheNetwork() throws Exception {
    try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
      List<String> users =
          files.filter(file -> file.toString().endsWith(".java")).filter(NetworkBoundaryTest::usesNetwork)
              .map(file -> file.getFileName().toString()).sorted().collect(Collectors.toList());
      assertEquals(List.of("OnlineDictation.java", "Updates.java"), users);
    }
  }

  private static boolean usesNetwork(Path file) {
    try {
      return NETWORK.matcher(read(file)).find();
    } catch (java.io.IOException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private static String read(Path file) throws java.io.IOException {
    return new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** Neither gets the editor or what was learned. */
  @Test
  public void neitherSeesWhatIsTyped() throws Exception {
    String source =
        read(Path.of("src/main/java/hu/keyboard/proof/OnlineDictation.java"))
            + read(Path.of("src/main/java/hu/keyboard/proof/Updates.java"));
    for (String word : List.of("InputConnection", "EditorInfo", "WordMemory", "TypingMemory", "ClipboardHistory", "CompositionSession"))
      assertFalse(word, source.contains(word));
  }
}
