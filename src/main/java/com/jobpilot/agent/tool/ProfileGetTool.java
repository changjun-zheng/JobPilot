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
import java.util.List;

/**
 * 读取当前租户的求职画像（无副作用，AUTO）。
 * <p>画像缺失时返回明确提示，由模型引导用户去完善，不编造用户背景。</p>
 */
@Component
public class ProfileGetTool implements AgentTool {

    private static final String INPUT_SCHEMA = """
            {"type": "object", "properties": {}}""";

    private final JobProfileService profileService;

    public ProfileGetTool(JobProfileService profileService) {
        this.profileService = profileService;
    }

    @Override
    public String name() {
        return "profile_get";
    }

    @Override
    public String description() {
        return "读取用户求职画像：目标岗位/城市、技能、经验年数、教育背景、个人总结与简历自述。"
                + "做岗位匹配、求职方向建议或简历修改前调用。";
    }

    @Override
    public List<String> keywords() {
        return List.of("我的画像", "求职目标", "目标岗位", "我的背景", "我的技能", "匹配", "简历");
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
        return AgentToolSupport.guarded(context.callId(), name(), () -> {
            JsonNode args = AgentToolSupport.parse(argumentsJson);
            AgentToolSupport.warnForgedUserId(args, name(), context);
            JobProfileEntity profile = profileService.getOrEmpty(context.userId());
            List<String> lines = new ArrayList<>();
            addLine(lines, "一句话定位", profile.getHeadline());
            addLine(lines, "目标岗位", profile.getTargetRoles());
            addLine(lines, "目标城市", profile.getTargetCities());
            addLine(lines, "技能", profile.getSkills());
            if (profile.getYearsExperience() != null) {
                lines.add("- 相关经验年数：" + profile.getYearsExperience());
            }
            addLine(lines, "教育背景", profile.getEducation());
            addLine(lines, "个人总结", profile.getSummary());
            addLine(lines, "简历自述", profile.getResumeText());
            if (lines.isEmpty()) {
                return "用户尚未填写求职画像。请提示用户到「求职画像」页面补充目标岗位、技能与经历，不要编造。";
            }
            return "用户求职画像：\n" + String.join("\n", lines);
        });
    }

    private static void addLine(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) {
            lines.add("- " + label + "：" + value.strip());
        }
    }
}
