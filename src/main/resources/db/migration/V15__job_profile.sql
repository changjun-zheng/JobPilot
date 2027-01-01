-- I-4 求职画像：每个租户一行，供 Agent 的工具与前端画像页共享
-- 与 user_memory / kb_document 的分工：
--   job_profile 放「我是谁、想找什么」的稳定结构化字段；
--   user_memory 放经审批的短小经验/弱点；
--   kb_document 放简历原文等长材料（resume_text 只存摘要式自述，不超过 20000 字）。
-- 不带外键，租户隔离由 user_id + TenantLineInnerInterceptor 强制。

CREATE TABLE IF NOT EXISTS job_profile (
    id               VARCHAR(36)   NOT NULL COMMENT '画像 ID（UUID）',
    user_id          VARCHAR(64)   NOT NULL COMMENT '租户键；唯一，一个用户一行',
    headline         VARCHAR(200)  NULL COMMENT '一句话定位，如「2028 届 Java 后端」',
    target_roles     VARCHAR(1000) NULL COMMENT '目标岗位（逗号/换行分隔）',
    target_cities    VARCHAR(500)  NULL COMMENT '目标城市',
    skills           TEXT          NULL COMMENT '技能清单',
    years_experience INT           NULL COMMENT '相关经验年数（0~60）',
    education        VARCHAR(200)  NULL COMMENT '教育背景',
    summary          TEXT          NULL COMMENT '个人总结/求职意向',
    resume_text      MEDIUMTEXT    NULL COMMENT '简历自述文本（≤20000 字）',
    created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    updated_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_profile_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT '求职画像（每租户一行）';
