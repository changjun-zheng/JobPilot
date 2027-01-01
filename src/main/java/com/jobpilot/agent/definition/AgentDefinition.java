package com.jobpilot.agent.definition;

import java.util.Set;

/**
 * 一个 Agent 的完整只读声明（P0-a）。
 * <p>
 * 用 {@code record} 表达「定义即数据」：提示词、工具白名单与预算都集中在这里，
 * {@code AgentRunner} 不再写死某个助手的 system prompt 或全量下发所有工具。
 *
 * @param id            全局唯一 id，只允许 {@code [a-z0-9_]}；会话绑定值也是它
 * @param allowedTools  工具白名单；空集 = 纯对话（不允许任何工具）
 * @param maxIterations 为空时继承 {@code jobpilot.agent.max-iterations}
 * @param maxToolCalls  为空时继承 {@code jobpilot.agent.max-tool-calls-per-run}
 */
public record AgentDefinition(
        String id,
        String displayName,
        String description,
        String systemPrompt,
        Set<String> allowedTools,
        boolean memoryRecall,
        Integer maxIterations,
        Integer maxToolCalls
) {

    public AgentDefinition {
        if (id == null || id.isBlank() || !id.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("Agent id 必须非空且只包含小写字母、数字与下划线：" + id);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("Agent displayName 不能为空：" + id);
        }
        if (systemPrompt == null || systemPrompt.isBlank()) {
            throw new IllegalArgumentException("Agent systemPrompt 不能为空：" + id);
        }
        allowedTools = allowedTools == null ? Set.of() : Set.copyOf(allowedTools);
        if (maxIterations != null && maxIterations <= 0) {
            throw new IllegalArgumentException("Agent maxIterations 必须大于 0：" + id);
        }
        if (maxToolCalls != null && maxToolCalls < 0) {
            throw new IllegalArgumentException("Agent maxToolCalls 不能为负数：" + id);
        }
    }
}
