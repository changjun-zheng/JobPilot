package com.jobpilot.agent.context;

import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.FinishReason;
import com.jobpilot.ai.TokenUsage;
import com.jobpilot.common.ApiException;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.security.UserContext;
import com.jobpilot.support.MySqlIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("local")
@ContextConfiguration(classes = com.jobpilot.agent.AgentChatServiceIntegrationTest.TestPorts.class)
@Transactional
class ConversationSummarizerIntegrationTest extends MySqlIntegrationTestBase {

    @Autowired
    private ConversationService conversationService;
    @Autowired
    private ConversationSummarizer summarizer;
    @Autowired
    private ChatPort chatPort;

    private String tenantA;

    @BeforeEach
    void setUp() {
        tenantA = "tenant-a-" + UUID.randomUUID();
        UserContext.set(tenantA);
        reset(chatPort);
        when(chatPort.chat(any())).thenReturn(new ChatCompletion(
                "这是摘要", List.of(), FinishReason.STOP, new TokenUsage(10, 5), "test", "test-model"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void writesSummaryAndCountThenReReadsFromDatabase() {
        ConversationEntity conversation = conversationService.create(tenantA, "第一问");
        for (int i = 0; i < 15; i++) {
            conversationService.appendUserMessage(tenantA, conversation.getId(), "问题" + i);
            conversationService.appendAssistantMessage(tenantA, conversation.getId(), "回答" + i, null, null);
        }

        summarizer.maybeSummarize(tenantA, conversation.getId(), "trace-1");

        ConversationEntity reloaded = conversationService.get(conversation.getId());
        assertThat(reloaded.getSummary()).isEqualTo("这是摘要");
        // 30 条消息，保留最近 8 条 → 摘要覆盖前 22 条
        assertThat(reloaded.getSummarizedCount()).isEqualTo(22);
        verify(chatPort).chat(any());
    }

    @Test
    void conditionalUpdateDoesNotOverwriteWhenExpectedCountMismatches() {
        ConversationEntity conversation = conversationService.create(tenantA, "第一问");
        conversationService.appendUserMessage(tenantA, conversation.getId(), "第二问");
        conversationService.appendAssistantMessage(tenantA, conversation.getId(), "回答", null, null);

        boolean first = conversationService.updateSummary(conversation.getId(), "摘要1", 2, 0);
        boolean stale = conversationService.updateSummary(conversation.getId(), "过期摘要", 1, 0);

        assertThat(first).isTrue();
        assertThat(stale).isFalse();
        ConversationEntity reloaded = conversationService.get(conversation.getId());
        assertThat(reloaded.getSummary()).isEqualTo("摘要1");
        assertThat(reloaded.getSummarizedCount()).isEqualTo(2);
    }

    @Test
    void crossTenantCannotUpdateSummaryOrReadConversation() {
        ConversationEntity conversation = conversationService.create(tenantA, "第一问");
        conversationService.updateSummary(conversation.getId(), "摘要1", 1, 0);

        String tenantB = "tenant-b-" + UUID.randomUUID();
        UserContext.set(tenantB);
        boolean updated = conversationService.updateSummary(conversation.getId(), "越权", 1, 1);

        assertThat(updated).isFalse();
        assertThatThrownBy(() -> conversationService.get(conversation.getId()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("会话不存在");

        UserContext.set(tenantA);
        ConversationEntity reloaded = conversationService.get(conversation.getId());
        assertThat(reloaded.getSummary()).isEqualTo("摘要1");
        assertThat(reloaded.getSummarizedCount()).isEqualTo(1);
    }
}
