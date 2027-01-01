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
