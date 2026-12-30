package com.example.randkb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 拼音解析器：把连续输入的小写字母按合法音节切分。
 * 支持连续拼音（nihao → ni + hao）、多音/歧义组合检测和非法拼音判断。
 * 只做本地静态计算，不联网、不保存任何输入。
 */
final class PinyinParser {

    // 合法拼音音节表（不含声调，ü 输入为 v）。来自公开的普通话拼音音节集合，
    // 并补充了「得 dei / 嗯 ng、m」等常见输入读音。
    private static final String[] SYLLABLES = {
            "a", "ai", "an", "ang", "ao",
            "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian", "biao",
            "bie", "bin", "bing", "bo", "bu",
            "ca", "cai", "can", "cang", "cao", "ce", "cen", "ceng", "cha", "chai", "chan",
            "chang", "chao", "che", "chen", "cheng", "chi", "chong", "chou", "chu", "chua",
            "chuai", "chuan", "chuang", "chui", "chun", "chuo", "ci", "cong", "cou", "cu",
            "cuan", "cui", "cun", "cuo",
            "da", "dai", "dan", "dang", "dao", "de", "dei", "den", "deng", "di", "dian",
            "diao", "die", "ding", "diu", "dong", "dou", "du", "duan", "dui", "dun", "duo",
            "e", "ei", "en", "eng", "er",
            "fa", "fan", "fang", "fei", "fen", "feng", "fiao", "fo", "fou", "fu",
            "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong", "gou",
            "gu", "gua", "guai", "guan", "guang", "gui", "gun", "guo",
            "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hm", "hng",
            "hong", "hou", "hu", "hua", "huai", "huan", "huang", "hui", "hun", "huo",
            "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong", "jiu",
            "ju", "juan", "jue", "jun",
            "ka", "kai", "kan", "kang", "kao", "ke", "ken", "keng", "kong", "kou", "ku",
            "kua", "kuai", "kuan", "kuang", "kui", "kun", "kuo",
            "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia", "lian",
            "liang", "liao", "lie", "lin", "ling", "liu", "lo", "long", "lou", "lu", "luan",
            "lun", "luo", "lv", "lve", "lue",
            "m", "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi", "mian",
            "miao", "mie", "min", "ming", "miu", "mo", "mou", "mu",
            "n", "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ng", "ni",
            "nian", "niang", "niao", "nie", "nin", "ning", "niu", "nong", "nou", "nu", "nuan",
            "nun", "nuo", "nv", "nve", "nue",
            "o", "ou",
            "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian", "piao",
            "pie", "pin", "ping", "po", "pou", "pu",
            "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong", "qiu", "qu",
            "quan", "que", "qun",
            "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru", "rua",
            "ruan", "rui", "run", "ruo",
            "sa", "sai", "san", "sang", "sao", "se", "sen", "seng", "sha", "shai", "shan",
            "shang", "shao", "she", "shen", "sheng", "shi", "shou", "shu", "shua", "shuai",
            "shuan", "shuang", "shui", "shun", "shuo", "si", "song", "sou", "su", "suan",
            "sui", "sun", "suo",
            "ta", "tai", "tan", "tang", "tao", "te", "teng", "ti", "tian", "tiao", "tie",
            "ting", "tong", "tou", "tu", "tuan", "tui", "tun", "tuo",
            "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
            "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong", "xiu", "xu",
            "xuan", "xue", "xun",
            "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong", "you", "yu",
            "yuan", "yue", "yun",
            "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng", "zha", "zhai",
            "zhan", "zhang", "zhao", "zhe", "zhen", "zheng", "zhi", "zhong", "zhou", "zhu",
            "zhua", "zhuai", "zhuan", "zhuang", "zhui", "zhun", "zhuo", "zi", "zong", "zou",
            "zu", "zuan", "zui", "zun", "zuo"
    };

    private static final Set<String> SYLLABLE_SET = new HashSet<>(Arrays.asList(SYLLABLES));
    private static final Set<String> PREFIX_SET = buildPrefixSet();
    private static final String[] SORTED_SYLLABLES = sortedSyllables();
    private static final int MAX_SYLLABLE_LENGTH = maxLength();

    PinyinParser() {
    }

    private static Set<String> buildPrefixSet() {
        Set<String> prefixes = new HashSet<>();
        for (String syllable : SYLLABLES) {
            for (int i = 1; i <= syllable.length(); i++) {
                prefixes.add(syllable.substring(0, i));
            }
        }
        return prefixes;
    }

    private static int maxLength() {
        int max = 0;
        for (String s : SYLLABLES) {
            max = Math.max(max, s.length());
        }
        return max;
    }

    private static String[] sortedSyllables() {
        String[] sorted = SYLLABLES.clone();
        Arrays.sort(sorted);
        return sorted;
    }

    /** 按字典序比较音节与 char[] 区间 [start, end)。 */
    private static int compareSyllableToRange(String syllable, char[] buf,
                                              int start, int end) {
        int sLen = syllable.length();
        int rLen = end - start;
        int n = Math.min(sLen, rLen);
        for (int i = 0; i < n; i++) {
            char sc = syllable.charAt(i);
            char rc = buf[start + i];
            if (sc != rc) {
                return sc - rc;
            }
        }
        return sLen - rLen;
    }

    private static boolean syllableStartsWithRange(String syllable, char[] buf,
                                                   int start, int end) {
        int rLen = end - start;
        if (syllable.length() < rLen) {
            return false;
        }
        for (int i = 0; i < rLen; i++) {
            if (syllable.charAt(i) != buf[start + i]) {
                return false;
            }
        }
        return true;
    }

