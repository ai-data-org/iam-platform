<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  APP_TYPES,
  appStats,
  appTypeMeta,
  createApp,
  deleteApp,
  listAllApps,
  listApps,
  listBuiltinClients,
  resetAppSecret,
  setAppEnabled,
  updateApp,
  type AppCreated,
  type AppStats,
  type AppType,
  type AppView,
} from '../api/apps'
import { errorMessage } from '../api/http'
import { usePermissions } from '../composables/usePermissions'
import { P } from '../permissions'

/**
 * 应用管理。
 *
 * 三件事在这里同时成立，界面要能说清楚：
 *
 * 1. **`app_code` 是权限码前缀，创建后不可改** —— 改了等于该应用
 *    所有已分配的权限静默失效
 * 2. **密钥只显示一次** —— 之后只显示「已设置」
 * 3. **内置客户端可见但不可改** —— 看不见的客户端是最危险的那种
 */
const { can } = usePermissions()

const apps = ref<AppView[]>([])
/** 服务端过滤后的总数（只含已接入的应用），不是本页条数。 */
const total = ref(0)
const page = ref(1)
const size = ref(20)
const stats = ref<AppStats>({ total: 0, enabled: 0, disabled: 0, owners: 0 })

const loading = ref(false)
const listError = ref('')
const notice = ref('')

const keyword = ref('')
const typeFilter = ref<'ALL' | AppType>('ALL')
const statusFilter = ref<'ALL' | 'ENABLED' | 'DISABLED'>('ALL')

/**
 * 全部应用（**不分页**）。只用于编辑弹窗的"共用客户端"提示。
 *
 * 那个提示必须看全部应用：共用方在别的页时提示会凭空消失，
 * 而改 Scope 照样会连带影响它。取一次全量（规模是十级）比静默漏报好。
 */
const allApps = ref<AppView[]>([])

/**
 * 内置客户端：平台自带的接入形态（BFF / 只读目录服务 / IM 渠道 / A2A agent）。
 *
 * **它们不是「接入的应用」**，所以不放在上面那张分页表里。混排的代价实测过：
 * 管理员看到「问数资源服务器」会问"这个是不是该删掉"——而它其实是平台的
 * 只读目录客户端，删了会让接入方读不到角色。
 */
const builtins = ref<AppView[]>([])

const showCreate = ref(false)
const createForm = ref({
  appCode: '',
  name: '',
  description: '',
  /**
   * 入口地址。**留空是常态**：服务间调用、渠道这类应用没有给用户点的页面。
   *
   * <p>以前这里没有这个字段，顶栏的「去问数」只能写死在代码里。
   */
  entryUrl: '',
  appType: 'WEB_APP' as AppType,
  clientId: '',
  redirectUri: '',
  /*
   * **不预填任何业务 scope。**
   *
   * 以前预填的是 `ask.read,ask.feedback`——问数的 scope。后果很实在：
   * 管理员建一个新应用，不改这个框，新应用就拿到了问数的权限。
   * IAM 是独立平台，它不知道接入方的业务 scope；留空让接入方自己填。
   */
  scopesText: '',
  owner: '',
})
const createError = ref('')

const editing = ref<AppView | null>(null)
const editForm = ref({
  name: '',
  description: '',
  entryUrl: '',
  enabled: true,
  owner: '',
  appType: 'WEB_APP' as AppType,
  redirectUri: '',
  scopesText: '',
})
const editError = ref('')

/** 编辑时选的类型是否需要回调地址。与新建用同一套判断。 */
const editNeedsRedirect = computed(() =>
  appTypeMeta(editForm.value.appType).needsRedirectUri,
)

/**
 * 共用同一个客户端的其他应用。
 *
 * 一个客户端可以服务多个应用（问数与 IAM 管理台共用 chatdata-web-bff）。
 * 类型、回调地址、Scope 都存在**客户端**上，所以改一个应用的配置会连带
 * 影响另一个——而界面上完全看不出来。不提示的话，管理员改完某个应用的
 * Scope，过一会儿发现另一个应用登录不上，会去查那个应用的代码。
 */
