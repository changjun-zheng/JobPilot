package com.jobpilot.agent.definition;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ChatCompletion;
import com.jobpilot.ai.ChatPort;
import com.jobpilot.ai.ChatRequest;
import com.jobpilot.common.RequestId;
import com.jobpilot.security.UserContext;
import com.jobpilot.usage.UsageRecorder;
import com.jobpilot.usage.UsageScenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 首轮 LLM 意图兜底分类器（P1 11.7）：仅当确定性规则未命中专家 Agent 时，用一次轻量模型调用
 * 在注册表 Agent 中做精确 id 选择。
 * <p>
 * <b>保守边界</b>：默认关闭；规则命中专家时绝不调用；模型输出只接受精确匹配注册表 id 的单个
 * 词（容忍首行引号/反引号/句号），其余一律回落默认；任何异常/超时/脏输出都返回 empty，
 * 绝不外抛，也不记录用户原文。调用经既有 {@link ChatPort}，记录 LLM 用量。
 * </p>
 */
@Component
public class IntentLlmFallback {

    private static final Logger log = LoggerFactory.getLogger(IntentLlmFallback.class);

    private final ChatPort chatPort;
    private final AgentRegistry registry;
    private final IntentRoutingProperties props;
    private final UsageRecorder usageRecorder;

    public IntentLlmFallback(ChatPort chatPort, AgentRegistry registry,
                             IntentRoutingProperties props, UsageRecorder usageRecorder) {
        this.chatPort = chatPort;
        this.registry = registry;
        this.props = props == null ? new IntentRoutingProperties() : props;
        this.usageRecorder = usageRecorder;
    }

    /**
     * 尝试用模型分类首轮意图。
     *
     * @return 命中注册表中的非默认 Agent id；未启用/规则不可用/输出无效/异常时为空
     */
    public Optional<String> classify(String message) {
        IntentRoutingProperties.LlmFallback cfg = props.getLlmFallback();
        if (!props.isEnabled() || cfg == null || !cfg.isEnabled()
                || message == null || message.isBlank()) {
            return Optional.empty();
        }
        List<AgentDefinition> definitions = registry.list();
        boolean hasSpecialist = definitions.stream()
                .anyMatch(def -> !AgentRegistry.DEFAULT_AGENT_ID.equals(def.id()));
        if (!hasSpecialist) {
            return Optional.empty();
        }
        String systemText = buildSystemText(definitions);
        String userText = truncateCodePoints(message.strip(), cfg.getMaxMessageChars());
        ChatRequest request = new ChatRequest(
                List.of(new AgentMessage.System(systemText), new AgentMessage.User(userText)),
                List.of(), null, 0.0, 16, cfg.getTimeout());
        String userId = UserContext.get();
        ChatCompletion completion;
        try {
            completion = chatPort.chat(request);
        } catch (RuntimeException e) {
            log.warn("LLM 意图兜底调用失败，回落默认 traceId={} error={}",
                    MDC.get(RequestId.MDC_KEY), e.getClass().getSimpleName());
            recordUsage(userId, null, null, false);
            return Optional.empty();
        }
        if (completion == null) {
            recordUsage(userId, null, null, false);
            return Optional.empty();
        }
        recordUsage(userId, completion.model(), completion.usage(), true);
        if (completion.hasToolCalls()) {
            return Optional.empty();
        }
        String candidate = normalize(completion.content());
        if (candidate == null || AgentRegistry.DEFAULT_AGENT_ID.equals(candidate)) {
            return Optional.empty();
        }
        if (registry.find(candidate).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }

    private String buildSystemText(List<AgentDefinition> definitions) {
        StringBuilder text = new StringBuilder();
        text.append("你是意图路由器。根据用户消息从下列 Agent 中只输出一个最匹配的 id")
                .append("（只输出 id，不要解释、不要标点）：\n");
        for (AgentDefinition def : definitions) {
            String description = def.description() == null ? "" : def.description()
                    .replace('\n', ' ').strip();
            text.append("- ").append(def.id()).append("：").append(def.displayName());
            if (!description.isEmpty()) {
                text.append("（").append(description).append("）");
            }
            text.append('\n');
        }
        text.append("若不确定，输出 ").append(AgentRegistry.DEFAULT_AGENT_ID).append("。");
        return text.toString();
    }

    private String normalize(String content) {
        if (content == null) {
            return null;
        }
        String firstLine = content.lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse(null);
        if (firstLine == null) {
            return null;
        }
        String value = firstLine;
        boolean changed = true;
        while (changed) {
            changed = false;
            while (value.endsWith(".") || value.endsWith("。")) {
                value = value.substring(0, value.length() - 1).strip();
                changed = true;
            }
            while (value.length() >= 2) {
                boolean backticked = value.startsWith("`") && value.endsWith("`");
                boolean doubleQuoted = value.startsWith("\"") && value.endsWith("\"");
                boolean singleQuoted = value.startsWith("'") && value.endsWith("'");
                if (!backticked && !doubleQuoted && !singleQuoted) {
                    break;
                }
                value = value.substring(1, value.length() - 1).strip();
                changed = true;
            }
        }
        return value;
    }

    private String truncateCodePoints(String text, int maxCodePoints) {
        int codePoints = text.codePointCount(0, text.length());
        if (codePoints <= maxCodePoints) {
            return text;
        }
        int endIndex = text.offsetByCodePoints(0, maxCodePoints);
        return text.substring(0, endIndex);
    }

    private void recordUsage(String userId, String model,
                             com.jobpilot.ai.TokenUsage usage, boolean ok) {
        if (userId == null || userId.isBlank() || usageRecorder == null) {
            return;
        }
        try {
            usageRecorder.recordLlmCall(userId, UsageScenario.AGENT, model, usage, ok, null);
        } catch (RuntimeException e) {
            log.warn("LLM 意图兜底用量记录失败（不影响路由）: {}", e.getClass().getSimpleName());
        }
    }
}
