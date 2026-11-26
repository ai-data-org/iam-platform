<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  createRole,
  listRoles,
  roleStats,
  updateRole,
  type RoleStats,
  type RoleView,
} from '../api/admin'
import { errorMessage } from '../api/http'
import RolePermissionModal from '../components/RolePermissionModal.vue'
import { usePermissions } from '../composables/usePermissions'
import { P } from '../permissions'

/**
 * 角色管理。
 *
 * 分类沿用 ADR-0004：ADMIN（管理台）/ DATA（数据权限）/ FUNCTION（功能开关）。
 * **把数据权限角色误当管理台角色授予会提权**，所以分类在界面上要显式可见。
 *
 * 角色码创建后不可改：权限配置按它逐字符引用，改名等于静默失效。
 *
 * ## 分页与搜索为何在服务端
 *
 * 与用户页同一套做法：条件传给后端，拿回一页。角色规模通常只有几十，
 * 但三个管理页的搜索框、统计条与分页器长得一样，管理员就不必每次
 * 重新找"这页的搜索在哪"。
 */
const { can } = usePermissions()

const roles = ref<RoleView[]>([])
/** 服务端过滤后的总数，不是本页条数。 */
const total = ref(0)
const page = ref(1)
const size = ref(20)
const stats = ref<RoleStats>({ total: 0, enabled: 0, disabled: 0, configured: 0 })

const loading = ref(false)
const listError = ref('')
const notice = ref('')

const keyword = ref('')
const categoryFilter = ref<'ALL' | RoleView['category']>('ALL')

const showCreate = ref(false)
const createForm = ref({ code: '', name: '', category: 'DATA' as RoleView['category'], description: '', enabled: true })
const createError = ref('')

const editing = ref<RoleView | null>(null)
const editForm = ref({ name: '', category: 'DATA' as RoleView['category'], description: '', enabled: true })
const editError = ref('')

/** 正在配置功能权限的角色。 */
const permissionTarget = ref<RoleView | null>(null)

const busy = ref(false)

const CATEGORY_LABEL: Record<RoleView['category'], string> = {
  ADMIN: '管理台',
  DATA: '数据权限',
  FUNCTION: '功能',
}

const pageCount = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
const filterActive = computed(() => keyword.value.trim() !== '' || categoryFilter.value !== 'ALL')

let keywordTimer: ReturnType<typeof setTimeout> | null = null

function resetFilters(): void {
  keyword.value = ''
  categoryFilter.value = 'ALL'
}

async function load(): Promise<void> {
  loading.value = true
  listError.value = ''
  try {
    const q = { page: page.value, size: size.value }
    const kw = keyword.value.trim()
    const [p, s] = await Promise.all([
      listRoles({
        ...q,
        ...(kw ? { keyword: kw } : {}),
        ...(categoryFilter.value !== 'ALL' ? { category: categoryFilter.value } : {}),
      }),
      roleStats(),
    ])
    roles.value = p.items
    total.value = p.total
    // 页码越界时服务端会回到最后一页，这里跟着它走
    page.value = p.page
    stats.value = s
  } catch (e: unknown) {
    listError.value = errorMessage(e)
  } finally {
    loading.value = false
  }
}

/** 条件变了就回第一页——停在第 7 页看一个只剩 2 页的结果集没有意义。 */
function applyFilters(): void {
  page.value = 1
  void load()
}

watch(categoryFilter, applyFilters)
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
  createForm.value = { code: '', name: '', category: 'DATA', description: '', enabled: true }
  createError.value = ''
  showCreate.value = true
}

