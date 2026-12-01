import { defineConfig, type Plugin } from 'vite'
import vue from '@vitejs/plugin-vue'

/**
 * 把首屏 CSS 内联进 HTML，消除渲染阻塞。
 *
 * ## 为什么
 *
 * 实测（4G + 4x CPU 降速）：CSS 39KB 要 549ms 才下载完，而它是
 * **渲染阻塞**资源——浏览器拿到它之前不画任何东西。即使 HTML 里
 * 已经有骨架，骨架也得等 CSS 才能正确显示。
 *
 * 内联之后 CSS 随 HTML 一起到达，首屏不再有第二个往返。
 *
 * ## 代价
 *
 * 每个 HTML 响应多 ~40KB（gzip 后 ~7.5KB）。这个应用只有一个 HTML
 * 入口，且它本来就是首屏的关键路径——把 CSS 挪进 HTML 不增加总字节，
 * 只是提前了到达时间。缓存方面：HTML 本来就不该长缓存（要能发新版本），
 * 而 CSS 原本可以长缓存。这里做了取舍：**首屏速度优先**。
 *
 * ## 只处理这一个 HTML
 *
 * 这个项目只有一个入口（index.html）。如果以后加了第二个页面，
 * 这段逻辑要改成按页面判断哪些 CSS 是首屏必需的——全量内联会让
 * 后续页面白白多下载一堆样式。
 */
function inlineCriticalCss(): Plugin {
  return {
    name: 'inline-critical-css',
    apply: 'build',
    enforce: 'post',
    /**
     * 在 `generateBundle` 里改，不是 `closeBundle`。
     *
     * `closeBundle` 时产物**已经写到磁盘**了，改内存里的 bundle 不生效——
     * 实测踩到过：插件看起来跑了，HTML 大小没变，也没有任何报错。
     * `generateBundle` 拿到的正是即将写盘的资源，改这里才会进产物。
     */
    generateBundle(_options, bundle) {
      const htmlAsset = Object.entries(bundle).find(
        ([name, item]) => name.endsWith('.html') && item.type === 'asset',
      )
      if (!htmlAsset) return

      const [, asset] = htmlAsset
      if (asset.type !== 'asset') return
      let html = String(asset.source)

      // 找出所有 <link rel="stylesheet" href="/iam/app/assets/xxx.css">
      const linkRe = /<link[^>]+rel="stylesheet"[^>]+href="([^"]+\.css)"[^>]*>/g
      const hrefs = [...html.matchAll(linkRe)]
        .map((m) => m[1])
        .filter((h): h is string => typeof h === 'string')

      for (const href of hrefs) {
        // bundle 的 key 是相对 outDir 的路径，href 带 base 前缀
        const key = Object.keys(bundle).find(
          (k) => href.endsWith(k) || k === href.replace(/^\/iam\/app\//, ''),
        )
        if (!key) continue
        const cssAsset = bundle[key]
        if (!cssAsset || cssAsset.type !== 'asset') continue
        const css = String(cssAsset.source)

        // 用 <style> 替换 <link>。内联后没有跨域请求了，crossorigin 没意义
        html = html.replace(
          new RegExp(`<link[^>]+href="${href.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}"[^>]*>`),
          `<style>${css}</style>`,
        )

        // CSS 已经内联，从产物里删掉——否则它会被下载两次
        // （一次在 HTML 里，一次是浏览器发现没人引用了也不会下载，
        //   但文件还在磁盘上会让人困惑）
        delete bundle[key]
      }

      asset.source = html
    },
  }
}

export default defineConfig({
  plugins: [vue(), inlineCriticalCss()],

  // IAM 的界面挂在 /iam/app/ 下，**不能也用 /app/**：那是 ask 问数页的路径，
  // 网关同时代理两个前端时 /app/** 会撞车。
  base: '/iam/app/',

  server: {
    port: 5273,
    // 开发时把 IAM 的接口代理过去：登录、验证码、CSRF、授权服务器端点都要同源
    proxy: {
      // 只代理接口，不能写成 '/iam'：那会把 /iam/app/ 自己的页面也转发给后端，
      // 开发时看到的永远是 9000 上的旧构建产物。
      '^/iam/(auth|me|admin|apps|channel)': { target: 'http://127.0.0.1:9000', changeOrigin: true },
      '/oauth2': { target: 'http://127.0.0.1:9000', changeOrigin: true },
      '/captcha': { target: 'http://127.0.0.1:9000', changeOrigin: true },
      '/login': { target: 'http://127.0.0.1:9000', changeOrigin: true },
    },
  },

  build: {
    // 产物必须落在 static/iam/app/：Spring 把 static/ 映射到根路径，
    // 只有这样才能正好对应 /iam/app/ 这个外部路径
    outDir: '../iam-server/src/main/resources/static/iam/app',
    emptyOutDir: true,
    sourcemap: false,
  },
})
