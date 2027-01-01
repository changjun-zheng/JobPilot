# JobPilot 前端

面向求职者的 JobPilot 前端（I-4）。Vue 3 + Vite + TypeScript + Element Plus 单页应用，独立于后端 Spring 应用。

## 技术栈

- **Vue 3**（`<script setup>` 单文件组件）+ **vue-router**（history 模式）+ **Pinia**（状态）
- **Vite** 构建；`@` 别名指向 `src/`
- **Element Plus** 组件库（全量注册，见 `src/main.ts`）
- **axios** 封装在 `src/api/http.ts`：注入 JWT、解包后端 `ApiResponse`、401 回登录页

## 开发

```bash
pnpm install
pnpm dev        # http://localhost:5173
pnpm build      # vue-tsc 类型检查 + 生产构建到 dist/
pnpm preview    # 预览构建产物
```

开发期 `vite.config.ts` 把 `/api` 代理到后端 `http://localhost:8080`（可用环境变量 `VITE_PROXY_TARGET` 改目标端口），前端代码统一写 `/api/v1/...`，不关心端口与跨域。

## 目录

```
src/
├── main.ts              应用入口：pinia + router + Element Plus + 字体
├── App.vue              根组件（仅 router-view）
├── router/index.ts      路由表 + 未登录守卫
├── stores/auth.ts       登录态（token 与邮箱存 localStorage）
├── nav.ts               导航项与分组（顶栏胶囊导航与抽屉共用）
├── api/http.ts          axios 实例 + 拦截器（JWT / 解包 / 401）
├── api/jobs.ts          岗位匹配诊断（POST /job-match）与平台职位（GET /jobs、GET /jobs/{id}）
├── api/memory.ts        长期记忆的查看 / 编辑 / 删除
├── api/billing.ts       订阅套餐与兑换码
├── style.css            视觉系统：设计 token、页面骨架原子类、Element Plus 覆盖
├── layouts/AppLayout.vue 应用外壳（白色顶栏 + 胶囊导航 + 账号下拉 + 页脚 + 悬浮助手入口）
├── components/NavMenu.vue 窄屏抽屉导航（分组 + 账号 / 退出）
├── composables/useMediaQuery.ts 窄屏结构切换
├── composables/useLogout.ts     退出登录（二次确认 → 清登录态 → 回登录页）
└── views/               页面：登录 / 对话 / 找岗位 / 岗位匹配 / 审批中心 / 投递看板 / 求职画像 / 面试模拟 / 知识库 / 长期记忆 / 账号
```

## 界面与验证

- 视觉取向：白色顶栏 + 胶囊导航、品牌蓝主操作、冷白底上的白色圆角卡片、深色页脚。不用渐变文字、发光、毛玻璃、表情符号和星光类图标；线性图标只出现在导航、入口与状态上。改样式先动 `src/style.css` 里的 token。
- 响应式：≤1100px 收起胶囊导航改用「菜单」抽屉，对话页改为整页滚动；≤720px 表格换成卡片列表。
- `e2e/smoke.py`：Playwright 冒烟（需后端可访问），用环境变量 `JOBPILOT_FE_URL`、`JOBPILOT_BROWSER_PATH`、`JOBPILOT_E2E_SHOTS` 指定前端地址、浏览器路径与截图目录。

## 当前状态

已就绪：路由 + 未登录守卫、状态、axios 封装、应用外壳，以及十一个页面——**登录**（注册 / 登录 → `/auth` → 存 token）、**对话**（会话列表 + 消息区 + 输入；流式接口 `/agent/run/stream` 用 `fetch + ReadableStream` 消费 `start/delta/step/done/error` 命名 SSE 事件：delta 打字机、step 实时更新工具步骤、done 收尾刷新会话列表、error 展示文案；新会话可在右上角选助手，默认交服务端按首轮意图自动选）、**找岗位**（平台职位列表：按关键词 / 岗位 / 公司筛选，查看 JD 原文弹窗，一键带着职位去做匹配诊断或模拟面试）、**岗位匹配**（粘贴 JD → `POST /job-match` → 命中 / 缺口技能、年限判断与基础匹配分；从「找岗位」带 `?job=` 进来自动预填公司、岗位名与 JD）、**审批中心**（待审批草稿：通过 / 拒绝 / 部分勾选）、**投递看板**（投递增删改 + 状态汇总）、**求职画像**、**面试模拟**（多轮追问 + 评估报告）、**知识库**（文档列表 + 导入 + 状态轮询 + 重建 / 删除）、**长期记忆**（按类型 / 状态筛选，编辑内容、类型、说明与状态，或删除）、**账号**（用量与配额、订阅套餐与兑换码、数据导出、注销账号）。以上均已用真实后端验证过契约。
