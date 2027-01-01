package com.jobpilot.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.agent.guard.CitationRegistry;
import com.jobpilot.agent.guard.GuardScene;
import com.jobpilot.agent.guard.GuardrailProperties;
import com.jobpilot.agent.guard.InputGuardrail;
import com.jobpilot.agent.guard.OutputGuardrail;
import com.jobpilot.agent.guard.UserRateLimiter;
import com.jobpilot.agent.tool.ToolSelectionProperties;
import com.jobpilot.agent.tool.ToolSelector;
import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.ai.Citation;
import com.jobpilot.ai.EmbeddingPort;
import com.jobpilot.ai.RerankPort;
import com.jobpilot.ai.RetrievalQuery;
import com.jobpilot.ai.RetrievalResult;
import com.jobpilot.ai.SearchMode;
import com.jobpilot.ai.ToolDefinition;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.ai.ToolResultStatus;
import com.jobpilot.ai.VectorStorePort;
import com.jobpilot.ai.adapter.LocalChatAdapter;
import com.jobpilot.ai.adapter.ModelRoutingProperties;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.config.RagProperties;
import com.jobpilot.config.RerankProperties;
import com.jobpilot.domain.KbChunkEntity;
import com.jobpilot.domain.KbDocumentEntity;
import com.jobpilot.eval.OfflineEvalSupport.CaseResult;
import com.jobpilot.eval.OfflineEvalSupport.CategoryScore;
import com.jobpilot.knowledge.KnowledgeRetrievalService;
import com.jobpilot.mapper.KbChunkMapper;
import com.jobpilot.mapper.KbDocumentMapper;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1 11.4：确定性离线评测基线（工具选择 / 模型路由 / 护栏 / 检索降级）。
 * <p>只跑测试源与版本化 JSONL 数据集，不连真实模型、MySQL、Redis 或 Chroma；
 * 四类基线准确率均需达到 {@link #BASELINE_ACCURACY}，并把指标写到
 * {@code target/eval/agent-offline-report.json}。
 */
class AgentOfflineEvalTest {

    private static final double BASELINE_ACCURACY = 1.0;
    private static final Path REPORT_PATH = Path.of("target", "eval", "agent-offline-report.json");

    @Test
    void offlineEvaluationMeetsBaselineThresholds() {
        List<String> failedNames = new ArrayList<>();
        List<CategoryScore> scores = List.of(
                evaluateToolSelection(failedNames),
                evaluateRouting(failedNames),
                evaluateGuardrails(failedNames),
                evaluateRetrievalFallback(failedNames));

        double overall = OfflineEvalSupport.overallAccuracy(scores);
        OfflineEvalSupport.writeReport(REPORT_PATH, scores, overall, failedNames);
        System.out.println("OFFLINE_EVAL overallAccuracy=" + overall + " categories=" + scores);
        assertThat(REPORT_PATH).exists();

        List<String> below = OfflineEvalSupport.belowBaseline(scores, BASELINE_ACCURACY);
        assertThat(below)
                .as("低于离线评测基线 %s：失败用例 %s", BASELINE_ACCURACY, failedNames)
                .isEmpty();
    }

    @Test
    void supportFlagsCategoriesBelowBaseline() {
        List<CategoryScore> scores = List.of(
                new CategoryScore("perfect", 4, 4, 1.0),
                new CategoryScore("half", 2, 1, 0.5));

        assertThat(OfflineEvalSupport.belowBaseline(scores, BASELINE_ACCURACY))
                .containsExactly("half=0.5");
        assertThat(OfflineEvalSupport.score("empty", List.of()).accuracy()).isZero();
    }

    // ---------------------------------------------------------------- 工具选择

    private CategoryScore evaluateToolSelection(List<String> failedNames) {
        String category = "tool-selection";
        List<JsonNode> cases = OfflineEvalSupport.readJsonl("eval/tool-selection-cases.jsonl");
        ToolSelector selector = new ToolSelector(new AgentToolRegistry(catalog()), new ToolSelectionProperties());
        List<ToolDefinition> candidates = new AgentToolRegistry(catalog()).definitions();
        List<CaseResult> results = new ArrayList<>();
        for (JsonNode node : cases) {
            String name = node.path("name").asText();
            String query = node.path("query").asText();
            String expected = node.path("expected").asText();
            try {
                List<String> selected = selector.select(candidates, query).stream()
                        .map(ToolDefinition::name)
                        .toList();
                boolean passed = selected.contains(expected) && selected.contains("knowledge_search");
                results.add(new CaseResult(category, name, passed,
                        "expected=" + expected + ";selected=" + selected));
                if (!passed) {
                    failedNames.add(category + ":" + name);
                }
            } catch (RuntimeException e) {
                results.add(new CaseResult(category, name, false, "exception=" + e.getClass().getSimpleName()));
                failedNames.add(category + ":" + name);
            }
        }
        return OfflineEvalSupport.score(category, results);
    }

    /** 内置 10 工具目录快照（测试夹具，不启动 Spring 容器）。 */
    private static List<AgentTool> catalog() {
        return List.of(
                evalTool("application_create", "记录一条新的求职投递",
                        List.of("记录投递", "新增投递", "添加投递", "创建投递", "录入"), false),
                evalTool("application_query", "查询投递记录与跟进进度",
                        List.of("投了哪些", "投递记录", "哪些投递", "查询投递", "跟进"), false),
                evalTool("application_stats", "统计投递数量与状态分布",
                        List.of("投了多少", "多少家", "多少个", "总共", "一共", "统计"), false),
                evalTool("application_update", "更新投递状态与面试进展",
                        List.of("面试了", "状态改成", "更新状态", "推进状态", "修改投递"), false),
                evalTool("delegate_to_agent", "把独立子任务委托给专家子 Agent",
                        List.of("委托", "子智能体", "子 Agent", "交给", "转交", "记忆整理", "模拟面试", "面试题", "delegate"), false),
                evalTool("job_description_analyze", "分析岗位 JD 与匹配度",
                        List.of("jd", "岗位要求", "职位描述", "分析岗位", "匹配度"), false),
                evalTool("knowledge_search", "检索个人知识库与项目经历材料",
                        List.of("知识库", "简历", "项目经历", "经历", "材料", "检索"), true),
                evalTool("mcp_call", "访问已配置的外部 MCP 服务中的只读工具",
                        List.of("mcp", "外部工具", "外部服务", "只读工具", "工具列表", "插件"), false),
                evalTool("memory_candidate_create", "记录长期偏好与复盘候选记忆",
                        List.of("记住", "偏好", "弱点", "复盘", "长期记忆", "候选记忆"), false),
                evalTool("save_jd_analysis_to_kb", "把 JD 分析保存到知识库",
                        List.of("保存分析", "保存jd", "存进知识库", "保存到知识库"), false));
    }

    private static AgentTool evalTool(String name, String description, List<String> keywords,
                                      boolean alwaysInclude) {
        return new AgentTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public String inputSchema() {
                return "{}";
            }

            @Override
            public List<String> keywords() {
                return keywords;
            }

            @Override
            public boolean alwaysInclude() {
                return alwaysInclude;
            }

            @Override
            public ApprovalMode approvalMode() {
                return ApprovalMode.AUTO;
            }

            @Override
            public ToolExecutionResult execute(com.jobpilot.ai.ToolExecutionContext context, String argumentsJson) {
                return null;
            }
        };
    }

    // ---------------------------------------------------------------- 模型路由

    private CategoryScore evaluateRouting(List<String> failedNames) {
        String category = "routing";
        List<JsonNode> cases = OfflineEvalSupport.readJsonl("eval/routing-cases.jsonl");
        ModelRoutingProperties routing = new ModelRoutingProperties();
        routing.setEnabled(true);
        routing.setFastModel("fast-m");
        routing.setStrongModel("strong-m");
        routing.setStrongThresholdChars(20);
        List<CaseResult> results = new ArrayList<>();
        for (JsonNode node : cases) {
            String name = node.path("name").asText();
            String lastMessage = node.path("lastMessage").asText();
            boolean hasToolResult = node.path("hasToolResult").asBoolean(false);
            String expectedModel = node.path("expectedModel").asText();
            try {
                ChatModel chatModel = mock(ChatModel.class);
                when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().model("default-m").build());
                when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                        new Generation(AssistantMessage.builder().content("eval-answer").build()))));
                LocalChatAdapter adapter = new LocalChatAdapter(chatModel, routing);

                List<AgentMessage> messages = new ArrayList<>();
                messages.add(new AgentMessage.User(lastMessage));
                if (hasToolResult) {
                    messages.add(new AgentMessage.ToolResult("c1", "application_stats",
                            ToolResultStatus.SUCCESS, lastMessage));
                }
                ChatRequest request = new ChatRequest(messages, List.of(), null, null, null, null);
                ChatCompletion completion = adapter.chat(request);

                ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
                verify(chatModel).call(captor.capture());
                String actualModel = captor.getValue().getOptions().getModel();
                boolean passed = expectedModel.equals(actualModel) && expectedModel.equals(completion.model());
                results.add(new CaseResult(category, name, passed,
                        "expected=" + expectedModel + ";actual=" + actualModel));
                if (!passed) {
                    failedNames.add(category + ":" + name);
                }
            } catch (RuntimeException e) {
                results.add(new CaseResult(category, name, false, "exception=" + e.getClass().getSimpleName()));
                failedNames.add(category + ":" + name);
            }
        }
        return OfflineEvalSupport.score(category, results);
    }

    // ---------------------------------------------------------------- 护栏

    private CategoryScore evaluateGuardrails(List<String> failedNames) {
        String category = "guardrail";
        List<JsonNode> cases = OfflineEvalSupport.readJsonl("eval/guardrail-cases.jsonl");
        GuardrailProperties props = new GuardrailProperties(8000, 20, true, true, true);
        UserRateLimiter rateLimiter = mock(UserRateLimiter.class);
        when(rateLimiter.tryAcquire(anyString(), any(GuardScene.class))).thenReturn(true);
        InputGuardrail inputGuardrail = new InputGuardrail(props, rateLimiter);
        OutputGuardrail outputGuardrail = new OutputGuardrail(props);
        List<CaseResult> results = new ArrayList<>();
        for (JsonNode node : cases) {
            String kind = node.path("kind").asText();
            String name = node.path("name").asText();
            String text = node.path("text").asText();
            String caseId = category + ":" + name;
            try {
                if ("input".equals(kind)) {
                    boolean expectBlocked = node.path("expectBlocked").asBoolean(false);
                    boolean blocked = false;
                    ErrorCode code = null;
                    try {
                        inputGuardrail.check("eval-user", text, GuardScene.AGENT_CHAT);
                    } catch (ApiException e) {
                        blocked = true;
                        code = e.code();
                    }
                    boolean passed = expectBlocked ? blocked && code == ErrorCode.INPUT_BLOCKED : !blocked;
                    results.add(new CaseResult(category, name, passed,
                            "expectBlocked=" + expectBlocked + ";blocked=" + blocked + ";code=" + code));
                    if (!passed) {
                        failedNames.add(caseId);
                    }
                } else if ("output".equals(kind)) {
                    int registrySize = node.path("registrySize").asInt(0);
                    String expectedText = node.path("expectedText").asText();
                    CitationRegistry registry = new CitationRegistry();
                    if (registrySize > 0) {
                        List<Citation> citations = IntStream.rangeClosed(1, registrySize)
                                .mapToObj(i -> new Citation("doc1", "doc.md", "节", "doc1#0#" + i, 0, 1))
                                .toList();
                        registry.attach(ToolExecutionResult.success("c1", "knowledge_search",
                                "[1] 证据", null, citations));
                    }
                    OutputGuardrail.Result result = outputGuardrail.sanitize(text, registry);
                    boolean passed = expectedText.equals(result.text());
                    results.add(new CaseResult(category, name, passed,
                            "expected=" + expectedText + ";actual=" + result.text()));
                    if (!passed) {
                        failedNames.add(caseId);
                    }
                } else {
                    results.add(new CaseResult(category, name, false, "unknown kind=" + kind));
                    failedNames.add(caseId);
                }
            } catch (RuntimeException e) {
                results.add(new CaseResult(category, name, false, "exception=" + e.getClass().getSimpleName()));
                failedNames.add(caseId);
            }
        }
        return OfflineEvalSupport.score(category, results);
    }

    // ---------------------------------------------------------------- 检索降级

    private CategoryScore evaluateRetrievalFallback(List<String> failedNames) {
        String category = "retrieval";
        List<JsonNode> cases = OfflineEvalSupport.readJsonl("eval/retrieval-cases.jsonl");
        List<CaseResult> results = new ArrayList<>();
        for (JsonNode node : cases) {
            String name = node.path("name").asText();
            String query = node.path("query").asText();
            String expectedTop = node.path("expectedTop").asText();
            try {
                KbChunkMapper chunkMapper = mock(KbChunkMapper.class);
                KbDocumentMapper documentMapper = mock(KbDocumentMapper.class);
                EmbeddingPort embeddingPort = mock(EmbeddingPort.class);
                VectorStorePort vectorStore = mock(VectorStorePort.class);
                UsageRecorder usageRecorder = mock(UsageRecorder.class);
                RerankPort rerankPort = mock(RerankPort.class);
                RerankProperties rerankProps = mock(RerankProperties.class);
                when(rerankProps.enabled()).thenReturn(false);
                when(embeddingPort.embed(any())).thenThrow(new IllegalStateException("embedding offline"));
                when(documentMapper.selectList(any())).thenReturn(List.of(readyDoc()));
                List<KbChunkEntity> chunks = new ArrayList<>();
                for (JsonNode candidate : node.path("candidates")) {
                    chunks.add(chunk(candidate.path("id").asText(), candidate.path("text").asText()));
                }
                when(chunkMapper.selectList(any())).thenReturn(chunks);
                when(chunkMapper.selectPlatformChunksByKeywords(any(), any(), any(), anyInt()))
                        .thenReturn(List.of());
                RagProperties ragProps = new RagProperties(
                        "http://localhost:11434", "bge-m3", "qwen2.5:3b",
                        "http://localhost:8000", "jobpilot_chunks", null, 500, 100, 5, 0.45, 2);
                KnowledgeRetrievalService service = new KnowledgeRetrievalService(
                        chunkMapper, documentMapper, embeddingPort, vectorStore, ragProps, usageRecorder,
                        rerankPort, rerankProps);

                RetrievalResult result = service.search(
                        new RetrievalQuery("eval-user", query, 5, null), UsageScenario.SEARCH);
                String topId = result.items().isEmpty() ? "" : result.items().get(0).chunkId();
                boolean passed = result.searchMode() == SearchMode.KEYWORD_FALLBACK
                        && result.degraded()
                        && expectedTop.equals(topId);
                results.add(new CaseResult(category, name, passed,
                        "expectedTop=" + expectedTop + ";actualTop=" + topId
                                + ";mode=" + result.searchMode() + ";degraded=" + result.degraded()));
                if (!passed) {
                    failedNames.add(category + ":" + name);
                }
            } catch (RuntimeException e) {
                results.add(new CaseResult(category, name, false, "exception=" + e.getClass().getSimpleName()));
                failedNames.add(category + ":" + name);
            }
        }
        return OfflineEvalSupport.score(category, results);
    }

    private static KbDocumentEntity readyDoc() {
        KbDocumentEntity doc = new KbDocumentEntity();
        doc.setId("doc1");
        doc.setUserId("eval-user");
        doc.setStatus("READY");
        return doc;
    }

    private static KbChunkEntity chunk(String vectorId, String text) {
        KbChunkEntity chunk = new KbChunkEntity();
        chunk.setVectorId(vectorId);
        chunk.setDocumentId("doc1");
        chunk.setUserId("eval-user");
        chunk.setDocName("简历.md");
        chunk.setDocType("MARKDOWN");
        chunk.setSectionPath("技能");
        chunk.setSeq(0);
        chunk.setText(text);
        chunk.setCharStart(0);
        chunk.setCharEnd(10);
        chunk.setIndexVersion(1);
        return chunk;
    }
}
