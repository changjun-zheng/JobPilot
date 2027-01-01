<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Aim, ArrowRight, Compass, EditPen, Microphone, Top } from '@element-plus/icons-vue'
import { streamAgent, listAgents, type AgentInfo } from '@/api/agent'
import type { AgentRunResult, AgentStep } from '@/api/agent'
import {
  deleteConversation,
  getConversation,
  listConversations,
  type ConversationSummary,
  type MessageStep,
} from '@/api/conversation'

/** 界面里的一条消息。带 pending 的是「助手正在输入」的占位 */
interface ChatItem {
  key: string
  role: 'USER' | 'ASSISTANT'
  content: string
  steps?: MessageStep[]
  draftIds?: string[]
  pending?: boolean
}

/** 空态入口：第一个是主入口，占满一行；其余两两成对 */
const STARTERS = [
  {
    title: '匹配我的简历',
    desc: '对照求职画像，分析岗位优势与差距',
    prompt: '帮我分析当前求职画像和目标岗位的匹配度，给出优势与差距，并推荐适合我的岗位方向。',
    icon: Aim,
    primary: true,
  },
  {
    title: '找适合我的岗位',
    desc: '结合画像与目标方向给出建议',
    prompt: '帮我找适合我的岗位',
    icon: Compass,
  },
  {
    title: '记录一次投递',
    desc: '把新机会同步进投递看板',
    prompt: '帮我记录一条新的投递：',
    icon: EditPen,
  },
  {
    title: '准备面试问题',
    desc: '基于简历与目标岗位生成追问',
    prompt: '根据我的简历和目标岗位，给我出 5 道项目深挖面试题，并提示回答要点。',
    icon: Microphone,
  },
]

const conversations = ref<ConversationSummary[]>([])
const activeId = ref<string | null>(null)
const items = ref<ChatItem[]>([])
const input = ref('')
const sending = ref(false)
const loadingThread = ref(false)

/** 新会话可选的 Agent（来自 GET /api/v1/agents）；auto = 交服务端按首轮意图自动选 */
const agents = ref<AgentInfo[]>([])
const agentId = ref('auto')

const threadRef = ref<HTMLElement>()

const threadTitle = computed(
  () => conversations.value.find((c) => c.id === activeId.value)?.title ?? '新对话',
)

