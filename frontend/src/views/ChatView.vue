<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, MagicStick, Plus, Promotion } from '@element-plus/icons-vue'
import { streamAgent } from '@/api/agent'
import type { AgentRunResult, AgentStep } from '@/api/agent'
import {
  deleteConversation,
  getConversation,
  listConversations,
  type ConversationSummary,
  type MessageStep,
} from '@/api/conversation'

/** 界面里的一条消息。带 pending 的是「助手正在输入」的占位气泡 */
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
    icon: '🎯',
    title: '匹配我的简历',
    desc: '对照求职画像，分析岗位优势与差距',
    prompt: '帮我分析当前求职画像和目标岗位的匹配度，给出优势与差距，并推荐适合我的岗位方向。',
  },
  {
    icon: '📋',
    title: '记录一次投递',
    desc: '把新机会同步进投递看板',
    prompt: '帮我记录一条新的投递：',
  },
  {
    icon: '🎤',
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
        // 与同步路径一致：移除「正在输入」气泡，保留用户消息便于重试
        items.value = items.value.filter((i) => i.key !== pendingKey)
      },
    })
  } catch {
    if (!gotDone) {
      items.value = items.value.filter((i) => i.key !== pendingKey)
    }
  } finally {
    // 兜底：若流关闭但未收到 done，避免留下永久 pending 气泡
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
    <!-- 左：会话列表 -->
    <aside class="sidebar">
      <div class="sidebar-head">
        <div>
          <span class="sidebar-eyebrow">WORKSPACE</span>
          <h2>对话</h2>
        </div>
        <span class="conv-count">{{ conversations.length }}</span>
      </div>

      <el-button class="new-btn" type="primary" :icon="Plus" @click="newChat">新会话</el-button>

      <el-scrollbar class="conv-scroll">
        <div
          v-for="conv in conversations"
          :key="conv.id"
          class="conv"
          :class="{ active: conv.id === activeId }"
          @click="selectConversation(conv.id)"
        >
          <span class="conv-dot" aria-hidden="true"></span>
          <span class="conv-title">{{ conv.title }}</span>
          <el-icon class="conv-del" @click.stop="removeConversation(conv.id)"><Delete /></el-icon>
        </div>
        <div v-if="conversations.length === 0" class="conv-empty">
          <span class="conv-empty-icon">💬</span>
          <p>还没有会话</p>
          <span>在右侧输入问题开始第一次对话</span>
        </div>
      </el-scrollbar>

      <div class="sidebar-foot">
        <span class="foot-dot" aria-hidden="true"></span>
        会话自动保存到你的账号
      </div>
    </aside>

    <!-- 右：消息区 + 输入框 -->
    <section class="thread">
      <header class="thread-head">
        <div class="thread-title">
          <span class="ai-orb"><el-icon><MagicStick /></el-icon></span>
          <div>
            <strong>JobPilot 求职助手</strong>
            <span><i class="live-dot" aria-hidden="true"></i>Multi-Agent · 工具调用 · 人工审批</span>
          </div>
        </div>
        <div class="head-chips">
          <span class="head-chip">14 个工具</span>
          <span class="head-chip">HITL</span>
        </div>
      </header>

      <div ref="threadRef" v-loading="loadingThread" class="messages">
        <div v-if="items.length === 0" class="welcome">
          <span class="welcome-orb"><el-icon><MagicStick /></el-icon></span>
          <h2>今天想让 Agent 帮你做什么？</h2>
          <p>贴一段 JD、问简历、记录投递，或者直接说「帮我找适合我的岗位」。</p>
          <div class="starter-grid">
            <button
              v-for="s in STARTERS"
              :key="s.title"
              type="button"
              class="starter-card"
              @click="useStarter(s.prompt)"
            >
              <span class="starter-icon">{{ s.icon }}</span>
              <strong>{{ s.title }}</strong>
              <span>{{ s.desc }}</span>
            </button>
          </div>
          <div class="welcome-hints">
            <span>简历解析</span>
            <span>岗位匹配</span>
            <span>面经问答</span>
            <span>投递跟进</span>
          </div>
        </div>

        <div v-for="item in items" :key="item.key" class="msg" :class="item.role.toLowerCase()">
          <div class="msg-avatar">{{ item.role === 'USER' ? '我' : '✦' }}</div>
          <div class="msg-body">
            <div class="msg-role">{{ item.role === 'USER' ? '你' : 'JobPilot' }}</div>
            <div class="bubble">
              <template v-if="item.pending">
                <span v-if="!item.content" class="typing">正在思考…</span>
                <template v-else>{{ item.content }}<span class="stream-cursor">▍</span></template>
              </template>
              <template v-else>{{ item.content }}</template>
            </div>

            <!-- 工具调用摘要 -->
            <el-collapse v-if="item.steps && item.steps.length" class="steps">
              <el-collapse-item :title="`工具调用（${item.steps.length}）`">
                <div v-for="(s, i) in item.steps" :key="i" class="step">
                  <span class="step-kind">{{ s.kind }}</span>
                  <span class="step-name">{{ s.name }}</span>
                  <el-tag size="small" :type="s.status === 'ok' ? 'success' : 'warning'">{{ s.status }}</el-tag>
                  <span v-if="s.summary" class="step-summary">{{ s.summary }}</span>
                </div>
              </el-collapse-item>
            </el-collapse>

            <!-- HITL：产生了待审批草稿 -->
            <el-alert
              v-if="item.draftIds && item.draftIds.length"
              class="draft"
              type="warning"
              :closable="false"
              show-icon
              :title="`已生成 ${item.draftIds.length} 个待审批草稿`"
            >
              <template #default>
                <div class="draft-hint">
                  <span>副作用尚未执行，审批通过后才会写入。</span>
                  <el-button link type="primary" @click="$router.push({ name: 'approvals' })">
                    去审批中心 →
                  </el-button>
                </div>
              </template>
            </el-alert>
          </div>
        </div>
      </div>

      <div class="composer-wrap">
        <div class="composer">
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            placeholder="输入问题，或粘贴一段 JD…（Enter 发送，Shift+Enter 换行）"
            @keydown.enter.exact.prevent="send"
          />
          <el-button
            type="primary"
            :icon="Promotion"
            :loading="sending"
            class="send-btn"
            @click="send"
          >
            发送
          </el-button>
        </div>
        <div class="composer-hint">
          <span>Enter 发送 · Shift + Enter 换行</span>
          <span>工具写入前会先请求你的审批</span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.chat {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 16px;
}

/* ── 侧栏 ─────────────────────────────────────────────── */
.sidebar {
  display: flex;
  flex-direction: column;
  width: 264px;
  flex-shrink: 0;
  padding: 16px 12px 12px;
  border: 1px solid rgba(226, 232, 240, 0.88);
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 18px 44px -28px rgba(30, 64, 175, 0.25);
}

.sidebar-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  padding: 2px 8px 12px;
}

