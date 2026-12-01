<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { listMyApps, type AppEntry } from '../api/apps'
import { captchaUrl, ensureCsrf, login, newCheckKey } from '../api/auth'
import { errorMessage } from '../api/http'
import { session } from '../composables/useSession'
import { firstAllowedPath } from '../router'

/**
 * 登录页：统一身份入口。
 *
 * ## 它同时是授权码流程的一环
 *
 * 授权服务器在未认证时会把人送到 `/iam/app/login?returnTo=/oauth2/authorize?...`。
 * 登录成功后必须**跳回 returnTo**，否则授权码流程就断在这里——
 * 用户看到的是"登录成功了但没进系统"。
 *
 * ## 它不签发令牌
 *
 * 登录接口只建立服务端会话（SESSION Cookie）。令牌由授权码流程签发。
 *
 * ## 版式：左「平台说明」，右「登录卡」
 *
 * 左边**不展示任何一个接入应用的预览**。IAM 是独立平台——
 * 在登录页上给某一个应用做广告，会让新用户以为"这个账号只能用来访问它"。
 *
 * 换成平台自己的说明：它是谁、管什么。**「已接入」那一行来自
 * `/iam/me/apps`**（与顶栏「进入应用」同一份数据），不是写死的名字：
 * 以前那里硬编码了「问数 / 数据质量」，接第三个应用就要改前端。
 */
const route = useRoute()
const router = useRouter()

const username = ref('')
const password = ref('')
const captcha = ref('')
const checkKey = ref(newCheckKey())
const submitting = ref(false)
const error = ref('')

const captchaSrc = computed(() => captchaUrl(checkKey.value))

function refreshCaptcha(): void {
  // 换 key 就是换图：后端按 key 存验证码，旧 key 的那张立即失效
  checkKey.value = newCheckKey()
  captcha.value = ''
}

/**
 * 归一化 returnTo：只接受同源地址，返回 path+query。
 *
 * 授权服务器存下来的是**绝对地址**（`http://host/oauth2/authorize?...`），
 * 而 `//evil.com` 这类协议相对写法必须挡掉——否则就是一个开放重定向。
 */
function safeReturnTo(value: unknown): string | null {
  if (typeof value !== 'string' || value.trim() === '') return null
  try {
    const url = new URL(value, window.location.origin)
    if (url.origin !== window.location.origin) return null
    return url.pathname + url.search + url.hash
  } catch {
    return null
  }
}

async function submit(): Promise<void> {
  if (submitting.value) return
  error.value = ''

  if (!username.value.trim() || !password.value) {
    error.value = '请填写账号与密码'
    return
  }
  if (!captcha.value.trim()) {
    error.value = '请填写验证码'
    return
  }

  submitting.value = true
  try {
    await ensureCsrf()
    const principal = await login(
      username.value.trim(),
      password.value,
      captcha.value.trim(),
      checkKey.value,
    )
    session.setUser(principal)

    const target = safeReturnTo(route.query.returnTo)
    if (target && target.startsWith('/oauth2')) {
      // 授权服务器的端点：整页跳转，让浏览器带着会话继续授权码流程
      window.location.assign(target)
      return
    }
    // 没有 returnTo 时跳**第一个有权限的页面**。写死 /admin/users 的话，
    // 只有「角色」权限的人会被守卫弹回来，而弹回的目标又是 /admin/users——来回跳
    await router.replace(target ?? firstAllowedPath(principal.permissions ?? []) ?? '/no-access')
  } catch (e: unknown) {
    error.value = errorMessage(e)
    // 验证码一次性，失败后必须换一张
    refreshCaptcha()
  } finally {
    submitting.value = false
  }
}

/**
 * 「已接入」的应用清单。
 *
 * 登录页是**未登录**状态，`/iam/me/apps` 会 401——那没关系：拿不到就不显示
 * 那一行，而不是让它报错挡住登录。这也是为什么它不在 `onMounted` 里 await：
 * 登录页不该为了一个装饰性信息卡在网络上。
 */
const myApps = ref<AppEntry[]>([])

async function loadApps(): Promise<void> {
  try {
    myApps.value = await listMyApps()
  } catch {
    myApps.value = []
  }
}

onMounted(async () => {
  void loadApps()
  // 先取一次 CSRF：写请求要带 X-XSRF-TOKEN，而它来自这次响应下发的 Cookie
  try {
    await ensureCsrf()
  } catch (e: unknown) {
    error.value = `初始化失败：${errorMessage(e)}`
  }
})

/** 左侧说明里列的能力。写静态内容：它不依赖任何接口，登录页不该有额外请求。 */
const capabilities = [
  {
    k: 'org',
    title: '组织与兼岗',
    desc: '一个人可以属于多个组织，数据权限取并集',
  },
  {
    k: 'role',
    title: '角色与功能权限',
    desc: '页面、按钮、接口逐项控制，按应用划分',
  },
  {
    k: 'data',
    title: '数据权限',
    desc: '按组织层级下发可见范围，行级与列级',
  },
  {
    k: 'sso',
    title: '单点登录',
    desc: '一次登录，进入所有接入的应用',
  },
]
</script>