    /** 判断 [start, end) 是否正好是某个完整合法音节（不分配 substring）。 */
    static boolean isSyllable(char[] buf, int start, int end) {
        int lo = 0;
        int hi = SORTED_SYLLABLES.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int cmp = compareSyllableToRange(SORTED_SYLLABLES[mid], buf, start, end);
            if (cmp < 0) {
                lo = mid + 1;
            } else if (cmp > 0) {
                hi = mid - 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /** [start, end) 是否是某个合法音节的开头（含空串）。 */
    private static boolean hasSyllablePrefix(char[] buf, int start, int end) {
        if (start >= end) {
            return true;
        }
        int lo = 0;
        int hi = SORTED_SYLLABLES.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (compareSyllableToRange(SORTED_SYLLABLES[mid], buf, start, end) < 0) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo < SORTED_SYLLABLES.length
                && syllableStartsWithRange(SORTED_SYLLABLES[lo], buf, start, end);
    }

    /** [start, end) 是否为完整可切分的连续拼音段（位掩码 DP，不分配对象）。 */
    private static boolean canParseSegment(char[] buf, int start, int end) {
        int n = end - start;
        if (n <= 0 || n > 63) {
            return false;
        }
        long reachable = 1L << n;
        for (int i = n - 1; i >= 0; i--) {
            int max = Math.min(MAX_SYLLABLE_LENGTH, n - i);
            for (int len = 1; len <= max; len++) {
                if ((reachable & (1L << (i + len))) != 0
                        && isSyllable(buf, start + i, start + i + len)) {
                    reachable |= 1L << i;
                    break;
                }
            }
        }
        return (reachable & 1L) != 0;
    }

    /** 剩余输入 [start, end) 是否还能继续合法输入（char[] 版本，零分配）。 */
    static boolean isValidContinuation(char[] buf, int start, int end) {
        if (start >= end) {
            return true;
        }
        boolean hasQuote = false;
        for (int i = start; i < end; i++) {
            if (buf[i] == '\'') {
                hasQuote = true;
                break;
            }
        }
        if (!hasQuote) {
            return hasSyllablePrefix(buf, start, end)
                    || canParseSegment(buf, start, end);
        }
        // 找出最后一个非空分段（它允许只是音节开头），其余分段必须完整可切分。
        int lastStart = -1;
        int lastEnd = -1;
        int segStart = start;
        for (int i = start; i <= end; i++) {
            if (i == end || buf[i] == '\'') {
                if (i > segStart) {
                    lastStart = segStart;
                    lastEnd = i;
                }
                segStart = i + 1;
            }
        }
        if (lastStart < 0) {
            return true;
        }
        segStart = start;
        for (int i = start; i <= end; i++) {
            if (i == end || buf[i] == '\'') {
                if (i > segStart) {
                    boolean ok = (segStart == lastStart && i == lastEnd)
                            ? (hasSyllablePrefix(buf, segStart, i)
                                    || canParseSegment(buf, segStart, i))
                            : canParseSegment(buf, segStart, i);
                    if (!ok) {
                        return false;
                    }
                }
                segStart = i + 1;
            }
        }
        return true;
    }

    static boolean isSyllable(String s) {
        return s != null && SYLLABLE_SET.contains(s);
    }

    /** 是否可能是某个合法音节的开头（用于输入尚未输完时保留前缀候选）。 */
    static boolean isSyllablePrefix(String s) {
        return s != null && (s.isEmpty() || PREFIX_SET.contains(s));
    }

    /** 剩余输入是否还能继续合法输入：完整可切分，或仍是某音节的开头。 */
    static boolean isValidContinuation(String s) {
        if (s == null || s.isEmpty()) {
            return true;
        }
        char[] chars = s.toCharArray();
        return isValidContinuation(chars, 0, chars.length);
    }

    /**
     * 将连续拼音切分为音节列表；无法完整切成合法音节时返回 null。
     * 优先选择较长的音节，便于 nihao → ni + hao、xian → xian（同时字典里
     * 仍保留 xi + an 的候选路径，由词库匹配决定）。
     */
    static List<String> parse(String input) {
        if (input == null || input.isEmpty()) {
            return null;
        }
        if (input.indexOf('\'') < 0) {
            return parseSegment(input);
        }
        String[] parts = input.split("'", -1);
        List<String> combined = new ArrayList<>();
        boolean any = false;
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            List<String> sub = parseSegment(part);
            if (sub == null) {
                return null;
            }
            combined.addAll(sub);
            any = true;
        }
        return any ? combined : null;
    }

    /** 解析单个不含分词符的连续拼音段。 */
    private static List<String> parseSegment(String input) {
        if (input == null || input.isEmpty()) {
            return null;
        }
        int n = input.length();
        int[] nextBreak = new int[n + 1];
        Arrays.fill(nextBreak, -1);
        nextBreak[n] = n;
        for (int i = n - 1; i >= 0; i--) {
            int max = Math.min(MAX_SYLLABLE_LENGTH, n - i);
            for (int len = max; len >= 1; len--) {
                int j = i + len;
                if (SYLLABLE_SET.contains(input.substring(i, j)) && nextBreak[j] >= 0) {
                    nextBreak[i] = j;
                    break;
                }
            }
        }
        if (nextBreak[0] < 0) {
            return null;
        }
        List<String> result = new ArrayList<>();
        int i = 0;
        while (i < n) {
            int j = nextBreak[i];
            result.add(input.substring(i, j));
            i = j;
        }
        return result;
    }
}
