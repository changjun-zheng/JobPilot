import { request } from './http'

export interface JobProfile {
  id: string | null
  headline: string | null
  targetRoles: string | null
  targetCities: string | null
  skills: string | null
  yearsExperience: number | null
  education: string | null
  summary: string | null
  resumeText: string | null
  createdAt: string | null
  updatedAt: string | null
}

export type JobProfilePayload = Omit<JobProfile, 'id' | 'createdAt' | 'updatedAt'>

export function getProfile(): Promise<JobProfile> {
  return request<JobProfile>({ url: '/profile', method: 'get' })
}

export function saveProfile(data: JobProfilePayload): Promise<JobProfile> {
  return request<JobProfile>({ url: '/profile', method: 'put', data })
}
