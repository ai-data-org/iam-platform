import { del, get, post, put, type Envelope } from './http'

/**
 * 应用注册。
 *
 * 与 `admin.ts` 分开：那个文件已经承载了用户/组织/角色三块，
 * 再塞应用会让它变成"什么都有"的杂物间。
 */

export type AppType = 'WEB_APP' | 'SERVICE' | 'CHANNEL' | 'EMBED_HOST' | 'AGENT'

export interface AppView {
  id: number
  /** 权限码前缀。内置客户端是 `—`。创建后不可改。 */
  appCode: string
  name: string
  description: string | null
  /**
   * 用户从这里进入应用（站内路径，如 `/app/order`）。null = 没有独立入口。
   *
   * 它是**应用的属性**而不是平台常量：IAM 不再硬编码任何一个应用的地址，
   * 顶栏的「进入应用」完全由已注册应用驱动。
   */
  entryUrl: string | null
  appType: AppType
  /**
   * 可为 null：平台本体（IAM 自己）用会话登录，不走 OAuth 客户端。
   * 那类应用没有密钥可重置，也不能改类型。
   */
  clientId: string | null
  enabled: boolean
  owner: string | null
  createdAt: string | null
  /**
   * 由 `seedClients` 建的内置客户端。
   *
   * 不可编辑、不可删除，但**必须显示**——不显示的话管理员会以为
   * 「只有 2 个应用」，而实际有 5 个客户端在换令牌。
   */
  builtin: boolean
  roleCount: number
  /** 回调地址。类型不需要时为空串。存在客户端里，不在 iam_app 表里。 */
  redirectUri: string
  /** 该客户端能申请的 scope。同样存在客户端里。 */
  scopes: string[]
}

export interface AppCreateForm {
  appCode: string
  name: string
  description: string
  /** 站内路径。留空表示这个应用没有给用户点的入口（服务间客户端等）。 */
  entryUrl: string
  appType: AppType
  /**
   * 可为 null：平台本体（IAM 自己）用会话登录，不走 OAuth 客户端。
   * 那类应用没有密钥可重置，也不能改类型。
   */
  clientId: string | null
  redirectUri: string
  scopes: string[]
  owner: string
}

/**
 * 编辑入参。
 *
 * **没有 appCode 与 clientId**：前者是权限码前缀，后者已在接入方配置里写死。
 * 其余都能改——建错了不该只能删了重建。
 */
export interface AppUpdateForm {
  name: string
  description: string
  enabled: boolean
  owner: string
  appType: AppType
  redirectUri: string
  scopes: string[]
  /** 空串 = 清空入口（该应用不再出现在「进入应用」里）。 */
  entryUrl: string
}

/** 新建结果：**明文密钥只在这里出现一次**。 */
export interface AppCreated {
  appCode: string
  clientId: string
  clientSecret: string
}

export interface AppTypeMeta {
  value: AppType
  label: string
  needsRedirectUri: boolean
}

/**
 * 类型元数据。
 *
 * 与后端 `AppType` 一一对应。**不查接口**：类型是代码里定义的枚举，
 * 多一次往返换来的只是"接口挂了就建不了应用"。
 * 漂移由 `AppTypeTest` 在后端兜住（它会断言 grant 字符串与真实常量一致）。
 */
export const APP_TYPES: AppTypeMeta[] = [
  { value: 'WEB_APP', label: 'Web 应用（浏览器）', needsRedirectUri: true },
  { value: 'SERVICE', label: '服务间调用', needsRedirectUri: false },
  { value: 'CHANNEL', label: 'IM 渠道', needsRedirectUri: false },
  { value: 'EMBED_HOST', label: '嵌入式宿主', needsRedirectUri: false },
  { value: 'AGENT', label: 'A2A Agent', needsRedirectUri: false },
]

export function appTypeMeta(type: AppType): AppTypeMeta {
  return APP_TYPES.find((t) => t.value === type) ?? APP_TYPES[0]!
}

// 管理面返回 Result<T> 信封，get/post 不解包——所以这里显式取 .data

/** 一页数据。与 admin.ts 的 `Page<T>` 同形，两个模块各自独立。 */
export interface Page<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface AppQuery {
  page?: number
  size?: number
  /** 同时搜应用名、编码、说明、负责人与客户端 id。 */
  keyword?: string
  appType?: AppType
  enabled?: boolean
}

