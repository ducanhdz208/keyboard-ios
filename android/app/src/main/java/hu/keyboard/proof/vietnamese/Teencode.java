// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Abbreviations and spellings of Vietnamese chats, which no counted text has. A swipe can write them all;
 * auto-correct leaves those alone that are hardly a slip of the finger.
 */
public final class Teencode {
  /** Of all words in a chat, the share of one of the most usual, of a usual, a seldom and a rare one. */
  private static final double OFTEN = 1.2e-3, USUAL = 3e-4, SELDOM = 6e-5, RARELY = 1.5e-5;

  private static final String MOST =
      "ok oke đc ko kk vl vcl đm cx ntn uk uh haha hihi kkk mn nma ng ngta trc vs bt bic mk mò r";

  private static final String MANY =
      // Not, know, want, understand
      "khum hong hông hok hem hơm khom kô bik bit bít hỉu mún kbt ksao kđc klq kcj ch"
          // Then, already, very, so
          + " thui thoy hoy lun rùi ròi gòi òi zậy dzậy zị dzị dị vại vãi wa qá nhìu nhiu lém siu"
          // People
          + " tau tui mng ae ace cj cgai ctrai ny nyc ck vk iem ẻm ní bro bff bf gf crush ex fan fa"
          // Feelings and sounds
          + " iu iuu zui dui cute xỉu trùi chời ủa ừa ừm ờm uầy éo đù ukm uhm um umm hm hmm hic hix hjhj hehe huhu"
          + " keke kaka ahihi haizz kkkk lol lmao wtf omg idk btw tbh ngl ofc"
          // Swearing
          + " vkl vch vcc cl cc clm clmm cmm cmn cmnr đmm dm đcm đkm sml"
          // Greetings and thanks
          + " alo alô hi hii hello bye bb bibi g9 gn pls plz tks thks thx sr srr"
          // Phones and networks
          + " ib inb rep mess fb ig insta yt ytb tt tiktok zalo shopee stt cmt sđt stk acc ad add mem admin seen flex"
          // School, work and time
          + " hnay tnay snay cnay hqua hqa tmai bh bjo bjờ tgian gv hs sv đh ktx gd gđ kt ktra bv cty đt đk đb"
          // The rest
          + " afk ez gg chill slay gato ngáo zn zô dzô bn bth bthg thg cv nt nch nchung nc tnao đg đag nx nhma lm lq"
          + " dc vd vđ sn hpbd vn hn hcm tphcm sg đn chs đhs kb kbh th tn tr oki okie okela okla oy đr hj ms wow yep"
          + " nope yeah qh nv xl xog z";

  private static final String FEW =
      // Words as they are said, or for fun
      "bẹn bợn bùn bủh cí chếc chệ chiện chìu chớt chớc chụy cíu cừi dề dìa dô dọ dợ dzạ dzề dzui đệp đệt đệch đíu đìu đin"
          + " đúm eim êu fen gút gùi hen hế hị hiu hổng hở hoi hú hử hửm hửmm iêm iêu ik ji kảm kỉu kíu lắk đắk pắk lìn lỏ"
          + " lỳ mầy mài mé mệc mị mịa mlem moá mọe mừ nàm nek ngiu nghen ngừi nhen nhoa nhoé nhó nì nị ó oii oái òa ờ pé pùn"
          + " qé qué quài quéo quớ rầu roài sốp thậc thía thik thít thoai toai trẩu ui úi uii ụa wen wên xĩu xiền xink xịn"
          + " zại zạ zề zìa zợ zới zời"
          // Cut short
          + " ak akk atsm atld bbi bgio bgiờ bnhieu bnhiu bqt btap btvn bthuong bthường cak cap cb cbi cđ cđg cđm cg chx clb"
          + " clg clgt cmnl cmnm cmsn cmsnvv cs cta cuti cutie cviec dcm dcmm dhs dk dkm dmcs dmm dr dt dth dthw đbqh đcmm đhqg đjt đkmm đky đmcs"
          + " đth đthoai đuma duma fck feed gank gr grr gvcn hc hnao hp hpny htai ibx idc ikr ily kbik kbiet kcg kdc kg kh khg klm kls"
          + " kon kph kp kq kqua ks kthik kvui kute lh lhe lmj lmk loz lsao lz lzd mik mjk momo mxh ngte nhg noob np ns nta ntin"
          + " nvm okee pama ph pk pm pp pro pv qtam qtr qtrong qtv rcm rip rk rn sdt sis sl smh sp stfu tbao tele tg thcs thpt tk"
          + " tl toang tp tq trg trl ts tsao ttin ttoan tus tysm uhuh uki ukie ulatr vcđ vc vcll vde vll vlon vloz vlz vx wth xđ xamlon"
          // Laughs
          + " ahaha ahuhu hahaha hehehe hihihi huhuhu bruh rizz";

