package com.jobpilot.agent;

import com.jobpilot.ai.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 工具注册表：由容器注入的 {@link List<AgentTool>} 按名字建索引。
 * <p>
 * <b>刻意不做成插件/SPI</b>——加一个 {@code @Component} 就是注册，加一个就是注销，
 * 没有配置文件、没有扫描顺序、没有生命周期（AGENTS.md「不提前创建空接口/插件系统」）。
 */
@Component
public class AgentToolRegistry {

    private final Map<String, AgentTool> toolsByName;   // 给 Runner 看
    private final List<ToolDefinition> definitions;   // 给大模型看

    public AgentToolRegistry(List<AgentTool> tools) {
        Map<String, AgentTool> byName = new HashMap<>();
        for (AgentTool tool : tools) {
            AgentTool previous = byName.put(tool.name(), tool);
            if (previous != null) {
                // 重名意味着模型会在两个实现之间随机挑一个，且 trace 无法归因——宁可启动失败
                throw new IllegalStateException("工具名重复：" + tool.name());
            }
        }
        this.toolsByName = Map.copyOf(byName);
        // 按工具名排序，保证同一份注册表下发给模型的工具清单顺序稳定
        this.definitions = byName.values().stream()
                .sorted(Comparator.comparing(AgentTool::name))
                .map(tool -> new ToolDefinition(tool.name(), tool.description(), tool.inputSchema()))
                .toList();
    }

    /** 发给模型的全部工具清单（兼容旧调用/测试）；空列表表示不给模型任何工具 */
    public List<ToolDefinition> definitions() {
        return definitions;
    }

    /** 按 Agent 白名单过滤后的工具清单；{@code allowedNames == null} 等价于全量 */
    public List<ToolDefinition> definitions(Set<String> allowedNames) {
        if (allowedNames == null) {
            return definitions;
        }
        if (allowedNames.isEmpty()) {
            return List.of();
        }
        return definitions.stream()
                .filter(definition -> allowedNames.contains(definition.name()))
                .toList();
    }

    public Optional<AgentTool> find(String name) {
        return Optional.ofNullable(toolsByName.get(name));
    }
}
