<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { listMyApps, type AppEntry } from '../api/apps'
import { logout } from '../api/auth'
import { errorMessage } from '../api/http'
import { listNav, type NavSection } from '../api/nav'
import UserMenu from '../components/UserMenu.vue'
import { session } from '../composables/useSession'

/** 账号中心外壳：顶部导航 + 内容区。 */
const route = useRoute()
const router = useRouter()

/**
 * 合并导航：IAM 自己的管理页 + 各应用上报的管理页。
 *
 * **服务端已按当前用户权限过滤**，这里不再过滤。让前端过滤意味着把
 * 用户没有的权限码发给它——不是漏洞，但少一层暴露，且能保证
 * 「导航里有的」与「点进去能进的」是同一份判据。
 *
 * 加载失败时**退回 IAM 自己的导航**（见 fallbackNav）：
 * 一个接口挂了不该让整个管理台没法用——别的应用的管理页进不去是小事，
 * 但用户页、角色页是 IAM 自己的，必须随时能进。
 */
const navSections = ref<NavSection[]>([])
const navError = ref('')

/**
 * 「进入应用」：用户能进入的其它系统。
 *
 * <p>**完全由 `iam_app.entry_url` 驱动**，平台代码里没有任何应用地址。
 * 以前这里写死一个「去问数」——那是拆分期的遗留，带来两个失败：
 * 接入别的应用后它没有入口，而没接问数的部署上那是一条永远 404 的链接。
 *
 * <p>加载失败时**不显示这个入口**，而不是显示一个坏链接：一个空的下拉
 * 至少不误导人，而一个指向 404 的按钮会让用户以为系统坏了。
 */
const myApps = ref<AppEntry[]>([])

async function loadApps(): Promise<void> {
  try {
    myApps.value = await listMyApps()
  } catch {
    myApps.value = []
  }
}

async function loadNav(): Promise<void> {
  navError.value = ''
  try {
    navSections.value = await listNav()
  } catch (e: unknown) {
    navError.value = errorMessage(e)
    navSections.value = []
  }
}

onMounted(() => {
  void loadNav()
  void loadApps()
})

/**
 * IAM 自己的导航组。
 *
 * <h2>只显示自己的，不显示别的应用的</h2>
 *
 * <p>别的应用的管理页**不摊在顶栏**：它们各自有自己的导航带，
 * 跳过去看到的仍是那一套，IAM 这边多列几项只是重复。
 *
 * <p>「怎么去别的应用」由另一个入口回答——{@link myApps} 那个
 * 「进入应用」下拉，取的是每个应用注册时填的入口地址。两者是不同的问题：
 * 导航回答"在 IAM 里能进哪些管理页"，入口回答"能去哪些应用"。
 */
const currentSection = computed<NavSection | null>(
  () => navSections.value.find((s) => s.appCode === 'iam') ?? null,
)

function isActive(path: string): boolean {
  // IAM 自己的项用相对路由路径，与 route.path 同一形式
  return route.path.startsWith(path)
}

/**
 * 窄屏下的导航抽屉。
 *
 * 顶栏在手机上放不下「品牌 + 导航项 + 进入应用 + 用户菜单」，
 * 硬挤的结果是每项都缩成一两个字。收进抽屉是标准做法。
 *
 * 切路由时自动关闭：不关的话用户点了导航项，页面换了但抽屉还盖着。
 */
const menuOpen = ref(false)

// 切路由时把两个浮层都关掉：不关的话用户点了导航项，
// 页面换了但抽屉/下拉还盖着
watch(() => route.fullPath, () => {
  menuOpen.value = false
})

const displayName = computed(
  () => session.user.value?.displayName || session.user.value?.username || '我',
)

/**
 * 用户菜单下面那行小字：他最主要的角色。
 *
 * <p>显示名**来自 `/iam/me` 的 `roleNames`**，不是前端写死的映射表。
 * 以前这里维护着 `{ super_admin: '超级管理员', chat2bi: '问数管理台' }`——
 * 平台代码里出现接入应用的业务角色，接第三个应用就要改前端；
 * 而且那个角色在 IAM 里改了名，前端还显示旧名字。
 *
 * <p>查不到名字时显示角色码本身：那是唯一的真实信息，比编一个好听的名字好。
 */
const roleLabel = computed(() => {
  const user = session.user.value
  const role = user?.roles?.[0]
  if (!role) return '已登录'
  return user?.roleNames?.[role] ?? role
})

