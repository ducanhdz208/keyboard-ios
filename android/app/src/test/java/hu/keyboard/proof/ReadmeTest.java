// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.CompositionSessionTest;
import hu.keyboard.proof.swipe.SwipeWordsTest;

/** The examples in README.md are what the keyboard really does. */
public final class ReadmeTest {
  /** The rows of the table with this first heading, each cut into its cells. */
  private static List<String[]> rows(String heading) throws IOException {
    List<String[]> rows = new ArrayList<>();
    boolean inside = false;
    for (String line : Files.readAllLines(Path.of("../../README.md"))) {
      if (line.startsWith("| " + heading + " |")) inside = true;
      else if (!line.startsWith("|")) inside = false;
      else if (inside && !line.startsWith("| :")) rows.add(line.substring(1).split("\\|"));
    }
    assertFalse("No table " + heading, rows.isEmpty());
    return rows;
  }

  private static List<String> all(String cell, String mark) {
    List<String> found = new ArrayList<>();
    Matcher matcher = Pattern.compile(mark + "(.+?)" + mark).matcher(cell);
    while (matcher.find()) found.add(matcher.group(1));
    return found;
  }

  private static String telex(String keys) {
    var editor = new CompositionSessionTest.Editor();
    var engine = new CompositionSessionTest.Fixing();
    var session = engine.session = new CompositionSession(editor, engine);
    session.setTelex(true);
    session.reset(true);
    CompositionSessionTest.tap(session, keys);
    return editor.text;
  }

  @Test
  public void typedExamplesHold() throws IOException {
    for (String[] row : rows("You type")) {
      List<String> keys = all(row[0], "`"), words = all(row[1], "\\*\\*");
      for (int i = 0; i < keys.size(); i++) {
        String want = words.get(words.size() == 1 ? 0 : i) + " ", typed = keys.get(i) + " ";
        List<String> got = List.of(telex(typed), CompositionSessionTest.english(typed));
        assertTrue(keys.get(i) + " gives " + got, got.contains(want));
      }
    }
  }

  @Test
  public void swipedExamplesHold() throws IOException {
    for (String[] row : rows("You swipe")) {
      List<String> keys = all(row[0], "`"), words = all(row[1], "\\*\\*");
      for (int i = 0; i < keys.size(); i++)
        assertEquals(keys.get(i), words.get(words.size() == 1 ? 0 : i), SwipeWordsTest.vietnamese(keys.get(i), ""));
    }
  }
}
