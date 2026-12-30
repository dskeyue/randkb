package com.example.randkb;

/** 键盘视图向输入法服务提交输入的统一入口。 */
interface KeyboardActions {
    void commitText(String text);

    boolean deleteBackward();

    void submitEditorAction();

    /** 数字盘的“返回”键：切回上次使用的文字输入界面（英文或中文）。 */
    void switchToLastTextMode();

    /** 符号页的“字母”键：回到当前文字模式的字母页。 */
    void showLettersPage();

}
