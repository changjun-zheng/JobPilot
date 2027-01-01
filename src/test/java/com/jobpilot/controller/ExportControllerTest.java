package com.jobpilot.controller;

import com.jobpilot.application.ApplicationService;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.domain.ApplicationEntity;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.domain.ConversationMessageEntity;
import com.jobpilot.domain.UserMemoryEntity;
import com.jobpilot.memory.MemoryService;
import com.jobpilot.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExportControllerTest {

    private ApplicationService applicationService;
    private MemoryService memoryService;
    private ConversationService conversationService;
    private ExportController controller;

    @BeforeEach
    void setUp() {
        applicationService = mock(ApplicationService.class);
        memoryService = mock(MemoryService.class);
        conversationService = mock(ConversationService.class);
        controller = new ExportController(applicationService, memoryService, conversationService);
        UserContext.set("tenant-a");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void exportsOnlyCurrentTenantDataWithoutInternalUserIdOnRows() {
        ApplicationEntity app = new ApplicationEntity();
        app.setId("app-1");
        app.setCompany("Acme");
        app.setPosition("Java 后端");
        app.setStatus("APPLIED");
        when(applicationService.query(any())).thenReturn(List.of(app));

        UserMemoryEntity memory = new UserMemoryEntity();
        memory.setId("mem-1");
        memory.setType("PREFERENCE");
        memory.setContent("偏好杭州");
        memory.setStatus("ACTIVE");
        when(memoryService.list(eq(null), eq(null), eq(1000))).thenReturn(List.of(memory));

        ConversationEntity conv = new ConversationEntity();
        conv.setId("conv-1");
        conv.setTitle("求职咨询");
        ConversationMessageEntity msg = new ConversationMessageEntity();
        msg.setId("msg-1");
        msg.setRole("USER");
        msg.setContent("你好");
        when(conversationService.list(200)).thenReturn(List.of(conv));
        when(conversationService.messages("conv-1")).thenReturn(List.of(msg));

        var response = controller.export();
        var payload = response.data();

        assertThat(response.success()).isTrue();
        assertThat(payload.userId()).isEqualTo("tenant-a");
        assertThat(payload.applications()).hasSize(1);
        assertThat(payload.applications().get(0).company()).isEqualTo("Acme");
        assertThat(payload.memories()).hasSize(1);
        assertThat(payload.memories().get(0).content()).isEqualTo("偏好杭州");
        assertThat(payload.conversations()).hasSize(1);
        assertThat(payload.conversations().get(0).messages()).hasSize(1);
        assertThat(payload.conversations().get(0).messages().get(0).content()).isEqualTo("你好");
    }
}
