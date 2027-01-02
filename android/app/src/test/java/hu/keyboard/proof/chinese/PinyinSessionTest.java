// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import static org.junit.Assert.*;

import hu.keyboard.proof.chinese.PinyinDecoder.Candidate;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.Phrases;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class PinyinSessionTest {
  private static PinyinEngine.Models models;

  @BeforeClass
  public static void load() throws IOException {
    Path assets = Path.of("src/main/assets");
    try (var words = Files.newInputStream(assets.resolve("chinese/words.bin"));
        var phrases = Files.newInputStream(assets.resolve("phrases/zh.bin"))) {
      models = new PinyinEngine.Models(PinyinWords.load(words), Phrases.load(phrases));
    }
  }

  /** A text field with the cursor at its end. */
  private static final class Field implements CompositionSession.Editor {
    String text = "", open = "";

    @Override
    public boolean compose(String value) {
      open = value;
      return true;
    }

    @Override
    public void commit(String value) {
      text += value;
      open = "";
    }

    @Override
    public void finish() {
      commit(open);
    }

    @Override
    public String before(int length) {
      String all = text + open;
      return all.substring(Math.max(0, all.length() - length));
    }

    @Override
    public boolean deleteBefore(int length) {
      text = text.substring(0, text.length() - length);
      return true;
    }
  }

  private final Field field = new Field();
  private final PinyinMemory memory = new PinyinMemory();
  private PinyinEngine engine;
  private PinyinSession session;
  private List<Candidate> shown = List.of();

  @Before
  public void open() {
    // Each answer is waited for, so that the test sees what the user would.
    engine = new PinyinEngine(() -> models, memory, Runnable::run);
    PinyinSession.Engine patient =
        new PinyinSession.Engine() {
          @Override
          public Future<PinyinSession.Answer> ask(String before, String keys, Consumer<PinyinSession.Answer> reply) {
            Future<PinyinSession.Answer> answer = engine.ask(before, keys, unused -> {});
            later = () -> {
              try {
                reply.accept(answer.get());
              } catch (Exception failure) {
                throw new AssertionError(failure);
              }
            };
            return answer;
          }

          @Override
          public String split(String keys) {
            return engine.split(keys);
          }
        };
    session = new PinyinSession(field, patient, value -> shown = value);
    session.setMemory(memory);
    session.setPredictions(true);
    session.open(true);
    type("a");
    session.delete();
  }

  private Runnable later = () -> {};

  @After
  public void close() {
    engine.close();
  }

  private void type(String keys) {
    for (char key : keys.toCharArray()) session.type(String.valueOf(key));
    later.run();
  }

  private void pick(String text) {
    session.pick(shown.stream().filter(one -> one.text().equals(text)).findFirst().orElseThrow());
    later.run();
  }

  @Test
  public void pinyinStandsInTheTextUntilSpaceTakesTheFirst() {
    type("nihaoma");
    assertEquals("ni hao ma", field.open);
    assertEquals("你好吗", shown.get(0).text());
    type(" ");
    assertEquals("你好吗", field.text);
    assertEquals("", field.open);
    type("nihao ");
    assertEquals("The answer need not be there yet", "你好吗你好", field.text);
    session.open(true);
    type(" ");
    assertEquals("你好吗你好 ", field.text);
  }

  @Test
  public void aSwipedWordGoesOnWithThePinyinAndGoesWithOneBackspace() {
    session.swipe("nihao");
    later.run();
    assertEquals("ni hao", field.open);
    assertEquals("你好", shown.get(0).text());
    session.swipe("ma");
    assertEquals("ni hao ma", field.open);
    assertTrue(session.delete());
    assertEquals("ni hao", field.open);
    assertTrue(session.delete());
    assertEquals("Only the last swipe goes as a whole", "ni ha", field.open);
    type("o");
    session.swipe("ma");
    type(" ");
    assertEquals("你好吗", field.text);
    for (int i = 0; i < 20; i++) session.swipe("nihao");
    assertTrue("What is too long for one text is chosen first", field.text.startsWith("你好吗你好你好"));
  }

  @Test
  public void aWordLeavesTheRestOpen() {
    type("nihaoma");
    pick("你好");
    assertEquals("你好", field.text);
    assertEquals("ma", field.open);
    type(" ");
    assertEquals("你好吗", field.text);
  }

  @Test
  public void backspaceTakesAChoiceBackAndThenLetters() {
    type("nihaoma");
    pick("你好");
    assertTrue(session.delete());
    assertEquals("", field.text);
    assertEquals("ni hao ma", field.open);
    assertTrue(session.delete());
    assertEquals("ni hao m", field.open);
    for (int i = 0; i < 6; i++) assertTrue(session.delete());
    assertEquals("", field.open);
    assertFalse("Now the app deletes", session.delete());
  }

  @Test
  public void signsFollowTheFirstChoice() {
    type("nihao");
    session.type("，");
    assertEquals("你好，", field.text);
    assertFalse("There is no choice to take back behind it", session.delete());
  }

  @Test
  public void returnKeepsTheLetters() {
    type("nihao");
    assertTrue(session.enter());
    assertEquals("nihao", field.text);
    assertFalse(session.enter());
  }

  @Test
  public void otherWordsStayAsTheyAre() {
    session.type("O");
    session.type("K");
    assertEquals("OK", field.text);
    type(" qqvvx ");
    assertEquals("OK qqvvx", field.text);
  }

  @Test
  public void wordsToComeAreOffered() {
    type("zhongguo ");
    assertFalse(shown.isEmpty());
    String next = shown.get(0).text();
    pick(next);
    assertEquals("中国" + next, field.text);
  }

  @Test
  public void aChoiceIsLearnedOnceTheUserGoesOn() throws IOException {
    type("shishi");
    String usual = shown.get(0).text(), other = shown.stream().filter(one -> one.keys() == 6).skip(4).findFirst().orElseThrow().text();
    assertNotEquals(usual, other);
    pick(other);
    assertNull("It may still be taken back", memory.save());
    session.delete();
    later.run();
    pick(other);
    session.finish();
    field.text = "";
    type("shishi");
    assertEquals(other, shown.get(0).text());

    String saved = memory.save();
    PinyinMemory next = new PinyinMemory();
    next.load(new StringReader(saved));
    next.choose("shishi", other);
    assertTrue(next.save().startsWith("2\tshishi\t" + other));
    assertThrows(IOException.class, () -> next.load(new StringReader("x\ty\n")));
  }

  @Test
  public void nothingIsLearnedWithoutAMemory() {
    session.setMemory(null);
    type("shishi");
    pick(shown.get(3).text());
    session.finish();
    assertNull(memory.save());
  }

  @Test
  public void aCursorThatLeavesEndsThePinyin() {
    type("nihao");
    session.selectionChanged(6, 6, 6);
    session.selectionChanged(0, 0, -1); // Late, from before the first key.
    assertTrue(session.composing());
    session.selectionChanged(2, 2, 6);
    assertFalse(session.composing());
    assertTrue(shown.isEmpty());
  }

  @Test
  public void withoutItsWordsTheLettersAreKept() {
    PinyinEngine broken = new PinyinEngine(() -> null, memory, Runnable::run);
    PinyinSession plain = new PinyinSession(field, broken, value -> {});
    plain.open(true);
    for (String key : "nihao ".split("")) plain.type(key);
    assertEquals("nihao", field.text);
    broken.close();
  }
}
