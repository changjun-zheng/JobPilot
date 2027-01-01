package com.jobpilot.controller;

import com.jobpilot.agent.AgentChatService;
import com.jobpilot.agent.AgentRunner;
import com.jobpilot.agent.ApprovalDraftService;
import com.jobpilot.agent.ApprovalExecutionService;
import com.jobpilot.agent.AgentToolRegistry;
import com.jobpilot.agent.definition.AgentCatalogConfiguration;
import com.jobpilot.agent.definition.AgentRegistry;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.memory.MemoryService;
import com.jobpilot.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentControllerP0ATest {

    private AgentChatService chatService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        chatService = mock(AgentChatService.class);
        AgentController controller = new AgentController(chatService,
                mock(ApprovalExecutionService.class), mock(ApprovalDraftService.class),
                mock(MemoryService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller,
                new AgentCatalogController(realRegistry())).build();
        UserContext.set("tenant-a");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void catalogReturnsThreeAgentsSortedWithoutSystemPrompt() throws Exception {
        mockMvc.perform(get("/api/v1/agents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value("interviewer"))
                .andExpect(jsonPath("$.data[1].id").value("job_copilot"))
                .andExpect(jsonPath("$.data[2].id").value("memory_curator"))
                .andExpect(jsonPath("$.data[1].tools.length()").value(10))
                .andExpect(jsonPath("$.data[0].systemPrompt").doesNotExist());
    }

    @Test
    void runPassesOptionalAgentIdAndReturnsAdditiveFields() throws Exception {
        when(chatService.chat(null, "memory_curator", "整理一下")).thenReturn(
                new AgentRunner.RunResult("trace-1", "conv-1", "memory_curator", "好的",
                        FinishReason.STOP, List.of(), List.of(), List.of(), List.of()));

        mockMvc.perform(post("/api/v1/agent/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"整理一下\",\"agentId\":\"memory_curator\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agentId").value("memory_curator"))
                .andExpect(jsonPath("$.data.guardrailEvents").isArray())
                .andExpect(jsonPath("$.data.citations").isArray());

        ArgumentCaptor<String> agentCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatService).chat(org.mockito.ArgumentMatchers.isNull(), agentCaptor.capture(), any());
        assertThat(agentCaptor.getValue()).isEqualTo("memory_curator");
    }

    private AgentRegistry realRegistry() {
        // 仅用于定义注册；构造真实 10 个工具需要的依赖太多，这里用 mock 工具名集合的极简方式：
        // 直接复用内置定义，但把 AgentToolRegistry 用 Mockito 兜底 find 返回 not empty 太绕，
        // 改为实例化需要的 mock 工具。见下方 mock 工具注册表。
        return new AgentRegistry(List.of(
                new AgentCatalogConfiguration().jobCopilotDefinition(),
                new AgentCatalogConfiguration().memoryCuratorDefinition(),
                new AgentCatalogConfiguration().interviewerDefinition()),
                mockToolRegistry());
    }

    private AgentToolRegistry mockToolRegistry() {
        AgentToolRegistry registry = mock(AgentToolRegistry.class);
        when(registry.find(any())).thenReturn(java.util.Optional.of(mock(com.jobpilot.agent.AgentTool.class)));
        return registry;
    }
}
