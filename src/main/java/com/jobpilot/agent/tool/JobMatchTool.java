package com.jobpilot.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.jobs.JobMatchService;
import com.jobpilot.jobs.JobMatchService.MatchReport;
import com.jobpilot.profile.JobProfileService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 岗位匹配诊断（无副作用，AUTO）：把 JD 明确要求的关键技能/年限与用户求职画像逐项比对，
 * 返回 matched / missing / 年限判断，供外层模型给出有依据的匹配结论，而不是凭印象打分。
 *
 * <p>规则本体在 {@link JobMatchService}，「岗位匹配」页面直接调同一服务，保证两处口径一致。</p>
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

    private final JobProfileService profileService;
    private final JobMatchService matchService;

    public JobMatchTool(JobProfileService profileService, JobMatchService matchService) {
        this.profileService = profileService;
        this.matchService = matchService;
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
            if (!matchService.hasUsableProfile(profile)) {
                return ToolExecutionResult.success(context.callId(), name(),
                        "用户尚未填写求职画像，无法做有依据的匹配诊断。请先引导用户到「求职画像」页填写技能与经历，不要编造。",
                        null);
            }
            MatchReport report = matchService.match(profile, title, jd);
            StringBuilder out = new StringBuilder("岗位匹配诊断（基于画像与 JD 关键词规则比对）：\n");
            if (report.jobTitle() != null) {
                out.append("- 岗位：").append(report.jobTitle()).append('\n');
            }
            out.append("- JD 要求技能：")
                    .append(report.requiredSkills().isEmpty() ? "未识别到常见技能关键词"
                            : String.join("、", report.requiredSkills()))
                    .append('\n');
            out.append("- 画像命中技能：")
                    .append(report.matchedSkills().isEmpty() ? "无" : String.join("、", report.matchedSkills()))
                    .append('\n');
            out.append("- 缺口技能：")
                    .append(report.missingSkills().isEmpty() ? "无" : String.join("、", report.missingSkills()))
                    .append('\n');
            out.append("- 经验判断：").append(report.experienceVerdict()).append('\n');
            out.append("- 基础匹配分：").append(report.score())
                    .append("/100（仅作起点，请结合 JD 原文与画像细节给出最终建议）");
            if (!report.missingSkills().isEmpty()) {
                out.append("\n- 建议：优先补强或诚实说明「")
                        .append(String.join("、", report.missingSkills())).append("」相关经历。");
            }
            return ToolExecutionResult.success(context.callId(), name(), out.toString(), report);
        });
    }
}
