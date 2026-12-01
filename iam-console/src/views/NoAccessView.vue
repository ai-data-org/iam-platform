<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { listMyApps, type AppEntry } from '../api/apps'
import { session } from '../composables/useSession'

/**
 * 没有任何管理页权限时的落地页。
 *
 * 存在的理由：以前登录后硬跳 `/admin/users`，只有"角色"权限的人会被守卫弹回，
 * 而弹回的目标又是 `/admin/users` —— 来回跳，界面看起来像坏了。
 *
 * 这里给一句能读懂的话和一条出路，而不是空白页。
 *
 * ## 为什么这里要给「我的账号」的入口
 *
 * 没有管理权限的用户进不来管理台，而「我的账号」（渠道绑定/解绑）
 * **恰恰是给他们用的**。如果只在管理台的用户菜单里放入口，
 * 这批人就永远看不到它——而他们是绑定出错时最需要自助解绑的人。
 *
 * ## 出口是「进入应用」，不是某个写死的应用
 *
 * 这一页以前只有一个硬编码的「去问数」。那样没有管理权限、但属于别的
 * 应用的用户就被困住了——他既进不去管理台，也被指向了一个与他无关的系统。
 *
 * 现在出口来自 `iam_app.entry_url`：他能进哪些应用，就列哪些。
 */

/** 他能进入的应用。为空时只留「我的账号」——那仍然是一条有意义的出路。 */
const apps = ref<AppEntry[]>([])

onMounted(async () => {
  try {
    apps.value = await listMyApps()
  } catch {
    apps.value = []
  }
})
</script>

<template>
  <section class="no-access">
    <div class="card">
      <span class="mark" aria-hidden="true">!</span>
      <h1 class="page-title">没有可用的管理页</h1>
      <p class="sub">
        当前账号
        <strong>{{ session.user.value?.displayName ?? session.user.value?.username }}</strong>
        没有任何管理页面的功能权限。需要的话，请联系管理员在「角色」页为你的角色勾选相应权限。
      </p>
      <div class="roles">
        <span
          v-for="r in session.user.value?.roles ?? []"
          :key="r"
          class="tag"
        >{{ r }}</span>
        <span v-if="(session.user.value?.roles ?? []).length === 0" class="sub">（无角色）</span>
      </div>
      <div class="acts">
        <a
          v-for="app in apps"
          :key="app.appCode"
          class="btn btn-primary"
          :href="app.entryUrl"
        >进入{{ app.name }}</a>
        <RouterLink to="/account" class="btn btn-quiet">我的账号</RouterLink>
      </div>
    </div>
  </section>
</template>

<style scoped>
.no-access {
  display: grid;
  place-items: center;
  min-height: 60dvh;
  padding: var(--space-6) var(--space-4);
}

.card {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: min(34rem, 100%);
  padding: 40px 36px;
  background: var(--surface);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow);
  text-align: center;
}

/* 出口并排。窄屏换行——每个出口都不该被挤掉 */
.acts {
  display: flex;
  gap: var(--space-3);
  flex-wrap: wrap;
  justify-content: center;
  margin-top: var(--space-4);
}

.mark {
  display: grid;
  place-items: center;
  width: 46px;
  height: 46px;
  margin-bottom: 16px;
  border-radius: 14px;
  background: var(--warn-soft);
  color: var(--warn);
  font-size: 20px;
  font-weight: 800;
}

/* 标题字号来自 global 的 .page-title；这一页只调它与下方说明的间距 */
.page-title {
  margin-bottom: var(--space-2);
}

.sub {
  color: var(--ink-soft);
  font-size: var(--text-sm);
  line-height: 1.75;
}

.roles {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
  margin: 14px 0 20px;
}

.btn {
  display: inline-block;
  text-decoration: none;
}
</style>
