package com.jobpilot.agent.tool;

import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.domain.PlatformPositionEntity;
import com.jobpilot.platform.PlatformCatalogService;
import com.jobpilot.profile.JobProfileService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobRecommendToolTest {

    private final JobProfileService profileService = mock(JobProfileService.class);
    private final PlatformCatalogService catalogService = mock(PlatformCatalogService.class);
    private final JobRecommendTool tool = new JobRecommendTool(profileService, catalogService);
    private final ToolExecutionContext ctx =
            new ToolExecutionContext("tenant-a", "s1", "t1", "c1", ApprovalMode.AUTO);

    private PlatformPositionEntity pos(String name) {
        PlatformPositionEntity p = new PlatformPositionEntity();
        p.setName(name);
        return p;
    }

    @Test
    void ranksPlatformPositionsByProfileKeywordOverlap() {
        JobProfileEntity profile = new JobProfileEntity();
        profile.setTargetRoles("Java 后端开发");
        profile.setSkills("Java, Spring Boot, MySQL");
        when(profileService.getOrEmpty("tenant-a")).thenReturn(profile);
        when(catalogService.positions()).thenReturn(List.of(
                pos("前端开发工程师"), pos("Java 后端工程师"), pos("算法工程师")));

        ToolExecutionResult result = tool.execute(ctx, "{\"limit\":2}");

        assertThat(result.modelText()).contains("Java 后端工程师");
        @SuppressWarnings("unchecked")
        List<JobRecommendTool.Recommendation> recs = (List<JobRecommendTool.Recommendation>) result.data();
        assertThat(recs).hasSize(2);
        assertThat(recs.getFirst().positionName()).isEqualTo("Java 后端工程师");
        assertThat(recs.getFirst().score()).isGreaterThanOrEqualTo(recs.get(1).score());
    }

    @Test
    void emptyProfileDoesNotInventRecommendations() {
        when(profileService.getOrEmpty("tenant-a")).thenReturn(new JobProfileEntity());
        ToolExecutionResult result = tool.execute(ctx, "{}");
        assertThat(result.modelText()).contains("尚未填写求职画像").contains("不要编造");
    }
}