async function submitCreate(): Promise<void> {
  busy.value = true
  createError.value = ''
  try {
    await createRole({ ...createForm.value })
    showCreate.value = false
    notice.value = '角色已创建'
    await load()
  } catch (e: unknown) {
    createError.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

function openEdit(role: RoleView): void {
  editing.value = role
  editForm.value = {
    name: role.name,
    category: role.category,
    description: role.description ?? '',
    enabled: role.enabled,
  }
  editError.value = ''
}

async function submitEdit(): Promise<void> {
  if (!editing.value) return
  busy.value = true
  editError.value = ''
  try {
    await updateRole(editing.value.id, { ...editForm.value })
    editing.value = null
    notice.value = '角色已更新'
    await load()
  } catch (e: unknown) {
    editError.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

function openPermissions(role: RoleView): void {
  permissionTarget.value = role
}

async function onPermissionsSaved(count: number): Promise<void> {
  permissionTarget.value = null
  notice.value = `功能权限已保存，共 ${count} 项。相关用户最长 5 秒后生效。`
  await load()
}
</script>

<template>
  <section>
    <header class="page-head">
      <div>
        <h1 class="page-title">角色</h1>
        <p class="sub">
          角色码被数据策略与助手授权按字符串引用，<strong>创建后不可重命名</strong>。
          功能权限决定这个角色能看到哪些<strong>页面、按钮与 tab</strong>。
        </p>
      </div>
      <button v-if="can(P.IAM_ROLES_WRITE)" class="btn btn-primary" type="button" @click="openCreate">
        ＋ 新增角色
      </button>
    </header>

    <div class="stats">
      <div class="stat">
        <span class="stat-label">角色总数</span>
        <b class="stat-value">{{ stats.total }}</b>
        <span class="stat-meta">按分类归拢权限</span>
      </div>
      <div class="stat">
        <span class="stat-label">启用中</span>
        <b class="stat-value">{{ stats.enabled }}</b>
        <span class="stat-meta ok">参与鉴权</span>
      </div>
      <div class="stat">
        <span class="stat-label">已停用</span>
        <b class="stat-value">{{ stats.disabled }}</b>
        <span class="stat-meta muted">不参与鉴权</span>
      </div>
      <div class="stat">
        <span class="stat-label">已配功能权限</span>
        <b class="stat-value">{{ stats.configured }}</b>
        <span class="stat-meta muted">其余只是挂在人身上的标签</span>
      </div>
    </div>

    <p v-if="listError" class="note note-danger" role="alert">{{ listError }}</p>
    <p v-if="notice" class="note">{{ notice }}</p>

    <section class="table-card">
      <div class="toolbar">
        <label class="search">
          <span class="search-icon" aria-hidden="true">⌕</span>
          <input v-model="keyword" type="search" placeholder="搜索角色码、名称或说明" />
        </label>
        <select v-model="categoryFilter" class="select">
          <option value="ALL">全部分类</option>
          <option value="ADMIN">管理台</option>
          <option value="DATA">数据权限</option>
          <option value="FUNCTION">功能</option>
        </select>
        <button class="reset" type="button" @click="resetFilters">重置</button>
        <span class="count">{{ total }} 个角色</span>
      </div>

      <div v-if="loading" class="note">加载中…</div>
      <div v-else-if="roles.length === 0" class="note">
        {{ filterActive ? '没有匹配的角色。换个关键词或重置筛选。' : '还没有角色。' }}
      </div>

      <div v-else class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th scope="col">角色</th>
              <th scope="col">分类</th>
              <th scope="col">说明</th>
              <th scope="col">功能权限</th>
              <th scope="col">状态</th>
              <th scope="col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in roles" :key="r.id">
              <td data-label="角色">
                <div class="role-cell">
                  <b>{{ r.name }}</b>
                  <small class="mono">{{ r.code }}</small>
                </div>
              </td>
              <td data-label="分类">
                <span
                  class="tag"
                  :class="{
                    'cat-admin': r.category === 'ADMIN',
                    'cat-data': r.category === 'DATA',
                  }"
                >
                  {{ CATEGORY_LABEL[r.category] }}
                </span>
              </td>
              <td data-label="说明" class="cell-text">{{ r.description ?? '—' }}</td>
              <td data-label="功能权限">
                <span v-if="r.code === 'super_admin'" class="tag tag-admin">内置超管 · 全部</span>
                <span v-else-if="r.permissionCount > 0" class="perm mono">{{ r.permissionCount }} 项</span>
                <span v-else class="tag tag-off">未配置</span>
              </td>
              <td data-label="状态">
                <span class="state" :class="r.enabled ? 'state-on' : 'state-off'">
                  {{ r.enabled ? '启用' : '停用' }}
                </span>
              </td>
              <td data-label="操作">
                <div class="acts">
                  <button
                    v-if="can(P.IAM_ROLES_PERMISSIONS)"
                    class="act"
                    type="button"
                    @click="openPermissions(r)"
                  >
                    权限
                  </button>
                  <button
                    v-if="can(P.IAM_ROLES_WRITE)"
                    class="act"
                    type="button"
                    @click="openEdit(r)"
                  >
                    编辑
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <footer v-if="!loading && total > 0" class="table-foot">
        <span>共 {{ total }} 个角色 · 停用后不参与鉴权</span>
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


    <div v-if="showCreate" class="modal-mask" @click.self="showCreate = false">
      <div class="modal" role="dialog" aria-modal="true">
        <h2 class="modal-title">新增角色</h2>
        <div class="form">
          <div class="two-col">
            <div class="field">
              <label class="label" for="r-code">角色码</label>
              <input id="r-code" v-model="createForm.code" class="input" placeholder="如 区域经理" />
              <p class="field-note">创建后不可改。</p>
            </div>
            <div class="field">
              <label class="label" for="r-name">名称</label>
              <input id="r-name" v-model="createForm.name" class="input" />
            </div>
          </div>
          <div class="field">
            <label class="label" for="r-cat">分类</label>
            <select id="r-cat" v-model="createForm.category" class="input">
              <option value="ADMIN">管理台（可进管理面）</option>
              <option value="DATA">数据权限（决定能看哪些行/列）</option>
              <option value="FUNCTION">功能开关</option>
            </select>
            <p class="field-note">分类不是标签：把数据权限角色当管理台角色授予会提权。</p>
          </div>
          <div class="field">
            <label class="label" for="r-desc">说明</label>
            <input id="r-desc" v-model="createForm.description" class="input" />
          </div>
        </div>
        <p v-if="createError" class="note note-danger" role="alert">{{ createError }}</p>
        <div class="modal-actions">
          <button class="btn btn-quiet" type="button" @click="showCreate = false">取消</button>
          <button class="btn btn-primary" type="button" :disabled="busy" @click="submitCreate">
            {{ busy ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="editing" class="modal-mask" @click.self="editing = null">
      <div class="modal" role="dialog" aria-modal="true">
        <h2 class="modal-title">编辑角色 · {{ editing.code }}</h2>
        <div class="form">
          <div class="field">
            <label class="label" for="er-name">名称</label>
            <input id="er-name" v-model="editForm.name" class="input" />
          </div>
          <div class="field">
            <label class="label" for="er-cat">分类</label>
            <select id="er-cat" v-model="editForm.category" class="input">
              <option value="ADMIN">管理台</option>
              <option value="DATA">数据权限</option>
              <option value="FUNCTION">功能开关</option>
            </select>
          </div>
          <div class="field">
            <label class="label" for="er-desc">说明</label>
            <input id="er-desc" v-model="editForm.description" class="input" />
          </div>
          <label class="check">
            <input v-model="editForm.enabled" type="checkbox" />
            <span>启用（停用后不参与鉴权）</span>
          </label>
        </div>
        <p v-if="editError" class="note note-danger" role="alert">{{ editError }}</p>
        <div class="modal-actions">
          <button class="btn btn-quiet" type="button" @click="editing = null">取消</button>
          <button class="btn btn-primary" type="button" :disabled="busy" @click="submitEdit">
            {{ busy ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <RolePermissionModal
      v-if="permissionTarget"
      :role="permissionTarget"
      @close="permissionTarget = null"
      @saved="onPermissionsSaved"
    />
  </section>
</template>

<style scoped>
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

.role-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.role-cell b {
  font-size: 12.5px;
  font-weight: 600;
}

.role-cell small {
  margin-top: 2px;
  font-size: 10.5px;
  color: var(--ink-faint);
}

.desc {
  max-width: 34ch;
  color: var(--ink-soft);
  font-size: 11.5px;
}

.table-foot {
  padding: 12px 18px;
  border-top: 1px solid var(--line);
  font-size: 10.5px;
  color: var(--ink-faint);
}

.check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
  cursor: pointer;
}
</style>
