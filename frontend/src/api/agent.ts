import { request } from './http'
import router from '@/router'
import { useAuthStore } from '@/stores/auth'

/** 一次 run 的逐步摘要（对应后端 AgentRunner.Step / AgentController.StepView） */
export interface AgentStep {
  iteration: number
  kind: string
  name: string
  durationMs: number
  status: string
  summary: string | null
}

export interface AgentRunResult {
  traceId: string
  conversationId: string
  /** 本轮实际使用的 Agent id（会话绑定值） */
  agentId?: string
  answer: string
  finishReason: string
  steps: AgentStep[]
  /** 待审批草稿 ID；非空表示本轮因 HITL 结束，副作用尚未执行 */
  draftIds: string[]
  guardrailEvents?: unknown[]
  citations?: unknown[]
}

export interface AgentStartEvent {
  traceId: string
  conversationId: string
  agentId: string
}

export interface AgentStreamError {
  code: string
  message: string
}

export interface AgentStreamHandlers {
  onStart?: (event: AgentStartEvent) => void
  onDelta?: (text: string) => void
  onStep?: (step: AgentStep) => void
  onDone?: (result: AgentRunResult) => void
  onError?: (error: AgentStreamError) => void
}

/**
 * 发起一次对话（同步，旧接口保持可用）。
 * 首轮不传 conversationId（服务端新建并返回），之后必须回传服务端给的 id。
 */
export function runAgent(message: string, conversationId?: string): Promise<AgentRunResult> {
  return request<AgentRunResult>({
    url: '/agent/run',
    method: 'post',
    data: { message, conversationId: conversationId ?? null },
  })
}

const API_BASE = (import.meta.env.VITE_API_BASE ?? '/api/v1').replace(/\/$/, '')

/** GET /api/v1/agents 的返回项（只含展示信息与工具名，不含 systemPrompt） */
export interface AgentInfo {
  id: string
  displayName: string
  description: string
  tools: string[]
}

export function listAgents(): Promise<AgentInfo[]> {
  return request<AgentInfo[]>({ url: '/agents', method: 'get' })
}

/**
 * 流式对话（P0-e）：用 fetch + ReadableStream 消费后端命名 SSE 事件
 * start / delta / step / done / error。
 *
 * 非 2xx（如入口护栏拦截、限流）由后端返回普通 JSON ApiResponse，这里统一转成 onError 回调；
 * 网络中断或流在 done/error 之前关闭也通过 onError 上报，不让异常泄漏到调用方。
 *
 * agentId 只在首轮（新会话）生效：服务端把它绑定到会话，之后跟随会话绑定。
 */
