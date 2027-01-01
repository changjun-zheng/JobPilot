package com.jobpilot.controller;

import com.jobpilot.common.ApiResponse;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.profile.JobProfileService;
import com.jobpilot.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 求职画像 API。请求体不含 userId；读写只针对当前 JWT 租户。
 */
@RestController
@RequestMapping("/api/v1/profile")
public class ProfileController {

    private final JobProfileService profileService;

    public ProfileController(JobProfileService profileService) {
        this.profileService = profileService;
    }

    public record ProfileRequest(
            String headline,
            String targetRoles,
            String targetCities,
            String skills,
            Integer yearsExperience,
            String education,
            String summary,
            String resumeText
    ) {
    }

    public record ProfileResponse(
            String id,
            String headline,
            String targetRoles,
            String targetCities,
            String skills,
            Integer yearsExperience,
            String education,
            String summary,
            String resumeText,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        static ProfileResponse from(JobProfileEntity e) {
            return new ProfileResponse(e.getId(), e.getHeadline(), e.getTargetRoles(), e.getTargetCities(),
                    e.getSkills(), e.getYearsExperience(), e.getEducation(), e.getSummary(),
                    e.getResumeText(), e.getCreatedAt(), e.getUpdatedAt());
        }
    }

    @GetMapping
    public ApiResponse<ProfileResponse> get() {
        JobProfileEntity entity = profileService.getOrEmpty(UserContext.require());
        return ApiResponse.ok(ProfileResponse.from(entity));
    }

    @PutMapping
    public ApiResponse<ProfileResponse> save(@RequestBody ProfileRequest request) {
        JobProfileEntity saved = profileService.save(UserContext.require(), new JobProfileService.Command(
                request.headline(), request.targetRoles(), request.targetCities(), request.skills(),
                request.yearsExperience(), request.education(), request.summary(), request.resumeText()));
        return ApiResponse.ok(ProfileResponse.from(saved));
    }
}
