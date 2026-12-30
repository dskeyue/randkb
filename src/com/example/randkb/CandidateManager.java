package com.example.randkb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 候选词生成与排序（v1.6：基础词频排序）：
 * 在本地词库上做动态规划切分，优先完整覆盖输入且切分次数更少的词，
 * 同一切分次数下按词频排序；同时给出只消耗输入前缀的候选，
 * 选中后可把剩余拼音继续留作组合输入。
 *
 * 性能：输入按 char[] 处理，词库查询走前缀树（零 substring 分配），
 * 路径文本延迟拼接，并缓存最近的输入结果（退格/重复输入可直接命中）。
 */
final class CandidateManager {

    private static final int MAX_INPUT_LENGTH = 40;
    private static final int MAX_PATHS_PER_POSITION = 12;
    private static final int MAX_CANDIDATES = 40;
    private static final int MAX_CACHED_INPUTS = 128;

    private static final Comparator<Path> PATH_ORDER = new Comparator<Path>() {
        @Override
        public int compare(Path a, Path b) {
            if (a.segments != b.segments) {
                return a.segments - b.segments;
            }
            if (a.score != b.score) {
                return a.score > b.score ? -1 : 1;
            }
            return b.textLength - a.textLength;
        }
    };

    private final PinyinDictionary dictionary;
    private final Map<String, List<Candidate>> cache =
            new LinkedHashMap<String, List<Candidate>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, List<Candidate>> eldest) {
                    return size() > MAX_CACHED_INPUTS;
                }
            };
    private final char[] normalizeBuffer = new char[MAX_INPUT_LENGTH + 1];
    private final char[] aliasBuffer = new char[MAX_INPUT_LENGTH + 1];

    CandidateManager(PinyinDictionary dictionary) {
        this.dictionary = dictionary;
    }

    List<Candidate> getCandidates(String rawInput) {
        if (rawInput == null || rawInput.isEmpty()) {
            return Collections.emptyList();
        }
        List<Candidate> cached = cache.get(rawInput);
        if (cached != null) {
            return cached;
        }
        List<Candidate> result = compute(rawInput);
        cache.put(rawInput, result);
        return result;
    }

    private List<Candidate> compute(String rawInput) {
        int n = normalize(rawInput, normalizeBuffer);
        if (n == 0) {
            return Collections.emptyList();
        }
        if (n > MAX_INPUT_LENGTH) {
            n = MAX_INPUT_LENGTH;
        }
        char[] buf = normalizeBuffer;
        List<Candidate> result = computeNormalized(buf, n, null);

        // lue/nue 兼容为 lve/nve（略/虐）；后接 r 时是 lu/nu + er
        // （如 鹿儿岛/努尔），不进入别名分支。
        int aliasCount = 0;
        for (int i = 0; i + 2 < n; i++) {
            if (isLueNueAlias(buf, i, n)) {
                aliasCount++;
            }
        }
        if (aliasCount == 0) {
            return result;
        }
        System.arraycopy(buf, 0, aliasBuffer, 0, n);
        boolean[] skipPrefixEnds = new boolean[n + 1];
        for (int i = 0; i + 2 < n; i++) {
            if (isLueNueAlias(buf, i, n)) {
                aliasBuffer[i + 1] = 'v';
                // 别名音节内部的 l/nu 位置不能当作前缀候选结束点，
                // 否则会把“nu”错配成“女”等 lve 类候选。
                skipPrefixEnds[i + 1] = true;
                skipPrefixEnds[i + 2] = true;
            }
        }
        List<Candidate> aliasResult = computeNormalized(aliasBuffer, n, skipPrefixEnds);
        List<Candidate> merged = new ArrayList<>(MAX_CANDIDATES);
        for (Candidate candidate : aliasResult) {
            addCandidate(merged, candidate.text, candidate.consumedLength);
            if (merged.size() >= MAX_CANDIDATES) {
                return merged;
            }
        }
        for (Candidate candidate : result) {
            addCandidate(merged, candidate.text, candidate.consumedLength);
            if (merged.size() >= MAX_CANDIDATES) {
                break;
            }
        }
        return merged;
    }

    private static boolean isLueNueAlias(char[] buf, int i, int n) {
        return (buf[i] == 'l' || buf[i] == 'n')
                && buf[i + 1] == 'u'
                && buf[i + 2] == 'e'
                && (i + 3 >= n || buf[i + 3] != 'r');
    }

    private List<Candidate> computeNormalized(char[] buf, int n,
                                              boolean[] skipPrefixEnds) {
        List<Candidate> result = new ArrayList<>(MAX_CANDIDATES);

        // 1. 整串拼音直接命中词库的词（含单音节输入时的同音字）。
        List<PinyinDictionary.Word> exact = lookup(buf, 0, n);
        if (exact != null) {
            for (PinyinDictionary.Word word : exact) {
                addCandidate(result, word.text, n);
                if (result.size() >= MAX_CANDIDATES) {
                    return result;
                }
            }
        }

        // 2. 没有整词命中时，用动态规划把输入切成词库里的词，拼出词组候选。
        if (result.isEmpty()) {
            List<Path> full = buildFullPaths(buf, n);
            if (full != null) {
                for (Path path : full) {
                    addCandidate(result, path.text(), n);
                    if (result.size() >= MAX_CANDIDATES) {
                        return result;
                    }
                }
            }
        }

        // 3. 只消耗输入前缀的候选：用户可先确认前面的词，剩余拼音继续组合。
        //    剩余后缀必须是某音节的开头（允许尚未输完，如 nihaoz 仍保留“你好”）。
        //    前缀查询复用同一条前缀树路径，避免每个前缀都从根重新遍历或分配 substring。
        int[] nodes = new int[n + 1];
        nodes[0] = dictionary.root();
        for (int i = 0; i < n; i++) {
            int prev = nodes[i];
            if (prev < 0) {
                nodes[i + 1] = -1;
            } else if (buf[i] == '\'') {
                // 分词符只是音节边界，不推进词库前缀树。
                nodes[i + 1] = prev;
            } else {
                nodes[i + 1] = dictionary.child(prev, buf[i]);
            }
        }
        for (int j = n - 1; j >= 1 && result.size() < MAX_CANDIDATES; j--) {
            if (skipPrefixEnds != null && skipPrefixEnds[j]) {
                continue;
            }
            if (buf[j - 1] == '\'') {
                // 候选不结束在分词符上，避免生成重复的前缀候选。
                continue;
            }
            if (!PinyinParser.isValidContinuation(buf, j, n)) {
                continue;
            }
            List<PinyinDictionary.Word> prefixes = dictionary.wordsAt(nodes[j]);
            if (prefixes == null) {
                continue;
            }
            int addedForPrefix = 0;
            for (PinyinDictionary.Word word : prefixes) {
                addCandidate(result, word.text, j);
                addedForPrefix++;
                if (result.size() >= MAX_CANDIDATES
                        || addedForPrefix >= MAX_PATHS_PER_POSITION) {
                    break;
                }
            }
        }
        return result;
    }

    /** 从词库前缀树精确查询 [start, end) 对应的词条列表；无命中返回 null。 */
    private List<PinyinDictionary.Word> lookup(char[] buf, int start, int end) {
        int node = dictionary.root();
        for (int i = start; i < end; i++) {
            node = dictionary.child(node, buf[i]);
            if (node < 0) {
                return null;
            }
        }
        return dictionary.wordsAt(node);
    }

    /** 动态规划切分；返回完整覆盖 input 的少量候选路径。 */
    private List<Path> buildFullPaths(char[] buf, int n) {
        @SuppressWarnings("unchecked")
        List<Path>[] best = new List[n + 1];
        best[0] = new ArrayList<>();
        best[0].add(new Path(null, "", 0, 0.0));

        for (int i = 0; i < n; i++) {
            List<Path> from = best[i];
            if (from == null) {
                continue;
            }
            // 分词符只做音节边界，不参与词库匹配，也不增加切分次数。
            if (buf[i] == '\'') {
                for (Path path : from) {
                    addPath(best, i + 1, path);
                }
                continue;
            }
            // 从 root 沿输入字符向前走前缀树，一条路径覆盖所有以 i 开头的词条，
            // 一旦走不通即可提前结束（更长的前缀也不可能存在）。
            int node = dictionary.root();
            for (int j = i + 1; j <= n; j++) {
                char c = buf[j - 1];
                if (c == '\'') {
                    break;
                }
                node = dictionary.child(node, c);
                if (node < 0) {
                    break;
                }
                List<PinyinDictionary.Word> words = dictionary.wordsAt(node);
                if (words == null) {
                    continue;
                }
                for (Path path : from) {
                    for (PinyinDictionary.Word word : words) {
                        Path next = new Path(path, word.text, path.segments + 1,
                                path.score + Math.log(word.frequency + 1));
                        addPath(best, j, next);
                    }
                }
            }
        }
        return best[n];
    }

    /** 把原始输入归一化为小写字母与单个分词符，写入 out，返回有效长度。 */
    private static int normalize(String raw, char[] out) {
        int len = 0;
        int capacity = out.length;
        for (int i = 0; i < raw.length() && len < capacity; i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            if (c >= 'a' && c <= 'z') {
                out[len++] = c;
            } else if (c == '\'' && len > 0 && out[len - 1] != '\'') {
                // 保留单个分词符，去掉开头的分词符和连续重复的分词符。
                out[len++] = c;
            }
        }
        // 只有完整读完输入时，行尾分词符才视为多余分隔符去掉。
        if (len <= MAX_INPUT_LENGTH && len > 0 && out[len - 1] == '\'') {
            len--;
        }
        return len;
    }

    private void addPath(List<Path>[] best, int index, Path candidate) {
        List<Path> list = best[index];
        if (list == null) {
            list = new ArrayList<>();
            best[index] = list;
        }
        if (list.size() >= MAX_PATHS_PER_POSITION
                && PATH_ORDER.compare(candidate, list.get(list.size() - 1)) >= 0) {
            return;
        }
        // 二分插入（list 始终按 PATH_ORDER 有序），避免每次全量排序。
        int lo = 0;
        int hi = list.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (PATH_ORDER.compare(candidate, list.get(mid)) < 0) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }
        list.add(lo, candidate);
        if (list.size() > MAX_PATHS_PER_POSITION) {
            list.remove(list.size() - 1);
        }
    }

    private static void addCandidate(List<Candidate> result, String text, int consumed) {
        if (text.isEmpty()) {
            return;
        }
        // 候选数上限 40，线性查重避免为每个候选分配 "consumed|text" 字符串。
        for (Candidate existing : result) {
            if (existing.consumedLength == consumed && existing.text.equals(text)) {
                return;
            }
        }
        result.add(new Candidate(text, consumed));
    }

    /** DP 路径按“父路径 + 词”链式保存，最终文本延迟拼接，减少中间字符串分配。 */
    private static final class Path {
        final Path parent;
        final String word;
        final int segments;
        final double score;
        final int textLength;
        private String text;

        Path(Path parent, String word, int segments, double score) {
            this.parent = parent;
            this.word = word;
            this.segments = segments;
            this.score = score;
            this.textLength = (parent == null ? 0 : parent.textLength) + word.length();
        }

        String text() {
            if (text == null) {
                StringBuilder sb = new StringBuilder(textLength);
                appendTo(sb);
                text = sb.toString();
            }
            return text;
        }

        private void appendTo(StringBuilder sb) {
            if (parent != null) {
                parent.appendTo(sb);
            }
            sb.append(word);
        }
    }
}
