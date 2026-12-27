// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class TelexTest {
  /** Types each character as a separate key, as the keyboard does. */
  private static String keys(String typed) {
    Telex telex = new Telex();
    String word = "";
    for (int i = 0; i < typed.length(); i++) word = telex.type(word, String.valueOf(typed.charAt(i)));
    return word;
  }

  @Test
  public void standardTelexMarks() {
    assertEquals("â", keys("aa"));
    assertEquals("ă", keys("aw"));
    assertEquals("ê", keys("ee"));
    assertEquals("ô", keys("oo"));
    assertEquals("ơ", keys("ow"));
    assertEquals("ư", keys("uw"));
    assertEquals("đ", keys("dd"));
    assertEquals("Đ", keys("Dd"));
    assertEquals("đi", keys("ddi"));
  }

  @Test
  public void tonesAndRemoval() {
    assertEquals("á", keys("as"));
    assertEquals("à", keys("af"));
    assertEquals("ả", keys("ar"));
    assertEquals("ã", keys("ax"));
    assertEquals("ạ", keys("aj"));
    assertEquals("a", keys("asz"));
    assertEquals("ấ", keys("aas"));
    assertEquals("ậ", keys("aaj"));
    assertEquals("ỡ", keys("owx"));
  }

  @Test
  public void everydayWords() {
    assertEquals("Việt", keys("Vieetj"));
    assertEquals("Nam", keys("Nam"));
    assertEquals("tiếng", keys("tieengs"));
    assertEquals("người", keys("nguwowif"));
    assertEquals("được", keys("dduwowcj"));
    assertEquals("rượu", keys("ruwowuj"));
    assertEquals("không", keys("khoong"));
    assertEquals("xin", keys("xin"));
    assertEquals("chào", keys("chaof"));
    assertEquals("cảm", keys("camr"));
    assertEquals("ơn", keys("own"));
    assertEquals("mưa", keys("muaw"));
    assertEquals("quá", keys("quas"));
    assertEquals("quý", keys("quys"));
    assertEquals("gì", keys("gif"));
    assertEquals("giờ", keys("giowf"));
    assertEquals("hoặc", keys("hoawcj"));
    assertEquals("ngoài", keys("ngoaif"));
  }

  @Test
  public void anOAfterUoWithHornsGivesUoWithCircumflex() {
    assertEquals("cuối", keys("cuwowiso"));
    assertEquals("cuối", keys("cuowiso"));
    assertEquals("Cuối", keys("Cuowiso"));
    assertEquals("muốn", keys("muwownso"));
    assertEquals("buồng", keys("buwowngfo"));
    assertEquals("quốc", keys("quwowcso"));
    assertEquals("cưới", keys("cuwowisow"));
    assertEquals("cưới", keys("cuoisow"));
  }

  @Test
  public void marksMayComeAtTheEndOfTheWord() {
    assertEquals("tiếng", keys("tiengse"));
    assertEquals("Việt", keys("Vietje"));
    assertEquals("đường", keys("duongwfd"));
  }

  @Test
  public void classicTonePlacement() {
    assertEquals("hòa", keys("hoaf"));
    assertEquals("thúy", keys("thuys"));
    assertEquals("khỏe", keys("khoer"));
    assertEquals("mùa", keys("muaf"));
    // The tone moves to the last vowel once a final consonant follows.
    assertEquals("hoàn", keys("hoafn"));
    assertEquals("toán", keys("toasn"));
  }

  @Test
  public void extendedTelexKeys() {
    assertEquals("ư", keys("w"));
    assertEquals("tư", keys("tw"));
    assertEquals("Ư", keys("W"));
    assertEquals("ơ", keys("["));
    assertEquals("ư", keys("]"));
    assertEquals("Ơ", keys("{"));
    assertEquals("Ư", keys("}"));
    assertEquals("thơ", keys("th["));
    assertEquals("những", keys("nh]ngx"));
    // Lone w after gi- and extended w-as-ư inside compound vowels.
    assertEquals("giư", keys("giw"));
    assertEquals("giữ", keys("giwx"));
    assertEquals("GIỮ", keys("GIWX"));
    assertEquals("giữ", keys("gixw"));
    assertEquals("giữa", keys("giwax"));
    assertEquals("giường", keys("giwongf"));
    assertEquals("người", keys("ngwoif"));
    assertEquals("người", keys("ngwofi"));
    assertEquals("người", keys("nguowif"));
    assertEquals("người", keys("ngwowif"));
    assertEquals("được", keys("ddwocj"));
    assertEquals("được", keys("ddwojc"));
    assertEquals("được", keys("dduowcj"));
    assertEquals("được", keys("dwocjd"));
    assertEquals("đường", keys("dwongfd"));
    assertEquals("tương", keys("twong"));
    assertEquals("tươi", keys("twoi"));
    assertEquals("rượu", keys("rwouj"));
    assertEquals("hươu", keys("hwou"));
    assertEquals("chưa", keys("chwa"));
    assertEquals("sửa", keys("swar"));
    assertEquals("gửi", keys("gwir"));
    // Open uơ stays uơ (huơ, thuở), while a coda promotes it to ươ (thương, thưởng).
    assertEquals("huơ", keys("huow"));
    assertEquals("thuở", keys("thuowr"));
    assertEquals("thương", keys("thuowng"));
    assertEquals("thưởng", keys("thuowrng"));
    assertEquals("quở", keys("quowr"));
    // First u takes the horn in ưu words.
    assertEquals("lưu", keys("luuw"));
    assertEquals("cứu", keys("cuuws"));
    assertEquals("cứu", keys("cuusw"));
    assertEquals("hữu", keys("huuwx"));
  }

  @Test
  public void repeatingAMarkKeyUndoesIt() {
    assertEquals("as", keys("ass"));
    assertEquals("aa", keys("aaa"));
    assertEquals("dd", keys("ddd"));
    assertEquals("uw", keys("uww"));
    assertEquals("w", keys("ww"));
    assertEquals("tw", keys("tww"));
    assertEquals("giw", keys("giww"));
    assertEquals("huow", keys("huoww"));
    assertEquals("luuw", keys("luuww"));
    assertEquals("[", keys("[["));
    assertEquals("test", keys("tesst"));
  }

  @Test
  public void foreignWordsStayAsTyped() {
    assertEquals("first", keys("first"));
    assertEquals("class", keys("class"));
    assertEquals("hello", keys("hello"));
    assertEquals("street", keys("street"));
  }

  @Test
  public void parseAndRenderRoundTrip() {
    for (String word : List.of("tiếng", "Việt", "người", "hòa", "khỏe", "Đường", "quý"))
      assertEquals(word, Telex.render(Telex.parse(word).base(), Telex.parse(word).tone()));
  }

  private static final class Editor implements CompositionSession.Editor {
    String text = "";
    int start = -1;

    public boolean compose(String value) {
      if (start < 0) start = text.length();
      text = text.substring(0, start) + value;
      return true;
    }

    public void commit(String value) {
      text = (start < 0 ? text : text.substring(0, start)) + value;
      start = -1;
    }

    public void finish() {
      start = -1;
    }

    public String before(int n) {
      return text.substring(Math.max(0, text.length() - n));
    }

    public boolean deleteBefore(int n) {
      text = text.substring(0, text.length() - n);
      return true;
    }
  }

  private static CompositionSession session(Editor editor, List<CompositionSession.Suggestions> shown) {
    CompositionSession s =
        new CompositionSession(
            editor,
            // The syllable model answers later or not at all; Telex never waits for it.
            (word, previous, x, y, callback) -> {});
    s.setTelex(true);
    s.setListener(shown::add);
    s.reset(true);
    return s;
  }

  private static void type(CompositionSession s, String keys) {
    for (int i = 0; i < keys.length(); i++) s.type(String.valueOf(keys.charAt(i)), 0, 0);
  }

  @Test
  public void sessionComposesAndCommitsAtSpace() {
    Editor e = new Editor();
    List<CompositionSession.Suggestions> shown = new ArrayList<>();
    CompositionSession s = session(e, shown);
    type(s, "Xin chaof ");
    assertEquals("Xin chào ", e.text);
    type(s, "tesst");
    assertEquals("Xin chào test", e.text);
    CompositionSession.Suggestions last = shown.get(shown.size() - 1);
    assertEquals("tesst", last.typed());
    assertEquals(List.of("test"), last.others());
  }

  @Test
  public void stripOffersTheKeysAsTyped() {
    Editor e = new Editor();
    List<CompositionSession.Suggestions> shown = new ArrayList<>();
    CompositionSession s = session(e, shown);
    type(s, "tets");
    CompositionSession.Suggestions last = shown.get(shown.size() - 1);
    assertEquals("tets", last.typed());
    assertNull(last.correction());
    assertEquals(List.of("tét"), last.others());
    assertTrue(s.pick(last.typed()));
    assertEquals("tets ", e.text);
  }

  @Test
  public void backspaceKeepsTheToneOnTheRightVowel() {
    Editor e = new Editor();
    CompositionSession s = session(e, new ArrayList<>());
    type(s, "hoafn");
    assertEquals("hoàn", e.text);
    assertTrue(s.delete());
    assertEquals("hòa", e.text);
  }

  @Test
  public void marksStillApplyAfterBackspacingIntoAWord() {
    Editor e = new Editor();
    CompositionSession s = session(e, new ArrayList<>());
    type(s, "toi ");
    assertFalse(s.delete());
    e.text = e.text.substring(0, e.text.length() - 1);
    type(s, "os");
    assertEquals("tối", e.text);
  }

  @Test
  public void punctuationEndsTheWord() {
    Editor e = new Editor();
    CompositionSession s = session(e, new ArrayList<>());
    type(s, "dduowcj,");
    assertEquals("được,", e.text);
  }

  @Test
  public void staleSelectionCallbackAfterSpacePreservesTelexAndLoneW() {
    class CursorEditor implements CompositionSession.Editor {
      String text = "";
      int start = -1;

      public boolean compose(String value) {
        if (start < 0) start = text.length();
        text = text.substring(0, start) + value;
        return true;
      }

      public void commit(String value) {
        text = (start < 0 ? text : text.substring(0, start)) + value;
        start = -1;
      }

      public void finish() {
        start = -1;
      }

      public String before(int n) {
        return text.substring(Math.max(0, text.length() - n));
      }

      public int cursor() {
        return text.length();
      }

      public boolean deleteBefore(int n) {
        text = text.substring(0, text.length() - n);
        return true;
      }
    }
    CursorEditor e = new CursorEditor();
    CompositionSession s = new CompositionSession(e, (w, p, x, y, cb) -> {});
    s.setTelex(true);
    s.reset(true);
    type(s, "xin ");
    assertEquals("xin ", e.text);
    // Start typing lone "w" -> "ư", then deliver the delayed selection callback from "xin ".
    s.type("w", 0, 0);
    assertEquals("xin ư", e.text);
    s.selectionChanged(4, 4, -1);
    assertTrue("Stale pre-compose callback must not kill active composition", s.composing());
    // A second "w" still undoes lone "ư" back to "w" because loneW was not wiped.
    s.type("w", 0, 0);
    assertEquals("xin w", e.text);
    // Genuine clear (e.g. Send button) still finishes composition.
    e.text = "";
    e.start = -1;
    s.selectionChanged(0, 0, -1);
    assertFalse(s.composing());
  }

  @Test
  public void telexStillWorksWhenEditorRejectsComposingSpans() {
    class NoComposeEditor implements CompositionSession.Editor {
      String text = "";
      int batchDepth, maxBatchOps, currentBatchOps;

      public boolean compose(String value) {
        return false;
      }

      public void commit(String value) {
        text += value;
        if (batchDepth > 0) currentBatchOps++;
      }

      public void finish() {}

      public String before(int n) {
        return text.substring(Math.max(0, text.length() - n));
      }

      public boolean deleteBefore(int n) {
        text = text.substring(0, text.length() - n);
        if (batchDepth > 0) currentBatchOps++;
        return true;
      }

      public void beginBatch() {
        if (batchDepth == 0) currentBatchOps = 0;
        batchDepth++;
      }

      public void endBatch() {
        batchDepth--;
        if (batchDepth == 0) maxBatchOps = Math.max(maxBatchOps, currentBatchOps);
      }
    }
    NoComposeEditor e = new NoComposeEditor();
    CompositionSession s = new CompositionSession(e, (w, p, x, y, cb) -> {});
    s.setTelex(true);
    s.reset(true);
    type(s, "tieengs vieetj dduowcj ");
    assertEquals("tiếng việt được ", e.text);
    assertTrue("Tail delete + commit should run inside a batch edit", e.maxBatchOps >= 2);
  }

  @Test
  public void telexHandlesNfdTextAndDoesNotEatBeforeSelection() {
    Editor e = new Editor();
    e.text = java.text.Normalizer.normalize("tôi", java.text.Normalizer.Form.NFD);
    CompositionSession s = session(e, new ArrayList<>());
    type(s, "s");
    assertEquals("tối", e.text);

    // When text is selected, do not delete the letters before the selection.
    class SelectingEditor implements CompositionSession.Editor {
      String text = "xin";
      boolean selected = true;

      public boolean compose(String value) {
        selected = false;
        text += value;
        return true;
      }

      public void commit(String value) {
        selected = false;
        text += value;
      }

      public void finish() {}

      public String before(int n) {
        return text.substring(Math.max(0, text.length() - n));
      }

      public boolean deleteBefore(int n) {
        fail("Must not delete letters before an active selection");
        return false;
      }

      public boolean hasSelection() {
        return selected;
      }
    }
    SelectingEditor sel = new SelectingEditor();
    CompositionSession s2 = new CompositionSession(sel, (w, p, x, y, cb) -> {});
    s2.setTelex(true);
    s2.reset(true);
    s2.type("v", 0, 0);
    assertEquals("xinv", sel.text);
  }

  @Test
  public void telexAllowedCoversPlainUriAndNullFieldsButBlocksPasswordsAndEmail() {
    assertTrue(KeyboardService.telexAllowed(android.text.InputType.TYPE_CLASS_TEXT, false));
    assertTrue(KeyboardService.telexAllowed(android.text.InputType.TYPE_NULL, false));
    assertTrue(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI,
            false));
    assertTrue(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            false));
    assertFalse(KeyboardService.telexAllowed(android.text.InputType.TYPE_CLASS_TEXT, true));
    assertFalse(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            false));
    assertFalse(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            false));
    assertFalse(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
            false));
    assertFalse(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            false));
    assertFalse(
        KeyboardService.telexAllowed(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            false));
    assertFalse(KeyboardService.telexAllowed(android.text.InputType.TYPE_CLASS_NUMBER, false));
    assertFalse(KeyboardService.telexAllowed(android.text.InputType.TYPE_CLASS_PHONE, false));
  }

  @Test
  public void addressesAndFieldsWithoutSuggestionsGetNoMarksOfTheirOwn() {
    int text = android.text.InputType.TYPE_CLASS_TEXT;
    assertTrue(KeyboardService.helped(text));
    assertTrue(KeyboardService.helped(text | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE));
    assertTrue(KeyboardService.helped(android.text.InputType.TYPE_NULL));
    assertFalse(KeyboardService.helped(text | android.text.InputType.TYPE_TEXT_VARIATION_URI));
    assertFalse(KeyboardService.helped(text | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
    assertFalse(
        KeyboardService.helped(
            text
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE));
  }

  /** What stands there and one more key. */
  private static String after(String word, String key) {
    return new Telex().type(word, key);
  }

  @Test
  public void marksInWordsOfMoreThanOneSyllableStayWhereTheyAre() {
    assertEquals("HàNộib", after("HàNội", "b"));
    for (String key : "sfrxjzwaeod".split("")) {
      assertEquals("HàNội" + key, after("HàNội", key));
      assertEquals("café" + key, after("café", key));
    }
    assertEquals("caféơ", after("café", "["));
    assertEquals("caféb", after("café", "b"));
    assertEquals("piña", after("piñ", "a"));
    // Within one syllable the tone moves, but not for a letter that ends no word.
    assertEquals("hoàn", after("hòa", "n"));
    assertEquals("hòab", after("hòa", "b"));
    assertEquals("tôi", after("toi", "o"));
    // Taking a tone off works in every word of one syllable, however odd.
    assertEquals("sev", keys("servz"));
    assertEquals("hoab", keys("hoafbz"));
    assertEquals("hòa", Telex.shortened("hoà"));
    assertEquals("HàNộ", Telex.shortened("HàNộ"));
  }

  @Test
  public void textWithMarksOfItsOwnIsNotTakenUp() {
    for (String text : List.of("HàNội", "café"))
      for (var form : List.of(java.text.Normalizer.Form.NFC, java.text.Normalizer.Form.NFD)) {
        Editor e = new Editor();
        e.text = java.text.Normalizer.normalize(text, form);
        CompositionSession s = session(e, new ArrayList<>());
        type(s, "be");
        assertEquals(java.text.Normalizer.normalize(text, form) + "be", e.text);
        assertFalse(s.composing());
        type(s, " chaof");
        assertEquals(java.text.Normalizer.normalize(text, form) + "be chào", e.text);
      }
    Editor e = new Editor();
    e.text = "hòa";
    type(session(e, new ArrayList<>()), "n");
    assertEquals("hoàn", e.text);
    e = new Editor();
    e.text = "toi";
    type(session(e, new ArrayList<>()), "os");
    assertEquals("tối", e.text);
  }

  @Test
  public void aWordWithoutMarksIsTakenUpAgainHoweverLong() {
    Editor e = new Editor();
    e.text = "chocolat";
    List<String> asked = new ArrayList<>();
    CompositionSession s = new CompositionSession(e, (word, previous, x, y, callback) -> asked.add(word));
    s.setTelex(true);
    s.reset(true);
    type(s, "e");
    assertEquals("chocolate", e.text);
    assertEquals("The strip helps with the whole word", List.of("chocolate"), asked);

    // Someone who takes a fix back and goes on gets the longer word fixed.
    Typist user = new Typist(true, 1);
    user.tap("i will recieve ");
    assertEquals("i will receive ", user.editor.text);
    assertTrue(user.session.delete());
    user.tap("d ");
    assertEquals("i will received ", user.editor.text);
  }

  @Test
  public void anotherVowelInTheSameWordLeavesTheMarksAloneAsWell() {
    Editor e = new Editor();
    CompositionSession s = session(e, new ArrayList<>());
    type(s, "HafNooijb");
    assertEquals("HàNooijb", e.text);
    assertTrue(s.delete());
    assertEquals("HàNooij", e.text);
  }

  /** For Backspace, and for a word that is too long for the strip. */
  @Test
  public void aCharacterGoesAsAWhole() {
    for (String one : new String[] {"a", "ế", "e\u0302\u0301", "😀", "👍🏽", "👨‍👩‍👧", "🇻🇳", "❤️", "1️⃣"})
      assertEquals("Hi " + one, "Hi ", KeyboardService.removeLast("Hi " + one));
    assertEquals("", KeyboardService.removeLast(""));
    assertEquals("", KeyboardService.removeLast("😀"));
  }
}
