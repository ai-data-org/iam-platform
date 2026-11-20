import { createApp } from 'vue'
import App from './App.vue'
import { router } from './router'
import './styles/tokens.css'
import './styles/global.css'

/**
 * 首屏骨架的处理。
 *
 * `index.html` 里有一份登录页的静态骨架（`#boot`），目的是让浏览器在
 * JS 下载执行完之前就能画出内容——纯客户端渲染时 FCP = LCP = JS 执行时刻，
 * 实测 1604ms。加了骨架之后首屏在解析 HTML 时就出现。
 *
 * 骨架是**登录页专属**的。其他路由（用户/组织/角色/应用）进来时如果还留着它，
 * 用户会看到"登录页闪一下再变成管理台"。所以挂载前先判断路由：
 *
 * - 登录页：保留骨架，让它在 Vue 渲染出同样内容之前顶着。Vue 挂载时
 *   `#app` 的内容会替换，但 `#boot` 是它的兄弟节点，要手动移除
 * - 其他路由：立刻隐藏骨架，直接等 Vue 渲染（那些页面本来也没有骨架）
 *
 * **骨架不能靠 CSS 自动消失**：它和 `#app` 是兄弟节点，Vue 只管 `#app`。
 * 忘了移除的表现是页面顶部多出一整块重复内容。
 */
function dismissBoot(): void {
  const boot = document.getElementById('boot')
  if (!boot) return
  boot.remove()
}

const isLoginRoute = window.location.pathname.endsWith('/login')

if (!isLoginRoute) {
  // 非登录页：立刻藏起来，避免闪一下登录页
  document.getElementById('boot')?.classList.add('hide')
}

const app = createApp(App).use(router)

router.isReady().then(() => {
  app.mount('#app')
  // 挂载完成后再移除骨架：顺序反过来的话，中间会有一帧空白
  dismissBoot()
})
