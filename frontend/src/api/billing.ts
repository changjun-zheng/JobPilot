import { request } from './http'

/** 与后端 BillingService.PlanView 一一对应 */
export interface PlanView {
  plan: string
  expiresAt: string | null
  active: boolean
  features: string[]
}

export function getPlan(): Promise<PlanView> {
  return request<PlanView>({ url: '/billing/plan', method: 'get' })
}

/** 演示兑换码：JOBPILOT-PRO-30 / JOBPILOT-PRO-365（不接支付渠道） */
export function redeemCode(code: string): Promise<PlanView> {
  return request<PlanView>({ url: '/billing/redeem', method: 'post', data: { code } })
}
