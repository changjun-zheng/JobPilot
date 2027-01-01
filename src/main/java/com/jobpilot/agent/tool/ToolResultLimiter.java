package com.jobpilot.agent.tool;

/**
 * 工具结果进入模型历史前的长度边界（P1 11.2b）。
 *
 * <p>按 Unicode 码点截断，避免把 emoji 等代理对从中间切开；超限时追加固定提示，
 * 让模型知道内容被截断以及原长，便于改为缩小查询范围。</p>
 */
public final class ToolResultLimiter {

    private ToolResultLimiter() {
    }

    /**
     * 截断结果。
     *
     * @param text     原始模型可见文本，可为 null
     * @param maxChars 最多保留的 Unicode 码点数；≤0 表示不限
     */
    public static Limited limit(String text, int maxChars) {
        if (text == null) {
            return new Limited(null, false, 0, 0);
        }
        int original = text.codePointCount(0, text.length());
        if (maxChars <= 0 || original <= maxChars) {
            return new Limited(text, false, original, original);
        }
        int end = text.offsetByCodePoints(0, maxChars);
        String kept = text.substring(0, end);
        String marker = "\n…[工具结果已截断：原长 " + original + " 字符，仅保留前 " + maxChars + " 字符]";
        return new Limited(kept + marker, true, original, maxChars);
    }

    /**
     * 截断结果。
     *
     * @param text         最终文本（未截断时为原文；截断时为前缀 + 提示）
     * @param truncated    是否发生截断
     * @param originalChars 原始字符数（按码点）
     * @param keptChars    保留字符数（按码点；未截断时等于原始字符数）
     */
    public record Limited(String text, boolean truncated, int originalChars, int keptChars) {
    }
}