/**
 * 分页的应用列表。
 *
 * 返回里**包含内置客户端**（`builtin=true`），且它们排在托管应用之后——
 * 内置的那几个是背景信息，不该挤掉管理员真正在管理的应用。
 * 所以翻页时最后一页可能是内置，`total` 也是两者之和。
 */
export async function listApps(query: AppQuery = {}): Promise<Page<AppView>> {
  const params = new URLSearchParams()
  if (query.page) params.set('page', String(query.page))
  if (query.size) params.set('size', String(query.size))
  if (query.keyword) params.set('keyword', query.keyword)
  if (query.appType) params.set('appType', query.appType)
  if (query.enabled !== undefined) params.set('enabled', String(query.enabled))
  const qs = params.toString()
  return (await get<Envelope<Page<AppView>>>(`/iam/admin/apps${qs ? `?${qs}` : ''}`)).data
}

/**
 * 已接入应用的目录。
 *
 * 与 {@link listApps} 是两回事：那个是**管理**视角（要 `iam.apps` 权限，
 * 含启用状态、密钥、客户端、负责人）；这个是**产品目录**——"这个平台接入了
 * 哪些系统"，**不需要登录**，因为登录页也要展示同一份。
 *
 * IAM 顶栏的「进入应用」与登录页的「已接入」都用它渲染，
 * 所以平台代码里不出现任何具体应用的地址。
 */
export interface AppEntry {
  appCode: string
  name: string
  entryUrl: string
  description: string | null
}

export async function listMyApps(): Promise<AppEntry[]> {
  return (await get<Envelope<AppEntry[]>>('/iam/apps')).data
}

/**
 * 内置客户端（平台自带的接入形态，**不是接入的应用**）。
 *
 * 四种形态：网关 BFF / 只读目录服务 / IM 渠道 / A2A agent。由环境变量里的
 * 密钥决定存在与否——没配就跳过，平台照常启动。
 *
 * 管理台要和真正的应用**分开显示**：混排会让管理员以为
 * 「问数资源服务器」是某个应用留下的东西。
 */
export async function listBuiltinClients(): Promise<AppView[]> {
  return (await get<Envelope<AppView[]>>('/iam/admin/apps/builtin-clients')).data
}

/** 顶部统计。只算托管应用——内置客户端没有"停用"这个动作。 */
export interface AppStats {
  total: number
  enabled: number
  disabled: number
  /** 设置了负责人的应用数（去重）。 */
  owners: number
}

export async function appStats(): Promise<AppStats> {
  return (await get<Envelope<AppStats>>('/iam/admin/apps/stats')).data
}

/**
 * 全量应用清单 —— **只给"共用客户端"提示用**。
 *
 * 编辑弹窗要回答"这个 client_id 还被谁在用"，那必须看全部应用：
 * 只看当前页的话，共用方在别页时提示会凭空消失，而修改 Scope 照样
 * 会连带影响它。取一次全量（应用规模是十级）比这种静默漏报好。
 */
export async function listAllApps(): Promise<AppView[]> {
  return (await get<Envelope<AppView[]>>('/iam/admin/apps/options')).data
}

export async function getApp(id: number): Promise<AppView> {
  return (await get<Envelope<AppView>>(`/iam/admin/apps/${id}`)).data
}

export async function createApp(form: AppCreateForm): Promise<AppCreated> {
  return (await post<Envelope<AppCreated>>('/iam/admin/apps', form)).data
}

export async function updateApp(id: number, form: AppUpdateForm): Promise<void> {
  await put<void>(`/iam/admin/apps/${id}`, form)
}

export async function setAppEnabled(id: number, enabled: boolean): Promise<void> {
  await post<void>(`/iam/admin/apps/${id}/enabled`, { enabled })
}

/** @returns 新的明文密钥，只有这一次 */
export async function resetAppSecret(id: number): Promise<string> {
  return (await post<Envelope<string>>(`/iam/admin/apps/${id}/secret`)).data
}

export async function deleteApp(id: number, confirmCode: string): Promise<void> {
  await del<void>(`/iam/admin/apps/${id}`, { confirmCode })
}
