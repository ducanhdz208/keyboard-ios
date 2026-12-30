// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-language linguistic rules for the generalized Latin typing engine ({@link EnglishWords},
 * {@link EnglishFixer}, {@link LookBack.English}, {@link CorrectionManager}).
 */
public final class LanguageProfile {
  private static final float SELDOM = 2.5f;

  private static final String EN_OFTEN =
      "their there|there their|their they're|there they're|your you're|its it's|it's its|then than|than then"
          + "|to too|loose lose|were where|where were";
  private static final String EN_SOMETIMES =
      "were we're|where we're|of off|off of|too to|two to|two too|to two|lose loose|by buy|buy by|bye by|by bye|no know"
          + "|know no|here hear|hear here|right write|write right|our are|are our|quite quiet|quiet quite"
          + "|week weak|weak week|new knew|knew new|weather whether|whether weather|accept except"
          + "|except accept|affect effect|effect affect|piece peace|peace piece|brake break|break brake"
          + "|past passed|passed past|wear where|where wear|meet meat|meat meet|one won|won one|bored board"
          + "|board bored|sea see|see sea|wait weight|weight wait|hole whole|whole hole|form from|from form"
          + "|whose who's|who's whose|threw through|through threw|advice advise|advise advice|sight site"
          + "|site sight|plain plane|plane plain|steal steel|steel steal|role roll|roll role"
          + "|principal principle|principle principal|waist waste|waste waist|fair fare|fare fair|tail tale"
          + "|tale tail|hour our|our hour|son sun|sun son";

  private static final LanguageProfile EN =
      new LanguageProfile(
          "en",
          true,
          Set.of(),
          true,
          true,
          true,
          true,
          false,
          Set.of("a", "I"),
          words(
              "a an the and or but nor if of to in on at by for from with as is are was were be been am"
                  + " do does did have has had not no so too very you he she it we they me him her us"
                  + " them my your his its our their this that these those there here what when where"
                  + " who why how which will would can could should shall may might must than then"
                  + " just also about into any some every each other both more most many much such"
                  + " same only now i i'm i'll i've i'd it's that's don't didn't doesn't can't won't"
                  + " isn't wasn't aren't you're we're they're he's she's let's because"),
          confusablesMap(EN_OFTEN, EN_SOMETIMES));

  private static final LanguageProfile ES =
      new LanguageProfile(
          "es",
          false,
          Set.of(),
          false,
          false,
          false,
          false,
          true,
          Set.of("a", "y", "o", "e", "u"),
          words(
              "a al algo ante con como contra cual cuando de del desde donde e el ella ellas ello ellos"
                  + " en entre era es esa ese eso esas esos esta está estas este esto estos fue ha han hay"
                  + " hasta la las le les lo los mas más me mi mí mis muy ni no nos o os para pero por"
                  + " porque que qué quien quién se si sí sin sobre su sus te ti tu tú tus u un una uno"
                  + " unos y ya yo él"),
          confusablesMap("haya halla|halla haya|hay ahí|ahí hay|hay ay|ay hay|ahí ay|ay ahí", ""));

  private static final LanguageProfile FR =
      new LanguageProfile(
          "fr",
          true,
          Set.of("l'", "d'", "qu'", "j'", "n'", "s'", "c'", "m'", "t'", "jusqu'", "lorsqu'", "puisqu'"),
          false,
          false,
          false,
          false,
          false,
          Set.of("a", "à", "y"),
          words(
              "a à ai as au aux avec ce ces cet cette c'est dans de des du elle elles en est et eu"
                  + " il ils je la le les leur leurs lui ma mais me mes mon moi ne ni nos notre nous"
                  + " on ont ou où par pas pour que qui quoi sa sans se ses si son sont sur ta te tes"
                  + " toi ton tu un une vos votre vous y ça être avoir fait bien très tout tous plus"),
          confusablesMap("et est|est et|ces ses|ses ces|son sont|sont son|on ont|ont on|ce se|se ce", ""));

  private static final LanguageProfile DE =
      new LanguageProfile(
          "de",
          false,
          Set.of(),
          false,
          false,
          false,
          false,
          false,
          Set.of(),
          words(
              "ab als am an auch auf aus bei bin bis bist da das dass dem den der des die dir doch du"
                  + " ein eine einem einen einer eines er es für hat habe haben hast ich ihr ihre ihrem"
                  + " ihren ihrer im in ist ja je kein keine man mein meine mir mit nach nicht noch nun"
                  + " ob oder ohne seid sein seine seinem seinen seiner sei sich sie sind so über um und"
                  + " uns unter von vor war waren was wer wie wir wird wo zu zum zur"),
          confusablesMap("das dass|dass das|seit seid|seid seit|ist isst|isst ist", ""));

  private static final LanguageProfile PT =
      new LanguageProfile(
          "pt",
          false,
          Set.of(),
          false,
          false,
          false,
          false,
          false,
          Set.of("a", "e", "o", "é", "à"),
          words(
              "a ao aos as às com como da das de do dos e é em entre era essa esse isso esta este isto"
                  + " eu ela elas ele eles foi for há já la lá lhe lhes mas me meu minha meus minhas"
                  + " na nas no nos nós o os ou para pela pelas pelo pelos por porque que quem se sem seu"
                  + " sua seus suas só são também te tem têm teu tua um uma umas uns você vocês"),
          confusablesMap("mas mais|mais mas|mal mau|mau mal|a há|há a", ""));

