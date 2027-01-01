package com.jobpilot.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.profile.JobProfileService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 岗位匹配诊断（无副作用，AUTO）：把 JD 明确要求的关键技能/年限与用户求职画像逐项比对，
 * 返回 matched / missing / 年限判断，供外层模型给出有依据的匹配结论，而不是凭印象打分。
 */
@Component
public class JobMatchTool implements AgentTool {

    private static final String INPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "jobTitle":      {"type": "string", "description": "可选，岗位名称"},
                "jobDescription": {"type": "string", "description": "岗位描述原文"}
              },
              "required": ["jobDescription"]
            }""";

    /** 规范技能名 → 在 JD/画像中可匹配的别名（小写包含判断） */
    private static final Map<String, List<String>> SKILL_ALIASES = new LinkedHashMap<>();
    static {
        SKILL_ALIASES.put("Java", List.of("java"));
        SKILL_ALIASES.put("Spring", List.of("spring"));
        SKILL_ALIASES.put("Spring Boot", List.of("spring boot", "springboot"));
        SKILL_ALIASES.put("MySQL", List.of("mysql"));
        SKILL_ALIASES.put("Redis", List.of("redis"));
        SKILL_ALIASES.put("Kafka", List.of("kafka"));
        SKILL_ALIASES.put("RabbitMQ", List.of("rabbitmq"));
        SKILL_ALIASES.put("Docker", List.of("docker"));
        SKILL_ALIASES.put("Kubernetes", List.of("kubernetes", "k8s"));
        SKILL_ALIASES.put("Linux", List.of("linux"));
        SKILL_ALIASES.put("Python", List.of("python"));
        SKILL_ALIASES.put("Go", List.of("golang", "go语言"));
        SKILL_ALIASES.put("MySQL 优化", List.of("sql 优化", "sql优化", "索引优化", "慢查询"));
        SKILL_ALIASES.put("分布式", List.of("分布式"));
        SKILL_ALIASES.put("微服务", List.of("微服务"));
        SKILL_ALIASES.put("高并发", List.of("高并发", "并发编程"));
        SKILL_ALIASES.put("消息队列", List.of("消息队列", "mq"));
        SKILL_ALIASES.put("缓存", List.of("缓存"));
        SKILL_ALIASES.put("AI Agent", List.of("agent", "智能体"));
        SKILL_ALIASES.put("RAG", List.of("rag", "检索增强"));
        SKILL_ALIASES.put("LLM", List.of("llm", "大模型"));
        SKILL_ALIASES.put("前端", List.of("vue", "react", "前端", "typescript"));
    }

    private static final Pattern YEARS_PATTERN =
            Pattern.compile("(\\d+)\\s*年(?:及)?以上[^\\n，。;；]{0,12}(?:经验|工作)");

    private final JobProfileService profileService;

    public JobMatchTool(JobProfileService profileService) {
        this.profileService = profileService;
    }

    public record MatchReport(String jobTitle, List<String> requiredSkills, List<String> matchedSkills,
                              List<String> missingSkills, Integer requiredYears,
                              Integer profileYears, String experienceVerdict, int score) {
    }

    @Override
    public String name() {
        return "job_match";
    }

    @Override
    public String description() {
        return "岗位匹配诊断：比对 JD 要求的技能与经验年数和用户求职画像，返回命中技能、缺口技能与基础匹配分。"
                + "给出匹配度诊断、值不值得投、简历怎么改之前调用。";
    }

    @Override
    public List<String> keywords() {
        return List.of("匹配诊断", "匹配度", "适不适合", "值不值得投", "岗位匹配", "match");
    }

    @Override
    public String inputSchema() {
        return INPUT_SCHEMA;
    }

    @Override
    public ApprovalMode approvalMode() {
        return ApprovalMode.AUTO;
    }

    @Override
    public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
        return AgentToolSupport.guardedResult(context.callId(), name(), () -> {
            JsonNode args = AgentToolSupport.parse(argumentsJson);
            AgentToolSupport.warnForgedUserId(args, name(), context);
            String jd = args.path("jobDescription").asText("").strip();
            String title = args.path("jobTitle").asText("").strip();
            if (jd.isEmpty()) {
                return ToolExecutionResult.failed(context.callId(), name(),
                        "缺少必填参数 jobDescription，无法做匹配诊断。",
                        com.jobpilot.ai.ToolErrorCode.INVALID_ARGUMENTS);
            }
            JobProfileEntity profile = profileService.getOrEmpty(context.userId());
            String corpus = corpusOf(profile);
            if (corpus.isBlank()) {
                return ToolExecutionResult.success(context.callId(), name(),
                        "用户尚未填写求职画像，无法做有依据的匹配诊断。请先引导用户到「求职画像」页填写技能与经历，不要编造。",
                        null);
            }
            String jdLower = jd.toLowerCase(Locale.ROOT);
            List<String> required = new ArrayList<>();
            List<String> matched = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (Map.Entry<String, List<String>> entry : SKILL_ALIASES.entrySet()) {
                if (!containsAny(jdLower, entry.getValue())) {
                    continue;
                }
                required.add(entry.getKey());
                if (containsAny(corpus, entry.getValue())) {
                    matched.add(entry.getKey());
                } else {
                    missing.add(entry.getKey());
                }
            }
            Integer requiredYears = parseRequiredYears(jd);
            Integer profileYears = profile.getYearsExperience();
            String experienceVerdict;
            if (requiredYears == null) {
                experienceVerdict = "JD 未写明经验年限要求";
            } else if (profileYears == null) {
                experienceVerdict = "JD 要求 " + requiredYears + " 年经验；画像未填写经验年数";
            } else if (profileYears >= requiredYears) {
                experienceVerdict = "满足经验要求（JD 要求 " + requiredYears + " 年，画像 " + profileYears + " 年）";
            } else {
                experienceVerdict = "经验年限不足（JD 要求 " + requiredYears + " 年，画像 " + profileYears
                        + " 年），可说明项目经验与成长速度";
            }
            int skillScore = required.isEmpty() ? 0 : (int) Math.round(matched.size() * 100.0 / required.size());
            int expScore = requiredYears == null || profileYears == null ? 0
                    : (profileYears >= requiredYears ? 100 : Math.max(0, profileYears * 100 / Math.max(1, requiredYears)));
            int score = required.isEmpty() ? expScore : (requiredYears == null ? skillScore
                    : (int) Math.round(skillScore * 0.7 + expScore * 0.3));
            MatchReport report = new MatchReport(title.isEmpty() ? null : title, List.copyOf(required),
                    List.copyOf(matched), List.copyOf(missing), requiredYears, profileYears,
                    experienceVerdict, score);
            StringBuilder out = new StringBuilder("岗位匹配诊断（基于画像与 JD 关键词规则比对）：\n");
            if (!title.isEmpty()) {
                out.append("- 岗位：").append(title).append('\n');
            }
            out.append("- JD 要求技能：").append(required.isEmpty() ? "未识别到常见技能关键词" : String.join("、", required))
                    .append('\n');
            out.append("- 画像命中技能：").append(matched.isEmpty() ? "无" : String.join("、", matched)).append('\n');
            out.append("- 缺口技能：").append(missing.isEmpty() ? "无" : String.join("、", missing)).append('\n');
            out.append("- 经验判断：").append(experienceVerdict).append('\n');
            out.append("- 基础匹配分：").append(score).append("/100（仅作起点，请结合 JD 原文与画像细节给出最终建议）");
            if (!missing.isEmpty()) {
                out.append("\n- 建议：优先补强或诚实说明「").append(String.join("、", missing)).append("」相关经历。");
            }
            return ToolExecutionResult.success(context.callId(), name(), out.toString(), report);
        });
    }

    private static String corpusOf(JobProfileEntity profile) {
        StringBuilder sb = new StringBuilder();
        append(sb, profile.getHeadline());
        append(sb, profile.getTargetRoles());
        append(sb, profile.getSkills());
        append(sb, profile.getSummary());
        append(sb, profile.getResumeText());
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private static void append(StringBuilder sb, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(value).append('\n');
        }
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String k : keywords) {
            if (text.contains(k)) {
                return true;
            }
        }
        return false;
    }

    private static Integer parseRequiredYears(String jd) {
        Matcher m = YEARS_PATTERN.matcher(jd);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
