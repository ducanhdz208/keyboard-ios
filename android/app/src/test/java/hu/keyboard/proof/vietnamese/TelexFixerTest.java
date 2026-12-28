// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.Typist;
import hu.keyboard.proof.typing.WordMemory;

public final class TelexFixerTest {
  private final WordMemory memory = new WordMemory();

  /** What a space makes of these keys, each tapped in its middle. */
  private String space(String previous, String keys) {
    return space(previous, keys, keys, 0);
  }

  /** The same with every tap off its key, part of the way to the key in {@code toward}. */
  private String space(String previous, String keys, String toward, float part) {
    String word = compose(keys);
    TelexFixer.Fix fix =
        TypingData.FIXER.fix(word, TypingData.taps(keys, toward, part), previous, memory);
    return fix.word == null ? word : fix.word;
  }

  /** What a space makes of these keys on the Vietnamese keyboard, English sentences included. */
  private String typed(String before, String keys) {
    int[] x = new int[keys.length()], y = new int[keys.length()];
    for (int i = 0; i < x.length; i++) {
      float[] tap = TypingData.middle(keys.charAt(i));
      x[i] = Math.round(tap[0]);
      y[i] = Math.round(tap[1]);
    }
    String word = compose(keys);
    CompositionSession.Result result =
        VietnameseSuggestions.suggest(
        TypingData.vietnamese(), word, keys, word, before, x, y, TypingData.TARGETS, memory);
    return result.fix() == null ? word : result.fix();
  }

  private static String compose(String keys) {
    Telex telex = new Telex();
    String word = "";
    for (char key : keys.toCharArray()) word = telex.type(word, String.valueOf(key));
    return word;
  }

  @Test
  public void neighbouringKeysAreFixed() {
    assertEquals("không", space("", "khpng"));
    assertEquals("không", space("", "khoomg"));
    assertEquals("tiếng", space("", "tieemgs"));
    assertEquals("được", space("", "ddiowcj"));
    assertEquals("người", space("", "nguowid"));
  }

  @Test
  public void swappedMissingAndDoubledKeysAreFixed() {
    assertEquals("không", space("", "khoogn"));
    assertEquals("tiếng", space("", "tieegns"));
    assertEquals("tiếng", space("", "tiengs"));
    assertEquals("một", space("", "mootjj"));
    assertEquals("trường", space("", "truowgnf"));
  }

  @Test
  public void aShapeChangedAfterwardsStays() {
    for (String previous : new String[] {"", "đám", "ngày"}) {
      assertEquals("cuối", space(previous, "cuwowiso"));
      assertEquals("cuối", space(previous, "cuowiso"));
      assertEquals("muốn", space(previous, "muwownso"));
      assertEquals("cưới", space(previous, "cuoisow"));
    }
  }

  @Test
  public void aRealWordChangesOnlyWhenTheTapsAreClose() {
    assertEquals("đu", space("thích", "ddu"));
    assertEquals("đi", space("tôi", "ddu", "ddi", 0.45f));
    assertEquals("quê", space("nguyệt", "quee"));
    assertEquals("păng", space("xi", "pawng"));
  }

  @Test
  public void wordsWithoutMarksStay() {
    for (String word : new String[] {"khong", "tieng", "viet", "toi", "duoc", "nguoi"})
      assertEquals(word, space("", word));
  }

  @Test
  public void englishWordsComeBack() {
    for (String word :
        new String[] {"test", "user", "resume", "wifi", "web", "house", "cafe", "taxi", "room", "meeting",
          "deadline", "background", "password", "book", "email", "review", "see", "soon", "war", "app",
          "class", "pass", "marry", "cost", "nose"})
      assertEquals(word, space("có", word));
    // Telex on purpose: these are everyday Vietnamese words, however English the keys look.
    assertEquals("sẽ", space("tôi", "sex"));
    assertEquals("mã", space("cái", "max"));
    assertEquals("tô", space("một", "too"));
  }

  @Test
  public void englishSentencesKeepTheirSmallWords() {
    assertEquals("as", space("same", "as"));
    assertEquals("this", space("like", "this"));
    assertEquals("of", space("proof", "of"));
    assertEquals("thí", space("phòng", "this"));
    assertEquals("á", space("châu", "as"));
  }

