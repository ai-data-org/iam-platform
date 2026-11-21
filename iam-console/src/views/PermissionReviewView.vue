<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { errorMessage } from '../api/http'
import {
  approvePending,
  KIND_LABEL,
  listPending,
  rejectPending,
  type PendingPermission,
} from '../api/permissions'

/**
 * 权限审核。
 *
 * 应用启动时上报自己的权限清单。新码进待审核——因为上报是**代码行为**，
 * 一个 bug 可能上报一堆垃圾码，而权限码一旦分给角色，清理很麻烦。
 *
 * 标签变更直接生效不审核（只是文案）；权限码"消失"什么都不做
 * （区分不了"真删了"和"上报有 bug / 降级"）。
 */
const rows = ref<PendingPermission[]>([])
const loading = ref(false)
const error = ref('')
const notice = ref('')
const busy = ref(false)

/** 按应用分组：一次上报通常来自一个应用，分组后更容易判断"这批是不是合理"。 */
const grouped = computed(() => {
  const map = new Map<string, PendingPermission[]>()
  for (const r of rows.value) {
    const list = map.get(r.appCode) ?? []
    list.push(r)
    map.set(r.appCode, list)
  }
  return [...map.entries()].map(([appCode, items]) => ({ appCode, items }))
})

const selected = ref<Set<number>>(new Set())

const allSelected = computed(
  () => rows.value.length > 0 && selected.value.size === rows.value.length,
)

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    rows.value = await listPending()
    // 清掉已不存在的选中项
    const live = new Set(rows.value.map((r) => r.id))
    selected.value = new Set([...selected.value].filter((id) => live.has(id)))
  } catch (e: unknown) {
    error.value = errorMessage(e)
  } finally {
    loading.value = false
  }
}

onMounted(load)

function toggle(id: number): void {
  const next = new Set(selected.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  selected.value = next
}

function toggleAll(): void {
  selected.value = allSelected.value
    ? new Set()
    : new Set(rows.value.map((r) => r.id))
}

/** 选中（或全部选中的）某个应用下的码。 */
function toggleGroup(appCode: string): void {
  const group = rows.value.filter((r) => r.appCode === appCode)
  const allIn = group.every((r) => selected.value.has(r.id))
  const next = new Set(selected.value)
  for (const r of group) {
    if (allIn) next.delete(r.id)
    else next.add(r.id)
  }
  selected.value = next
}

function groupAllSelected(appCode: string): boolean {
  const group = rows.value.filter((r) => r.appCode === appCode)
  return group.length > 0 && group.every((r) => selected.value.has(r.id))
}

async function doApprove(ids: number[]): Promise<void> {
  if (ids.length === 0) return
  busy.value = true
  try {
    const n = await approvePending(ids)
    notice.value = `已通过 ${n} 个权限码`
    await load()
  } catch (e: unknown) {
    notice.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function doReject(ids: number[]): Promise<void> {
  if (ids.length === 0) return
  busy.value = true
  try {
    const n = await rejectPending(ids)
    notice.value = `已拒绝 ${n} 个权限码`
    await load()
  } catch (e: unknown) {
    notice.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section>
    <header class="page-head">
      <div>
        <h1 class="page-title">权限审核</h1>
        <p class="sub">
          应用启动时上报自己的权限清单，新码需要确认后才会出现在角色配置界面。
        </p>
      </div>
      <div class="head-actions">
        <button class="btn" type="button" :disabled="busy" @click="load">刷新</button>
        <button
          class="btn btn-primary"
          type="button"
          :disabled="busy || selected.size === 0"
          @click="doApprove([...selected])"
        >
          通过选中（{{ selected.size }}）
        </button>
      </div>
    </header>

    <p v-if="error" class="note note-danger" role="alert">{{ error }}</p>
    <p v-if="notice" class="note">{{ notice }}</p>

    <div v-if="loading" class="note">加载中…</div>
    <div v-else-if="rows.length === 0" class="note">
      没有待审核的权限码。应用上报的新权限码会出现在这里。
    </div>

    <div v-else class="table-card">
      <div class="toolbar">
        <label class="check">
          <input type="checkbox" :checked="allSelected" @change="toggleAll" />
          全选（{{ rows.length }}）
        </label>
      </div>

      <div v-for="g in grouped" :key="g.appCode" class="group">
        <div class="group-head">
          <label class="check check-plain">
            <input
              type="checkbox"
              :checked="groupAllSelected(g.appCode)"
              @change="toggleGroup(g.appCode)"
            />
            应用 <code class="mono">{{ g.appCode }}</code>
            <span class="count">{{ g.items.length }} 项</span>
          </label>
          <button
            class="act"
            type="button"
            :disabled="busy"
            @click="doApprove(g.items.map((i) => i.id))"
          >
            全部通过
          </button>
        </div>

        <table class="data">
          <thead>
            <tr>
              <th scope="col" class="col-check"></th>
              <th scope="col">权限码</th>
              <th scope="col">名称</th>
              <th scope="col">类型</th>
              <th scope="col">上级</th>
              <th scope="col">上报时间</th>
              <th scope="col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in g.items" :key="r.id">
              <td class="col-check">
                <input
                  type="checkbox"
                  :checked="selected.has(r.id)"
                  @change="toggle(r.id)"
                />
              </td>
              <td class="mono">{{ r.code }}</td>
              <td>
                {{ r.label }}
                <span v-if="r.sensitive" class="tag tag-warn">敏感</span>
              </td>
              <td><span class="tag">{{ KIND_LABEL[r.kind] }}</span></td>
              <td class="mono muted">{{ r.parentCode ?? '—' }}</td>
              <td class="muted">{{ r.reportedAt?.replace('T', ' ') ?? '—' }}</td>
              <td>
                <div class="acts">
                  <button class="act" type="button" :disabled="busy" @click="doApprove([r.id])">
                    通过
                  </button>
                  <button class="act act-danger" type="button" :disabled="busy" @click="doReject([r.id])">
                    拒绝
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>

<style scoped>
.head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.group + .group {
  border-top: 1px solid var(--line);
}

.group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 18px;
  background: var(--surface-sunk);
}

.check-plain {
  border: none;
  background: transparent;
  padding: 0;
  font-size: 12.5px;
}

.check-plain .count {
  margin-left: 6px;
  color: var(--ink-faint);
  font-size: 11px;
}

.col-check {
  width: 36px;
  padding-right: 0;
}

.muted {
  color: var(--ink-faint);
  font-size: 11.5px;
}

@media (max-width: 640px) {
  .head-actions {
    width: 100%;
  }

  .head-actions .btn {
    flex: 1;
  }
}
</style>
