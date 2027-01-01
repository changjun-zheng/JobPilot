import { request } from './http'

export interface ExportedConversation {
  id: string
  title: string
  agentId: string | null
  summary: string | null
  createdAt: string | null
  updatedAt: string | null
  messages: { id: string; role: string; content: string; traceId: string | null; createdAt: string | null }[]
}

export interface UserDataExport {
  exportedAt: string
  userId: string
  applications: Record<string, unknown>[]
  memories: Record<string, unknown>[]
  conversations: ExportedConversation[]
}

/** 拉取当前租户的全部应用数据（JSON），由页面转成文件下载 */
export function exportMyData(): Promise<UserDataExport> {
  return request<UserDataExport>({ url: '/export', method: 'get' })
}
