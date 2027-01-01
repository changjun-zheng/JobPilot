package com.jobpilot.agent.definition;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 首轮确定性意图分类器：按中文强信号规则加权打分，不调用模型、不记录用户原文。
 * <p>只有当最高分达到 {@code min-score} 且相对次高分领先至少 {@code min-margin} 时才给出非默认
 * Agent；信号不足或两类意图打平均回落 {@code job_copilot}。结果中的 {@code rule} 只暴露规则名，
 * 供调用方与测试观察路由依据。</p>
 */
@Component
public class IntentRouter {

    /** 一条路由信号：规则名 + 正则 + 权重（同组多条命中的权重累加）。 */
    private record Signal(String name, Pattern pattern, int weight) {
    }

    private record Group(String agentId, List<Signal> signals) {
    }

    private record GroupScore(String agentId, int score, String rule) {
    }

    /**
     * 路由决策。
     *
     * @param agentId 路由到的 Agent id（未命中为 {@code job_copilot}）
     * @param intent  意图标签（当前与 agentId 同名）
     * @param score   命中总分（默认路由为 0）
     * @param rule    命中规则名；默认回落为 {@code default}/{@code below-threshold}/{@code ambiguous}
     */
    public record Decision(String agentId, String intent, int score, String rule) {

        public static Decision fallback(String rule) {
            return new Decision(AgentRegistry.DEFAULT_AGENT_ID, AgentRegistry.DEFAULT_AGENT_ID, 0, rule);
        }

        /** 是否命中了非默认的专家 Agent */
        public boolean routedToSpecialist() {
            return !AgentRegistry.DEFAULT_AGENT_ID.equals(agentId);
        }
    }

    private static final List<Group> GROUPS = List.of(
            new Group("memory_curator", List.of(
                    signal("memory-curator-keyword",
                            "候选记忆|长期记忆|整理.{0,6}记忆|记忆整理", 3),
                    signal("memory-remember-preference",
                            "(记住|记下).{0,12}(偏好|习惯|弱点|计划|长期|表达问题)", 2),
                    signal("memory-organize-preference",
                            "整理.{0,8}(偏好|弱点|表达问题)|(偏好|弱点|表达问题).{0,8}(整理|提炼|记录)", 2),
                    signal("memory-review-expression",
                            "复盘.{0,8}(表达|面试表现|弱点|偏好)", 2)
            )),
            new Group("interviewer", List.of(
                    signal("mock-interview",
                            "模拟面试|面试练习|面试演练|开始面试|进行面试", 3),
                    signal("interviewer-persona",
                            "(当|做|扮演).{0,6}面试官|面试官.{0,6}(问我|提问|考我)|考考我", 2),
                    signal("interview-question",
                            "(来|出)一道.{0,8}(面试题|八股|算法题)|问我.{0,6}面试题", 2)
            ))
    );

    private final IntentRoutingProperties props;

    public IntentRouter(IntentRoutingProperties props) {
        this.props = props == null ? new IntentRoutingProperties() : props;
    }

    public Decision route(String message) {
        if (!props.isEnabled() || message == null || message.isBlank()) {
            return Decision.fallback("default");
        }
        List<GroupScore> scores = new ArrayList<>(GROUPS.size());
        for (Group group : GROUPS) {
            int total = 0;
            String bestRule = null;
            int bestWeight = Integer.MIN_VALUE;
            for (Signal signal : group.signals()) {
                if (signal.pattern().matcher(message).find()) {
                    total += signal.weight();
                    if (signal.weight() > bestWeight) {
                        bestWeight = signal.weight();
                        bestRule = signal.name();
                    }
                }
            }
            if (total > 0) {
                scores.add(new GroupScore(group.agentId(), total, bestRule));
            }
        }
        if (scores.isEmpty()) {
            return Decision.fallback("default");
        }
        scores.sort(Comparator.comparingInt(GroupScore::score).reversed());
        GroupScore top = scores.get(0);
        if (top.score() < props.getMinScore()) {
            return Decision.fallback("below-threshold");
        }
        int second = scores.size() > 1 ? scores.get(1).score() : 0;
        if (second > 0 && top.score() - second < props.getMinMargin()) {
            return Decision.fallback("ambiguous");
        }
        return new Decision(top.agentId(), top.agentId(), top.score(), top.rule());
    }

    private static Signal signal(String name, String regex, int weight) {
        return new Signal(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), weight);
    }
}