async function scrollToBottom() {
  await nextTick()
  const el = threadRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

async function loadConversations() {
  conversations.value = await listConversations().catch(() => [])
}

onMounted(async () => {
  await loadConversations()
  // 默认打开最近一个会话；没有历史则停在「新会话」空态
  if (conversations.value.length > 0) {
    await selectConversation(conversations.value[0]!.id)
  }
  void listAgents()
    .then((list) => {
      agents.value = list
    })
    .catch(() => {
      /* 拿不到 Agent 目录时保持「自动判断」 */
    })
})

async function selectConversation(id: string) {
  if (sending.value) return
  loadingThread.value = true
  activeId.value = id
  try {
    const detail = await getConversation(id)
    items.value = detail.messages.map((m) => ({
      key: m.id,
      role: m.role,
      content: m.content,
      steps: m.steps,
    }))
    await scrollToBottom()
  } catch {
    /* 拦截器已提示（如 404） */
  } finally {
    loadingThread.value = false
  }
}

function newChat() {
  if (sending.value) return
  activeId.value = null
  items.value = []
  agentId.value = 'auto'
}

function useStarter(prompt: string) {
  input.value = prompt
}

async function removeConversation(id: string) {
  try {
    await ElMessageBox.confirm('删除该会话及其全部消息？此操作不可恢复。', '删除会话', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deleteConversation(id)
    ElMessage.success('已删除')
    if (activeId.value === id) {
      newChat()
    }
    await loadConversations()
  } catch {
    /* 拦截器已提示 */
  }
}

function patchItem(key: string, patch: Partial<ChatItem>) {
  const idx = items.value.findIndex((i) => i.key === key)
  if (idx >= 0) {
    items.value[idx] = { ...items.value[idx]!, ...patch }
  }
}

async function send() {
  const text = input.value.trim()
  if (!text || sending.value) return

  items.value.push({ key: `u-${Date.now()}`, role: 'USER', content: text })
  input.value = ''
  sending.value = true
  const pendingKey = `a-${Date.now()}`
  items.value.push({ key: pendingKey, role: 'ASSISTANT', content: '', pending: true })
  await scrollToBottom()

  let streamed = ''
  let streamedSteps: AgentStep[] = []
  let gotDone = false

  try {
    // agentId 只在首轮（新会话）传：会话一旦建立就跟随服务端的会话绑定
    await streamAgent(
      text,
      activeId.value ?? undefined,
      {
      onStart: (start) => {
        if (start.conversationId) {
          activeId.value = start.conversationId
        }
      },
      onDelta: (chunk) => {
        streamed += chunk
        patchItem(pendingKey, { content: streamed })
        void scrollToBottom()
      },
      onStep: (step) => {
        streamedSteps = [...streamedSteps, step]
        patchItem(pendingKey, { steps: streamedSteps })
        void scrollToBottom()
      },
      onDone: (result: AgentRunResult) => {
        gotDone = true
        if (result.conversationId) {
          activeId.value = result.conversationId
        }
        patchItem(pendingKey, {
          content: result.answer || streamed,
          steps: result.steps.length ? result.steps : streamedSteps,
          draftIds: result.draftIds,
          pending: false,
        })
        // done 后刷新左侧会话列表（新会话标题/更新时间来自服务端持久化结果）
        void loadConversations()
      },
      onError: (err) => {
        ElMessage.error(err.message || '生成失败，请稍后重试')
        // 与同步路径一致：移除「正在输入」占位，保留用户消息便于重试
        items.value = items.value.filter((i) => i.key !== pendingKey)
      },
      },
      undefined,
      activeId.value ? undefined : agentId.value === 'auto' ? undefined : agentId.value,
    )
  } catch {
    if (!gotDone) {
      items.value = items.value.filter((i) => i.key !== pendingKey)
    }
  } finally {
    // 兜底：若流关闭但未收到 done，避免留下永久 pending 占位
    if (!gotDone) {
      const stillPending = items.value.find((i) => i.key === pendingKey && i.pending)
      if (stillPending) {
        items.value = items.value.filter((i) => i.key !== pendingKey)
      }
    }
    sending.value = false
    await scrollToBottom()
  }
}
</script>

<template>
  <div class="chat">
    <aside class="conv-pane" aria-label="会话列表">
      <div class="conv-head">
        <h2>对话</h2>
        <el-button size="small" :disabled="sending" @click="newChat">新会话</el-button>
      </div>

      <div class="conv-list">
        <div
          v-for="conv in conversations"
          :key="conv.id"
          class="conv"
          :class="{ active: conv.id === activeId }"
        >
          <button type="button" class="conv-title" @click="selectConversation(conv.id)">
            {{ conv.title }}
          </button>
          <button
            type="button"
            class="conv-del"
            :disabled="sending"
            @click="removeConversation(conv.id)"
          >
            删除
          </button>
        </div>
        <p v-if="conversations.length === 0" class="conv-empty">还没有会话</p>
      </div>

      <p class="conv-foot">会话自动保存到你的账号</p>
    </aside>

    <section class="thread">
      <header class="thread-head">
        <h1 class="thread-title">{{ threadTitle }}</h1>
        <el-select
          v-if="!activeId && agents.length > 1"
          v-model="agentId"
          class="agent-select"
          size="small"
          aria-label="选择助手"
        >
          <el-option value="auto" label="自动判断助手" />
          <el-option v-for="a in agents" :key="a.id" :value="a.id" :label="a.displayName" />
        </el-select>
      </header>

      <div ref="threadRef" v-loading="loadingThread" class="messages">
        <div class="messages-inner">
          <div v-if="items.length === 0" class="welcome">
            <h2>从一件具体的事开始</h2>
            <p class="welcome-desc">贴一段 JD、问简历、记录一次投递，或者直接说「帮我找适合我的岗位」。</p>
            <div class="starters">
              <button
                v-for="s in STARTERS"
                :key="s.title"
                type="button"
                class="starter"
                :class="{ primary: s.primary }"
                @click="useStarter(s.prompt)"
              >
                <span class="starter-icon" aria-hidden="true">
                  <el-icon><component :is="s.icon" /></el-icon>
                </span>
                <span class="starter-text">
                  <strong>{{ s.title }}</strong>
                  <span>{{ s.desc }}</span>
                </span>
                <el-icon class="starter-arrow" aria-hidden="true"><ArrowRight /></el-icon>
              </button>
            </div>
          </div>

          <div v-else class="exchange">
            <div v-for="item in items" :key="item.key" class="turn" :class="item.role.toLowerCase()">
              <span class="turn-label">{{ item.role === 'USER' ? '你' : 'JobPilot' }}</span>
              <div class="bubble">
                <div class="turn-text" :class="{ 'is-pending': item.pending && !item.content }">
                  <template v-if="item.pending">
                    <template v-if="!item.content">正在思考…</template>
                    <template v-else>{{ item.content }}<span class="stream-cursor" aria-hidden="true"></span></template>
                  </template>
                  <template v-else>{{ item.content }}</template>
                </div>

                <details v-if="item.steps && item.steps.length" class="steps">
                  <summary>工具调用 · {{ item.steps.length }} 步</summary>
                  <div class="step-list">
                    <div v-for="(s, i) in item.steps" :key="i" class="step">
                      <span class="status" :class="s.status === 'ok' ? 'ok' : 'warn'">
                        {{ s.status === 'ok' ? '成功' : '失败' }}
                      </span>
                      <span class="step-name">{{ s.name }}</span>
                      <span v-if="s.summary" class="step-summary">{{ s.summary }}</span>
                    </div>
                  </div>
                </details>

                <div v-if="item.draftIds && item.draftIds.length" class="draft-note">
                  <span><strong>已生成 {{ item.draftIds.length }} 个待审批草稿。</strong>通过后才会写入。</span>
                  <router-link class="inline-link" :to="{ name: 'approvals' }">前往审批中心</router-link>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="composer-area">
        <div class="composer">
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            placeholder="输入问题，或粘贴一段 JD…"
            @keydown.enter.exact.prevent="send"
          />
          <div class="composer-foot">
            <span class="composer-hint">Enter 发送 · Shift + Enter 换行</span>
            <el-button type="primary" :loading="sending" @click="send">
              <el-icon v-if="!sending"><Top /></el-icon>
              发送
            </el-button>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.chat {
  display: grid;
  grid-template-columns: 264px minmax(0, 1fr);
  height: 100%;
  overflow: hidden;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: var(--shadow-card);
}

/* ── 会话列表 ─────────────────────────────────────────── */

.conv-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid var(--border);
  background: var(--surface-2);
}

.conv-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 12px 10px 16px;
}

