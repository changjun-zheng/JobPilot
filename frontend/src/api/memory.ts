import { request } from './http'

/** 与后端 MemoryController.MemoryResponse 一一对应 */
export interface MemoryItem {
  id: string
  type: string
  content: string
  source: string
  sourceDraftId: string | null
  confidence: number | null
  note: string | null
  status: string
  createdAt: string
  updatedAt: string
}

export function listMemories(params: { type?: string; status?: string; limit?: number } = {}): Promise<MemoryItem[]> {
  return request<MemoryItem[]>({ url: '/memories', method: 'get', params })
}

/** 部分更新：缺省字段 = 不修改；note 传空串 = 清空说明 */
export function updateMemory(
  id: string,
  patch: { content?: string; type?: string; note?: string; status?: string },
): Promise<MemoryItem> {
  return request<MemoryItem>({ url: `/memories/${id}`, method: 'patch', data: patch })
}

/** 硬删：记忆行移除，审批记录仍留在草稿上 */
export function deleteMemory(id: string): Promise<void> {
  return request<void>({ url: `/memories/${id}`, method: 'delete' })
}