.sidebar-eyebrow {
  display: block;
  margin-bottom: 4px;
  color: #2563eb;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.14em;
}

.sidebar-head h2 {
  margin: 0;
  color: #0f172a;
  font-size: 18px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.conv-count {
  display: inline-grid;
  place-items: center;
  min-width: 24px;
  height: 24px;
  padding: 0 7px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 11.5px;
  font-weight: 700;
}

.new-btn {
  width: 100%;
  height: 40px;
  margin-bottom: 12px;
  border-radius: 12px;
}

.conv-scroll {
  flex: 1;
  min-height: 0;
}

.conv {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 3px;
  padding: 10px 11px;
  border-radius: 12px;
  cursor: pointer;
  color: #475569;
  font-size: 13px;
  font-weight: 500;
  transition: background 0.16s ease, color 0.16s ease;
}

.conv:hover {
  background: #f8fafc;
  color: #0f172a;
}

.conv.active {
  background: linear-gradient(135deg, #eff6ff, #eef2ff);
  color: #1d4ed8;
  font-weight: 600;
}

.conv-dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  border-radius: 50%;
  background: #cbd5e1;
}

.conv.active .conv-dot {
  background: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.14);
}

.conv-title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv-del {
  flex-shrink: 0;
  color: #94a3b8;
  opacity: 0;
  transition: opacity 0.16s ease, color 0.16s ease;
}

.conv:hover .conv-del,
.conv.active .conv-del {
  opacity: 1;
}

.conv-del:hover {
  color: #ef4444;
}

.conv-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 36px 12px;
  color: #94a3b8;
  text-align: center;
}

.conv-empty-icon {
  font-size: 24px;
  margin-bottom: 8px;
}

