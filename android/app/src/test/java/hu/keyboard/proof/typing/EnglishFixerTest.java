// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class EnglishFixerTest {
  /** What a space makes of this word at the start of a text, each key tapped in its middle. */
  private static String space(String typed) {
    return space("", typed);
  }

  private static String space(String before, String typed) {
    return space(before, typed, typed, 0);
  }

  /** The same with every tap off its key, part of the way to the key in {@code toward}. */
  private static String space(String before, String typed, String toward, float part) {
    Taps taps = TypingData.taps(LetterModel.keys(typed), toward.toLowerCase(), part);
    String fix = TypingData.ENGLISH_FIXER.fix(typed, taps, before, List.of()).word;
    return fix == null ? typed : fix;
  }

  @Test
  public void typosAreFixed() {
    assertEquals("the", space("teh"));
    assertEquals("talk", space("atlk"));
    assertEquals("keyboard", space("", "keybpard", "keyboard", 0.3f));
    assertEquals("because", space("becuase"));
    assertEquals("tomorrow", space("tomorow"));
    assertEquals("running", space("runnning"));
  }

  @Test
  public void misspellingsAreFixed() {
    String[] pairs = {
      "falculty faculty", "enviroment environment", "goverment government", "sucess success",
      "recieve receive", "begining beginning", "writting writing", "untill until", "wich which",
      "tommorow tomorrow", "grammer grammar", "pronounciation pronunciation", "neccessary necessary",
      "accomodation accommodation", "embarass embarrass", "knowlege knowledge", "strenght strength",
      "lenght length", "thier their", "freind friend", "beautifull beautiful", "succesful successful",
      "immediatly immediately", "definately definitely", "seperate separate", "existance existence",
      "occured occurred", "benifit benefit", "priviledge privilege", "responsability responsibility",
      "oportunity opportunity", "recomend recommend", "collegue colleague",
      "foriegn foreign", "guarentee guarantee", "noticable noticeable", "suprise surprise",
      "truely truly", "wierd weird", "schedual schedule"
    };
    for (String pair : pairs) assertEquals(pair.split(" ")[1], space(pair.split(" ")[0]));
  }

  @Test
  public void aMissedSpaceSplitsTwoWords() {
    assertEquals("see you", space("seeyou"));
    assertEquals("a lot", space("thanks ", "alot"));
    assertEquals("good morning", space("", "goodbmorning", "good morning", 0.45f));
  }

  @Test
  public void apostrophesAndCapitalsAreAdded() {
    assertEquals("don't", space("I ", "dont"));
    assertEquals("I'm", space("im"));
    assertEquals("I", space("and ", "i"));
    assertEquals("doesn't", space("it ", "doesnt"));
    assertEquals("London", space("we live in ", "london"));
    assertEquals("iPhone", space("my new ", "iphone"));
    assertEquals("its", space("the dog wagged ", "its"));
  }

  @Test
  public void theWordsBeforeDecideBetweenTwoWords() {
    assertEquals("good", space("that is very ", "goid"));
    assertEquals("gold", space("a ring made of pure ", "goid"));
    // A calender presses cloth, but hangs on no wall.
    assertEquals("calendar", space("put it on the ", "calender"));
  }

  @Test
  public void wordsInUseStay() {
    String text = "form from quite quiet lose loose than then diary dairy angle angel trial trail casual causal";
    for (String word : text.split(" ")) assertEquals(word, space(word));
  }

  @Test
  public void whatWasTypedOnPurposeStays() {
    for (String word : new String[] {"child's", "battery's", "China's", "ID", "USA", "WLAN", "APFS", "iOS", "otp"})
      assertEquals("my " + word + " ", new Typist(false, 1).tap("my " + word + " ").editor.text);
    assertEquals("I didn't ", new Typist(false, 1).tap("i did'nt ").editor.text);
    assertEquals("I DON'T KNOW ", new Typist(false, 1).tap("I DONT KNOW ").editor.text);
  }

  @Test
  public void newNamesStay() {
    for (String word : new String[] {"numpy", "pytorch", "vinuni", "momo", "shopee", "xqcvb", "gtx"})
      assertEquals(word, space(word).toLowerCase());
    for (String name : new String[] {"Nguyen", "Tran", "Khoi", "Vinschool"})
      assertEquals(name, space("ask ", name));
  }
}
