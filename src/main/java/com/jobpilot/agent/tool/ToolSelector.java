package com.jobpilot.agent.tool;

import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.ai.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按轮确定性裁剪候选工具（不调用模型、无外部依赖）。
 * <p>
 * 只在候选数超过 {@code max-tools} 时生效：按工具名 token、工具关键词、描述词重合打分取 topK，
 * 常驻工具（{@link AgentTool#alwaysInclude()}）无条件保留。输出恢复候选原顺序，保证同一输入下
 * 下发给模型的工具 schema 前缀稳定。
 * <p><b>它只裁剪模型可见工具面，不是授权边界</b>——执行授权仍只由
 * {@code AgentDefinition.allowedTools()} 决定。
 */
@Component
public class ToolSelector {

    private static final Pattern LATIN_WORD = Pattern.compile("[a-z0-9]{2,}");
    private static final Pattern HAN_RUN = Pattern.compile("\\p{IsHan}+");

    private final AgentToolRegistry toolRegistry;
    private final ToolSelectionProperties properties;

    public ToolSelector(AgentToolRegistry toolRegistry, ToolSelectionProperties properties) {
        this.toolRegistry = toolRegistry;
        this.properties = properties;
    }

    /**
     * 选出本轮发给模型看的工具清单。
     *
     * @param candidates 当前 Agent 白名单解析后的候选工具（通常按名字字典序）
     * @param userMessage 本轮用户原始输入；仅用于计算相关性，不写日志
     * @return 未触发裁剪时原样返回；触发时返回不超过 max-tools 的子集（恢复原候选顺序）
     */
    public List<ToolDefinition> select(List<ToolDefinition> candidates, String userMessage) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<ToolDefinition> original = List.copyOf(candidates);
        int limit = properties.getMaxTools();
        if (!properties.isEnabled() || original.size() <= limit) {
            return original;
        }

        String query = normalize(userMessage);
        Set<String> pinned = new HashSet<>();
        Map<String, Integer> scores = new HashMap<>();
        for (ToolDefinition definition : original) {
            AgentTool tool = toolRegistry.find(definition.name()).orElse(null);
            if (tool != null && tool.alwaysInclude()) {
                pinned.add(definition.name());
            }
            List<String> keywords = tool == null ? List.of() : tool.keywords();
            scores.put(definition.name(), score(definition, keywords, query));
        }

        List<ToolDefinition> ranked = original.stream()
                .filter(definition -> !pinned.contains(definition.name()))
                .sorted(Comparator.comparingInt((ToolDefinition definition) -> scores.getOrDefault(definition.name(), 0))
                        .reversed()
                        .thenComparing(ToolDefinition::name))
                .toList();

        Set<String> selected = new LinkedHashSet<>();
        for (ToolDefinition definition : original) {
            if (pinned.contains(definition.name())) {
                selected.add(definition.name());
            }
        }
        for (ToolDefinition definition : ranked) {
            if (selected.size() >= limit) {
                break;
            }
            selected.add(definition.name());
        }
        return original.stream()
                .filter(definition -> selected.contains(definition.name()))
                .toList();
    }

    /** 计算单个工具与 query 的确定性词面得分（包可见，单测可直接断言）。 */
    int score(ToolDefinition definition, List<String> keywords, String userMessage) {
        String query = normalize(userMessage);
        if (query.isEmpty()) {
            return 0;
        }
        int score = 0;
        String name = definition.name() == null ? "" : definition.name().toLowerCase(Locale.ROOT);
        if (!name.isEmpty() && query.contains(name)) {
            score += 5;
        }
        for (String token : name.split("[_\\s]+")) {
            if (token.length() >= 3 && query.contains(token)) {
                score += 3;
            }
        }
        if (keywords != null) {
            Set<String> distinctKeywords = new HashSet<>();
            for (String keyword : keywords) {
                if (keyword != null && !keyword.isBlank()) {
                    distinctKeywords.add(keyword.toLowerCase(Locale.ROOT));
                }
            }
            for (String keyword : distinctKeywords) {
                if (query.contains(keyword)) {
                    score += 4;
                }
            }
        }
        String description = definition.description() == null ? ""
                : definition.description().toLowerCase(Locale.ROOT);
        for (String token : queryTokens(query)) {
            if (description.contains(token)) {
                score += 1;
            }
        }
        return score;
    }

    /** query 词元：拉丁/数字词（≥2）+ CJK 连续汉字的二元组（单字保留单字）。 */
    static Set<String> queryTokens(String query) {
        Set<String> tokens = new LinkedHashSet<>();
        if (query == null || query.isBlank()) {
            return tokens;
        }
        String lower = query.toLowerCase(Locale.ROOT);
        Matcher latin = LATIN_WORD.matcher(lower);
        while (latin.find()) {
            tokens.add(latin.group());
        }
        Matcher han = HAN_RUN.matcher(lower);
        while (han.find()) {
            String run = han.group();
            int[] codePoints = run.codePoints().toArray();
            if (codePoints.length == 1) {
                tokens.add(new String(codePoints, 0, 1));
            } else {
                for (int i = 0; i < codePoints.length - 1; i++) {
                    tokens.add(new String(codePoints, i, 2));
                }
            }
        }
        return tokens;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
