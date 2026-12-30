package com.example.randkb;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 拼音输入引擎入口：本地词库 + 解析器 + 候选生成。
 * 完全离线，不申请网络权限，不保存用户输入。
 */
final class PinyinEngine {

    private final PinyinDictionary dictionary;
    private final CandidateManager candidateManager;

    PinyinEngine() {
        dictionary = new PinyinDictionary();
        candidateManager = new CandidateManager(dictionary);
    }

    PinyinEngine(InputStream in) throws IOException {
        dictionary = new PinyinDictionary(in);
        candidateManager = new CandidateManager(dictionary);
    }

    List<Candidate> getCandidates(String input) {
        return candidateManager.getCandidates(input);
    }
}
