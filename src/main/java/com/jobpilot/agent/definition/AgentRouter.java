package com.jobpilot.agent.definition;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 解析本轮该用哪个 Agent：显式指定 → 会话绑定 → 确定性意图路由 → 可选 LLM 意图兜底 → 默认。
 *
 * <p>首轮（无绑定）缺省走 {@code job_copilot}；已有绑定后只允许缺省或同值，
 * 跨 Agent 复用同一会话会破坏历史语义与引用编号归属，直接 400 并要求新建会话。</p>
 */
@Component
public class AgentRouter {

    private final AgentRegistry registry;
    private final IntentRouter intentRouter;
    private final IntentLlmFallback llmFallback;

    @Autowired
    public AgentRouter(AgentRegistry registry, IntentRouter intentRouter, IntentLlmFallback llmFallback) {
        this.registry = registry;
        this.intentRouter = intentRouter == null ? new IntentRouter(new IntentRoutingProperties()) : intentRouter;
        this.llmFallback = llmFallback;
    }

    /** 兼容构造器：不启用 LLM 意图兜底（旧两参行为） */
    public AgentRouter(AgentRegistry registry, IntentRouter intentRouter) {
        this(registry, intentRouter, null);
    }

    /** 兼容构造器：使用默认意图路由配置（关闭或消息为空时行为与旧版一致） */
    public AgentRouter(AgentRegistry registry) {
        this(registry, new IntentRouter(new IntentRoutingProperties()), null);
    }

    /** 旧签名：没有消息上下文，不做自动意图路由 */
    public String resolve(String requestedAgentId, String boundAgentId) {
        return resolve(requestedAgentId, boundAgentId, null);
    }

    /**
     * 解析本轮该用哪个 Agent：已有会话绑定 > 首轮显式指定 > 首轮确定性意图路由 >
     * 可选 LLM 意图兜底（规则未命中且启用时）> 默认。
     * <p>自动意图路由只发生在首轮未显式指定时；已有会话的绑定不会被消息内容改写。</p>
     */
    public String resolve(String requestedAgentId, String boundAgentId, String userMessage) {
        boolean firstTurn = boundAgentId == null || boundAgentId.isBlank();
        if (firstTurn) {
            if (requestedAgentId == null || requestedAgentId.isBlank()) {
                IntentRouter.Decision decision = intentRouter.route(userMessage);
                if (decision.routedToSpecialist() && registry.find(decision.agentId()).isPresent()) {
                    return decision.agentId();
                }
                if (llmFallback != null) {
                    java.util.Optional<String> classified = llmFallback.classify(userMessage);
                    if (classified.isPresent()
                            && !AgentRegistry.DEFAULT_AGENT_ID.equals(classified.get())
                            && registry.find(classified.get()).isPresent()) {
                        return classified.get();
                    }
                }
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