<template>
  <main class="login">
    <div class="grid-bg" aria-hidden="true" />

    <header class="brand">
      <span class="mark" aria-hidden="true">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path
            d="M12 3 4.5 7v10L12 21l7.5-4V7L12 3Z"
            stroke="currentColor"
            stroke-width="1.6"
            stroke-linejoin="round"
          />
          <circle cx="12" cy="12" r="2.6" fill="currentColor" />
        </svg>
      </span>
      <div class="brand-text">
        <b>账号中心</b>
        <small class="mono">IAM PLATFORM</small>
      </div>
    </header>

    <div class="layout">
      <!-- 左：这个平台是什么 -->
      <section class="intro">
        <p class="eyebrow mono">统一身份 · 统一权限</p>
        <h1>
          一个账号，<br />
          进入所有接入的系统。
        </h1>
        <p class="lede">
          用户、组织、角色与数据权限都在这里维护。接入的应用不再各建一套账号，
          离职时也只删一次。
        </p>

        <ul class="caps">
          <li v-for="c in capabilities" :key="c.k">
            <span class="cap-icon" :data-kind="c.k" aria-hidden="true" />
            <div>
              <b>{{ c.title }}</b>
              <small>{{ c.desc }}</small>
            </div>
          </li>
        </ul>

        <p v-if="myApps.length > 0" class="apps">
          <span class="apps-label mono">已接入</span>
          <span v-for="app in myApps" :key="app.appCode" class="chip">{{ app.name }}</span>
        </p>
      </section>

      <!-- 右：登录卡 -->
      <section class="card">
        <h2>登录</h2>
        <p class="sub">使用你的账号继续</p>

        <form class="form" @submit.prevent="submit">
          <label class="field">
            <span class="label">账号</span>
            <input
              v-model="username"
              class="input"
              type="text"
              autocomplete="username"
              autofocus
              :disabled="submitting"
            />
          </label>

          <label class="field">
            <span class="label">密码</span>
            <input
              v-model="password"
              class="input"
              type="password"
              autocomplete="current-password"
              :disabled="submitting"
            />
          </label>

          <label class="field">
            <span class="label">验证码</span>
            <div class="captcha-row">
              <input
                v-model="captcha"
                class="input"
                type="text"
                maxlength="4"
                autocomplete="off"
                :disabled="submitting"
              />
              <button
                type="button"
                class="captcha-box"
                title="点击换一张"
                aria-label="验证码，点击换一张"
                @click="refreshCaptcha"
              >
                <img :src="captchaSrc" alt="" />
              </button>
            </div>
          </label>

          <p v-if="error" class="note note-danger" role="alert">{{ error }}</p>

          <button class="btn btn-primary submit" type="submit" :disabled="submitting">
            {{ submitting ? '登录中…' : '登录' }}
          </button>
        </form>

        <p class="fine">
          账号由管理员分配。忘记密码或账号异常，请联系组织管理员。
        </p>
      </section>
    </div>

    <footer class="foot mono">
      <span>IAM Platform</span>
      <span class="dot" aria-hidden="true">·</span>
      <span>OAuth 2.1 · 不透明令牌</span>
    </footer>
  </main>
</template>

<style scoped>
.login {
  position: relative;
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  padding: var(--space-6) clamp(20px, 5vw, 64px) var(--space-5);
  background: var(--paper);
  overflow: hidden;
}

/*
 * 背景网格。极淡的等距线，只给"这是一套基础设施"的氛围，不承载信息。
 * 用 radial-gradient 遮罩让它从中部淡出——整屏铺满会显得吵。
 */
