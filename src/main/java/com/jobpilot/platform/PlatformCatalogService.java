package com.jobpilot.platform;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.jobpilot.common.ApiException;
import com.jobpilot.common.ErrorCode;
import com.jobpilot.domain.PlatformCompanyEntity;
import com.jobpilot.domain.PlatformJobEntity;
import com.jobpilot.domain.PlatformPositionEntity;
import com.jobpilot.mapper.PlatformCompanyMapper;
import com.jobpilot.mapper.PlatformJobMapper;
import com.jobpilot.mapper.PlatformPositionMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 平台公司/岗位/职位目录查询（全局数据，无租户）。
 * <p>
 * 平台表在 {@code TENANT_EXEMPT_TABLES} 里——它们没有 {@code user_id}，是所有用户共享的数据。
 * 本类**只读**：写入入口属管理端（{@link PlatformAdminService}）。
 * <p>
 * 「上架」是两道门：公司 ACTIVE **且** 职位 ACTIVE——公司一下架，它名下职位对用户也立刻不可见
 * （与面试选司、用户目录的口径一致）。
 */
@Service
public class PlatformCatalogService {

    /** 列表摘要（不带完整 JD，只给一段预览，避免列表接口被大文本撑爆） */
    public record JobSummary(String id, String companyId, String companyName, String companyTier,
                             String title, String location, String excerpt, LocalDateTime createdAt) {
    }

    /** 职位详情（带 JD 原文，供「岗位匹配」预填） */
    public record JobDetail(String id, String companyId, String companyName, String companyTier,
                            String title, String location, String jobDescription,
                            LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    /** 列表摘要截取长度（按字符计） */
    static final int EXCERPT_LENGTH = 120;
    static final int DEFAULT_LIST_LIMIT = 50;
    static final int MAX_LIST_LIMIT = 100;

    private final PlatformCompanyMapper companyMapper;
    private final PlatformPositionMapper positionMapper;
    private final PlatformJobMapper jobMapper;

    public PlatformCatalogService(PlatformCompanyMapper companyMapper,
                                  PlatformPositionMapper positionMapper,
                                  PlatformJobMapper jobMapper) {
        this.companyMapper = companyMapper;
        this.positionMapper = positionMapper;
        this.jobMapper = jobMapper;
    }

    /**
     * 查公司。{@code positionName} 非空 → 只返回**招这个岗位**的公司（按岗位反查）；
     * 否则按 {@code keyword} 模糊搜公司名（关键词为空则返回全部上架公司）。
     */
    public List<PlatformCompanyEntity> companies(String positionName, String keyword) {
        if (positionName != null && !positionName.isBlank()) {
            PlatformPositionEntity position = positionMapper.selectOne(
                    new QueryWrapper<PlatformPositionEntity>().eq("name", positionName.strip()));
            if (position == null) {
                return List.of();
            }
            return companyMapper.selectByPositionId(position.getId());
        }
        QueryWrapper<PlatformCompanyEntity> wrapper = new QueryWrapper<>();
        wrapper.eq("status", "ACTIVE");
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like("name", keyword.strip());
        }
        wrapper.orderByAsc("name");
        return companyMapper.selectList(wrapper);
    }

    /** 全部岗位（供界面下拉） */
    public List<PlatformPositionEntity> positions() {
        return positionMapper.selectList(
                new QueryWrapper<PlatformPositionEntity>().orderByAsc("name"));
    }

