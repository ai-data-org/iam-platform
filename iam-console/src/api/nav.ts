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
 * <h2>判据：用 appCode，不用路径前缀</h2>
 *
 * <p>最初用「不以 {@code /iam/app/} 开头就是外部」——那是错的：
 * IAM 自己的导航项给的是**相对路由路径**（{@code /admin/users}），
 * 因为 {@code <RouterLink :to>} 会自动加上 base {@code /iam/app/}。
 * 用前缀判的话所有 IAM 自己的项都会被当成外部链接。
 *
 * <p>而改用完整路径（{@code /iam/app/admin/users}）也不行：
 * {@code <RouterLink>} 会再拼一次 base，变成
 * {@code /iam/app/iam/app/admin/users}——实测踩到过，五个导航项全部 404。
 *
 * <p>所以判据是 <strong>{@code appCode}</strong>：它就是"这一项属于哪个应用"，
 * 不需要从路径里猜。
 *
 * <h2>两种渲染方式的区别</h2>
 *
 * <p>外部链接必须用 {@code <a href>}：{@code <RouterLink>} 会让 vue-router
 * 接管，而那个路径不在 IAM 的路由表里——表现是页面空白但地址栏变了。
 * 这类错误很难在代码里看出来。
 */
export function isExternal(appCode: string): boolean {
  return appCode !== 'iam'
}

/**
 * 把导航项解析成浏览器可访问的完整路径。
 *
 * @param appCode 该项所属应用，从 {@link NavSection} 拿
 *
 * <p>IAM 自己的项是相对路由路径（{@code /admin/users}），要拼上
 * {@code /iam/app} 才能直接访问；外部应用的项已经是完整路径。
 *
 * <p>只用于需要"整页跳转"的场景（如新标签页打开）。{@code <RouterLink>}
 * 自己会处理 base，不该用它。
 */
export function resolveHref(item: NavItem, appCode: string): string {
  return isExternal(appCode) ? item.path : `/iam/app${item.path}`
}
