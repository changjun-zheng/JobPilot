package com.jobpilot.agent.guard;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 输出护栏：引用越界替换 + 密钥脱敏。
 *
 * <p>只对真实模型终态答案调用；罐头错误、预算耗尽、待审批提示等不经过这里。
 * 事件 detail 不含命中的原文与密钥。
 */
@Component
public class OutputGuardrail {

    public record Result(String text, List<GuardrailEvent> events) {
        public Result {
            events = events == null ? List.of() : List.copyOf(events);
        }
    }

    private static final Pattern CITATION = Pattern.compile("\\[(\\d+)\\]");
    private static final List<Pattern> SECRET_PATTERNS = List.of(
            Pattern.compile("sk-[A-Za-z0-9_-]{16,}"),
            Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._-]{16,}"),
            Pattern.compile("(?i)(api[_-]?key|secret|password)\\s*[:=]\\s*\\S{8,}")
    );

    private final GuardrailProperties props;

    public OutputGuardrail(GuardrailProperties props) {
        this.props = props;
    }

    public Result sanitize(String answer, CitationRegistry registry) {
        if (answer == null) {
            return new Result(null, List.of());
        }
        List<GuardrailEvent> events = new ArrayList<>();
        String text = answer;
        if (props.verifyCitations()) {
            int size = registry == null ? 0 : registry.size();
            Matcher matcher = CITATION.matcher(text);
            StringBuilder sb = new StringBuilder();
            while (matcher.find()) {
                int n;
                try {
                    n = Integer.parseInt(matcher.group(1));
                } catch (NumberFormatException e) {
                    n = -1;
                }
                if (n < 1 || n > size) {
                    events.add(new GuardrailEvent("citation-invalid",
                            "引用 [" + matcher.group(1) + "] 超出本轮证据编号范围 1.." + size));
                    matcher.appendReplacement(sb, Matcher.quoteReplacement("[?]"));
                } else {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group()));
                }
            }
            matcher.appendTail(sb);
            text = sb.toString();
        }
        if (props.redactSecrets()) {
            for (int i = 0; i < SECRET_PATTERNS.size(); i++) {
                Pattern pattern = SECRET_PATTERNS.get(i);
                Matcher matcher = pattern.matcher(text);
                if (matcher.find()) {
                    text = matcher.replaceAll(Matcher.quoteReplacement("[已脱敏]"));
                    events.add(new GuardrailEvent("secret-redacted", "命中规则 #" + (i + 1)));
                }
            }
        }
        return new Result(text, List.copyOf(events));
    }
}