.conv-head h2 {
  font-size: 14.5px;
  font-weight: 600;
}

.conv-list {
  flex: 1;
  min-height: 0;
  padding: 0 8px 8px;
  overflow-y: auto;
}

.conv {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 38px;
  padding: 0 4px 0 10px;
  border-radius: 10px;
  transition: background-color 0.12s ease, box-shadow 0.12s ease;
}

.conv:hover {
  background: rgba(15, 23, 42, 0.04);
}

.conv.active {
  background: var(--surface);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.06), 0 0 0 1px rgba(15, 23, 42, 0.05);
}

.conv-title {
  flex: 1;
  min-width: 0;
  padding: 0;
  border: none;
  background: none;
  color: var(--text-2);
  font-size: 13.5px;
  text-align: left;
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv.active .conv-title {
  color: var(--accent-strong);
  font-weight: 600;
}

.conv-del {
  flex-shrink: 0;
  padding: 2px 6px;
  border: none;
  border-radius: var(--radius-sm);
  background: none;
  color: var(--text-3);
  font-size: 12px;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.12s ease, color 0.12s ease;
}

.conv:hover .conv-del,
.conv-del:focus-visible {
  opacity: 1;
}

.conv-del:hover {
  color: var(--danger);
}

.conv-del:disabled {
  cursor: not-allowed;
}

.conv-empty {
  padding: 12px 10px;
  color: var(--text-3);
  font-size: 12.5px;
}

.conv-foot {
  padding: 10px 16px 14px;
  border-top: 1px solid var(--border);
  color: var(--text-3);
  font-size: 12px;
}

/* ── 线程 ─────────────────────────────────────────────── */

.thread {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.thread-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  min-height: 52px;
  padding: 0 24px;
  border-bottom: 1px solid var(--border);
}

.agent-select {
  width: 168px;
  flex-shrink: 0;
}

.thread-title {
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.messages {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  padding: 28px 24px 20px;
  overflow-y: auto;
}

.messages-inner {
  display: flex;
  flex: 1;
  flex-direction: column;
  width: 100%;
  max-width: 820px;
  margin: 0 auto;
}

/* ── 空态 ─────────────────────────────────────────────── */

/* 空态在消息区垂直居中；有消息时按正常流从上往下排 */
.welcome {
  margin: auto 0;
}

.welcome h2 {
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.welcome-desc {
  max-width: 52ch;
  margin-top: 10px;
  color: var(--text-2);
  font-size: 14.5px;
  line-height: 1.7;
}

.starters {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 28px;
}

.starter {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: var(--surface);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.14s ease, box-shadow 0.14s ease, transform 0.14s ease;
}

.starter:hover {
  border-color: var(--accent-border);
  box-shadow: 0 6px 16px -8px rgba(37, 99, 235, 0.3);
  transform: translateY(-1px);
}

.starter.primary {
  border-color: var(--accent-border);
  background: var(--accent-soft);
}

.starter-icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 20px;
}

.starter.primary .starter-icon {
  background: var(--surface);
}

.starter-text {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.starter-text strong {
  color: var(--text);
  font-size: 14.5px;
  font-weight: 600;
}

.starter-text span {
  color: var(--text-2);
  font-size: 13px;
}

.starter-arrow {
  flex-shrink: 0;
  color: var(--text-4);
  transition: transform 0.14s ease, color 0.14s ease;
}

.starter:hover .starter-arrow {
  color: var(--accent);
  transform: translateX(2px);
}

/* ── 输入区 ───────────────────────────────────────────── */

.composer-area {
  flex-shrink: 0;
  padding: 8px 24px 20px;
}

.composer-area .composer {
  max-width: 820px;
  margin: 0 auto;
}

/* ── 窄屏 ─────────────────────────────────────────────── */

@media (max-width: 1000px) {
  .chat {
    grid-template-columns: 1fr;
    height: auto;
    overflow: visible;
    border: none;
    border-radius: 0;
    box-shadow: none;
  }

  .conv-pane {
    border-right: none;
    border-bottom: 1px solid var(--border);
  }

  .conv-head {
    padding: 10px 12px 10px 16px;
  }

  .conv-list {
    max-height: 96px;
  }

  /* 没有会话时不占高度，把首屏留给对话本身 */
  .conv-empty {
    display: none;
  }

  .conv-list:has(.conv-empty) {
    display: none;
  }

  .conv-del {
    opacity: 1;
  }

  .conv-foot {
    display: none;
  }

  .thread {
    min-height: calc(100vh - 56px);
  }

  .thread-head {
    padding: 0 16px;
  }

  .messages {
    display: block;
    padding: 16px 16px 12px;
    overflow: visible;
  }

  .messages-inner {
    display: block;
  }

  .welcome {
    margin: 0;
  }

  .welcome h2 {
    font-size: 22px;
  }

  .welcome-desc {
    margin-top: 6px;
    font-size: 13.5px;
    line-height: 1.6;
  }

  .starters {
    gap: 10px;
    margin-top: 16px;
  }

  .starter {
    gap: 12px;
    padding: 12px 14px;
  }

  .starter-icon {
    width: 36px;
    height: 36px;
    font-size: 18px;
  }

  .composer-area {
    position: sticky;
    bottom: 0;
    padding: 10px 16px 14px;
    border-top: 1px solid var(--border);
    background: var(--surface);
  }
}

@media (max-width: 720px) {
  .starters {
    grid-template-columns: 1fr;
  }
}
</style>