.conv-empty p {
  margin: 0 0 4px;
  color: #64748b;
  font-size: 13px;
  font-weight: 600;
}

.conv-empty span:last-child {
  font-size: 11.5px;
  line-height: 1.5;
}

.sidebar-foot {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 8px;
  padding: 10px 8px 2px;
  border-top: 1px solid #f1f5f9;
  color: #94a3b8;
  font-size: 11px;
}

.foot-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #34d399;
}

/* ── 主对话区 ─────────────────────────────────────────── */
.thread {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid rgba(226, 232, 240, 0.88);
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.95);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 18px 44px -28px rgba(30, 64, 175, 0.25);
}

.thread-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  padding: 14px 20px;
  border-bottom: 1px solid #eef2f7;
  background: linear-gradient(180deg, #ffffff 0%, #fbfdff 100%);
}

.thread-title {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.ai-orb {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 12px;
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  color: #fff;
  font-size: 18px;
  box-shadow: 0 8px 16px -8px rgba(37, 99, 235, 0.6), inset 0 1px 0 rgba(255, 255, 255, 0.28);
}

.thread-title strong {
  display: block;
  color: #0f172a;
  font-size: 14.5px;
  font-weight: 700;
}

.thread-title span:not(.ai-orb) {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
  color: #64748b;
  font-size: 11.5px;
}

.live-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.14);
}

.head-chips {
  display: flex;
  gap: 6px;
}

.head-chip {
  padding: 4px 10px;
  border: 1px solid #e2e8f0;
  border-radius: 999px;
  background: #f8fafc;
  color: #475569;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 24px 28px;
  background: linear-gradient(180deg, #fbfdff 0%, #ffffff 22%);
}

/* ── 空态 ─────────────────────────────────────────────── */
.welcome {
  display: flex;
  flex-direction: column;
  align-items: center;
  max-width: 700px;
  margin: 0 auto;
  padding: 34px 0 12px;
  text-align: center;
}

.welcome-orb {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  border-radius: 18px;
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  color: #fff;
  font-size: 26px;
  box-shadow: 0 16px 30px -14px rgba(37, 99, 235, 0.7), inset 0 1px 0 rgba(255, 255, 255, 0.3);
}

.welcome h2 {
  margin: 18px 0 0;
  color: #0f172a;
  font-size: 23px;
  font-weight: 800;
  letter-spacing: -0.03em;
}

.welcome > p {
  max-width: 34em;
  margin: 9px 0 0;
  color: #64748b;
  font-size: 13.5px;
  line-height: 1.7;
}

.starter-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 11px;
  width: 100%;
  margin-top: 24px;
}

.starter-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 15px;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  background: #fff;
  color: #334155;
  text-align: left;
  cursor: pointer;
  font-family: inherit;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
  transition: transform 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}

.starter-card:hover {
  border-color: #93c5fd;
  box-shadow: 0 14px 26px -18px rgba(37, 99, 235, 0.45);
  transform: translateY(-2px);
}

.starter-icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  margin-bottom: 4px;
  border-radius: 10px;
  background: #eff6ff;
  font-size: 16px;
}

.starter-card strong {
  color: #0f172a;
  font-size: 13px;
  font-weight: 700;
}

.starter-card > span:last-child {
  color: #64748b;
  font-size: 11.5px;
  line-height: 1.5;
}

.welcome-hints {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 7px;
  margin-top: 20px;
}

.welcome-hints span {
  padding: 4px 11px;
  border: 1px solid #e2e8f0;
  border-radius: 999px;
  background: #f8fafc;
  color: #64748b;
  font-size: 11px;
  font-weight: 500;
}

/* ── 消息气泡 ─────────────────────────────────────────── */
.msg {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  margin-bottom: 20px;
}

.msg.user {
  flex-direction: row-reverse;
}

.msg-avatar {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 11px;
  font-size: 12px;
  font-weight: 700;
}