.grid-bg {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(to right, var(--line) 1px, transparent 1px),
    linear-gradient(to bottom, var(--line) 1px, transparent 1px);
  background-size: 56px 56px;
  opacity: 0.4;
  mask-image: radial-gradient(ellipse 70% 60% at 50% 40%, #000 30%, transparent 78%);
  -webkit-mask-image: radial-gradient(ellipse 70% 60% at 50% 40%, #000 30%, transparent 78%);
  pointer-events: none;
}

/* ── 品牌 ── */
.brand {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 11px;
}

.mark {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--ink);
  color: var(--surface);
}

.mark svg {
  width: 20px;
  height: 20px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}

.brand-text b {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.brand-text small {
  font-size: 9px;
  letter-spacing: 0.18em;
  color: var(--ink-faint);
}

/* ── 主体：左说明 + 右登录 ── */
.layout {
  position: relative;
  z-index: 2;
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(340px, 420px);
  align-items: center;
  gap: clamp(32px, 6vw, 96px);
  width: min(1080px, 100%);
  margin: 0 auto;
  padding: var(--space-6) 0;
}

/* ── 左：平台说明 ── */
.intro {
  max-width: 480px;
}

.eyebrow {
  margin: 0;
  font-size: 10px;
  letter-spacing: 0.2em;
  color: var(--ink-faint);
  text-transform: uppercase;
}

/* 登录页的营销大标题。它**不是**页面标题——这一页没有管理面那套
   页头，左边这句是宣传语，右边登录卡才是主体。所以它走 display 一档，
   与 .page-title（管理页/我的账号/绑定页）刻意不同。
   以前这里是手写的 clamp + 760 字重，是全站第五六种"标题字号"。 */
.intro h1 {
  margin: 16px 0 0;
  font-family: var(--font-display);
  font-size: var(--text-display);
  line-height: 1.22;
  font-weight: var(--heading-weight);
  letter-spacing: -0.025em;
}

.lede {
  margin: 16px 0 0;
  font-size: var(--text-sm);
  line-height: 1.75;
  color: var(--ink-soft);
}

.caps {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px 22px;
  margin: 30px 0 0;
  padding: 0;
  list-style: none;
}

.caps li {
  display: flex;
  gap: 10px;
}

.caps b {
  display: block;
  font-size: 13px;
  font-weight: 650;
}

.caps small {
  display: block;
  margin-top: 3px;
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--ink-soft);
}

/* 能力图标：几何形状而不是彩色图标。整站单色，形状承载语义 */
.cap-icon {
  flex: none;
  width: 16px;
  height: 16px;
  margin-top: 1px;
  border: 1.5px solid var(--ink);
  border-radius: 3px;
  opacity: 0.85;
}

.cap-icon[data-kind='org'] {
  border-radius: 50% 50% 50% 2px;
}

.cap-icon[data-kind='role'] {
  border-radius: 3px;
  background: linear-gradient(to bottom right, var(--ink) 50%, transparent 50%);
}

.cap-icon[data-kind='data'] {
  height: 9px;
  margin-top: 4px;
  border-radius: 2px;
}

.cap-icon[data-kind='sso'] {
  border-radius: 50%;
  box-shadow: inset 0 0 0 3px var(--paper);
}

.apps {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 30px 0 0;
  flex-wrap: wrap;
}

.apps-label {
  font-size: 10px;
  letter-spacing: 0.16em;
  color: var(--ink-faint);
  text-transform: uppercase;
  margin-right: 2px;
}

.chip {
  padding: 4px 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  background: var(--surface);
  font-size: 11.5px;
  color: var(--ink-soft);
}

/* ── 右：登录卡 ── */
.card {
  padding: clamp(24px, 3vw, 34px);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04), 0 18px 44px -20px rgba(0, 0, 0, 0.18);
}

/* 登录卡的标题不属于「页面标题」——页面标题是左边那句营销大标题。
   这里是页面内的一个卡片标题，与弹窗标题同档。 */
.card h2 {
  margin: 0;
  font-size: var(--heading-modal);
  font-weight: var(--heading-weight);
  letter-spacing: var(--heading-tracking);
}

.card .sub {
  margin: 6px 0 0;
  font-size: 12.5px;
  color: var(--ink-soft);
}

.form {
  display: flex;
  flex-direction: column;
  gap: 15px;
  margin-top: 24px;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.label {
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--ink-soft);
}

.input {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--line-strong);
  border-radius: var(--radius-sm);
  background: var(--surface);
  font-size: 13.5px;
  color: var(--ink);
  transition: border-color 140ms ease, box-shadow 140ms ease;
}

.input:focus {
  outline: none;
  border-color: var(--ink);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

.input:disabled {
  background: var(--surface-sunk);
  color: var(--ink-faint);
}

.captcha-row {
  display: flex;
  gap: 10px;
}

.captcha-row .input {
  flex: 1;
  min-width: 0;
  letter-spacing: 0.24em;
  font-family: var(--font-mono);
}

.captcha-box {
  flex: none;
  width: 104px;
  height: 42px;
  padding: 0;
  border: 1px solid var(--line-strong);
  border-radius: var(--radius-sm);
  background: var(--surface-sunk);
  overflow: hidden;
  cursor: pointer;
}

.captcha-box img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.submit {
  margin-top: 6px;
  width: 100%;
  padding: 11px 16px;
  font-size: 13.5px;
  font-weight: 650;
  letter-spacing: 0.04em;
}

.fine {
  margin: 18px 0 0;
  font-size: 11px;
  line-height: 1.6;
  color: var(--ink-faint);
}

/* ── 页脚 ── */
.foot {
  position: relative;
  z-index: 2;
  display: flex;
  justify-content: center;
  gap: 8px;
  font-size: 10px;
  letter-spacing: 0.08em;
  color: var(--ink-faint);
}

.foot .dot {
  opacity: 0.5;
}

/* ── 窄屏：单列，说明区收成一行标题 ── */
@media (max-width: 860px) {
  .layout {
    grid-template-columns: 1fr;
    gap: 28px;
    align-items: start;
    padding: var(--space-5) 0 var(--space-6);
  }

  .intro {
    max-width: none;
  }

  /* 手机上 display 档的 clamp 下限仍然偏大，单收一档。
     这是**唯一**该在窄屏单独调的大标题——页面标题走 .page-title 的规则。 */
  .intro h1 {
    font-size: 1.6rem;
  }

  .lede,
  .caps {
    display: none;
  }

  .apps {
    margin-top: 16px;
  }

  .card {
    width: 100%;
  }
}
</style>
