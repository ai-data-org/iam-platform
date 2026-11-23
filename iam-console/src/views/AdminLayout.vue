<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { logout } from '../api/auth'
import { errorMessage } from '../api/http'
import { listNav, resolveHref, type NavItem, type NavSection } from '../api/nav'
import UserMenu from '../components/UserMenu.vue'
import { session } from '../composables/useSession'

/** 账号中心外壳：顶部导航 + 内容区。与 ask 的管理台同一套布局语言。 */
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

async function loadNav(): Promise<void> {
  navError.value = ''
  try {
    navSections.value = await listNav()
  } catch (e: unknown) {
    navError.value = errorMessage(e)
    navSections.value = []
  }
}

onMounted(loadNav)

/**
 * 当前所在的导航组。
 *
 * <h2>为什么只展开一组</h2>
 *
 * <p>13 个导航项平铺时顶栏要换行、每项被压扁，扫一眼看不出哪些属于
 * 哪个系统。改成「当前应用展开、其他应用收进下拉」之后：
 *
 * <ul>
 *   <li>顶栏最多 8 项，一屏放得下</li>
 *   <li>「我在哪个系统里」一目了然——当前组的项是高亮的</li>
 *   <li>切到别的应用仍是一次点击（下拉 → 点项）</li>
 * </ul>
 *
 * <p>IAM 是枢纽，默认展开的永远是它——用户从 IAM 的管理台出发。
 * 跳到问数之后看到的是问数自己的外壳，与本组件无关。
 */
const currentSection = computed<NavSection | null>(
  () => navSections.value.find((s) => s.appCode === 'iam') ?? navSections.value[0] ?? null,
)

/** 其他应用：收进「应用」下拉。 */
const otherSections = computed(() =>
  navSections.value.filter((s) => s !== currentSection.value),
)

const appsOpen = ref(false)

const totalOtherItems = computed(() =>
  otherSections.value.reduce((n, s) => n + s.items.length, 0),
)

function isActive(path: string): boolean {
  // IAM 自己的项用相对路由路径，与 route.path 同一形式
  return route.path.startsWith(path)
}

/** 外部项的完整地址（下拉里用 <a href>）。 */
function hrefOf(item: NavItem, appCode: string): string {
  return resolveHref(item, appCode)
}

/**
 * 窄屏下的导航抽屉。
 *
 * 顶栏在手机上放不下「品牌 + 4 个导航项 + 去问数 + 用户菜单」，
 * 硬挤的结果是每项都缩成一两个字。收进抽屉是标准做法。
 *
 * 切路由时自动关闭：不关的话用户点了导航项，页面换了但抽屉还盖着。
 */
const menuOpen = ref(false)

// 切路由时把两个浮层都关掉：不关的话用户点了导航项，
// 页面换了但抽屉/下拉还盖着
watch(() => route.fullPath, () => {
  menuOpen.value = false
  appsOpen.value = false
})

const displayName = computed(
  () => session.user.value?.displayName || session.user.value?.username || '我',
)

const ROLE_LABELS: Record<string, string> = {
  super_admin: '超级管理员',
  chat2bi: '问数管理台',
}

