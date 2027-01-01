import { request } from './http'

// ── 认证 ──────────────────────────────────────────────────────

export function adminLogin(username: string, password: string): Promise<{ accessToken: string }> {
  return request({ url: '/admin/auth/login', method: 'post', data: { username, password } })
}

// ── 公司 / 岗位 ───────────────────────────────────────────────

export interface AdminCompany {
  id: string
  name: string
  tier: string
  industry: string | null
  tags: string | null
  status: 'ACTIVE' | 'ARCHIVED'
}

export interface AdminPosition {
  id: string
  name: string
}

/** 公司列表，**含已下架**（管理视角看全量） */
export function listCompanies(): Promise<AdminCompany[]> {
  return request({ url: '/admin/platform/companies', method: 'get' })
}

export function createCompany(data: {
  name: string
  tier: string
  industry?: string
  tags?: string
}): Promise<AdminCompany> {
  return request({ url: '/admin/platform/companies', method: 'post', data })
}

export function updateCompany(
  id: string,
  data: { name?: string; tier?: string; industry?: string; tags?: string },
): Promise<AdminCompany> {
  return request({ url: `/admin/platform/companies/${id}`, method: 'put', data })
}

export function archiveCompany(id: string): Promise<void> {
  return request({ url: `/admin/platform/companies/${id}/archive`, method: 'post' })
}

export function activateCompany(id: string): Promise<AdminCompany> {
  return request({ url: `/admin/platform/companies/${id}/activate`, method: 'post' })
}

export function listPositions(): Promise<AdminPosition[]> {
  return request({ url: '/admin/platform/positions', method: 'get' })
}

export function createPosition(name: string): Promise<AdminPosition> {
  return request({ url: '/admin/platform/positions', method: 'post', data: { name } })
}

export function companyPositions(id: string): Promise<string[]> {
  return request({ url: `/admin/platform/companies/${id}/positions`, method: 'get' })
}

export function attachPosition(companyId: string, positionId: string): Promise<void> {
  return request({ url: `/admin/platform/companies/${companyId}/positions/${positionId}`, method: 'put' })
}

export function detachPosition(companyId: string, positionId: string): Promise<void> {
  return request({
    url: `/admin/platform/companies/${companyId}/positions/${positionId}`,
    method: 'delete',
  })
}

// ── 平台职位（带 JD）────────────────────────────────────────

export interface AdminJob {
  id: string
  companyId: string
  companyName: string
  title: string
  location: string | null
  jobDescription: string
  status: 'ACTIVE' | 'ARCHIVED'
  createdAt: string | null
  updatedAt: string | null
}

/** 职位列表，**含已下架**；可按公司过滤 */
export function listJobs(companyId?: string): Promise<AdminJob[]> {
  return request({
    url: '/admin/platform/jobs',
    method: 'get',
    params: companyId ? { companyId } : {},
  })
}

export function createJob(data: {
  companyId: string
  title: string
  location?: string
  jobDescription: string
}): Promise<AdminJob> {
  return request({ url: '/admin/platform/jobs', method: 'post', data })
}

/** 部分更新：只传要改的字段；location 传空串表示清空 */
export function updateJob(
  id: string,
  data: { companyId?: string; title?: string; location?: string; jobDescription?: string },
): Promise<AdminJob> {
  return request({ url: `/admin/platform/jobs/${id}`, method: 'put', data })
}

export function archiveJob(id: string): Promise<void> {
  return request({ url: `/admin/platform/jobs/${id}/archive`, method: 'post' })
}

export function activateJob(id: string): Promise<AdminJob> {
  return request({ url: `/admin/platform/jobs/${id}/activate`, method: 'post' })
}

// ── 平台面经（文档）────────────────────────────────────────

export interface AdminDocument {
  id: string
  name: string
  docType: string
  tags: string | null
  sourceNote: string | null
  companyId: string | null
  status: string
  indexVersion: number | null
  chunkCount: number | null
  errorMessage: string | null
  createdAt: string | null
}

export function listDocuments(params: { status?: string; companyId?: string } = {}): Promise<
  AdminDocument[]
> {
  return request({ url: '/admin/platform/documents', method: 'get', params })
}

export function importDocument(data: {
  name: string
  docType: string
  companyId?: string
  tags?: string
  /** 来源/授权备注，**合规必填** */
  sourceNote: string
  content: string
}): Promise<AdminDocument> {
  return request({ url: '/admin/platform/documents', method: 'post', data })
}

export function reindexDocument(id: string): Promise<AdminDocument> {
  return request({ url: `/admin/platform/documents/${id}/reindex`, method: 'post' })
}

export function archiveDocument(id: string): Promise<void> {
  return request({ url: `/admin/platform/documents/${id}/archive`, method: 'post' })
}
