<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { streamAgent } from '@/api/agent'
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

const STARTERS = [
  {
    title: '匹配我的简历',
    desc: '对照求职画像，分析岗位优势与差距',
    prompt: '帮我分析当前求职画像和目标岗位的匹配度，给出优势与差距，并推荐适合我的岗位方向。',
  },
  {
    title: '记录一次投递',
    desc: '把新机会同步进投递看板',
    prompt: '帮我记录一条新的投递：',
  },
  {
    title: '准备面试问题',
    desc: '基于简历与目标岗位生成追问',
    prompt: '根据我的简历和目标岗位，给我出 5 道项目深挖面试题，并提示回答要点。',
  },
]

const conversations = ref<ConversationSummary[]>([])
const activeId = ref<string | null>(null)
const items = ref<ChatItem[]>([])
const input = ref('')
const sending = ref(false)
const loadingThread = ref(false)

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
    await streamAgent(text, activeId.value ?? undefined, {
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
    })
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
                @click="useStarter(s.prompt)"
              >
                <span class="starter-text">
                  <strong>{{ s.title }}</strong>
                  <span>{{ s.desc }}</span>
                </span>
                <span class="starter-arrow" aria-hidden="true">→</span>
              </button>
            </div>
          </div>

          <div v-else class="exchange">
            <div v-for="item in items" :key="item.key" class="turn" :class="item.role.toLowerCase()">
              <span class="turn-label">{{ item.role === 'USER' ? '你' : 'JobPilot' }}</span>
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
            <el-button type="primary" :loading="sending" @click="send">发送</el-button>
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
  padding: 16px 14px 10px 18px;
}

.conv-head h2 {
  font-size: 14px;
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
  height: 34px;
  padding: 0 4px 0 10px;
  border: 1px solid transparent;
  border-radius: var(--radius);
}

.conv:hover {
  background: rgba(23, 23, 26, 0.045);
}

.conv.active {
  border-color: var(--border);
  background: var(--surface);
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
  color: var(--text);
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
  padding: 10px 18px 14px;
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
  flex-shrink: 0;
  padding: 13px 24px;
  border-bottom: 1px solid var(--border);
}

.thread-title {
  font-size: 14.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.messages {
  flex: 1;
  min-height: 0;
  padding: 28px 24px 20px;
  overflow-y: auto;
}

.messages-inner {
  width: 100%;
  max-width: 760px;
  margin: 0 auto;
}

.welcome {
  padding-top: 5vh;
}

.welcome h2 {
  margin-top: 6px;
  font-size: 26px;
  font-weight: 600;
  letter-spacing: -0.02em;
}

.welcome-desc {
  max-width: 52ch;
  margin-top: 10px;
  color: var(--text-2);
  font-size: 14px;
  line-height: 1.7;
}

.starters {
  margin-top: 26px;
  border-top: 1px solid var(--border);
}

.starter {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  width: 100%;
  padding: 14px 6px;
  border: none;
  border-bottom: 1px solid var(--border);
  background: none;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.12s ease;
}

.starter:hover {
  background: var(--surface-2);
}

.starter-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.starter-text strong {
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
}

.starter-text span {
  color: var(--text-2);
  font-size: 13px;
}

.starter-arrow {
  color: var(--text-3);
  transition: transform 0.12s ease, color 0.12s ease;
}

.starter:hover .starter-arrow {
  color: var(--text);
  transform: translateX(2px);
}

.composer-area {
  flex-shrink: 0;
  padding: 12px 24px 20px;
}

.composer-area .composer {
  max-width: 760px;
  margin: 0 auto;
}

/* ── 窄屏 ─────────────────────────────────────────────── */

@media (max-width: 900px) {
  .chat {
    grid-template-columns: 1fr;
    height: auto;
  }

  .conv-pane {
    border-right: none;
    border-bottom: 1px solid var(--border);
  }

  .conv-list {
    max-height: 132px;
  }

  .conv-del {
    opacity: 1;
  }

  .conv-foot {
    display: none;
  }

  .thread {
    min-height: calc(100vh - 60px);
  }

  .thread-head {
    padding: 12px 16px;
  }

  .messages {
    padding: 20px 16px 16px;
    overflow: visible;
  }

  .welcome {
    padding-top: 2vh;
  }

  .welcome h2 {
    font-size: 22px;
  }

  .composer-area {
    position: sticky;
    bottom: 0;
    padding: 10px 16px 14px;
    background: var(--surface);
  }
}
</style>