  @Test
  public void commonSyllablesStayOutsideEnglishSentences() {
    for (String before : new String[] {"", "ok ", "t ", "hello ", "Jimmy ", "tôi ", "hôm nay "})
      assertEquals("đi", typed(before, "did"));
    for (String before : new String[] {"I ", "what ", "why ", "he "}) assertEquals("did", typed(before, "did"));
    assertEquals("thêm", typed("hello ", "theme"));
    assertEquals("this", typed("what is ", "this"));
    // Rare syllables still give way to English.
    assertEquals("test", typed("có ", "test"));
    assertEquals("room", typed("cái ", "room"));
  }

  @Test
  public void aMarkKeyTypedTwiceGivesThePlainWord() {
    String[][] words = {
      {"didd", "did"}, {"ass", "as"}, {"iss", "is"}, {"hiss", "his"}, {"dadd", "dad"}, {"thiss", "this"},
      {"tesst", "test"}, {"seee", "see"}, {"carr", "car"}, {"wwere", "were"}, {"hisstory", "history"}
    };
    for (String before : new String[] {"", "tôi ", "cái ", "same ", "what "})
      for (String[] word : words) assertEquals(before + word[0], word[1], typed(before, word[0]));
    assertEquals("of", typed("one ", "off"));
  }

  @Test
  public void aMarkTakenBackStaysAwayInAbbreviations() {
    String[][] words = {
      {"offc", "ofc"}, {"affk", "afk"}, {"irrl", "irl"}, {"assap", "asap"}, {"omffg", "omfg"}, {"offcc", "ofcc"}
    };
    for (String before : new String[] {"", "tôi ", "ok ", "yes ", "I will come ", "hôm nay tao đi "})
      for (String[] word : words) assertEquals(before + word[0], word[1], typed(before, word[0]));
    // Learned by mistake, it is forgotten; picked by hand, it stays.
    for (int i = 0; i < 5; i++) memory.typed("offc", false);
    assertTrue(memory.knows("offc"));
    assertEquals("ofc", typed("", "offc"));
    assertFalse(memory.knows("offc"));
    memory.choose("offc");
    assertEquals("offc", typed("", "offc"));
    // A slip on the tone key is still one, and so is a typo in an English word.
    assertEquals("một", typed("", "mootjj"));
    assertEquals("professor", typed("", "proffesor"));
    assertEquals("message", typed("", "messege"));
    assertEquals("www", typed("", "www"));
  }

  @Test
  public void wordsWithADoubleLetterStay() {
    for (String before : new String[] {"", "cái ", "my "})
      for (String word :
          new String[] {"class", "pass", "less", "loss", "miss", "boss", "staff", "office", "coffee", "dessert",
            "daddy", "sorry", "www"})
        assertEquals(before + word, word, typed(before, word));
    for (String before : new String[] {"", "tao ", "hôm nay ", "turn "}) assertEquals("off", typed(before, "off"));
  }

  @Test
  public void twoWordsTypedAsOneAreSplit() {
    assertEquals("không biết", space("", "khoongbieets"));
    assertEquals("cầu thang", space("", "caaufvthang", "caauf thang", 0.45f));
    for (String name : new String[] {"iphone", "facebook", "photoshop", "youtube"})
      assertEquals(name, space("mua", name));
  }

  @Test
  public void typosInEnglishWordsAreFixed() {
    assertEquals("background", space("cái", "backgroubd", "backgrounn", 0.3f));
    assertEquals("deadline", space("cái", "deadlime", "deadlinn", 0.3f));
  }

  @Test
  public void namesSlangAndAbbreviationsStay() {
    for (String word :
        new String[] {"ko", "dc", "vcl", "ntn", "hnay", "ngta", "nma", "vinuni", "mbappe", "xqcvb", "hcmut",
          "skibidi", "pytorch", "numpy", "khoi", "nguyen", "huong", "kkk", "haha", "oke"})
      assertEquals(word, space("", word));
    assertEquals("đc", space("", "ddc"));
    assertEquals("đhqg", space("", "ddhqg"));
    assertEquals("í", space("này", "is"));
    assertEquals("is", space("what", "is"));
  }