async function doLogout(): Promise<void> {
  try {
    await logout()
  } finally {
    session.clear()
    await router.replace({ name: 'login' })
  }
}
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <div class="brand">
        <span class="logo" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none">
            <path d="M12 3 4.5 7v10L12 21l7.5-4V7L12 3Z" stroke="currentColor"
              stroke-width="1.6" stroke-linejoin="round" />
            <circle cx="12" cy="12" r="2.6" fill="currentColor" />
          </svg>
        </span>
        <span class="wordmark">账号中心</span>
      </div>

      <!-- 窄屏才出现：导航收进抽屉 -->
      <button
        class="menu-toggle"
        type="button"
        :aria-expanded="menuOpen"
        aria-controls="main-nav"
        aria-label="导航菜单"
        @click="menuOpen = !menuOpen"
      >
        <span class="menu-bar" :class="{ 'menu-bar-open': menuOpen }" />
      </button>

      <nav id="main-nav" class="nav" :class="{ 'nav-open': menuOpen }" aria-label="账号中心导航">
        <!--
          当前应用（IAM 自己）的项：平铺。
          用 <RouterLink>，它会自动加上 router base /iam/app/。
        -->
        <template v-if="currentSection">
          <template v-for="item in currentSection.items" :key="item.path">
            <RouterLink
              :to="item.path"
              class="nav-item"
              :class="{ 'nav-item-active': isActive(item.path) }"
            >
              {{ item.label }}
            </RouterLink>
          </template>
        </template>

        <!-- 加载失败时的兜底：至少让 IAM 自己的管理页能用 -->
        <span v-if="navError" class="nav-error" :title="navError">导航加载失败</span>
      </nav>

      <!--
        进入应用：完全由已注册应用的 entryUrl 驱动。

        以前这里写死 <a href="/app/ask">去问数</a>。那样平台就只认一个应用：
        新接入的系统没有入口，而没接问数的部署上这条链接永远 404。
        现在没有任何具体应用的地址——清单来自 iam_app。
      -->
      <nav v-if="myApps.length > 0" class="apps-nav" aria-label="进入应用">
        <a
          v-for="app in myApps"
          :key="app.appCode"
          class="apps-link"
          :href="app.entryUrl"
          :title="app.description ?? app.name"
        >
          {{ app.name }}
          <svg class="apps-out" viewBox="0 0 12 12" aria-hidden="true">
            <path d="M4 2h6v6M10 2 3 9" fill="none" stroke="currentColor"
              stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </a>
      </nav>

      <UserMenu
        :name="displayName"
        :username="session.user.value?.username"
        :meta="roleLabel"
        @logout="doLogout"
      >
        <!--
          「我的账号」放在用户菜单里而不是顶部导航：
          导航那排是**管理别人的**（用户/组织/角色），
          这一项是看自己的。混在一起会让人以为它也是一个管理功能。
        -->
        <RouterLink to="/account" class="user-pop-item">我的账号</RouterLink>
      </UserMenu>
    </header>

    <main class="content">
      <RouterView />
    </main>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100dvh;
  display: grid;
  grid-template-rows: auto 1fr;
}

.topbar {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: 0 var(--space-5);
  /*
   * 高度从固定 68px 改成 min-height：合并导航后有 13 个项，
   * 窄一点的屏幕放不下一行。固定高度会让第二个 flex 行溢出到内容区。
   */
  min-height: 68px;
  flex-wrap: wrap;
  background: color-mix(in srgb, var(--surface) 82%, transparent);
  backdrop-filter: blur(14px);
  border-bottom: 1px solid var(--line);
  position: sticky;
  top: 0;
  z-index: 10;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.logo {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 31px;
  height: 31px;
  border-radius: 9px;
  background: var(--ink);
  color: var(--surface);
}

.wordmark {
  font-size: var(--text-base);
  font-weight: 750;
  letter-spacing: 0.04em;
  color: var(--ink);
}

.brand-meta {
  margin-left: var(--space-1);
  font-size: 9px;
  letter-spacing: 0.16em;
  color: var(--ink-faint);
}

/* 导航是一组分段控件，不是页眉下划线——C 方向靠"浮起的白药丸"表达当前项 */
.nav {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px 4px;
  padding: 4px;
  border-radius: 11px;
  background: var(--surface-sunk);
  /* 13 个导航项放不下一行时换行，而不是把每项压成一个字宽 */
  min-width: 0;
}

.nav-error {
  padding: 6px 10px;
  font-size: 11px;
  color: var(--danger-ink);
  cursor: help;
}

.nav-item {
  display: inline-flex;
  align-items: center;
  /* 文字不换行、不被 flex 压扁——否则「用户」会变成「用」+
     「户」两行，看起来像排版坏了 */
  white-space: nowrap;
  flex: none;
  padding: 6px 11px;
  border-radius: 8px;
  font-size: 12.5px;
  font-weight: 550;
  color: var(--ink-soft);
  text-decoration: none;
  transition: color var(--duration-fast) var(--ease-out),
    background-color var(--duration-fast) var(--ease-out),
    box-shadow var(--duration-fast) var(--ease-out);
}

.nav-item:hover {
  color: var(--ink);
}

.nav-item-active {
  background: var(--surface);
  color: var(--accent-deep);
  font-weight: 650;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08);
}