  private static final LanguageProfile IT =
      new LanguageProfile(
          "it",
          true,
          Set.of("l'", "d'", "un'", "dell'", "all'", "dall'", "nell'", "sull'", "quest'", "quell'", "c'", "gl'"),
          false,
          false,
          false,
          false,
          false,
          Set.of("a", "e", "è", "i", "o"),
          words(
              "a ad al alla alle agli ai col con che chi ci come così cui da dal dalla dalle dagli dai"
                  + " dei del della delle degli di e è ed era erano ho ha hai hanno i il in io la le gli"
                  + " lo ma me mi mio mia miei mie nei nel nella nelle negli no non o per più poi quale"
                  + " quando quanto questa questo questi queste se sei si sì sia solo sono su sul sulla"
                  + " sulle sugli suo sua suoi sue te ti tuo tua tuoi tue un una uno vi voi"),
          confusablesMap("ha a|a ha|hanno anno|anno hanno|ce c'è|c'è ce", ""));

  private static final LanguageProfile VI =
      new LanguageProfile(
          "vi", false, Set.of(), false, false, false, false, false, Set.of(), Set.of(), Map.of());

  private final String code;
  private final boolean apostrophes;
  private final Set<String> elisions;
  private final boolean possessive;
  private final boolean englishMorphology;
  private final boolean telexGuard;
  private final boolean hasMistakes;
  private final boolean acceptsEnye;
  private final Set<String> singleLetterPieces;
  private final Set<String> smallWords;
  private final Map<String, Map<String, Float>> confusables;

  private LanguageProfile(
      String code,
      boolean apostrophes,
      Set<String> elisions,
      boolean possessive,
      boolean englishMorphology,
      boolean telexGuard,
      boolean hasMistakes,
      boolean acceptsEnye,
      Set<String> singleLetterPieces,
      Set<String> smallWords,
      Map<String, Map<String, Float>> confusables) {
    this.code = code;
    this.apostrophes = apostrophes;
    this.elisions = elisions;
    this.possessive = possessive;
    this.englishMorphology = englishMorphology;
    this.telexGuard = telexGuard;
    this.hasMistakes = hasMistakes;
    this.acceptsEnye = acceptsEnye;
    this.singleLetterPieces = singleLetterPieces;
    this.smallWords = smallWords;
    this.confusables = confusables;
  }

  /** Returns the immutable profile for {@code code}, defaulting to English for unrecognized codes. */
  public static LanguageProfile of(String code) {
    if (code == null) return EN;
    return switch (code) {
      case "en" -> EN;
      case "es" -> ES;
      case "fr" -> FR;
      case "de" -> DE;
      case "pt" -> PT;
      case "it" -> IT;
      case "vi" -> VI;
      default -> EN;
    };
  }

  public String code() {
    return code;
  }

  public boolean apostrophes() {
    return apostrophes;
  }

  public Set<String> elisions() {
    return elisions;
  }

  public boolean possessive() {
    return possessive;
  }

  public boolean englishMorphology() {
    return englishMorphology;
  }

  public boolean telexGuard() {
    return telexGuard;
  }

  public boolean hasMistakes() {
    return hasMistakes;
  }

  public boolean acceptsEnye() {
    return acceptsEnye;
  }

  public Set<String> singleLetterPieces() {
    return singleLetterPieces;
  }

  public Set<String> smallWords() {
    return smallWords;
  }

  public Map<String, Map<String, Float>> confusables() {
    return confusables;
  }

  /**
   * Splits an elided FR/IT word (such as {@code "l'ordinteur"} or {@code "Dell'università"}) into
   * {@code [prefix, stem]} preserving the prefix's original casing, or {@code null} when no elision
   * prefix matches or the stem is empty.
   */
  public String[] splitElision(String typed) {
    if (elisions.isEmpty() || typed == null) return null;
    int quote = -1;
    for (int i = 0; i < typed.length(); i++) {
      char c = typed.charAt(i);
      if (c == '\'' || c == '\u2019') {
        quote = i;
        break;
      }
    }
    if (quote <= 0 || quote + 1 >= typed.length()) return null;
    char next = typed.charAt(quote + 1);
    if (next == '\'' || next == '\u2019') return null;
    String key = typed.substring(0, quote).toLowerCase(Locale.ROOT) + "'";
    if (!elisions.contains(key)) return null;
    return new String[] {typed.substring(0, quote + 1), typed.substring(quote + 1)};
  }

  private static Set<String> words(String list) {
    return Set.copyOf(Arrays.asList(list.trim().split("\\s+")));
  }

  private static Map<String, Map<String, Float>> confusablesMap(String often, String sometimes) {
    Map<String, Map<String, Float>> map = new HashMap<>();
    if (!often.isEmpty()) addPairs(map, often, 0f);
    if (!sometimes.isEmpty()) addPairs(map, sometimes, SELDOM);
    Map<String, Map<String, Float>> frozen = new HashMap<>(map.size());
    map.forEach((k, v) -> frozen.put(k, Collections.unmodifiableMap(v)));
    return Collections.unmodifiableMap(frozen);
  }

  private static void addPairs(Map<String, Map<String, Float>> map, String spec, float cost) {
    for (String pair : spec.split("\\|")) {
      String[] pairWords = pair.split(" ");
      map.computeIfAbsent(pairWords[0], k -> new HashMap<>()).put(pairWords[1], cost);
    }
  }
}
