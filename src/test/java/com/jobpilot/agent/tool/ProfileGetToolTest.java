package com.jobpilot.agent.tool;

import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.profile.JobProfileService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProfileGetToolTest {

    private final JobProfileService profileService = mock(JobProfileService.class);
    private final ProfileGetTool tool = new ProfileGetTool(profileService);

    @Test
    void returnsProfileFieldsFromExecutionContextTenant() {
        JobProfileEntity profile = new JobProfileEntity();
        profile.setHeadline("2028 届 Java 后端");
        profile.setTargetCities("杭州");
        when(profileService.getOrEmpty("tenant-a")).thenReturn(profile);

        ToolExecutionContext ctx = new ToolExecutionContext("tenant-a", "conv", "trace", "c1", ApprovalMode.AUTO);
        ToolExecutionResult result = tool.execute(ctx, "{\"userId\":\"tenant-b\"}");

        assertThat(result.status().name()).isEqualTo("SUCCESS");
        assertThat(result.modelText()).contains("2028 届 Java 后端").contains("杭州");
    }

    @Test
    void emptyProfileAsksModelToGuideUserNotInvent() {
        when(profileService.getOrEmpty("tenant-a")).thenReturn(new JobProfileEntity());

        ToolExecutionContext ctx = new ToolExecutionContext("tenant-a", "conv", "trace", "c2", ApprovalMode.AUTO);
        ToolExecutionResult result = tool.execute(ctx, "{}");

        assertThat(result.status().name()).isEqualTo("SUCCESS");
        assertThat(result.modelText()).contains("尚未填写").contains("不要编造");
    }
}
