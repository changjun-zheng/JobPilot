import { request } from './http'

/** 与后端 JobMatchService.MatchReport 一一对应 */
export interface MatchReport {
  jobTitle: string | null
  requiredSkills: string[]
  matchedSkills: string[]
  missingSkills: string[]
  requiredYears: number | null
  profileYears: number | null
  experienceVerdict: string
  /** 0–100 的基础匹配分（规则比对，不是模型打分） */
  score: number
}

/**
 * 岗位匹配诊断：把 JD 与你的求职画像逐项比对。
 * 画像为空或 JD 为空时后端返回 400，提示文案由响应拦截器统一弹出。
 */
export function matchJob(payload: { jobTitle?: string; jobDescription: string }): Promise<MatchReport> {
  return request<MatchReport>({ url: '/job-match', method: 'post', data: payload })
}

// ── 平台职位（带 JD）：用户侧「找岗位」────────────────────────

/** 列表摘要（后端不带完整 JD，只给一段单行预览） */
export interface JobSummary {
  id: string
  companyId: string
  companyName: string
  companyTier: string
  title: string
  location: string | null
  excerpt: string
  createdAt: string | null
}

/** 职位详情（带 JD 原文，供「查看 JD」与「匹配诊断」预填） */
export interface JobDetail {
  id: string
  companyId: string
  companyName: string
  companyTier: string
  title: string
  location: string | null
  jobDescription: string
  createdAt: string | null
  updatedAt: string | null
}

/** 查在架职位：`q` 匹配职位名或公司名；`position` 是岗位字典名称；`companyId` 限定公司 */
export function listJobs(
  params: { q?: string; position?: string; companyId?: string; limit?: number } = {},
): Promise<JobSummary[]> {
  return request<JobSummary[]>({ url: '/jobs', method: 'get', params })
}

/** 职位详情；已下架或不存在返回 404 */
export function getJob(id: string): Promise<JobDetail> {
  return request<JobDetail>({ url: `/jobs/${id}`, method: 'get' })
}
