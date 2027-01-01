package com.jobpilot.agent.tool;

import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.jobs.JobMatchService;
import com.jobpilot.profile.JobProfileService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobMatchToolTest {

    private final JobProfileService profileService = mock(JobProfileService.class);
    private final JobMatchTool tool = new JobMatchTool(profileService, new JobMatchService());
    private final ToolExecutionContext context =
            new ToolExecutionContext("tenant-a", "session-1", "trace-1", "call-1", ApprovalMode.AUTO);

    private JobProfileEntity profile(String skills, Integer years) {
        JobProfileEntity p = new JobProfileEntity();
        p.setUserId("tenant-a");
        p.setSkills(skills);
        p.setYearsExperience(years);
        return p;
    }

    @Test
    void reportsMatchedAndMissingSkillsAgainstProfile() {
        when(profileService.getOrEmpty("tenant-a"))
                .thenReturn(profile("Java, Spring Boot, MySQL, Redis, Docker", 2));

        ToolExecutionResult result = tool.execute(context, """
                {"jobTitle":"Java 后端","jobDescription":"要求 3 年以上经验，熟悉 Java、Spring Boot、MySQL、Kafka 与 Docker，有高并发经验优先"}
                """);

        assertThat(result.modelText()).contains("命中技能：").contains("Java").contains("Spring Boot")
                .contains("MySQL").contains("Docker");
        assertThat(result.modelText()).contains("缺口技能：").contains("Kafka");
        assertThat(result.modelText()).contains("JD 要求 3 年");
        JobMatchService.MatchReport report = (JobMatchService.MatchReport) result.data();
        assertThat(report.requiredYears()).isEqualTo(3);
        assertThat(report.missingSkills()).contains("Kafka");
        assertThat(report.score()).isGreaterThan(0).isLessThan(100);
    }

    @Test
    void emptyProfileAsksUserToFillInsteadOfInventing() {
        when(profileService.getOrEmpty("tenant-a")).thenReturn(new JobProfileEntity());

        ToolExecutionResult result = tool.execute(context, """
                {"jobDescription":"熟悉 Java 与 MySQL"}
                """);

        assertThat(result.modelText()).contains("尚未填写求职画像").contains("不要编造");
    }

    @Test
    void missingJobDescriptionReturnsInvalidArguments() {
        ToolExecutionResult result = tool.execute(context, "{}");

        assertThat(result.status().name()).isEqualTo("FAILED");
        assertThat(result.errorCode()).isEqualTo("INVALID_ARGUMENTS");
    }
}
