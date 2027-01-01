package com.jobpilot.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.agent.context.ContextInputs;
import com.jobpilot.agent.context.ContextProperties;
import com.jobpilot.agent.context.ConversationSummarizer;
import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.agent.definition.AgentRouter;
import com.jobpilot.agent.guard.GuardScene;
import com.jobpilot.agent.guard.InputGuardrail;
import com.jobpilot.agent.stream.AgentRunSink;
import com.jobpilot.common.ApiException;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.memory.MemoryRecallService;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.domain.ConversationMessageEntity;
import com.jobpilot.domain.MessageRole;
import com.jobpilot.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Agent 对话的编排层：把「会话持久化」与「ReAct 循环」缝在一起。
 *
 * <h3>为什么需要这一层</h3>
 * ARCHITECTURE §4.3 定死了「AgentRunner 只负责循环和预算，不知道表结构」。跨 run 上下文与落消息
 * 都需要表，所以放在 runner 之外——Controller 调本类，本类调 {@code AgentRunner} 与
 * {@code ConversationService}。
 *
 * <h3>为什么本类不加 {@code @Transactional}</h3>
 * 中间那步是一次 30s+ 的 LLM 调用。包进事务会长时间占用连接，并且会让 run 内
 * {@code AgentTraceRecorder} 的 {@code REQUIRES_NEW} 提交进外层事务、回滚时一起消失。
 * 因此：会话创建与用户消息在 {@code run} **之前各自提交**，run 内产生的审批草稿才挂得住；
 * 助手消息在 {@code run} 之后单独提交。
 *
 * <h3>失败策略（有意不对称）</h3>
 * <ul>
 *   <li>会话创建 / 用户消息写入：<b>fail-loud</b>——它们是「这一轮对话」的入口，失败应让用户知道；</li>
 *   <li>助手消息写入：<b>best-effort</b>——模型已经答完，不该因一条记账式插入失败而丢掉答案，
 *       失败只告警，该 run 仍可在 {@code agent_trace} 里回放。</li>
 * </ul>
 * <b>{@code ERROR} 终态不写助手消息</b>：模型调用失败时那句「请稍后重试」是罐头话，不该当作助手的
 * 真实回答落库——该会话会因此出现两条连续 USER 消息（用户重试），这是有意为之。
 */