    /**
     * 按 ID 批量取**在架**公司（面试选公司用）。
     * <p>
     * 只返回 {@code status='ACTIVE'} 的行——调用方据此校验「请求的 ID 是否都有效」：
     * 返回条数少于去重后的请求 ID 数，说明存在无效 ID 或已下架公司，应当拒绝而不是静默丢弃。
     * 结果按公司名升序（确定顺序，便于快照与展示）。
     */
    public List<PlatformCompanyEntity> activeCompaniesByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return companyMapper.selectList(new QueryWrapper<PlatformCompanyEntity>()
                .in("id", ids)
                .eq("status", "ACTIVE")
                .orderByAsc("name"));
    }

    // ── 职位（带 JD）────────────────────────────────────────────

    /**
     * 查在架职位。条件都可缺省：
     * <ul>
     *   <li>{@code keyword}：职位名或公司名模糊匹配</li>
     *   <li>{@code positionName}：岗位字典里的名称（如「后端开发」）——职位名包含它即命中</li>
     *   <li>{@code companyId}：只看某家公司的职位</li>
     *   <li>{@code limit}：≤0 取默认 {@value #DEFAULT_LIST_LIMIT}，上限 {@value #MAX_LIST_LIMIT}</li>
     * </ul>
     * 只返回**公司也在架**的职位（公司下架 → 名下职位一并不可见）。
     */
    public List<JobSummary> jobs(String keyword, String positionName, String companyId, int limit) {
        int cap = limit <= 0 ? DEFAULT_LIST_LIMIT : Math.min(limit, MAX_LIST_LIMIT);
        List<PlatformCompanyEntity> activeCompanies = companyMapper.selectList(
                new QueryWrapper<PlatformCompanyEntity>().eq("status", "ACTIVE"));
        if (activeCompanies.isEmpty()) {
            return List.of();
        }
        Map<String, PlatformCompanyEntity> companyById = activeCompanies.stream()
                .collect(Collectors.toMap(PlatformCompanyEntity::getId, Function.identity()));

        QueryWrapper<PlatformJobEntity> wrapper = new QueryWrapper<>();
        wrapper.eq("status", "ACTIVE");
        if (companyId != null && !companyId.isBlank()) {
            if (!companyById.containsKey(companyId.strip())) {
                return List.of(); // 公司不存在或已下架
            }
            wrapper.eq("company_id", companyId.strip());
        } else {
            wrapper.in("company_id", companyById.keySet());
        }
        if (positionName != null && !positionName.isBlank()) {
            wrapper.like("title", positionName.strip());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.strip();
            List<String> matchedCompanyIds = activeCompanies.stream()
                    .filter(c -> c.getName() != null && c.getName().contains(kw))
                    .map(PlatformCompanyEntity::getId)
                    .toList();
            wrapper.and(w -> {
                w.like("title", kw);
                if (!matchedCompanyIds.isEmpty()) {
                    w.or().in("company_id", matchedCompanyIds);
                }
            });
        }
        wrapper.orderByDesc("created_at").orderByAsc("id").last("LIMIT " + cap);

        return jobMapper.selectList(wrapper).stream()
                .map(job -> toSummary(job, companyById.get(job.getCompanyId())))
                .toList();
    }

    /** 职位详情（含 JD 原文）。职位已下架、公司已下架或不存在 → 404 */
    public JobDetail job(String id) {
        PlatformJobEntity job = id == null ? null : jobMapper.selectById(id);
        if (job == null || !"ACTIVE".equals(job.getStatus())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "职位不存在或已下架：" + id);
        }
        PlatformCompanyEntity company = companyMapper.selectById(job.getCompanyId());
        if (company == null || !"ACTIVE".equals(company.getStatus())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "职位所属公司已下架：" + id);
        }
        return new JobDetail(job.getId(), company.getId(), company.getName(), company.getTier(),
                job.getTitle(), job.getLocation(), job.getJobDescription(),
                job.getCreatedAt(), job.getUpdatedAt());
    }

    private JobSummary toSummary(PlatformJobEntity job, PlatformCompanyEntity company) {
        return new JobSummary(job.getId(), job.getCompanyId(),
                company == null ? "" : company.getName(),
                company == null ? "" : company.getTier(),
                job.getTitle(), job.getLocation(), excerpt(job.getJobDescription()),
                job.getCreatedAt());
    }

    /** 列表预览：压成单行空白，超长截断加省略号 */
    static String excerpt(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").strip();
        return flat.length() <= EXCERPT_LENGTH ? flat : flat.substring(0, EXCERPT_LENGTH) + "…";
    }
}