  @Test
  public void chatWordsStayAsTyped() {
    for (String before : new String[] {"", "t", "không"})
      for (String keys : new String[] {"bic", "mof", "khum", "hoong", "hiur", "nhiuf", "lems", "zui", "gofi", "chowif", "siu"})
        assertEquals(compose(keys), space(before, keys));
    // Telex itself leaves these as keys.
    assertEquals("sđt", space("cho", "sddt"));
    assertEquals("vđ", space("", "vdd"));
    assertEquals("zậy", space("sao", "zaayj"));
    assertEquals("zợ", space("", "zowj"));
    assertEquals("gửi", space("", "gwri"));
    assertEquals("chào", space("", "chafo"));
  }

  /** One English word, or "ok", makes no English sentence. */
  @Test
  public void chatWordsStayAfterAnEnglishWord() {
    String[][] texts = {
      {"ok ", "ko"}, {"ok ", "bt"}, {"ok ", "nt"}, {"ok ", "sao"}, {"dc ", "ib"}, {"dc ", "hn"}, {"hello ", "ad"},
      {"check ", "ib"}, {"check ", "inb"}, {"game ", "hn"}, {"thanks ", "mn"}, {"facebook ", "bth"}, {"sorry ", "tao"}
    };
    for (String[] text : texts) assertEquals(text[0] + text[1], text[1], typed(text[0], text[1]));
    // In an English sentence the same keys are typos, and other typos are fixed after one word as well.
    assertEquals("not", typed("I am ", "nt"));
    assertEquals("the", typed("I live in ", "th"));
    for (String before : new String[] {"ok ", "hello ", "sorry ", "check "}) assertEquals("that", typed(before, "thta"));
  }

  /** English writes some of them as names: "NYC", "DC", "UK", "Hong". */
  @Test
  public void chatWordsGetNoCapitals() {
    for (String before : new String[] {"", "ok ", "hello ", "facebook ", "check story ", "dc ", "I live in ", "gặp lại "})
      for (String word : new String[] {"nyc", "dc", "uk", "hong", "ms", "dr", "bibi"})
        assertEquals(before + word, word, typed(before, word));
    // Other names still get theirs in an English sentence, and so do the typos in it.
    assertEquals("London", typed("I live in ", "london"));
    assertEquals("the", typed("I live in ", "teh"));
  }

  @Test
  public void rareWordsStay() {
    for (String keys :
        new String[] {"khuyur", "ngoawts", "nguyeetj", "hueechs", "xoets", "quajnh", "uwowns", "ddawks", "lawks", "oos"})
      assertEquals(compose(keys), space("", keys));
  }

  @Test
  public void ownWordsStay() {
    assertEquals("rút", space("học", "rust"));
    memory.keep("rust");
    assertEquals("rust", space("học", "rust"));
    assertEquals("không", space("", "khomg"));
    memory.keep("khomg");
    assertEquals("khomg", space("", "khomg"));
  }

  @Test
  public void theTwoSyllablesBeforeDecide() {
    assertEquals("rồi", space("con ăn cơm", "roif"));
    assertEquals("học", space("tôi đi", "hocj"));
    assertEquals("chữa", space("cần sửa", "chuwar"));
    assertEquals("nghĩ", space("em cũng suy", "nghir"));
  }

  @Test
  public void syllablesThatSoundAlikeAreToldApart() {
    assertEquals("sẽ", space("chúng ta", "ser"));
    assertEquals("mẽ", space("phát triển mạnh", "mer"));
    assertEquals("nữa", space("một lần", "nuawr"));
    // Both are right in their place.
    assertEquals("dành", space("món quà", "danhf"));
    assertEquals("giành", space("tranh", "gianhf"));
  }

