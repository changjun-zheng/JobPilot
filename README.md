<p align="center">
  <img src="frontend/public/brand/jobpilot-logo-horizontal.png" alt="JobPilot" width="560" />
</p>

# JobPilot

JobPilot 是面向个人求职流程的 AI Copilot：把简历与面经沉淀为可检索的知识库，用多 Agent 工具链完成任务，并以人工审批（HITL）守住每一次长期写入。

## 主要能力

- **知识库与 RAG**：文档导入、切分、嵌入、向量检索与引用问答；向量路径不可用时降级到关键词检索并透传 `degraded` 标记
- **求职 Agent**：基于 SSE 的流式对话，支持 `job_match`、`job_recommend`、`job_fetch` 等工具调用
- **HITL 审批**：长期记忆与知识库写入先生成草稿，审批通过后才落地，重复审批幂等
- **求职工作台**：求职画像、投递看板、模拟面试与评估报告
- **账号与用量**：每日 token 配额、分维度用量统计、个人数据 JSON 导出
- **管理后台**：`frontend-admin/` 独立 SPA，用于平台岗位、公司、面经与供应商等配置

## 技术栈

- 后端：Java 21 / Spring Boot 4.0 / Maven / MyBatis-Plus / MySQL / Redis / Spring AI / Chroma
- 前端：Vue 3 / Vite / TypeScript / Element Plus / Pinia
- 管理端：独立 Vue 3 SPA（`frontend-admin/`）

## 目录结构

```text
src/main/java/com/jobpilot/
├── ai/            # ChatPort / EmbeddingPort / VectorStorePort 与协议 record
│   └── adapter/   # Spring AI Ollama 适配 + Chroma 适配
├── agent/         # AgentRunner、工具注册、审批执行与流式编排
├── knowledge/     # 导入、切分、检索、问答
├── memory/        # 长期记忆候选与召回
├── application/   # 投递看板
├── usage/         # 用量计量与 token 配额
├── billing/       # 套餐状态
├── platform/      # 平台岗位 / 公司 / 面经目录
├── controller/    # HTTP API
├── domain/        # MyBatis-Plus 实体
├── mapper/        # MyBatis-Plus Mapper
└── security/      # 用户鉴权与管理端独立认证
frontend/          # 用户端 Vue 3 SPA
frontend-admin/    # 管理端 Vue 3 SPA
frontend/brand-source/  # 原始品牌图像母版（不参与打包）
```

数据库结构由 `src/main/resources/db/migration/` 下的 Flyway 脚本维护。

## 本地运行

前置依赖：JDK 21、Maven、MySQL、Redis；本地向量检索还需要 Chroma，或使用云端模型 API。

```bash
mvn spring-boot:run
```

前端开发：

```bash
cd frontend
pnpm install
pnpm dev
```

管理端开发：

```bash
cd frontend-admin
pnpm install
pnpm dev
```

默认情况下 Vite 将 `/api` 代理到 `http://localhost:8080`；如需指向其他后端端口，可设置 `VITE_PROXY_TARGET`。

## 测试

```bash
mvn test          # 后端测试（需要可用的 MySQL）
cd frontend && pnpm build
```

用户端另有 Playwright 冒烟脚本 `frontend/e2e/smoke.py`，覆盖注册登录、核心页面巡检、画像保存、新增投递与移动端溢出检查：

```bash
python frontend/e2e/smoke.py
```

脚本依赖 Python Playwright 和已启动的前后端服务；可通过环境变量 `JOBPILOT_FE_URL`、`JOBPILOT_BROWSER_PATH` 指定前端地址与本机浏览器。
