-- 平台职位（带 JD）：用户侧「找岗位」从「公司目录」升级为「职位列表」。
--
-- 与 platform_company / platform_position 一样是**全局数据（无 user_id）**，
-- 必须在 TENANT_EXEMPT_TABLES 里——否则租户拦截器会给它盲加 user_id = ? 直接报 Unknown column。
--
-- 为什么单独建表而不是给 platform_company_position 加 JD 列：
--   一家公司对同一岗位可以挂多条不同职位的 JD（如「Java 后端（校招）」「后端（实习）」），
--   关联表的主键 (company_id, position_id) 撑不住一对多；JD 本身也大（TEXT），
--   不属于「公司×岗位」这层关系。
--
-- 「删除」用下架（status → ARCHIVED）：职位可能被用户记住/分享，物理删除会 404。

CREATE TABLE IF NOT EXISTS platform_job (
    id              VARCHAR(36)  NOT NULL COMMENT '职位 ID',
    company_id      VARCHAR(36)  NOT NULL COMMENT '所属公司（platform_company.id）',
    title           VARCHAR(128) NOT NULL COMMENT '职位名称，如「Java 后端开发」',
    location        VARCHAR(64)  NULL     COMMENT '工作地点（可选）',
    job_description TEXT         NOT NULL COMMENT 'JD 原文（岗位职责与任职要求）',
    status          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / ARCHIVED（下架）',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_platform_job_company (company_id),
    KEY idx_platform_job_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT '平台职位（全局，无租户）';

-- 种子：让用户侧「找岗位」一上来就有带 JD 的职位可看（管理端可改可下架）
INSERT INTO platform_job (id, company_id, title, location, job_description) VALUES
('job-bytedance-java-backend', 'comp-bytedance', 'Java 后端开发', '北京 / 杭州',
 '岗位职责：\n1. 负责核心业务服务的后端设计与开发，保障接口稳定性与性能；\n2. 参与系统架构演进与高并发场景优化。\n\n任职要求：\n1. 本科及以上学历，计算机相关专业；\n2. 熟悉 Java、Spring Boot、MySQL 与 Redis，了解 Kafka 等消息队列；\n3. 有分布式系统或高并发项目经验优先。'),
('job-meituan-backend', 'comp-meituan', '后端开发工程师（校招）', '北京 / 上海',
 '岗位职责：\n1. 负责到店业务的服务端研发与迭代；\n2. 参与高并发场景下的架构设计与性能优化。\n\n任职要求：\n1. 熟悉 Java 或 Go，掌握 MySQL、Redis 与消息队列；\n2. 具备良好的数据结构与算法基础；\n3. 有实习或课程项目经验优先。'),
('job-xiaomi-frontend', 'comp-xiaomi', '前端开发工程师', '北京 / 南京',
 '岗位职责：\n1. 负责 Web 前端页面与组件库的开发维护；\n2. 配合后端完成接口联调与前端性能优化。\n\n任职要求：\n1. 熟悉 Vue 或 React，掌握 TypeScript；\n2. 了解前端工程化与浏览器渲染原理。'),
('job-startup-algo', 'comp-startup-x', '算法工程师（大模型应用）', '杭州 / 远程',
 '岗位职责：\n1. 负责大模型应用（RAG / Agent）的效果优化与评测；\n2. 搭建数据闭环，持续提升回答质量。\n\n任职要求：\n1. 熟悉 Python，了解 LLM、RAG 与 Prompt 设计；\n2. 有 AI Agent 或检索增强项目经验优先。');
