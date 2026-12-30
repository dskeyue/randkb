package com.example.randkb;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 本地拼音词库：读取 assets/dictionary/pinyin_words.dat。
 * 每行格式：pinyin(无空格小写)|汉字词|词频，用制表符分隔。
 * 只读本地资产，不联网、不保存用户输入。
 *
 * 实现为前缀树（Trie）：按字符逐个前进即可查询，不需要构造 substring，
 * 也支持“沿输入连续走多个词条”与无命中时提前终止。
 * 子节点用 26 路定长数组存储（拼音字母仅 a-z），child() 为 O(1)。
 */
final class PinyinDictionary {

    static final class Word {
        final String text;
        final int frequency;

        Word(String text, int frequency) {
            this.text = text;
            this.frequency = frequency;
        }
    }

    private static final int NO_NODE = -1;
    private static final int ALPHABET = 26;
    private static final int INITIAL_CAPACITY = 1024;

    private int nodeCount;
    private int[] children; // nodeCount * ALPHABET，值为子节点编号，NO_NODE 表示空
    private List<Word>[] wordLists;

    PinyinDictionary() {
        children = new int[INITIAL_CAPACITY * ALPHABET];
        Arrays.fill(children, NO_NODE);
        wordLists = newWordLists(INITIAL_CAPACITY);
        nodeCount = 1; // 0 为根节点
    }

    PinyinDictionary(InputStream in) throws IOException {
        this();
        load(in);
    }

    private void load(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            int firstTab = line.indexOf('\t');
            int secondTab = line.lastIndexOf('\t');
            if (firstTab <= 0 || secondTab <= firstTab + 1) {
                continue;
            }
            String pinyin = line.substring(0, firstTab);
            String text = line.substring(firstTab + 1, secondTab);
            int frequency;
            try {
                frequency = Integer.parseInt(line.substring(secondTab + 1));
            } catch (NumberFormatException e) {
                continue;
            }
            int node = 0;
            for (int i = 0; i < pinyin.length(); i++) {
                int next = getOrCreateChild(node, pinyin.charAt(i));
                if (next == NO_NODE) {
                    node = NO_NODE;
                    break;
                }
                node = next;
            }
            if (node == NO_NODE) {
                continue;
            }
            List<Word> words = wordLists[node];
            if (words == null) {
                words = new ArrayList<>();
                wordLists[node] = words;
            }
            words.add(new Word(text, frequency));
        }
        for (int i = 0; i < nodeCount; i++) {
            List<Word> words = wordLists[i];
            if (words != null) {
                Collections.sort(words, new Comparator<Word>() {
                    @Override
                    public int compare(Word a, Word b) {
                        return b.frequency - a.frequency;
                    }
                });
            }
        }
    }

    /** 根节点编号。 */
    int root() {
        return 0;
    }

    /** 沿字符 c 走一步；不存在返回 -1。O(1)。 */
    int child(int node, char c) {
        if (node < 0 || node >= nodeCount) {
            return NO_NODE;
        }
        int idx = c - 'a';
        if (idx < 0 || idx >= ALPHABET) {
            return NO_NODE;
        }
        return children[node * ALPHABET + idx];
    }

    /** 某个前缀节点上登记的完整拼音词条；非词尾返回 null。 */
    List<Word> wordsAt(int node) {
        if (node < 0 || node >= nodeCount) {
            return null;
        }
        return wordLists[node];
    }

    private int getOrCreateChild(int node, char c) {
        int idx = c - 'a';
        if (idx < 0 || idx >= ALPHABET) {
            return NO_NODE;
        }
        int existing = children[node * ALPHABET + idx];
        if (existing != NO_NODE) {
            return existing;
        }
        if ((nodeCount + 1) * ALPHABET > children.length) {
            grow();
        }
        int created = nodeCount++;
        children[node * ALPHABET + idx] = created;
        return created;
    }

    private void grow() {
        int newCapacity = wordLists.length * 2;
        int[] newChildren = new int[newCapacity * ALPHABET];
        Arrays.fill(newChildren, NO_NODE);
        for (int n = 0; n < nodeCount; n++) {
            System.arraycopy(children, n * ALPHABET, newChildren, n * ALPHABET, ALPHABET);
        }
        children = newChildren;
        wordLists = Arrays.copyOf(wordLists, newCapacity);
    }

    @SuppressWarnings("unchecked")
    private static List<Word>[] newWordLists(int capacity) {
        return (List<Word>[]) new List[capacity];
    }
}