const sharedWith = computed(() => {
  const cur = editing.value
  if (!cur) return []
  if (!cur.clientId) return []
  return allApps.value.filter(
    (a) => a.id !== cur.id && a.clientId && a.clientId === cur.clientId,
  )
})

/** 刚建/刚重置的密钥。只在这里出现一次，关掉就没了。 */
const revealed = ref<AppCreated | null>(null)
const copied = ref(false)

const deleting = ref<AppView | null>(null)
const confirmCode = ref('')
const deleteError = ref('')

const busy = ref(false)

const needsRedirect = computed(() => appTypeMeta(createForm.value.appType).needsRedirectUri)

/** 页码与筛选状态。 */
const pageCount = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
const filterActive = computed(
  () => keyword.value.trim() !== '' || typeFilter.value !== 'ALL' || statusFilter.value !== 'ALL',
)

let keywordTimer: ReturnType<typeof setTimeout> | null = null

function resetFilters(): void {
  keyword.value = ''
  typeFilter.value = 'ALL'
  statusFilter.value = 'ALL'
}

async function load(): Promise<void> {
  loading.value = true
  listError.value = ''
  try {
    const kw = keyword.value.trim()
    const [p, s, all, b] = await Promise.all([
      listApps({
        page: page.value,
        size: size.value,
        ...(kw ? { keyword: kw } : {}),
        ...(typeFilter.value !== 'ALL' ? { appType: typeFilter.value } : {}),
        ...(statusFilter.value === 'ENABLED' ? { enabled: true } : {}),
        ...(statusFilter.value === 'DISABLED' ? { enabled: false } : {}),
      }),
      appStats(),
      listAllApps(),
      listBuiltinClients(),
    ])
    apps.value = p.items
    total.value = p.total
    // 页码越界时服务端会回到最后一页，这里跟着它走
    page.value = p.page
    stats.value = s
    allApps.value = all
    builtins.value = b
  } catch (e: unknown) {
    listError.value = errorMessage(e)
  } finally {
    loading.value = false
  }
}

/** 条件变了就回第一页。 */
function applyFilters(): void {
  page.value = 1
  void load()
}

watch(typeFilter, applyFilters)
watch(statusFilter, applyFilters)
watch(keyword, () => {
  if (keywordTimer) clearTimeout(keywordTimer)
  keywordTimer = setTimeout(applyFilters, 300)
})

function goPage(next: number): void {
  const target = Math.min(Math.max(1, next), pageCount.value)
  if (target === page.value) return
  page.value = target
  void load()
}

function changeSize(event: Event): void {
  size.value = Number((event.target as HTMLSelectElement).value)
  page.value = 1
  void load()
}

onMounted(load)

function openCreate(): void {
  createForm.value = {
    appCode: '',
    name: '',
    description: '',
    entryUrl: '',
    appType: 'WEB_APP',
    clientId: '',
    redirectUri: '',
    scopesText: '',
    owner: '',
  }
  createError.value = ''
  showCreate.value = true
}