@Service
public class AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);

    /**
     * 回填给模型的最近历史条数上限。
     * <p>
     * 只取最近 N 条：上下文越长越贵，且旧轮次对当前问题多半无用。用「最近」而非「最早」——
     * 与 {@code AgentRunner.compactIfTooLong} 的取舍一致（先丢旧轮次）。
     */
    private static final int PRIOR_MESSAGE_LIMIT = 24;

    private final AgentRunner agentRunner;
    private final ConversationService conversationService;
    private final AgentRouter agentRouter;
    private final ContextProperties contextProperties;
    private final ConversationSummarizer conversationSummarizer;
    private final MemoryRecallService memoryRecallService;
    private final AgentRegistry agentRegistry;
    private final InputGuardrail inputGuardrail;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AgentChatService(AgentRunner agentRunner,
                            ConversationService conversationService,
                            AgentRouter agentRouter,
                            ContextProperties contextProperties,
                            ConversationSummarizer conversationSummarizer,
                            MemoryRecallService memoryRecallService,
                            AgentRegistry agentRegistry,
                            InputGuardrail inputGuardrail) {
        this.agentRunner = agentRunner;
        this.conversationService = conversationService;
        this.agentRouter = agentRouter;
        this.contextProperties = contextProperties;
        this.conversationSummarizer = conversationSummarizer;
        this.memoryRecallService = memoryRecallService;
        this.agentRegistry = agentRegistry;
        this.inputGuardrail = inputGuardrail;
    }

    /**
     * 跑一轮对话（兼容旧调用：不显式指定 Agent，首轮默认 {@code job_copilot}）。
     *
     * @param conversationId 首轮为空（服务端新建）；之后必须传回服务端给的 id，否则 404
     */
    public AgentRunner.RunResult chat(String conversationId, String message) {
        return chat(conversationId, null, message);
    }

    /**
     * 跑一轮对话（P0-a 起支持显式 Agent）。
     *
     * <p>首轮：解析请求的 Agent（空 → 默认），新建会话并写入绑定；
     * 后续轮：按会话已绑定的 Agent 校验，跨 Agent 直接 400，不写消息、不建 trace。
     *
     * @param conversationId 首轮为空（服务端新建）；之后必须传回服务端给的 id，否则 404
     * @param agentId        可选的 Agent id；已有会话时只允许空或与绑定相同
     */
    public AgentRunner.RunResult chat(String conversationId, String agentId, String message) {
        String userId = UserContext.require();
        // 入口护栏必须先于建会话/写消息：被拦截的请求不能留下任何会话记录
        inputGuardrail.check(userId, message, GuardScene.AGENT_CHAT);
        return orchestrate(userId, conversationId, agentId, message, AgentRunSink.NOOP);
    }

    /**
     * 流式对话编排（P0-e）：与 {@link #chat} 共用同一段编排逻辑，差异只在于把运行事件写给
     * {@code sink}。入口护栏由调用方（Controller）在请求线程同步完成，本方法不重复检查，
     * 以免一次请求被限流计数两次。
     */
    public void chatStream(String conversationId, String agentId, String message, AgentRunSink sink) {
        AgentRunSink events = sink == null ? AgentRunSink.NOOP : sink;
        try {
            String userId = UserContext.require();
            orchestrate(userId, conversationId, agentId, message, events);
        } catch (ApiException e) {
            events.onError(e.code().name(), e.getMessage());
        } catch (RuntimeException e) {
            log.error("流式对话编排异常 conversationId={} agentId={}", conversationId, agentId, e);
            events.onError("INTERNAL_ERROR", "服务内部错误，请稍后重试");
        }
    }

    private AgentRunner.RunResult orchestrate(String userId, String conversationId, String agentId,
                                              String message, AgentRunSink sink) {
        boolean firstTurn = conversationId == null || conversationId.isBlank();
        ConversationEntity conversation;
        String resolvedAgentId;
        if (firstTurn) {
            resolvedAgentId = agentRouter.resolve(agentId, null, message);
            conversation = conversationService.create(userId, message, resolvedAgentId);
        } else {
            conversation = conversationService.get(conversationId);
            String bound = conversation.getAgentId();
            if (bound == null || bound.isBlank()) {
                bound = AgentRegistry.DEFAULT_AGENT_ID;
            }
            resolvedAgentId = agentRouter.resolve(agentId, bound);
        }

        int summarizedCount = conversation.getSummarizedCount() == null
                ? 0 : conversation.getSummarizedCount();
        List<AgentMessage> prior = toPriorMessages(
                conversationService.loadWindowAfter(conversation.getId(), summarizedCount,
                        contextProperties.maxRecentMessages()));

        // 先落用户消息（独立提交）再 run：run 内的工具/审批草稿都按这个 conversationId 挂载
        conversationService.appendUserMessage(userId, conversation.getId(), message);

        AgentDefinition definition = agentRegistry.require(resolvedAgentId);
        List<com.jobpilot.agent.context.MemoryItem> profileMemories = List.of();
        List<com.jobpilot.agent.context.MemoryItem> relatedMemories = List.of();
        if (definition.memoryRecall()) {
            profileMemories = memoryRecallService.profile(contextProperties.maxProfileMemories());
            relatedMemories = memoryRecallService.recall(message, contextProperties.maxRelatedMemories());
        }
        ContextInputs contextInputs = new ContextInputs(
                List.of(),
                conversation.getSummary(),
                prior,
                profileMemories,
                relatedMemories
        );
        AgentRunner.RunRequest runRequest = new AgentRunner.RunRequest(
                resolvedAgentId, conversation.getId(), message, List.of(), contextInputs);
        // 同步路径保持单参调用（旧 mock 只 stub run(RunRequest)）；流式路径走事件重载
        AgentRunner.RunResult result = sink == AgentRunSink.NOOP
                ? agentRunner.run(runRequest)
                : agentRunner.run(runRequest, sink);

        if (result.finishReason() != FinishReason.ERROR) {
            try {
                conversationService.appendAssistantMessage(userId, conversation.getId(),
                        result.answer(), stepsJson(result.steps()), result.traceId());
            } catch (Exception e) {
                log.warn("助手消息落库失败（答案已返回，不影响本轮）conversationId={} traceId={}",
                        conversation.getId(), result.traceId(), e);
            }
            try {
                conversationSummarizer.maybeSummarize(userId, conversation.getId(), result.traceId());
            } catch (Exception e) {
                log.warn("会话摘要失败（不影响本轮对话）conversationId={}", conversation.getId(), e);
            }
        }
        return result;
    }

    /**
     * 持久化消息 → 协议消息。
     * <p>
     * 助手消息的 {@code toolCalls} 恒为空：历史里只回填文本。工具调用是「过程」，模型续接上下文
     * 只需要「结论」（上一轮说了什么），不需要重放当时的工具请求。
     */
    private List<AgentMessage> toPriorMessages(List<ConversationMessageEntity> messages) {
        List<AgentMessage> prior = new ArrayList<>(messages.size());
        for (ConversationMessageEntity message : messages) {
            switch (MessageRole.parse(message.getRole())) {
                case USER -> prior.add(new AgentMessage.User(message.getContent()));
                case ASSISTANT -> prior.add(new AgentMessage.Assistant(message.getContent(), List.of()));
            }
        }
        return prior;
    }

    /** 步骤摘要序列化；失败返回 null（助手消息照常落，只是没有步骤视图）。 */
    private String stepsJson(List<AgentRunner.Step> steps) {
        try {
            return objectMapper.writeValueAsString(steps);
        } catch (JsonProcessingException e) {
            log.warn("工具步骤摘要序列化失败，助手消息将不带步骤", e);
            return null;
        }
    }
}
