package com.example.randkb;

/**
 * 一个拼音候选词。
 * consumedLength 表示选中该候选后从当前拼音串开头消耗掉的字符数；
 * 直接记录长度避免分配 substring，且不依赖归一化串与原始串的对齐。
 * 未消耗的剩余拼音继续保留为组合输入，用于连续输入。
 */
final class Candidate {
    final String text;
    final int consumedLength;

    Candidate(String text, int consumedLength) {
        this.text = text;
        this.consumedLength = consumedLength;
    }
}
