import { get, type Envelope } from './http'

/**
 * 合并导航。
 *
 * 服务端已按当前用户的权限过滤——**前端不需要再过滤一遍**。
 * 这让「导航里有的」与「点进去能进的」用的是同一份判据；
 * 两者不一致的表现是"菜单里看得见，点进去被弹回"。
 */
export interface NavItem {
  label: string
  /** 浏览器里真实会访问的完整路径。可能是别的应用（如 /app/admin/models）。 */
  path: string
  permission?: string | null
  anyPermission?: string[]
}

export interface NavSection {
  /** 所属应用。iam 表示 IAM 自己 */
  appCode: string
  label: string
  items: NavItem[]
}

export async function listNav(): Promise<NavSection[]> {
  return (await get<Envelope<NavSection[]>>('/iam/admin/nav')).data
}

/**
 * 这一项是不是"跳到别的应用"。
 *
 * 用来决定渲染 {@code <a href>} 还是 {@code <RouterLink>}——
 * 后者会让 vue-router 接管，而那个路径不在 IAM 的路由表里，
 * 表现是页面空白但地址栏变了。这类错误很难在代码里看出来。
 */
export function isExternal(item: NavItem): boolean {
  return !item.path.startsWith('/iam/app/')
}
