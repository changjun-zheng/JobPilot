package com.jobpilot.agent.definition;

import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Agent 定义注册表：启动期校验 + 运行时按 id 查定义。
 * <p>
 * 非法定义（id 重复、白名单引用不存在的工具）在构造时直接抛 {@link IllegalStateException}，
 * 让应用上下文刷新失败——配置错误应早于第一个用户请求暴露，而不是运行时变成 500。
 */
@Component
public class AgentRegistry {

    public static final String DEFAULT_AGENT_ID = "job_copilot";

    private final Map<String, AgentDefinition> byId;
    private final List<AgentDefinition> ordered;

    public AgentRegistry(List<AgentDefinition> definitions, AgentToolRegistry toolRegistry) {
        Map<String, AgentDefinition> sorted = new TreeMap<>();
        for (AgentDefinition definition : definitions == null ? List.<AgentDefinition>of() : definitions) {
            AgentDefinition previous = sorted.put(definition.id(), definition);
            if (previous != null) {
                throw new IllegalStateException("Agent id 重复：" + definition.id());
            }
        }
        for (AgentDefinition definition : sorted.values()) {
            for (String tool : definition.allowedTools()) {
                if (toolRegistry.find(tool).isEmpty()) {
                    throw new IllegalStateException(
                            "Agent " + definition.id() + " 白名单引用了不存在的工具：" + tool);
                }
            }
        }
        this.byId = Map.copyOf(sorted);
        this.ordered = List.copyOf(sorted.values());
    }

    /** 按 id 取定义；未知或空白 → 400，并在消息里列出允许值 */
    public AgentDefinition require(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            throw unknown(agentId);
        }
        AgentDefinition definition = byId.get(agentId);
        if (definition == null) {
            throw unknown(agentId);
        }
        return definition;
    }

    public Optional<AgentDefinition> find(String agentId) {
        return agentId == null ? Optional.empty() : Optional.ofNullable(byId.get(agentId));
    }

    /** 按 id 字典序返回全部定义；顺序稳定，供目录接口与测试断言 */
    public List<AgentDefinition> list() {
        return ordered;
    }

    private ApiException unknown(String agentId) {
        return new ApiException(ErrorCode.BAD_REQUEST,
                "未知 Agent：" + agentId + "，允许值：" + byId.keySet());
    }
}
