package com.jobpilot.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobpilot.agent.AgentChatService;
import com.jobpilot.agent.AgentRunner;
import com.jobpilot.agent.ApprovalDraftService;
import com.jobpilot.agent.ApprovalExecutionService;
import com.jobpilot.agent.definition.AgentDefinition;
import com.jobpilot.agent.guard.GuardScene;
import com.jobpilot.agent.guard.GuardrailEvent;
import com.jobpilot.agent.guard.InputGuardrail;
import com.jobpilot.agent.stream.AgentStreamExecutor;
import com.jobpilot.agent.stream.AgentStreamProperties;
import com.jobpilot.agent.stream.SseAgentRunSink;
import com.jobpilot.ai.Citation;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ApiResponse;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.common.RequestId;
import com.jobpilot.domain.AgentApprovalDraftEntity;
import com.jobpilot.memory.MemoryService;
import com.jobpilot.security.UserContext;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

/**
 * I-2 Agent 与审批接口。
 * <p>
 * <b>请求体一律不含 {@code userId}</b>：身份只从 JWT 解析、经 {@code UserContext} 传递。
 * 客户端即使在 body 里塞一个 {@code userId}，也不会被绑定——record 里根本没这个字段。
 */
@RestController
@RequestMapping("/api/v1/agent")
@Validated
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    /** 批量记忆候选工具名；决定审批是否需要候选清单与部分选择语义 */
    private static final String TOOL_MEMORY_CANDIDATE = "memory_candidate_create";

    private final AgentChatService agentChatService;
    private final ApprovalExecutionService approvalExecutionService;
    private final ApprovalDraftService approvalDraftService;
    private final MemoryService memoryService;
    private final AgentStreamExecutor agentStreamExecutor;
    private final AgentStreamProperties streamProperties;
    private final InputGuardrail inputGuardrail;
    private final com.jobpilot.usage.QuotaService quotaService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public AgentController(AgentChatService agentChatService,
                           ApprovalExecutionService approvalExecutionService,
                           ApprovalDraftService approvalDraftService,
                           MemoryService memoryService,
                           AgentStreamExecutor agentStreamExecutor,
                           AgentStreamProperties streamProperties,
                           InputGuardrail inputGuardrail,
                           com.jobpilot.usage.QuotaService quotaService) {
        this.agentChatService = agentChatService;
        this.approvalExecutionService = approvalExecutionService;
        this.approvalDraftService = approvalDraftService;
        this.memoryService = memoryService;
        this.agentStreamExecutor = agentStreamExecutor;
        this.streamProperties = streamProperties;
        this.inputGuardrail = inputGuardrail;
        this.quotaService = quotaService;
    }

    /** 兼容既有单测（7 参；不启用配额检查） */
    public AgentController(AgentChatService agentChatService,
                           ApprovalExecutionService approvalExecutionService,
                           ApprovalDraftService approvalDraftService,
                           MemoryService memoryService,
                           AgentStreamExecutor agentStreamExecutor,
                           AgentStreamProperties streamProperties,
                           InputGuardrail inputGuardrail) {
        this(agentChatService, approvalExecutionService, approvalDraftService, memoryService,
                agentStreamExecutor, streamProperties, inputGuardrail, null);
    }

    /** 旧 4 参构造器（兼容既有单测；流式端点需要完整依赖，由 Spring 注入 7 参构造器） */
    public AgentController(AgentChatService agentChatService,
                           ApprovalExecutionService approvalExecutionService,
                           ApprovalDraftService approvalDraftService,
                           MemoryService memoryService) {
        this(agentChatService, approvalExecutionService, approvalDraftService, memoryService,
                null, new AgentStreamProperties(0, 0, null), null);
    }

    public record RunRequest(
            @NotBlank String message,
            /** 可选；为空时服务端新建会话 */
            String conversationId,
            /** 可选；首轮缺省 job_copilot，已有会话只允许空或与绑定相同 */
            String agentId
    ) {
        /** 旧 2 参构造器（兼容旧调用/测试） */
        public RunRequest(String message, String conversationId) {
            this(message, conversationId, null);
        }
    }

    /** Agent 目录视图：不暴露 systemPrompt 原文 */
    public record AgentView(String id, String displayName, String description, List<String> tools) {
        static AgentView from(AgentDefinition definition) {
            return new AgentView(definition.id(), definition.displayName(), definition.description(),
                    definition.allowedTools().stream().sorted().toList());
        }
    }

    public record StepView(int iteration, String kind, String name, long durationMs, String status, String summary) {

        static StepView from(AgentRunner.Step step) {
            return new StepView(step.iteration(), step.kind(), step.name(),
                    step.durationMs(), step.status(), step.summary());
        }
    }

    public record RunResponse(
            String traceId,
            String conversationId,
            /** 本轮实际使用的 Agent id（会话绑定值） */
            String agentId,
            String answer,
            String finishReason,
            List<StepView> steps,
            /** 待审批草稿 ID；非空表示本轮因 HITL 结束，副作用尚未执行 */
            List<String> draftIds,
            /** 护栏事件（P0-d）；无事件为空列表 */
            List<GuardrailEvent> guardrailEvents,
            /** 本轮证据引用（全局顺序，P0-d） */
            List<Citation> citations
    ) {

        static RunResponse from(AgentRunner.RunResult result) {
            return new RunResponse(result.traceId(), result.conversationId(), result.agentId(),
                    result.answer(), result.finishReason().name(),
                    result.steps().stream().map(StepView::from).toList(), result.draftIds(),
                    result.guardrailEvents(), result.citations());
        }
    }

    /** 批量候选的展示视图：客户端要渲染「勾哪些」就必须能看到它们 */
    public record CandidateView(String candidateId, String type, String content,
                                BigDecimal confidence, String note) {

        static CandidateView from(MemoryService.Candidate candidate) {
            return new CandidateView(candidate.candidateId(), candidate.type().name(),
                    candidate.content(), candidate.confidence(), candidate.note());
        }
    }

    /**
     * 审批草稿视图。
     *
     * @param status           <b>实际终态</b>，不再硬编码——批量草稿可能是 PARTIALLY_APPROVED
     * @param writtenMemoryIds 批量工具实际写入的记忆 ID，按 {@code source_draft_id} 回查（持久化事实，
     *                         重复审批时返回的也是它，绝不复述本次请求里的选择）
     * @param candidates       批量草稿的候选清单；单条工具为空
     */
    public record ApprovalResponse(
            String draftId,
            String toolName,
            String status,
            String resultRef,
            List<String> writtenMemoryIds,
            List<CandidateView> candidates
    ) {

        static ApprovalResponse of(String draftId, AgentApprovalDraftEntity draft,
                                   List<String> writtenMemoryIds, List<CandidateView> candidates) {
            return new ApprovalResponse(draftId, draft.getToolName(), draft.getStatus(),
                    draft.getResultRef(), writtenMemoryIds, candidates);
        }
    }

    /** 审批列表摘要（审批中心用；不返回载荷与候选清单，详情接口按 draftId 再取） */
    public record ApprovalSummaryView(
            String draftId,
            String toolName,
            String status,
            String resultRef,
            LocalDateTime createdAt
    ) {
        static ApprovalSummaryView from(AgentApprovalDraftEntity draft) {
            return new ApprovalSummaryView(draft.getId(), draft.getToolName(), draft.getStatus(),
                    draft.getResultRef(), draft.getCreatedAt());
        }
    }

    /** 当前租户最近审批草稿列表（按创建时间倒序，limit 默认 50、最大 100） */
    @GetMapping("/approvals")
    public ApiResponse<List<ApprovalSummaryView>> approvals(
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(approvalDraftService.listRecent(limit).stream()
                .map(ApprovalSummaryView::from)
                .toList());
    }

    /** 审批请求体；整个 body 可省略，缺省即「整批通过」。仅批量草稿接受 selectedCandidateIds */
    public record ApproveRequest(List<String> selectedCandidateIds) {
    }

    /** 发起一次 Agent 对话；模型自行决定是否调用工具。会话持久化在 AgentChatService 内编排 */
    @PostMapping("/run")
    public ApiResponse<RunResponse> run(@RequestBody @Validated RunRequest request) {
        if (quotaService != null) {
            quotaService.assertWithinQuota();
        }
        return ApiResponse.ok(RunResponse.from(
                agentChatService.chat(request.conversationId(), request.agentId(), request.message())));
    }

    /**
     * 流式对话（P0-e）：请求线程同步完成认证与入口护栏（被拒直接返回普通 JSON 400/429），
     * 通过后创建 SSE 连接并提交到有界线程池执行；事件为 start / delta / step / done / error。
     */
    @PostMapping(value = "/run/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter runStream(@RequestBody @Validated RunRequest request, HttpServletResponse response) {
        String userId = UserContext.require();
        if (inputGuardrail == null || agentStreamExecutor == null) {
            throw new IllegalStateException("流式对话依赖未装配");
        }
        inputGuardrail.check(userId, request.message(), GuardScene.AGENT_CHAT);
        if (quotaService != null) {
            quotaService.assertWithinQuota();
        }
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        SseEmitter emitter = new SseEmitter(streamProperties.timeout().toMillis());
        SseAgentRunSink sink = new SseAgentRunSink(emitter, objectMapper);
        emitter.onTimeout(() -> {
            log.warn("SSE 流式对话超时，关闭连接 conversationId={}", request.conversationId());
            emitter.complete();
        });
        String requestId = MDC.get(RequestId.MDC_KEY);
        agentStreamExecutor.submit(userId, requestId, () -> {
            try {
                agentChatService.chatStream(request.conversationId(), request.agentId(),
                        request.message(), sink);
            } catch (ApiException e) {
                sink.onError(e.code().name(), e.getMessage());
            } catch (RuntimeException e) {
                log.error("流式对话任务异常 conversationId={}", request.conversationId(), e);
                sink.onError("INTERNAL_ERROR", "服务内部错误，请稍后重试");
            } finally {
                emitter.complete();
            }
        });
        return emitter;
    }

    /**
     * 审批通过并执行副作用。
     * <p>
     * 重复审批幂等：已终态的草稿不会再次执行副作用，返回的是<b>持久化</b>的结果。
     * 批量草稿可带 {@code selectedCandidateIds} 做部分审批（PRD-FP-3.2）；缺省即整批通过。
     */
    @PostMapping("/approvals/{draftId}/approve")
    public ApiResponse<ApprovalResponse> approve(@PathVariable String draftId,
                                                 @RequestBody(required = false) ApproveRequest request) {
        ApprovalExecutionService.ApprovalResult result = approvalExecutionService.approve(
                draftId, request == null ? null : request.selectedCandidateIds());
        return ApiResponse.ok(new ApprovalResponse(
                draftId, null, result.status(), result.resultRef(), result.writtenMemoryIds(), List.of()));
    }

    /** 拒绝：只改状态，不产生任何副作用 */
    @PostMapping("/approvals/{draftId}/reject")
    public ApiResponse<ApprovalResponse> reject(@PathVariable String draftId) {
        approvalExecutionService.reject(draftId);
        // 回读实际状态而不是硬编码 REJECTED：草稿若已是终态，reject 是幂等 no-op，
        // 硬编码会让响应谎报状态被改成了 REJECTED
        return ApiResponse.ok(responseOf(draftId));
    }

    /**
     * 查询草稿状态；跨租户访问与「不存在」不可区分（租户拦截器过滤，查不到即 404）。
     * <p>
     * 批量草稿会带上候选清单——否则客户端无从渲染「勾选哪些」，这个接口对部分审批就是不可用的。
     */
    @GetMapping("/approvals/{draftId}")
    public ApiResponse<ApprovalResponse> approval(@PathVariable String draftId) {
        return ApiResponse.ok(responseOf(draftId));
    }

    private ApprovalResponse responseOf(String draftId) {
        AgentApprovalDraftEntity draft = approvalDraftService.get(draftId);
        if (draft == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "审批草稿不存在：" + draftId);
        }
        List<String> writtenMemoryIds = TOOL_MEMORY_CANDIDATE.equals(draft.getToolName())
                ? memoryService.findIdsBySourceDraft(draftId)
                : List.of();
        return ApprovalResponse.of(draftId, draft, writtenMemoryIds, candidatesOf(draft));
    }

    /**
     * 草稿的候选清单。
     * <p>
     * 解析失败时返回空清单而不是让 GET 失败：草稿可能是旧版本结构，而查询接口的职责是
     * 「如实展示当前状态」。真正写入时仍会 fail-closed 地重新校验一次载荷。
     */
    private List<CandidateView> candidatesOf(AgentApprovalDraftEntity draft) {
        if (!TOOL_MEMORY_CANDIDATE.equals(draft.getToolName())) {
            return List.of();
        }
        try {
            return memoryService.parseBatch(draft.getPayloadJson()).candidates().stream()
                    .map(CandidateView::from).toList();
        } catch (ApiException e) {
            log.warn("草稿候选解析失败，返回空清单 draftId={}", draft.getId(), e);
            return List.of();
        }
    }
}
