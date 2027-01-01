package com.jobpilot.jobs;

import com.jobpilot.domain.JobProfileEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 岗位匹配诊断（规则比对，无副作用）。
 *
 * <p>把 JD 明确要求的关键技能 / 年限与用户求职画像逐项比对，返回命中 / 缺口技能与基础匹配分。
 * Agent 工具 {@code job_match} 与「岗位匹配」页面（{@code POST /api/v1/job-match}）共用这一份规则——
 * 两处各写一套的话，同一个 JD 在对话里和页面上会得出不同的分数。</p>
 */
@Service
public class JobMatchService {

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

    /**
     * 匹配结果。字段名与 {@code job_match} 工具返回的结构化数据一致。
     */
    public record MatchReport(String jobTitle, List<String> requiredSkills, List<String> matchedSkills,
                              List<String> missingSkills, Integer requiredYears,
                              Integer profileYears, String experienceVerdict, int score) {
    }

    /** 画像是否有任何可供比对的内容（四个文本字段至少填了一个） */
    public boolean hasUsableProfile(JobProfileEntity profile) {
        return profile != null && !corpusOf(profile).isBlank();
    }

    /**
     * 比对 JD 与画像。
     *
     * @param jobTitle       可选岗位名，原样回显在结果里
     * @param jobDescription JD 原文（必填，空白时由调用方拒绝）
     */
    public MatchReport match(JobProfileEntity profile, String jobTitle, String jobDescription) {
        String jd = jobDescription == null ? "" : jobDescription.strip();
        String title = jobTitle == null ? "" : jobTitle.strip();
        String corpus = corpusOf(profile);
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
        Integer profileYears = profile == null ? null : profile.getYearsExperience();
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

        return new MatchReport(title.isEmpty() ? null : title, List.copyOf(required),
                List.copyOf(matched), List.copyOf(missing), requiredYears, profileYears,
                experienceVerdict, score);
    }

    private static String corpusOf(JobProfileEntity profile) {
        if (profile == null) {
            return "";
        }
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