.msg.assistant .msg-avatar {
  background: linear-gradient(145deg, #0f172a, #1e3a8a);
  color: #bfdbfe;
  box-shadow: 0 6px 14px -8px rgba(15, 23, 42, 0.5);
}

.msg.user .msg-avatar {
  background: linear-gradient(145deg, #2563eb, #4f46e5);
  color: #fff;
  box-shadow: 0 6px 14px -8px rgba(37, 99, 235, 0.55);
}

.msg-body {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 0;
  max-width: min(78%, 720px);
}

.msg.user .msg-body {
  align-items: flex-end;
}

.msg-role {
  margin-bottom: 5px;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 600;
}

.bubble {
  padding: 12px 15px;
  border-radius: 16px;
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.72;
  font-size: 14px;
}

.msg.user .bubble {
  border-top-right-radius: 5px;
  background: linear-gradient(135deg, #2563eb, #4f46e5);
  color: #fff;
  box-shadow: 0 10px 20px -14px rgba(37, 99, 235, 0.75);
}

.msg.assistant .bubble {
  border: 1px solid #e8eef7;
  border-top-left-radius: 5px;
  background: #fff;
  color: #1e293b;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 10px 24px -22px rgba(15, 23, 42, 0.35);
}

.typing {
  color: #64748b;
}

.stream-cursor {
  color: #2563eb;
  animation: stream-blink 1s steps(2, start) infinite;
}

@keyframes stream-blink {
  to {
    visibility: hidden;
  }
}

.steps {
  width: 100%;
  max-width: 100%;
  margin-top: 6px;
}

.steps :deep(.el-collapse-item__header) {
  height: 34px;
  line-height: 34px;
  color: #64748b;
  font-size: 12px;
  font-weight: 600;
}

.steps :deep(.el-collapse-item__wrap) {
  border: none;
}

.steps :deep(.el-collapse-item__content) {
  padding: 6px 10px 10px;
  border: 1px solid #eef2f7;
  border-radius: 10px;
  background: #f8fafc;
}

.step {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 3px 0;
  color: #64748b;
  font-size: 12px;
}

.step-kind {
  color: #94a3b8;
  font-family: Consolas, monospace;
}

.step-name {
  color: #1e293b;
  font-weight: 600;
}

.step-summary {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.draft {
  width: 100%;
  max-width: 100%;
  margin-top: 8px;
}

.draft-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

/* ── 输入区 ───────────────────────────────────────────── */
.composer-wrap {
  flex-shrink: 0;
  padding: 10px 20px 14px;
  border-top: 1px solid #eef2f7;
  background: #fff;
}

.composer {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 8px 8px 8px 10px;
  border: 1px solid #dbe4f0;
  border-radius: 18px;
  background: #f8fafc;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
  transition: border-color 0.16s ease, box-shadow 0.16s ease, background 0.16s ease;
}

.composer:focus-within {
  border-color: #93c5fd;
  background: #fff;
  box-shadow: 0 0 0 4px rgba(37, 99, 235, 0.09), 0 12px 26px -20px rgba(30, 64, 175, 0.35);
}

.composer :deep(.el-textarea__inner) {
  min-height: 72px !important;
  padding: 9px 10px;
  border: none;
  background: transparent;
  box-shadow: none;
  font-size: 14px;
  line-height: 1.6;
}

.composer :deep(.el-textarea__inner:focus) {
  box-shadow: none;
}

.send-btn {
  height: 44px;
  padding: 0 18px;
  border-radius: 12px;
  flex-shrink: 0;
}

.composer-hint {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 6px 0;
  color: #94a3b8;
  font-size: 11px;
}

@media (max-width: 960px) {
  .sidebar {
    width: 220px;
  }
  .starter-grid {
    grid-template-columns: 1fr;
  }
  .welcome {
    padding-top: 18px;
  }
}

@media (max-width: 760px) {
  .chat {
    flex-direction: column;
    min-height: 70vh;
  }
  .sidebar {
    width: 100%;
    max-height: none;
    padding: 12px;
  }
  .sidebar-head {
    padding: 0 4px 10px;
  }
  .conv-scroll {
    max-height: 140px;
  }
  .conv-empty {
    flex-direction: row;
    justify-content: center;
    gap: 6px;
    padding: 8px 6px;
  }
  .conv-empty-icon,
  .conv-empty span:last-child {
    display: none;
  }
  .sidebar-foot {
    display: none;
  }
  .messages {
    padding: 18px 14px;
  }
  .msg-body {
    max-width: 86%;
  }
  .head-chips {
    display: none;
  }
  .composer-wrap {
    padding: 10px 12px;
  }
  .composer-hint span:last-child {
    display: none;
  }
}
</style>
