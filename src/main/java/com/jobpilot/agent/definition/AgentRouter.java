package com.jobpilot.agent.definition;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.springframework.stereotype.Component;

/**
 * 解析本轮该用哪个 Agent：显式指定 → 会话绑定 → 默认。
 * <p>
 * 首轮（无绑定）缺省走 {@code job_copilot}；已有绑定后只允许缺省或同值，
 * 跨 Agent 复用同一会话会破坏历史语义与引用编号归属，直接 400 并要求新建会话。
 */
@Component
public class AgentRouter {

    private final AgentRegistry registry;

    public AgentRouter(AgentRegistry registry) {
        this.registry = registry;
    }

    public String resolve(String requestedAgentId, String boundAgentId) {
        boolean firstTurn = boundAgentId == null || boundAgentId.isBlank();
        if (firstTurn) {
            if (requestedAgentId == null || requestedAgentId.isBlank()) {
                return registry.require(AgentRegistry.DEFAULT_AGENT_ID).id();
            }
            return registry.require(requestedAgentId).id();
        }
        AgentDefinition bound = registry.require(boundAgentId);
        if (requestedAgentId == null || requestedAgentId.isBlank()) {
            return bound.id();
        }
        AgentDefinition requested = registry.require(requestedAgentId);
        if (!requested.id().equals(bound.id())) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "会话已绑定 " + bound.id() + "，请新建会话切换 Agent（请求的 Agent：" + requested.id() + "）");
        }
        return bound.id();
    }
}
