package com.jobpilot.agent.guard;

import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.ai.Citation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一轮 run 内的引用登记与编号重排。
 *
 * <p>每个工具的 {@code modelText} 原本都从 {@code [1]} 开始编号；一次 run 调用多个工具时
 * 编号会冲突。这里按调用顺序登记 {@link Citation} 并给全局编号（offset + k），
 * 只重写**行首**的 {@code [k]} 证据行，正文中间的 {@code [9]} 原样保留。
 * 没有 citations 的工具原样返回、不占编号。
 */
public final class CitationRegistry {

    private static final Pattern LEADING_NUMBER = Pattern.compile("(?m)^\\[(\\d+)\\]\\s");

    private final List<Citation> items = new ArrayList<>();

    public String attach(ToolExecutionResult result) {
        if (result == null) {
            return null;
        }
        String text = result.modelText();
        List<Citation> citations = result.citations();
        if (citations == null || citations.isEmpty()) {
            return text;
        }
        int offset = items.size();
        items.addAll(citations);
        if (text == null) {
            return null;
        }
        int count = citations.size();
        Matcher matcher = LEADING_NUMBER.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            int k;
            try {
                k = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                k = -1;
            }
            String replacement;
            if (k >= 1 && k <= count) {
                replacement = "[" + (offset + k) + "] ";
            } else {
                replacement = matcher.group();
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public int size() {
        return items.size();
    }

    public List<Citation> citations() {
        return List.copyOf(items);
    }
}