const roleLabel = computed(() => {
  const role = session.user.value?.roles?.[0]
  return role ? (ROLE_LABELS[role] ?? role) : '已登录'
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

        <!--
          其他应用：收进下拉。

          13 个项平铺时顶栏要换行、每项被压扁，扫一眼看不出哪些属于
          哪个系统。收起之后顶栏最多 8 项，一屏放得下。

          下拉里的链接用 <a href>：那些路径不在 IAM 的路由表里，
          RouterLink 会让 vue-router 接管，表现是页面空白但地址栏变了。
        -->
        <div v-if="otherSections.length > 0" class="apps-menu">
          <button
            class="nav-item apps-trigger"
            type="button"
            :aria-expanded="appsOpen"
            aria-haspopup="true"
            :class="{ 'apps-trigger-open': appsOpen }"
            @click="appsOpen = !appsOpen"
          >
            其他应用
            <span class="apps-count">{{ totalOtherItems }}</span>
            <svg class="caret" viewBox="0 0 10 6" aria-hidden="true">
              <path d="M1 1l4 4 4-4" fill="none" stroke="currentColor" stroke-width="1.4" />
            </svg>
          </button>

          <!--
            桌面：靠 appsOpen 控制显示，绝对定位浮在下方。
            窄屏：CSS 强制显示（抽屉本来就是纵向列表，下拉没有意义）——
            v-if 会把它整个拿掉，那样窄屏就看不到其他应用的项了。
          -->
          <div class="apps-pop" :class="{ 'apps-pop-open': appsOpen }" role="menu">
            <div v-for="section in otherSections" :key="section.appCode" class="apps-group">
              <p class="apps-group-label">{{ section.label }}</p>
              <a
                v-for="item in section.items"
                :key="item.path"
                :href="hrefOf(item, section.appCode)"
                class="apps-item"
                role="menuitem"
              >
                {{ item.label }}
                <span class="apps-item-arrow" aria-hidden="true">↗</span>
              </a>
            </div>
          </div>
        </div>

        <!-- 加载失败时的兜底：至少让 IAM 自己的管理页能用 -->
        <span v-if="navError" class="nav-error" :title="navError">导航加载失败</span>
      </nav>

      <a class="ask-link" href="/app/ask">去问数</a>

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

/* ── 其他应用下拉 ── */
.apps-menu {
  position: relative;
}

.apps-trigger {
  gap: 6px;
  color: var(--ink-soft);
}

.apps-trigger-open {
  background: var(--surface);
  color: var(--accent-deep);
}

.apps-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: var(--accent-soft);
  font-size: 9.5px;
  font-weight: 650;
  color: var(--ink-soft);
}

.caret {
  width: 8px;
  height: 6px;
  opacity: 0.6;
  transition: transform var(--duration-fast) var(--ease-out);
}

.apps-trigger-open .caret {
  transform: rotate(180deg);
}

.apps-pop {
  display: none;
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  z-index: 30;
  min-width: 220px;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  box-shadow: 0 12px 32px -12px rgba(0, 0, 0, 0.24);
}

.apps-pop-open {
  display: block;
}

.apps-group + .apps-group {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px solid var(--line);
}

.apps-group-label {
  margin: 0;
  padding: 5px 10px 3px;
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--ink-faint);
}

.apps-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 7px 10px;
  border-radius: var(--radius-sm);
  font-size: 12.5px;
  color: var(--ink);
  text-decoration: none;
}

.apps-item:hover {
  background: var(--accent-soft);
}

/* 箭头表示"会离开 IAM 管理台"——心里有数比跳过去才发现好 */
.apps-item-arrow {
  font-size: 11px;
  color: var(--ink-faint);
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

.ask-link {
  margin-left: auto;
  font-size: var(--text-sm);
  color: var(--ink-soft);
  text-decoration: none;
}

.ask-link:hover {
  color: var(--accent-deep);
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

  /*
   * 窄屏：下拉变成抽屉里的一个区块，**始终展开**。
   *
   * 触发器隐藏是因为抽屉本身就是一个列表——再套一个"点开才能看到"的
   * 下拉，用户要连点两次才能到另一个应用的管理页。
   */
  .apps-menu {
    width: 100%;
    /* 与上面的 IAM 项之间加一条分隔，视觉上分成两段 */
    margin-top: 6px;
    padding-top: 6px;
    border-top: 1px solid var(--line);
  }

  .apps-trigger {
    display: none;
  }

  .apps-pop {
    display: block;
    position: static;
    min-width: 0;
    padding: 0;
    border: none;
    box-shadow: none;
    background: transparent;
  }

  .nav-item-active {
    box-shadow: none;
    background: var(--accent-soft);
  }

  /* 「去问数」在抽屉里作为最后一项，与导航同样式 */
  .ask-link {
    display: none;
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
