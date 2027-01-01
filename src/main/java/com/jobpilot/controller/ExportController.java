package com.jobpilot.controller;

import com.jobpilot.application.ApplicationService;
import com.jobpilot.common.ApiResponse;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.domain.ApplicationEntity;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.domain.ConversationMessageEntity;
import com.jobpilot.domain.UserMemoryEntity;
import com.jobpilot.memory.MemoryService;
import com.jobpilot.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户数据自助导出（BRD 数据可携带 / I-5 合规收口）。
 * <p>
 * 只导出当前 JWT 租户自己的数据：所有查询走带 {@code user_id} 的 service / mapper，
 * 租户过滤由 MyBatis-Plus 拦截器注入，调用方不传也不可伪造 {@code userId}。
 * <p>
 * 覆盖：投递记录、长期记忆、会话与消息。用量汇总与文档列表不在本切片内（分别有独立只读接口）。
 */
@RestController
@RequestMapping("/api/v1/export")
public class ExportController {

    private final ApplicationService applicationService;
    private final MemoryService memoryService;
    private final ConversationService conversationService;

    public ExportController(ApplicationService applicationService,
                            MemoryService memoryService,
                            ConversationService conversationService) {
        this.applicationService = applicationService;
        this.memoryService = memoryService;
        this.conversationService = conversationService;
    }

    public record ApplicationExport(
            String id,
            String company,
            String position,
            String status,
            LocalDate appliedAt,
            String source,
            String jdDocumentId,
            String notes,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        static ApplicationExport from(ApplicationEntity e) {
            return new ApplicationExport(e.getId(), e.getCompany(), e.getPosition(), e.getStatus(),
                    e.getAppliedAt(), e.getSource(), e.getJdDocumentId(), e.getNotes(),
                    e.getCreatedAt(), e.getUpdatedAt());
        }
    }

    public record MemoryExport(
            String id,
            String type,
            String content,
            String source,
            BigDecimal confidence,
            String note,
            String status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        static MemoryExport from(UserMemoryEntity e) {
            return new MemoryExport(e.getId(), e.getType(), e.getContent(), e.getSource(),
                    e.getConfidence(), e.getNote(), e.getStatus(), e.getCreatedAt(), e.getUpdatedAt());
        }
    }

    public record MessageExport(
            String id,
            String role,
            String content,
            String traceId,
            LocalDateTime createdAt
    ) {
        static MessageExport from(ConversationMessageEntity e) {
            return new MessageExport(e.getId(), e.getRole(), e.getContent(), e.getTraceId(),
                    e.getCreatedAt());
        }
    }

    public record ConversationExport(
            String id,
            String title,
            String agentId,
            String summary,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<MessageExport> messages
    ) {
        static ConversationExport from(ConversationEntity c, List<ConversationMessageEntity> messages) {
            return new ConversationExport(c.getId(), c.getTitle(), c.getAgentId(), c.getSummary(),
                    c.getCreatedAt(), c.getUpdatedAt(),
                    messages.stream().map(MessageExport::from).toList());
        }
    }

    public record ExportPayload(
            LocalDateTime exportedAt,
            String userId,
            List<ApplicationExport> applications,
            List<MemoryExport> memories,
            List<ConversationExport> conversations
    ) {
    }

    /** 导出当前用户全部应用数据为 JSON（前端转成文件下载） */
    @GetMapping
    public ApiResponse<ExportPayload> export() {
        String userId = UserContext.require();
        List<ApplicationExport> applications = applicationService
                .query(new ApplicationService.Query(null, null, null, 1000))
                .stream().map(ApplicationExport::from).toList();
        List<MemoryExport> memories = memoryService.list(null, null, 1000)
                .stream().map(MemoryExport::from).toList();
        List<ConversationExport> conversations = conversationService.list(200).stream()
                .map(c -> ConversationExport.from(c, conversationService.messages(c.getId())))
                .toList();
        return ApiResponse.ok(new ExportPayload(LocalDateTime.now(), userId,
                applications, memories, conversations));
    }
}