export async function streamAgent(
  message: string,
  conversationId: string | undefined,
  handlers: AgentStreamHandlers,
  signal?: AbortSignal,
  agentId?: string,
): Promise<void> {
  const token = useAuthStore().token
  let response: Response
  try {
    response = await fetch(`${API_BASE}/agent/run/stream`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify({ message, conversationId: conversationId ?? null, agentId: agentId ?? null }),
      signal,
    })
  } catch (e) {
    if (signal?.aborted) return
    handlers.onError?.({ code: 'NETWORK_ERROR', message: '网络异常，请检查连接后重试' })
    return
  }

  if (!response.ok) {
    let code = `HTTP_${response.status}`
    let msg = '请求失败，请稍后重试'
    try {
      const body = await response.json()
      if (body?.error?.code) code = body.error.code
      if (body?.error?.message) msg = body.error.message
    } catch {
      /* 非 JSON 错误响应，保留默认文案 */
    }
    if (response.status === 401) {
      useAuthStore().clear()
      msg = '登录已过期，请重新登录'
      router.push({ name: 'login' })
    }
    handlers.onError?.({ code, message: msg })
    return
  }
  if (!response.body) {
    handlers.onError?.({ code: 'STREAM_UNAVAILABLE', message: '当前浏览器不支持流式响应' })
    return
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let terminal = false

  const dispatch = (block: string) => {
    let event = 'message'
    const dataLines: string[] = []
    for (const rawLine of block.split('\n')) {
      if (!rawLine || rawLine.startsWith(':')) continue
      const colon = rawLine.indexOf(':')
      const field = colon >= 0 ? rawLine.slice(0, colon) : rawLine
      let value = colon >= 0 ? rawLine.slice(colon + 1) : ''
      if (value.startsWith(' ')) value = value.slice(1)
      if (field === 'event') event = value
      else if (field === 'data') dataLines.push(value)
    }
    if (dataLines.length === 0) return
    let payload: unknown
    try {
      payload = JSON.parse(dataLines.join('\n'))
    } catch {
      return
    }
    const data = (payload ?? {}) as Record<string, unknown>
    if (event === 'start') {
      handlers.onStart?.({
        traceId: String(data.traceId ?? ''),
        conversationId: String(data.conversationId ?? ''),
        agentId: String(data.agentId ?? ''),
      })
    } else if (event === 'delta') {
      if (typeof data.text === 'string' && data.text.length > 0) handlers.onDelta?.(data.text)
    } else if (event === 'step') {
      handlers.onStep?.({
        iteration: Number(data.iteration ?? 0),
        kind: String(data.kind ?? ''),
        name: String(data.name ?? ''),
        durationMs: Number(data.durationMs ?? 0),
        status: String(data.status ?? ''),
        summary: data.summary == null ? null : String(data.summary),
      })
    } else if (event === 'done') {
      terminal = true
      handlers.onDone?.({
        traceId: String(data.traceId ?? ''),
        conversationId: String(data.conversationId ?? ''),
        agentId: data.agentId == null ? undefined : String(data.agentId),
        answer: String(data.answer ?? ''),
        finishReason: String(data.finishReason ?? ''),
        steps: Array.isArray(data.steps) ? (data.steps as AgentStep[]) : [],
        draftIds: Array.isArray(data.draftIds) ? (data.draftIds as string[]) : [],
        guardrailEvents: Array.isArray(data.guardrailEvents) ? data.guardrailEvents : [],
        citations: Array.isArray(data.citations) ? data.citations : [],
      })
    } else if (event === 'error') {
      terminal = true
      handlers.onError?.({
        code: String(data.code ?? 'ERROR'),
        message: String(data.message ?? '生成失败，请稍后重试'),
      })
    }
  }

  const drain = () => {
    let idx: number
    while ((idx = buffer.indexOf('\n\n')) >= 0) {
      const block = buffer.slice(0, idx)
      buffer = buffer.slice(idx + 2)
      dispatch(block)
    }
  }

  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      buffer = buffer.replace(/\r\n/g, '\n').replace(/\r/g, '\n')
      drain()
      if (terminal) break
    }
    buffer += decoder.decode()
    if (!terminal) {
      buffer = buffer.replace(/\r\n/g, '\n').replace(/\r/g, '\n')
      drain()
      if (buffer.trim()) {
        dispatch(buffer)
        buffer = ''
      }
    }
    if (terminal) {
      try {
        await reader.cancel()
      } catch {
        /* 忽略取消流时的异常 */
      }
    }
  } catch {
    if (!signal?.aborted) {
      terminal = true
      handlers.onError?.({ code: 'STREAM_INTERRUPTED', message: '流式响应中断，请重试' })
    }
  }
  if (!terminal && !signal?.aborted) {
    handlers.onError?.({ code: 'STREAM_INTERRUPTED', message: '连接已关闭，请重试' })
  }
}

export interface ApprovalResult {
  draftId: string
  status: string
  resultRef: string | null
  writtenMemoryIds: string[]
}

export interface ApprovalSummary {
  draftId: string
  toolName: string
  status: string
  resultRef: string | null
  createdAt: string | null
}

export interface ApprovalCandidate {
  candidateId: string
  type: string
  content: string
  confidence: number | null
  note: string | null
}

export interface ApprovalDetail {
  draftId: string
  toolName: string
  status: string
  resultRef: string | null
  writtenMemoryIds: string[]
  candidates: ApprovalCandidate[]
}

/** 当前租户最近的审批草稿列表（审批中心） */
export function listApprovals(limit = 50): Promise<ApprovalSummary[]> {
  return request<ApprovalSummary[]>({ url: '/agent/approvals', method: 'get', params: { limit } })
}

export function getApproval(draftId: string): Promise<ApprovalDetail> {
  return request<ApprovalDetail>({ url: `/agent/approvals/${draftId}`, method: 'get' })
}

/** 拒绝草稿：只改状态，不产生任何副作用 */
export function rejectDraft(draftId: string): Promise<ApprovalDetail> {
  return request<ApprovalDetail>({ url: `/agent/approvals/${draftId}/reject`, method: 'post' })
}

/**
 * 审批草稿并执行副作用。
 * 批量草稿（如记忆候选）可带 selectedCandidateIds 做**部分审批**；不传即整批通过。
 */
export function approveDraft(draftId: string, selectedCandidateIds?: string[]): Promise<ApprovalResult> {
  return request<ApprovalResult>({
    url: `/agent/approvals/${draftId}/approve`,
    method: 'post',
    data: selectedCandidateIds ? { selectedCandidateIds } : {},
  })
}
