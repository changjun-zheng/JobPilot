import { request } from './http'

export type ApplicationStatus =
  | 'WISHLIST'
  | 'APPLIED'
  | 'SCREENING'
  | 'INTERVIEWING'
  | 'OFFER'
  | 'REJECTED'
  | 'WITHDRAWN'

export interface JobApplication {
  id: string
  company: string
  position: string
  status: ApplicationStatus
  appliedAt: string | null
  source: string | null
  jdDocumentId: string | null
  notes: string | null
  createdAt: string | null
  updatedAt: string | null
}

export interface ApplicationStats {
  total: number
  byStatus: Record<string, number>
}

export interface ApplicationPayload {
  company: string
  position: string
  status: ApplicationStatus
  appliedAt?: string | null
  source?: string | null
  jdDocumentId?: string | null
  notes?: string | null
}

export function listApplications(params?: {
  status?: string
  from?: string
  to?: string
  limit?: number
}): Promise<JobApplication[]> {
  return request<JobApplication[]>({ url: '/applications', method: 'get', params })
}

export function getApplication(id: string): Promise<JobApplication> {
  return request<JobApplication>({ url: `/applications/${id}`, method: 'get' })
}

export function createApplication(data: ApplicationPayload): Promise<JobApplication> {
  return request<JobApplication>({ url: '/applications', method: 'post', data })
}

export function updateApplication(
  id: string,
  data: Partial<ApplicationPayload>,
): Promise<JobApplication> {
  return request<JobApplication>({ url: `/applications/${id}`, method: 'patch', data })
}

export function deleteApplication(id: string): Promise<void> {
  return request<void>({ url: `/applications/${id}`, method: 'delete' })
}

export function getApplicationStats(params?: {
  from?: string
  to?: string
}): Promise<ApplicationStats> {
  return request<ApplicationStats>({ url: '/applications/stats', method: 'get', params })
}