  @Test
  public void aForgottenMarkIsAddedInAMarkedText() {
    assertEquals("đang", space("tôi", "dang"));
    assertEquals("rồi", space("mình được", "roi"));
    assertEquals("cái", space("cho mình một", "cai"));
    // In a text without marks nothing was forgotten.
    assertEquals("dang", space("toi", "dang"));
    assertEquals("roi", space("minh duoc", "roi"));
    assertEquals("ko", space("tôi", "ko"));
  }

  @Test
  public void everyWayToTypeASyllableComposesIt() {
    VietnameseModel model = TypingData.SYLLABLES;
    for (int i = 0; i < model.size(); i++) {
      if (!model.real(i) || model.probability(i) < 1e-5) continue;
      double total = 0;
      for (TelexKeys.Way way : TelexKeys.ways(model.base(i), model.tone(i))) {
        total += way.share();
        String word = compose(way.keys());
        assertTrue(
            model.text(i) + " from " + way.keys() + " gives " + word,
            VietnameseModel.normalize(word).equals(model.text(i))
                || way.keys().equals(VietnameseModel.fold(model.text(i))));
      }
      assertEquals(1, total, 1e-9);
    }
  }

  /** Whoever holds a key to stress a word makes one that has several usual ways at each of its letters. */
  @Test(timeout = 20000)
  public void aDrawnOutWordHasOnlyAFewWays() {
    for (String word : new String[] {"ư".repeat(24), "ươ".repeat(12), "thưa".repeat(6), "ưă".repeat(12)}) {
      List<TelexKeys.Way> ways = TelexKeys.ways(word, 1);
      assertTrue(word + " has " + ways.size(), ways.size() < 10);
      assertEquals(1, ways.stream().mapToDouble(TelexKeys.Way::share).sum(), 1e-9);
      for (TelexKeys.Way way : ways) assertTrue(way.keys(), TelexKeys.letters(way.keys()));
    }
    assertEquals("uw".repeat(24) + "s", TelexKeys.ways("ư".repeat(24), 1).get(0).keys());
    assertEquals("Those of a syllable stay", List.of("uows", "uwows", "uwos", "uo"),
        TelexKeys.ways("ươ", 1).stream().map(TelexKeys.Way::keys).collect(java.util.stream.Collectors.toList()));
  }

  @Test
  public void keysOfAPartlyComposedWord() {
    assertEquals("tieesng", Telex.keys("tiếng"));
    assertEquals("dduwowjc", Telex.keys("Được"));
    assertEquals("ow", Telex.keys("["));
  }

  /** A name with its marks belongs into Vietnamese sentences. An English one gets none, as on the English keyboard. */
  @Test
  public void anEnglishSentenceGetsNoWordWithMarks() {
    for (String name : new String[] {"Luyến", "Khôi", "Trâmm"}) memory.keep(name);
    for (String before : new String[] {"what is the ", "I think that ", "why do you "})
      for (String keys : new String[] {"luyeb", "luyem", "khpi", "khio", "tramn"}) {
        String text = typed(before, keys);
        assertTrue(before + keys + " gives " + text, text.chars().allMatch(c -> c < 128));
      }
    assertEquals("Among Vietnamese words it is a name", "Luyến", typed("tôi đi với ", "luyeb"));
    memory.keep("triêm");
    assertEquals("triêm", typed("tôi đi với ", "trirem"));
  }

  @Test
  public void capitalsSpellAbbreviationsOut() {
    for (String word : new String[] {"iOS", "GIF", "SOS", "US", "AR", "UX", "OCR", "WLAN", "APFS", "MAX"})
      assertEquals("dùng " + word + " ", new Typist(true, 1).tap("dungf " + word + " ").editor.text);
    // But a word may be stressed, and a whole text in capitals.
    assertEquals("tao KHÔNG đi ", new Typist(true, 1).tap("tao KHOONG ddi ").editor.text);
    assertEquals("CÁI GÌ VẬY ", new Typist(true, 1).tap("CAIS GIF VAAYJ ").editor.text);
  }

  @Test
  public void wordsOfTodayStay() {
    for (String word : new String[] {"ios", "esim", "reset", "lofi", "checkin", "taxi"})
      assertEquals("máy " + word + " ", new Typist(true, 1).tap("mays " + word + " ").editor.text);
  }
}
