package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.conversation.ConversationService;
import com.jobpilot.domain.ConversationEntity;
import com.jobpilot.domain.ConversationMessageEntity;
import com.jobpilot.domain.MessageRole;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话摘要器（P0-b）：未摘要消息超过阈值时同步压缩较早前缀，写入 {@code conversation.summary}。
 * <p>对本轮对话是 best-effort：任何失败只告警、不抛出；用 {@code summarized_count} 做乐观锁，
 * 并发已更新时放弃本次结果，绝不覆盖更新的摘要。</p>
 */
@Component
public class ConversationSummarizer {

    private static final Logger log = LoggerFactory.getLogger(ConversationSummarizer.class);
    private static final int SUMMARY_MAX_CODE_POINTS = 300;

    static final String SUMMARY_SYSTEM_PROMPT = """
            你是 JobPilot 的对话摘要器。请把给定的较早对话压缩成不超过 300 字的中文摘要。
            要求：忠实记录用户目标、关键事实、未完成事项与工具结论；不得编造未出现的信息；
            若已有旧摘要，请把它合并进新摘要而不是丢弃。只输出摘要正文，不要输出标题或编号。
            """;

    private final ConversationService conversationService;
    private final ChatPort chatPort;
    private final UsageRecorder usageRecorder;
    private final ContextProperties props;

    public ConversationSummarizer(ConversationService conversationService,
                                  ChatPort chatPort,
                                  UsageRecorder usageRecorder,
                                  ContextProperties props) {
        this.conversationService = conversationService;
        this.chatPort = chatPort;
        this.usageRecorder = usageRecorder;
        this.props = props;
    }

    public void maybeSummarize(String userId, String conversationId, String traceId) {
        if (!props.summarizeEnabled() || conversationId == null || conversationId.isBlank()) {
            return;
        }
        try {
            ConversationEntity conversation = conversationService.get(conversationId);
            int summarized = conversation.getSummarizedCount() == null ? 0 : conversation.getSummarizedCount();
            int total = conversationService.countMessages(conversationId);
            int unsummarized = total - summarized;
            if (unsummarized <= props.summarizeTriggerMessages()) {
                return;
            }
            int target = total - props.summarizeKeepRecent();
            if (target <= summarized) {
                return;
            }
            List<ConversationMessageEntity> toSummarize = conversationService.loadWindowAfter(
                    conversationId, summarized, target - summarized);
            if (toSummarize == null || toSummarize.isEmpty()) {
                return;
            }
            String oldSummary = conversation.getSummary();
            String transcript = buildTranscript(toSummarize);
            String userContent = (oldSummary == null || oldSummary.isBlank()
                    ? "" : "已有摘要：\n" + oldSummary.strip() + "\n\n")
                    + "待摘要消息：\n" + transcript;

            ChatCompletion completion;
            try {
                completion = chatPort.chat(new ChatRequest(
                        List.of(new AgentMessage.System(SUMMARY_SYSTEM_PROMPT),
                                new AgentMessage.User(userContent)),
                        List.of(), null, null, null, null));
            } catch (Exception e) {
                log.warn("会话摘要模型调用失败，跳过本次摘要 conversationId={}", conversationId, e);
                return;
            }
            if (completion == null || completion.content() == null || completion.content().isBlank()) {
                log.warn("会话摘要返回空内容，跳过本次摘要 conversationId={}", conversationId);
                return;
            }
            String summary = truncate(completion.content().strip(), SUMMARY_MAX_CODE_POINTS);
            boolean updated = conversationService.updateSummary(conversationId, summary, target, summarized);
            usageRecorder.recordLlmCall(userId, UsageScenario.AGENT, completion.model(),
                    completion.usage(), true, traceId);
            if (!updated) {
                log.info("会话摘要乐观更新未命中（并发已更新），放弃本次结果 conversationId={} expected={}",
                        conversationId, summarized);
            }
        } catch (Exception e) {
            log.warn("会话摘要失败（不影响本轮对话）conversationId={}", conversationId, e);
        }
    }

    private String buildTranscript(List<ConversationMessageEntity> messages) {
        List<String> lines = new ArrayList<>(messages.size());
        for (ConversationMessageEntity message : messages) {
            String role;
            try {
                role = MessageRole.parse(message.getRole()) == MessageRole.USER ? "用户" : "助手";
            } catch (Exception e) {
                role = message.getRole();
            }
            lines.add(role + "：" + (message.getContent() == null ? "" : message.getContent()));
        }
        return String.join("\n", lines);
    }

    private String truncate(String text, int maxCodePoints) {
        if (text.codePointCount(0, text.length()) <= maxCodePoints) {
            return text;
        }
        // 截断结果含省略号在内总长不超过上限（≤300 字）
        int keep = Math.max(1, maxCodePoints - 1);
        int end = text.offsetByCodePoints(0, keep);
        return text.substring(0, end) + "…";
    }
}
