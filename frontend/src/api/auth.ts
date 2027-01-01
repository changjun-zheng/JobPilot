import { request } from './http'

/** 与后端 AuthController 的响应体一一对应 */
export interface TokenResponse {
  accessToken: string
}

export interface PrivacyNotice {
  version: string
  text: string
}

export function login(email: string, password: string): Promise<TokenResponse> {
  return request<TokenResponse>({
    url: '/auth/login',
    method: 'post',
    data: { email, password },
  })
}

/**
 * 注册。后端要求 privacyConsent 显式为 true（未同意会被 PRIVACY_CONSENT_REQUIRED 拒绝）；
 * UI 已在提交前确认用户勾选，这里直接置 true。
 */
export function register(email: string, password: string): Promise<TokenResponse> {
  return request<TokenResponse>({
    url: '/auth/register',
    method: 'post',
    data: { email, password, privacyConsent: true },
  })
}

/** 当期隐私政策与数据用途说明；注册前必须对用户可见 */
export function getPrivacyNotice(): Promise<PrivacyNotice> {
  return request<PrivacyNotice>({ url: '/auth/privacy-notice', method: 'get' })
}

/** 登出：服务端撤销当前令牌（jti 进 Redis 黑名单），原凭证立即失效 */
export function logout(): Promise<void> {
  return request<void>({ url: '/auth/logout', method: 'post' })
}

/** 注销结果：总删除行数 + 每张表删了多少 */
export interface DeleteAccountResult {
  userId: string
  totalRows: number
  deletedByTable: Record<string, number>
}

/**
 * 注销当前账号（不可逆）：删除账号与全部个人数据，并作废当前令牌。
 * 后端要求确认语逐字为「注销账号」且当前密码正确（两道确认都在服务端做）。
 */
export function deleteAccount(confirm: string, password: string): Promise<DeleteAccountResult> {
  return request<DeleteAccountResult>({
    url: '/account/delete',
    method: 'post',
    data: { confirm, password },
  })
}