async function submitCreate(): Promise<void> {
  busy.value = true
  createError.value = ''
  try {
    const scopes = createForm.value.scopesText
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    const created = await createApp({
      appCode: createForm.value.appCode,
      name: createForm.value.name,
      description: createForm.value.description,
      entryUrl: createForm.value.entryUrl.trim(),
      appType: createForm.value.appType,
      clientId: createForm.value.clientId,
      redirectUri: createForm.value.redirectUri,
      scopes,
      owner: createForm.value.owner,
    })
    showCreate.value = false
    revealed.value = created
    copied.value = false
    await load()
  } catch (e: unknown) {
    createError.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

function openEdit(app: AppView): void {
  editing.value = app
  editForm.value = {
    name: app.name,
    description: app.description ?? '',
    entryUrl: app.entryUrl ?? '',
    enabled: app.enabled,
    owner: app.owner ?? '',
    appType: app.appType,
    redirectUri: app.redirectUri ?? '',
    scopesText: (app.scopes ?? []).join(','),
  }
  editError.value = ''
}

async function submitEdit(): Promise<void> {
  if (!editing.value) return
  busy.value = true
  editError.value = ''
  try {
    await updateApp(editing.value.id, {
      name: editForm.value.name,
      description: editForm.value.description,
      enabled: editForm.value.enabled,
      entryUrl: editForm.value.entryUrl.trim(),
      owner: editForm.value.owner,
      appType: editForm.value.appType,
      redirectUri: editForm.value.redirectUri,
      scopes: editForm.value.scopesText
        .split(',')
        .map((x) => x.trim())
        .filter(Boolean),
    })
    editing.value = null
    notice.value = '应用已更新'
    await load()
  } catch (e: unknown) {
    editError.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function toggleEnabled(app: AppView): Promise<void> {
  busy.value = true
  try {
    await setAppEnabled(app.id, !app.enabled)
    notice.value = app.enabled
      ? `已停用「${app.name}」——它现在换不到新令牌，已签发的令牌仍然有效`
      : `已启用「${app.name}」`
    await load()
  } catch (e: unknown) {
    notice.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function doResetSecret(app: AppView): Promise<void> {
  busy.value = true
  try {
    const secret = await resetAppSecret(app.id)
    // 按钮只在有 clientId 时出现，所以这里可以断言非空
    revealed.value = {
      appCode: app.appCode,
      clientId: app.clientId ?? '',
      clientSecret: secret,
    }
    copied.value = false
  } catch (e: unknown) {
    notice.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

function openDelete(app: AppView): void {
  deleting.value = app
  confirmCode.value = ''
  deleteError.value = ''
}

async function submitDelete(): Promise<void> {
  if (!deleting.value) return
  busy.value = true
  deleteError.value = ''
  try {
    await deleteApp(deleting.value.id, confirmCode.value)
    deleting.value = null
    notice.value = '应用已删除'
    await load()
  } catch (e: unknown) {
    deleteError.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function copySecret(): Promise<void> {
  if (!revealed.value) return
  try {
    await navigator.clipboard.writeText(revealed.value.clientSecret)
    copied.value = true
  } catch {
    // 剪贴板不可用（非 https、权限拒绝）——让人手动选中即可，
    // 不要因为复制失败就把密钥藏起来
    copied.value = false
  }
}

function closeReveal(): void {
  revealed.value = null
  copied.value = false
}
</script>

<template>
  <section>
    <header class="page-head">
      <div>
        <h1 class="page-title">应用</h1>
        <p class="sub">
          接入本平台的系统。<strong>应用编码是权限码前缀，创建后不可改。</strong>
        </p>
      </div>
      <button v-if="can(P.IAM_APPS_WRITE)" class="btn btn-primary" type="button" @click="openCreate">
        ＋ 新建应用
      </button>
    </header>

    <div class="stats">
      <div class="stat">
        <span class="stat-label">应用总数</span>
        <b class="stat-value">{{ stats.total }}</b>
        <span class="stat-meta">{{ stats.owners }} 位负责人</span>
      </div>
      <div class="stat">
        <span class="stat-label">启用中</span>
        <b class="stat-value">{{ stats.enabled }}</b>
        <span class="stat-meta ok">可换令牌</span>
      </div>
      <div class="stat">
        <span class="stat-label">已停用</span>
        <b class="stat-value">{{ stats.disabled }}</b>
        <span class="stat-meta muted">换不到新令牌</span>
      </div>
      <div class="stat">
        <span class="stat-label">内置客户端</span>
        <b class="stat-value">{{ builtins.length }}</b>
        <span class="stat-meta muted">平台自带，见下方</span>
      </div>
    </div>

    <p v-if="listError" class="note note-danger" role="alert">{{ listError }}</p>
    <p v-if="notice" class="note">{{ notice }}</p>

    <section class="table-card">
      <div class="toolbar">
        <label class="search">
          <span class="search-icon" aria-hidden="true">⌕</span>
          <input v-model="keyword" type="search" placeholder="搜索名称、编码、负责人或客户端" />
        </label>
        <select v-model="typeFilter" class="select">
          <option value="ALL">全部类型</option>
          <option v-for="t in APP_TYPES" :key="t.value" :value="t.value">{{ t.label }}</option>
        </select>
        <select v-model="statusFilter" class="select">
          <option value="ALL">全部状态</option>
          <option value="ENABLED">启用</option>
          <option value="DISABLED">停用</option>
        </select>
        <button class="reset" type="button" @click="resetFilters">重置</button>
        <span class="count">{{ total }} 个</span>
      </div>

      <div v-if="loading" class="note">加载中…</div>
      <div v-else-if="apps.length === 0" class="note">
        {{ filterActive ? '没有匹配的应用。换个关键词或重置筛选。' : '还没有接入的应用。' }}
      </div>

      <div v-else class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th scope="col">应用</th>
              <th scope="col">类型</th>
              <th scope="col">客户端</th>
              <th scope="col">角色</th>
              <th scope="col">状态</th>
              <th scope="col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="a in apps" :key="a.id">
              <td data-label="应用" class="cell-text">
                <div class="app-cell">
                  <b>{{ a.name }}</b>
                  <small class="mono">{{ a.appCode }}</small>
                  <small v-if="a.description" class="app-desc">{{ a.description }}</small>
                  <!--
                    入口地址：用户从这里进入应用，它决定顶栏「进入应用」里出现什么。
                    管理员改完能在这里立刻确认，不必去顶栏试。
                  -->
                  <a
                    v-if="a.entryUrl"
                    class="app-entry mono"
                    :href="a.entryUrl"
                    target="_blank"
                    rel="noopener"
                  >{{ a.entryUrl }} ↗</a>
                  <!-- 平台本体（iam）不列「无入口」：用户已经在里面了，
                       它本来就不该作为"可进入的应用"出现 -->
                  <small
                    v-else-if="!a.builtin && a.appCode !== 'iam'"
                    class="app-no-entry"
                  >无入口</small>
                </div>
              </td>
              <td data-label="类型">
                <span class="cat" :class="{ 'cat-admin': a.appType === 'WEB_APP' }">
                  {{ appTypeMeta(a.appType).label }}
                </span>
              </td>
              <td data-label="客户端" class="mono client-cell">{{ a.clientId ?? '—' }}</td>
              <td data-label="角色">
                <span v-if="a.builtin" class="perm perm-off">—</span>
                <span v-else-if="a.roleCount > 0" class="perm mono">{{ a.roleCount }} 个</span>
                <span v-else class="perm perm-off">未配置</span>
              </td>
              <td data-label="状态">
                <span v-if="a.builtin" class="cat cat-admin">内置</span>
                <span v-else class="state" :class="a.enabled ? 'state-on' : 'state-off'">
                  {{ a.enabled ? '启用' : '停用' }}
                </span>
              </td>
              <td data-label="操作">
                <div v-if="a.builtin" class="acts">
                  <span class="builtin-hint">由配置创建，不可编辑</span>
                </div>
                <div v-else class="acts">
                  <button
                    v-if="can(P.IAM_APPS_WRITE)"
                    class="act"
                    type="button"
                    :disabled="busy"
                    @click="toggleEnabled(a)"
                  >
                    {{ a.enabled ? '停用' : '启用' }}
                  </button>
                  <button
                    v-if="can(P.IAM_APPS_WRITE) && a.clientId"
                    class="act"
                    type="button"
                    :disabled="busy"
                    @click="doResetSecret(a)"
                  >
                    重置密钥
                  </button>
                  <button
                    v-if="can(P.IAM_APPS_WRITE)"
                    class="act"
                    type="button"
                    @click="openEdit(a)"
                  >
                    编辑
                  </button>
                  <button
                    v-if="can(P.IAM_APPS_DELETE)"
                    class="act act-danger"
                    type="button"
                    @click="openDelete(a)"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <footer v-if="!loading && total > 0" class="table-foot">
        <span>共 {{ total }} 个应用 · 停用会立即阻断令牌交换</span>
        <div class="pager">
          <select class="select" :value="size" @change="changeSize">
            <option :value="20">20 条/页</option>
            <option :value="50">50 条/页</option>
            <option :value="100">100 条/页</option>
          </select>
          <button class="act" type="button" :disabled="page <= 1" @click="goPage(page - 1)">上一页</button>
          <span class="pager-pos">{{ page }} / {{ pageCount }}</span>
          <button class="act" type="button" :disabled="page >= pageCount" @click="goPage(page + 1)">下一页</button>
        </div>
      </footer>
    </section>

    <!--
      内置客户端：平台自带的接入形态，不是接入的应用。

      单列一块而不是混在上面那张表里。混排时管理员看到「问数资源服务器」
      会问"这个是不是该删掉"——它其实是平台的只读目录客户端，
      删了接入方就读不到角色。分开之后，"哪些是我接入的应用"一眼可答。
    -->
    <section v-if="builtins.length > 0" class="builtin-card">
      <header class="builtin-head">
        <div>
          <h2 class="card-title">内置客户端</h2>
          <p class="builtin-sub">
            平台自带的四种接入形态，由环境变量里的密钥决定存在与否
            （没配就不出现，不影响平台启动）。
            <strong>它们不是接入的应用，也不在管理台里删除</strong>——
            要停用请去掉对应的环境变量。
          </p>
        </div>
      </header>
      <div class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th scope="col">客户端</th>
              <th scope="col">用途</th>
              <th scope="col">类型</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="b in builtins" :key="b.id">
              <td data-label="客户端" class="mono">{{ b.clientId }}</td>
              <td data-label="用途" class="cell-text">{{ b.description ?? '—' }}</td>
              <td data-label="类型">
                <span class="cat">{{ appTypeMeta(b.appType).label }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 密钥揭示：只出现一次 -->
    <div v-if="revealed" class="modal-mask">
      <div class="modal" role="dialog" aria-modal="true" aria-labelledby="reveal-title">
        <h2 id="reveal-title" class="modal-title">应用已创建</h2>
        <p class="note note-danger">
          <strong>这段密钥只显示这一次。</strong>关掉之后再也看不到——
          请立刻复制并交给负责接入的同学。忘了只能重置。
        </p>
        <dl class="kv">
          <dt>应用编码</dt>
          <dd class="mono">{{ revealed.appCode }}</dd>
          <dt>客户端 ID</dt>
          <dd class="mono">{{ revealed.clientId }}</dd>
          <dt>客户端密钥</dt>
          <dd>
            <code class="secret">{{ revealed.clientSecret }}</code>
            <button class="act" type="button" @click="copySecret">
              {{ copied ? '已复制' : '复制' }}
            </button>
          </dd>
        </dl>
        <div class="modal-foot">
          <button class="btn btn-primary" type="button" @click="closeReveal">
            我已保存，关闭
          </button>
        </div>
      </div>
    </div>

    <!-- 新建 -->
    <div v-if="showCreate" class="modal-mask">
      <div class="modal" role="dialog" aria-modal="true" aria-labelledby="create-title">
        <h2 id="create-title" class="modal-title">新建应用</h2>
        <form class="form" @submit.prevent="submitCreate">
          <label class="field">
            <span class="field-label">应用编码 <em class="req">*</em></span>
            <input
              v-model="createForm.appCode"
              class="input mono"
              placeholder="qa"
              required
              pattern="[a-z][a-z0-9_]{1,15}"
            />
            <small class="field-hint">
              2–16 位小写字母、数字或下划线，字母开头。<strong>它是权限码前缀，创建后不可改</strong>。
            </small>
          </label>

          <label class="field">
            <span class="field-label">显示名 <em class="req">*</em></span>
            <input v-model="createForm.name" class="input" placeholder="数据质量" required />
          </label>

          <label class="field">
            <span class="field-label">入口地址</span>
            <input
              v-model="createForm.entryUrl"
              class="input mono"
              placeholder="/app/data-quality"
            />
            <small class="field-hint">
              用户从这里进入应用。它决定 IAM 顶栏「进入应用」里出现什么——
              填了才会出现。服务间调用、渠道这类没有页面的应用留空。
              只接受站内路径（以 / 开头）。
            </small>
          </label>

          <label class="field">
            <span class="field-label">类型 <em class="req">*</em></span>
            <select v-model="createForm.appType" class="input">
              <option v-for="t in APP_TYPES" :key="t.value" :value="t.value">{{ t.label }}</option>
            </select>
            <small class="field-hint">
              类型决定授权方式与令牌有效期，比直接选 grant type 少犯错。
            </small>
          </label>

          <label v-if="needsRedirect" class="field">
            <span class="field-label">回调地址 <em class="req">*</em></span>
            <input
              v-model="createForm.redirectUri"
              class="input mono"
              placeholder="http://127.0.0.1:8080/bff/callback"
            />
          </label>

          <label class="field">
            <span class="field-label">客户端 ID</span>
            <input v-model="createForm.clientId" class="input mono" :placeholder="createForm.appCode ? `${createForm.appCode}-app` : '留空自动生成'" />
          </label>

          <label class="field">
            <span class="field-label">Scope</span>
            <input v-model="createForm.scopesText" class="input mono" placeholder="order.read,order.write" />
            <small class="field-hint">
              逗号分隔。<strong>留空则这个客户端申请不到任何 scope</strong>——IAM 不知道
              你的业务有哪些 scope，不替你猜。需要读 IAM 目录的可填
              <code class="mono">iam.principal</code>。
            </small>
          </label>

          <label class="field">
            <span class="field-label">负责人</span>
            <input v-model="createForm.owner" class="input mono" placeholder="admin" />
          </label>

          <label class="field">
            <span class="field-label">说明</span>
            <input v-model="createForm.description" class="input" />
          </label>

          <p v-if="createError" class="note note-danger" role="alert">{{ createError }}</p>

          <div class="modal-foot">
            <button class="btn" type="button" @click="showCreate = false">取消</button>
            <button class="btn btn-primary" type="submit" :disabled="busy">
              {{ busy ? '创建中…' : '创建' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <!-- 编辑 -->
    <div v-if="editing" class="modal-mask">
      <div class="modal" role="dialog" aria-modal="true" aria-labelledby="edit-title">
        <h2 id="edit-title" class="modal-title">编辑应用</h2>
        <p class="note">
          应用编码 <code class="mono">{{ editing.appCode }}</code> 不可修改——
          它是权限码前缀。
          <template v-if="editing.clientId">
            客户端 ID <code class="mono">{{ editing.clientId }}</code> 也不可修改，
            它已在接入方配置里写死。
          </template>
        </p>

        <p v-if="!editing.clientId" class="note">
          这个应用<strong>不走 OAuth 客户端接入</strong>（用会话登录），
          所以没有回调地址、Scope 与密钥可配。
        </p>

        <p v-if="sharedWith.length > 0" class="note note-warn" role="alert">
          <strong>这个客户端与「{{ sharedWith.map((a) => a.name).join('」「') }}」共用。</strong>
          类型、回调地址与 Scope 存在客户端上，改这里会同时影响它们。
        </p>
        <form class="form" @submit.prevent="submitEdit">
          <label class="field">
            <span class="field-label">显示名</span>
            <input v-model="editForm.name" class="input" required />
          </label>

          <label class="field">
            <span class="field-label">入口地址</span>
            <input
              v-model="editForm.entryUrl"
              class="input mono"
              placeholder="/app/data-quality"
            />
            <small class="field-hint">
              清空即从「进入应用」里移除。只接受站内路径（以 / 开头）。
            </small>
          </label>

          <label class="field">
            <span class="field-label">类型</span>
            <select v-model="editForm.appType" class="input">
              <option v-for="t in APP_TYPES" :key="t.value" :value="t.value">{{ t.label }}</option>
            </select>
            <small class="field-hint">
              改类型会重建授权方式与令牌有效期。密钥保持不变。
            </small>
          </label>

          <label v-if="editNeedsRedirect" class="field">
            <span class="field-label">
              回调地址 <em class="req">*</em>
            </span>
            <input
              v-model="editForm.redirectUri"
              class="input mono"
              placeholder="http://127.0.0.1:8080/bff/callback"
            />
          </label>

          <label class="field">
            <span class="field-label">Scope</span>
            <input v-model="editForm.scopesText" class="input mono" placeholder="order.read,order.write" />
            <small class="field-hint">逗号分隔。留空则这个客户端申请不到任何 scope。</small>
          </label>

          <label class="field">
            <span class="field-label">负责人</span>
            <input v-model="editForm.owner" class="input mono" />
          </label>

          <label class="field">
            <span class="field-label">说明</span>
            <input v-model="editForm.description" class="input" />
          </label>

          <label class="field field-inline">
            <input v-model="editForm.enabled" type="checkbox" />
            <span>启用</span>
          </label>

          <p v-if="editError" class="note note-danger" role="alert">{{ editError }}</p>

          <div class="modal-foot">
            <button class="btn" type="button" @click="editing = null">取消</button>
            <button class="btn btn-primary" type="submit" :disabled="busy">保存</button>
          </div>
        </form>
      </div>
    </div>

    <!-- 删除 -->
    <div v-if="deleting" class="modal-mask">
      <div class="modal" role="dialog" aria-modal="true" aria-labelledby="del-title">
        <h2 id="del-title" class="modal-title">删除应用</h2>
        <p class="note note-danger">
          删除不可恢复。<strong>只有从未签发过令牌的应用才能删</strong>——
          已经发出去的令牌会让内省查不到主体，表现是「用户突然全部 401」。
          如果这个应用在用，请改用「停用」。
        </p>
        <form class="form" @submit.prevent="submitDelete">
          <label class="field">
            <span class="field-label">
              输入应用编码 <code class="mono">{{ deleting.appCode }}</code> 确认
            </span>
            <input v-model="confirmCode" class="input mono" autocomplete="off" />
          </label>

          <p v-if="deleteError" class="note note-danger" role="alert">{{ deleteError }}</p>

          <div class="modal-foot">
            <button class="btn" type="button" @click="deleting = null">取消</button>
            <button class="btn btn-danger" type="submit" :disabled="busy">删除</button>
          </div>
        </form>
      </div>
    </div>
  </section>
</template>

<style scoped>
/* 内置客户端区块：与上面的应用表分开，视觉上是一块"参考信息" */
.builtin-card {
  margin-top: var(--space-4);
  background: var(--surface);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.builtin-head {
  padding: 14px 18px;
  border-bottom: 1px solid var(--line);
  background: var(--surface-sunk);
}

.builtin-sub {
  margin: 6px 0 0;
  max-width: 68ch;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-soft);
}

.stat {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 16px 18px;
  background: var(--surface);
  border-radius: var(--radius);
  box-shadow: var(--shadow-sm);
}

.stat-label {
  font-size: 11px;
  color: var(--ink-soft);
}

.stat-value {
  font-family: var(--font-mono);
  font-size: 24px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: -0.02em;
}

.stat-meta {
  font-size: 10px;
  color: var(--ink-faint);
}

.stat-meta.ok {
  color: var(--ok);
}

.search input {
  flex: 1;
  min-width: 0;
  border: none;
  background: transparent;
  font-size: 12.5px;
}

.search input:focus {
  outline: none;
}

.table-wrap {
  overflow-x: auto;
}

.pager {
  display: flex;
  align-items: center;
  gap: 8px;
}

.pager .select {
  width: auto;
}

.pager-pos {
  font-variant-numeric: tabular-nums;
}

.pager .act:disabled {
  opacity: 0.4;
  cursor: default;
}

.app-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.app-desc {
  color: var(--ink-soft);
  font-size: 12px;
}

/* 入口地址：可点，但低调——它是一行元信息，不是主操作 */
.app-entry {
  margin-top: 2px;
  font-size: 11px;
  color: var(--ink-faint);
  text-decoration: none;
}

.app-entry:hover {
  color: var(--accent-deep);
  text-decoration: underline;
}

.app-no-entry {
  margin-top: 2px;
  font-size: 11px;
  color: var(--ink-faint);
}

.client-cell {
  font-size: 12px;
  color: var(--ink-soft);
}

.builtin-hint {
  color: var(--ink-soft);
  font-size: 12px;
}

.kv {
  display: grid;
  grid-template-columns: 100px 1fr;
  gap: 8px 16px;
  margin: 16px 0;
}

.kv dt {
  color: var(--ink-soft);
  font-size: 13px;
}

.kv dd {
  margin: 0;
  word-break: break-all;
}

.secret {
  display: inline-block;
  padding: 4px 8px;
  background: var(--surface-sunk);
  border-radius: 4px;
  font-size: 12px;
  margin-right: 8px;
}

.field-inline {
  flex-direction: row;
  align-items: center;
  gap: 8px;
}

.req {
  color: var(--danger-ink);
  font-style: normal;
}
</style>
