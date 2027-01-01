import { request } from './http'

export interface QuotaStatus {
  dailyLimit: number
  usedTokens: number
  remainingTokens: number
  date: string
  exceeded: boolean
}

/** 当前租户当日 token 配额与已用量 */
export function getQuota(): Promise<QuotaStatus> {
  return request<QuotaStatus>({ url: '/quota', method: 'get' })
}