  /** Schools, tests and what else must not stand in for a usual word over the same keys. */
  private static final String RARE =
      "đgnl đhbk ftu hcmus hcmut hsa hsbg hsg hust ielts lazada nckh neu ptit toeic tsa ueh uet uit vnu bby hê qua sus wá wê í";

  /**
   * The ones with a vowel that are no slip either. "ròi" is more often meant as "rồi", and "ngừi" as
   * "người".
   */
  private static final Set<String> SPOKEN =
      Set.of(
          ("afk ahihi ak alo bbi bik bit cgai chếc chời ctrai cty cíu dợ dui duma đắk đuma ex ez ftu gato gòi haha"
                  + " hcmut hehe hem hic hihi hix hnay hok hong hoy hông hơm hqa hqua htai huhu hust hỉu ib idk ig ik"
                  + " inb insta iu iêm iêu ji kaka kbiet kảm kỉu ko kô ksao lazada lắk lém lol lỏ lun mess momo mệc nchung"
                  + " neu ngta ngte nhiu nhìu nhma nma ny nyc oke oki okie okla ok omg pama pắk ptit qtrong qua qá rùi"
                  + " seen shopee siu sốp tgian thậc thía thik thui tiktok tnao trùi ttin ttoan uet uhm uk uki ukie ukm"
                  + " um umm vại vnu wa wow xink xog ytb zalo zui í")
              .split(" "));

  private static final Map<String, Double> SHARES = new LinkedHashMap<>();
  /** The words that Telex does not compose, by the keys that type them. */
  private static final Map<String, String> KEYS = new HashMap<>();

  static {
    share(MOST, OFTEN);
    share(MANY, USUAL);
    share(FEW, SELDOM);
    share(RARE, RARELY);
    for (String word : SHARES.keySet()) {
      Telex.Word parts = Telex.parse(word);
      if (!parts.base().equals(VietnameseModel.fold(word)) || parts.tone() > 0)
        for (TelexKeys.Way way : TelexKeys.ways(parts.base(), parts.tone()))
          if (!SHARES.containsKey(way.keys()) && Telex.compose(way.keys()).equals(way.keys()))
            KEYS.putIfAbsent(way.keys(), word);
    }
  }

  private static void share(String words, double share) {
    for (String word : words.split(" ")) SHARES.putIfAbsent(word, share);
  }

  private Teencode() {}

  public static boolean has(String word) {
    return SHARES.containsKey(word);
  }

  /** Whether a typed word is right as it is, rather than a slip. */
  public static boolean typed(String word) {
    return has(word) && (SPOKEN.contains(word) || VietnameseModel.fold(word).chars().noneMatch(c -> "aeiouy".indexOf(c) >= 0));
  }

  /** What keys mean that Telex leaves as they are, "sđt" for "sddt" and "zậy" for "zaayj"; or null. */
  static String meant(String keys) {
    return KEYS.get(keys);
  }

  public static double share(String word) {
    return SHARES.getOrDefault(word, 0.0);
  }

  /** Every word and its share of all words in a chat. */
  public static Map<String, Double> shares() {
    return SHARES;
  }
}
