package com.jobpilot.agent.guard;

/**
 * 不可信外部内容的定界包裹（防提示词注入的第二道防线）。
 *
 * <p>工具结果、面试证据进入模型上下文前统一包进 {@code <untrusted_content tool="...">}；
 * {@code source} 只允许 {@code [a-z0-9_]}，其他字符一律清洗为 {@code _}，防止属性注入
 * （例如 {@code x" onload="...}）。
 */
public final class UntrustedContent {

    private UntrustedContent() {
    }

    public static String wrap(String source, String text) {
        String safe = sanitizeSource(source);
        String body = text == null ? "" : text;
        return "<untrusted_content tool=\"" + safe + "\">" + body + "</untrusted_content>";
    }

    static String sanitizeSource(String source) {
        if (source == null) {
            return "unknown";
        }
        String lower = source.toLowerCase(java.util.Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
            sb.append(allowed ? c : '_');
        }
        return sb.length() == 0 ? "unknown" : sb.toString();
    }
}
