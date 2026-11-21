import { get, post, type Envelope } from './http'

/**
 * 权限审核。
 *
 * 权限项由应用启动时上报（`POST /iam/permissions/{appCode}/report`），
 * 新码进待审核，管理员确认后才出现在角色配置界面。
 *
 * 为什么要审核：上报是**代码行为**，一个 bug 可能上报一堆垃圾码。
 * 而权限码一旦分配给角色，清理很麻烦——你得先找出哪些角色挂了它。
 */

export interface PendingPermission {
  id: number
  appCode: string
  code: string
  label: string
  kind: 'MODULE' | 'PAGE' | 'ACTION' | 'DATA'
  parentCode: string | null
  sensitive: boolean
  status: string
  reportedAt: string
}

export const KIND_LABEL: Record<PendingPermission['kind'], string> = {
  MODULE: '分组',
  PAGE: '页面',
  ACTION: '动作',
  DATA: '数据范围',
}

export async function listPending(): Promise<PendingPermission[]> {
  return (await get<Envelope<PendingPermission[]>>('/iam/admin/permissions/pending')).data
}

export async function pendingCount(): Promise<number> {
  return (await get<Envelope<number>>('/iam/admin/permissions/pending/count')).data
}

/** @returns 实际通过/拒绝的条数 */
export async function approvePending(ids: number[]): Promise<number> {
  return (await post<Envelope<number>>('/iam/admin/permissions/pending/approve', { ids })).data
}

export async function rejectPending(ids: number[]): Promise<number> {
  return (await post<Envelope<number>>('/iam/admin/permissions/pending/reject', { ids })).data
}

export async function retirePermission(code: string): Promise<void> {
  await post<void>(`/iam/admin/permissions/${encodeURIComponent(code)}/retire`)
}
