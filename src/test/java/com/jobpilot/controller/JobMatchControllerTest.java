package com.jobpilot.controller;

import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.jobs.JobMatchService;
import com.jobpilot.profile.JobProfileService;
import com.jobpilot.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobMatchControllerTest {

    private JobProfileService profileService;
    private JobMatchController controller;

    @BeforeEach
    void setUp() {
        profileService = mock(JobProfileService.class);
        controller = new JobMatchController(new JobMatchService(), profileService);
        UserContext.set("tenant-a");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private JobProfileEntity profile() {
        JobProfileEntity p = new JobProfileEntity();
        p.setUserId("tenant-a");
        p.setSkills("Java, MySQL");
        p.setYearsExperience(2);
        return p;
    }

    @Test
    void returnsMatchReportForCurrentTenantProfile() {
        when(profileService.getOrEmpty("tenant-a")).thenReturn(profile());

        var response = controller.match(new JobMatchController.MatchRequest("Java 后端", "熟悉 Java、MySQL、Redis"));

        assertThat(response.success()).isTrue();
        assertThat(response.data().matchedSkills()).contains("Java", "MySQL");
        assertThat(response.data().missingSkills()).contains("Redis");
        assertThat(response.data().jobTitle()).isEqualTo("Java 后端");
    }

    @Test
    void rejectsBlankJobDescription() {
        assertThatThrownBy(() -> controller.match(new JobMatchController.MatchRequest("后端", "   ")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.BAD_REQUEST))
                .hasMessageContaining("请粘贴岗位 JD");

        assertThatThrownBy(() -> controller.match(null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("请粘贴岗位 JD");
    }

    @Test
    void rejectsMissingProfileInsteadOfScoringAgainstNothing() {
        when(profileService.getOrEmpty("tenant-a")).thenReturn(new JobProfileEntity());

        assertThatThrownBy(() -> controller.match(new JobMatchController.MatchRequest("后端", "熟悉 Java")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.BAD_REQUEST))
                .hasMessageContaining("求职画像");
    }

    @Test
    void rejectsOversizedJobDescription() {
        String huge = "Java ".repeat(JobMatchController.MAX_JD_CHARS / 5 + 1);

        assertThatThrownBy(() -> controller.match(new JobMatchController.MatchRequest("后端", huge)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("超过");
    }
}
