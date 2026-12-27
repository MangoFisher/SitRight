# SitRight 产品网站

SitRight 儿童平板视频守护应用的静态产品网站。纯 HTML / CSS / ES Modules，无需构建。

## 预览

```bash
cd landing-site
python3 -m http.server 8080
# 中文版：http://localhost:8080/
# 英文版：http://localhost:8080/en/
```

请通过 http 打开，不要直接双击 `index.html`（ES Modules 和字体在 `file://` 下会被浏览器拦截）。

## 文件

- `index.html` — 首页（10 个部分，11 个桌面屏幕）
- `privacy.html` — 隐私政策
- `terms.html` — 使用条款
- `en/` — 英文版页面（`index.html`、`privacy.html`、`terms.html`），与中文版通过导航和页脚的语言链接互跳
- `sitemap.xml` — 6 个页面的站点地图（含中英 `hreflang` 对应），在 Google Search Console 提交 `https://mangofisher.github.io/SitRight/sitemap.xml`；新增页面时同步更新
- `robots.txt` — 允许抓取全部页面并声明站点地图地址
- 两个首页的 `<head>` 中有 `SoftwareApplication` 与 `FAQPage` 结构化数据，以及 Google Search Console 验证 `<meta>` 标签
- `site.css` — 页面自有样式：应用界面模拟、响应式与细节
- `media/` — 客户提供的 SitRight 标志、favicon；`media/fonts/` 是按页面用字裁剪的 Noto Sans SC（可变字重）与 Noto Serif SC（500）子集字体，离线自托管
- `share.jpg` — 社交分享封面（由首页首屏截图生成）
- `assets/` — 设计工具包中站点实际加载的运行时文件（system / cards / motion / layout / moments / effects / icons，共 24 个），另保留图标来源记录 `icons-credits.json`
- `download.js` — 从 GitHub Releases API 获取最新 `SitRight.apk` 的下载地址、版本号与文件大小；请求失败时保留 HTML 中的静态链接与文案

## 修改提示

- 双语页面中，中文文案直接写在根目录的 `index.html` / `privacy.html` / `terms.html`，英文文案写在 `en/` 对应文件中；目前没有价格与联系邮箱，因此没有虚构这些内容。
- 下载按钮（`data-download-apk`）默认指向 GitHub Releases 最新资源 `https://github.com/MangoFisher/SitRight/releases/latest/download/SitRight.apk`；安装区的 `data-download-meta` 在 `download.js` 成功取到最新 Release 后显示版本与大小。发布新版本只需推送 `v*` 标签，见根目录 README。
- 主行动按钮为「下载 APK」（导航、首屏、安装区、页尾与页脚），「查看安装步骤」作为首屏次要按钮和安装区锚点。
- 版权年份在 `index.html` 页脚；`<link rel="canonical">` 与 `og:image` / `og:url` 当前指向 GitHub Pages 地址 `https://mangofisher.github.io/SitRight/`，绑定自定义域名后需同步替换。
- 应用截图区域全部为可编辑的 HTML/CSS 界面（`.ui-sr`），不是位图；真实设备截图在本地 `marketing/` 目录中可作对照（该目录已 `gitignore`，不随仓库提交）。