/* 「进入应用」：一组文字链接，不是按钮——它不该和主操作抢注意力 */
.apps-nav {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-left: auto;
  flex-wrap: wrap;
}

.apps-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 6px 9px;
  border-radius: 8px;
  font-size: var(--text-sm);
  color: var(--ink-soft);
  text-decoration: none;
  white-space: nowrap;
  transition: background-color var(--duration-fast) var(--ease-out),
    color var(--duration-fast) var(--ease-out);
}

.apps-link:hover {
  background: var(--accent-soft);
  color: var(--accent-deep);
}

/* 外链箭头：小、淡，只提示"会离开本平台" */
.apps-out {
  width: 9px;
  height: 9px;
  opacity: 0.55;
}

/* 菜单按钮：桌面隐藏，窄屏才出现 */
.menu-toggle {
  display: none;
  margin-left: auto;
  width: 38px;
  height: 38px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  cursor: pointer;
  position: relative;
}

.menu-bar,
.menu-bar::before,
.menu-bar::after {
  position: absolute;
  left: 50%;
  width: 16px;
  height: 1.5px;
  background: var(--ink);
  border-radius: 1px;
  transform: translateX(-50%);
  transition: transform var(--duration-fast) var(--ease-out),
    opacity var(--duration-fast) var(--ease-out);
}

.menu-bar {
  top: 50%;
  margin-top: -0.75px;
}

.menu-bar::before,
.menu-bar::after {
  content: '';
  left: 0;
  transform: none;
}

.menu-bar::before {
  top: -5px;
}

.menu-bar::after {
  top: 5px;
}

/* 展开时变成 X */
.menu-bar-open {
  background: transparent;
}

.menu-bar-open::before {
  transform: translateY(5px) rotate(45deg);
}

.menu-bar-open::after {
  transform: translateY(-5px) rotate(-45deg);
}

.content {
  padding: 28px 34px 40px;
  max-width: 1280px;
  width: 100%;
  margin: 0 auto;
}

/*
 * 窄屏：导航收进抽屉。
 *
 * 之前的做法是让顶栏 flex-wrap、导航换到第二行并横向滚动——
 * 在 860px 下勉强能用，但到 400px 时品牌 + 导航 + 用户菜单挤成三行，
 * 内容区被顶下去一大截。抽屉更干净。
 */
@media (max-width: 860px) {
  .topbar {
    padding: 0 var(--space-4);
    gap: var(--space-3);
  }

  .menu-toggle {
    display: block;
  }

  .nav {
    position: absolute;
    top: 100%;
    left: 0;
    right: 0;
    flex-direction: column;
    /* 桌面那套 flex-wrap: wrap 在这里必须关掉：
       抽屉是纵向列表，wrap 会让分组并排成两栏（实测踩到） */
    flex-wrap: nowrap;
    align-items: stretch;
    gap: 2px;
    padding: var(--space-2);
    border-radius: 0;
    border-bottom: 1px solid var(--line);
    background: var(--surface);
    box-shadow: 0 12px 24px -12px rgba(0, 0, 0, 0.18);

    /* 默认收起。用 max-height 而不是 display:none 才能有过渡 */
    max-height: 0;
    overflow: hidden;
    opacity: 0;
    pointer-events: none;
    transition:
      max-height var(--duration) var(--ease-out),
      opacity var(--duration-fast) var(--ease-out);
  }

  /*
   * 抽屉展开。max-height 要够大：13 个项 + 两个分组标题在手机上
   * 约 700px，320px 会截断——表现是"下面的项看不见但页面能滚"，
   * 而用户不知道该滚。
   */
  .nav-open {
    max-height: min(80dvh, 900px);
    overflow-y: auto;
    opacity: 1;
    pointer-events: auto;
  }

  .nav-item {
    padding: 11px 14px;
    border-radius: var(--radius);
  }

  .nav-item-active {
    box-shadow: none;
    background: var(--accent-soft);
  }

  /* 进入应用：抽屉里跟着导航走，做成整行的项 */
  .apps-nav {
    order: 99;
    width: 100%;
    margin-left: 0;
    padding-top: var(--space-2);
    border-top: 1px solid var(--line);
  }

  .apps-link {
    width: 100%;
    justify-content: flex-start;
  }

  .content {
    padding: var(--space-5) var(--space-4) var(--space-6);
  }
}

/* 手机：再收紧一点 */
@media (max-width: 520px) {
  .wordmark {
    font-size: 14px;
  }

  .content {
    padding: var(--space-4) var(--space-3) var(--space-5);
  }
}
</style>
