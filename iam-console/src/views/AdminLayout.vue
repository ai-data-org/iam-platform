<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { logout } from '../api/auth'
import UserMenu from '../components/UserMenu.vue'
import { session } from '../composables/useSession'
import { usePermissions } from '../composables/usePermissions'
import { ADMIN_PAGES } from '../router'

/** 账号中心外壳：顶部导航 + 内容区。与 ask 的管理台同一套布局语言。 */
const route = useRoute()
const router = useRouter()
const { can } = usePermissions()

/**
 * 导航只列**有权限**的页面。
 *
 * 清单来自 `router.ts` 的 `ADMIN_PAGES`，与路由守卫读同一份——
 * 两处各写一遍的话，迟早出现"菜单里看得见、点进去被弹回"。
 */
const NAV = computed(() =>
  ADMIN_PAGES.filter((page) => can(page.permission)).map((page) => ({
    name: page.name,
    path: page.path,
    label: page.label,
  })),
)

function isActive(path: string): boolean {
  return route.path.startsWith(path)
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

watch(() => route.fullPath, () => {
  menuOpen.value = false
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
        <RouterLink
          v-for="item in NAV"
          :key="item.name"
          :to="item.path"
          class="nav-item"
          :class="{ 'nav-item-active': isActive(item.path) }"
        >
          {{ item.label }}
        </RouterLink>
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
  gap: var(--space-5);
  padding: 0 var(--space-6);
  height: 68px;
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
  gap: 4px;
  padding: 4px;
  border-radius: 11px;
  background: var(--surface-sunk);
}

.nav-item {
  display: inline-flex;
  align-items: center;
  padding: 7px 15px;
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

  .nav-open {
    max-height: 320px;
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
