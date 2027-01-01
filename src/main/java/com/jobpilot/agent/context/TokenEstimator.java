package com.jobpilot.agent.context;

import com.jobpilot.ai.AgentMessage;
import com.jobpilot.ai.ToolCall;

import java.util.List;

/**
 * 轻量 token 估算（P0-b）：不引 tokenizer 依赖，按字符类别粗估，宁高估不低估。
 * <ul>
 *   <li>CJK 汉字码点 1 token / 字；</li>
 *   <li>其余字符 4 字符 / token，向上取整；</li>
 *   <li>每条消息额外 +4 固定开销；Assistant 的 toolCalls 另计 name + arguments。</li>
 * </ul>
 */
public final class TokenEstimator {

    private static final int MESSAGE_OVERHEAD = 4;

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (isCjk(cp)) {
                cjk++;
            } else {
                other++;
            }
        }
        return cjk + (other + 3) / 4;
    }

    public static int estimate(AgentMessage message) {
        if (message == null) {
            return 0;
        }
        int tokens = MESSAGE_OVERHEAD + estimate(message.text());
        if (message instanceof AgentMessage.Assistant assistant) {
            for (ToolCall call : assistant.toolCalls()) {
                tokens += estimate(call.name()) + estimate(call.arguments());
            }
        }
        return tokens;
    }

    public static int estimateAll(List<AgentMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (AgentMessage message : messages) {
            total += estimate(message);
        }
        return total;
    }

    private static boolean isCjk(int codePoint) {
        return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN;
    }
}
