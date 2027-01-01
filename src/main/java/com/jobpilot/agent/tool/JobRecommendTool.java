package com.jobpilot.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.domain.PlatformPositionEntity;
import com.jobpilot.platform.PlatformCatalogService;
import com.jobpilot.profile.JobProfileService;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 岗位推荐（AUTO，只读）：从平台内容库的岗位目录中，按用户求职画像的目标岗位/技能/定位做词项匹配排序，
 * 返回最相关的若干个岗位名称与匹配词。没有画像时明确提示补充，不编造岗位。
 */
@Component
public class JobRecommendTool implements AgentTool {

    private static final String INPUT_SCHEMA = """
            {"type": "object", "properties": {"limit": {"type": "integer", "description": "返回条数，默认 5，最大 10"}}}""";

    private final JobProfileService profileService;
    private final PlatformCatalogService catalogService;

    public JobRecommendTool(JobProfileService profileService, PlatformCatalogService catalogService) {
        this.profileService = profileService;
        this.catalogService = catalogService;
    }

    public record Recommendation(String positionName, int score, List<String> matchedTokens) {
    }

    @Override
    public String name() {
        return "job_recommend";
    }

    @Override
    public String description() {
        return "岗位推荐：基于用户求职画像，在平台岗位目录中按关键词相关度推荐岗位并说明命中的关键词。"
                + "用户问「适合投什么岗位」「推荐几个方向」时调用。";
    }

    @Override
    public List<String> keywords() {
        return List.of("推荐岗位", "岗位推荐", "适合什么岗位", "投什么岗位", "求职方向", "推荐几个");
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
            int limit = Math.max(1, Math.min(10, args.path("limit").asInt(5)));
            JobProfileEntity profile = profileService.getOrEmpty(context.userId());
            Set<String> wanted = tokensOf(profile);
            if (wanted.isEmpty()) {
                return ToolExecutionResult.success(context.callId(), name(),
                        "用户尚未填写求职画像，无法做有针对性的岗位推荐。请提示用户到「求职画像」页填写目标岗位、技能与目标城市，不要编造。",
                        List.of());
            }
            List<PlatformPositionEntity> positions = catalogService.positions();
            List<Recommendation> ranked = positions.stream()
                    .map(p -> {
                        List<String> matched = tokensOfName(p.getName()).stream().filter(wanted::contains).toList();
                        return new Recommendation(p.getName(), matched.size(), matched);
                    })
                    .filter(r -> r.score() > 0)
                    .sorted(Comparator.comparingInt(Recommendation::score).reversed()
                            .thenComparing(Recommendation::positionName))
                    .limit(limit)
                    .toList();
            if (ranked.isEmpty()) {
                return ToolExecutionResult.success(context.callId(), name(),
                        "平台岗位目录中没有与你的画像关键词直接匹配的岗位；可以结合目标岗位建议关注更宽泛的方向，不要编造平台不存在的岗位。",
                        ranked);
            }
            StringBuilder out = new StringBuilder("基于求职画像匹配到的平台岗位（按关键词命中数排序）：\n");
            for (Recommendation r : ranked) {
                out.append("- ").append(r.positionName()).append("（命中：")
                        .append(String.join("、", r.matchedTokens())).append("）\n");
            }
            out.append("以上为关键词规则排序，请结合目标城市与个人意愿给出最终推荐。");
            return ToolExecutionResult.success(context.callId(), name(), out.toString(), ranked);
        });
    }

    private static Set<String> tokensOf(JobProfileEntity profile) {
        Set<String> tokens = new HashSet<>();
        for (String field : new String[]{profile.getTargetRoles(), profile.getSkills(),
                profile.getHeadline(), profile.getSummary()}) {
            if (field != null) {
                tokens.addAll(tokensOfName(field));
            }
        }
        return tokens;
    }

    private static final java.util.Set<String> STOP_TOKENS = java.util.Set.of(
            "开发", "工程师", "工程", "经理", "岗位", "主管", "助理", "实习", "技术", "方向", "负责", "熟悉", "优先");

    /** 切分为长度 ≥2 的中文/英文词片段；中文按 2 字滑窗，英文按空白与标点切分 */
    private static Set<String> tokensOfName(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null) {
            return tokens;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String part : lower.split("[\\s,，、/|;；()（）\\-]+")) {
            if (part.isBlank()) {
                continue;
            }
            String latin = part.replaceAll("[^a-z0-9]+", "");
            if (latin.length() >= 2) {
                tokens.add(latin);
            }
            String han = part.replaceAll("[^\\u4e00-\\u9fff]+", "");
            if (han.length() >= 2) {
                tokens.add(han);
                for (int i = 0; i + 2 <= han.length(); i++) {
                    tokens.add(han.substring(i, i + 2));
                }
            }
        }
        tokens.removeAll(STOP_TOKENS);
        return tokens;
    }
}
