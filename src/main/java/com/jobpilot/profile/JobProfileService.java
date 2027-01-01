package com.jobpilot.profile;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.jobpilot.domain.JobProfileEntity;
import com.jobpilot.mapper.JobProfileMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 求职画像服务：每租户一行，读写都带 {@code user_id}（拦截器再强制注入一次）。
 */
@Service
public class JobProfileService {

    private static final int MAX_RESUME_CHARS = 20_000;

    private final JobProfileMapper profileMapper;

    public JobProfileService(JobProfileMapper profileMapper) {
        this.profileMapper = profileMapper;
    }

    public record Command(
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

    /** 当前租户的画像；未填写过返回 null（API 层转成空对象视图） */
    public JobProfileEntity find() {
        return profileMapper.selectOne(new QueryWrapper<JobProfileEntity>().last("LIMIT 1"));
    }

    public JobProfileEntity getOrEmpty(String userId) {
        JobProfileEntity existing = find();
        if (existing != null) {
            return existing;
        }
        JobProfileEntity empty = new JobProfileEntity();
        empty.setUserId(userId);
        return empty;
    }

    @Transactional
    public JobProfileEntity save(String userId, Command command) {
        validate(command);
        JobProfileEntity existing = find();
        JobProfileEntity target = existing == null ? new JobProfileEntity() : existing;
        if (existing == null) {
            target.setUserId(userId);
        }
        target.setHeadline(trimToNull(command.headline()));
        target.setTargetRoles(trimToNull(command.targetRoles()));
        target.setTargetCities(trimToNull(command.targetCities()));
        target.setSkills(trimToNull(command.skills()));
        target.setYearsExperience(command.yearsExperience());
        target.setEducation(trimToNull(command.education()));
        target.setSummary(trimToNull(command.summary()));
        target.setResumeText(trimToNull(command.resumeText()));
        if (existing == null) {
            profileMapper.insert(target);
        } else {
            profileMapper.updateById(target);
        }
        return target;
    }

    private void validate(Command c) {
        if (c.headline() != null && c.headline().strip().length() > 200) {
            throw new IllegalArgumentException("一句话定位不能超过 200 字");
        }
        if (c.targetRoles() != null && c.targetRoles().strip().length() > 1000) {
            throw new IllegalArgumentException("目标岗位不能超过 1000 字");
        }
        if (c.targetCities() != null && c.targetCities().strip().length() > 500) {
            throw new IllegalArgumentException("目标城市不能超过 500 字");
        }
        if (c.education() != null && c.education().strip().length() > 200) {
            throw new IllegalArgumentException("教育背景不能超过 200 字");
        }
        if (c.yearsExperience() != null && (c.yearsExperience() < 0 || c.yearsExperience() > 60)) {
            throw new IllegalArgumentException("相关经验年数需在 0~60 之间");
        }
        if (c.resumeText() != null && c.resumeText().strip().length() > MAX_RESUME_CHARS) {
            throw new IllegalArgumentException("简历自述不能超过 " + MAX_RESUME_CHARS + " 字");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
