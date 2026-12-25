# SitRight 产品网站

SitRight 儿童平板视频守护应用的静态产品网站。纯 HTML / CSS / ES Modules，无需构建。

## 预览

```bash
cd landing-site
python3 -m http.server 8080
# 打开 http://localhost:8080/
```

请通过 http 打开，不要直接双击 `index.html`（ES Modules 和字体在 `file://` 下会被浏览器拦截）。

## 文件

- `index.html` — 首页（10 个部分，11 个桌面屏幕）
- `privacy.html` — 隐私政策
- `terms.html` — 使用条款
- `site.css` — 页面自有样式：应用界面模拟、响应式与细节
- `media/` — 客户提供的 SitRight 标志、favicon；`media/fonts/` 是按页面用字裁剪的 Noto Sans SC（可变字重）与 Noto Serif SC（500）子集字体，离线自托管
- `share.jpg` — 社交分享封面（由首页首屏截图生成）
- `assets/` — 设计工具包中站点实际加载的运行时文件（system / cards / motion / layout / moments / effects / icons，共 24 个），另保留图标来源记录 `icons-credits.json`

## 修改提示

- 文案、价格、联系方式都直接写在 `index.html` 中；目前没有价格、下载地址或联系邮箱，因此没有虚构这些内容。
- 主行动按钮「查看安装步骤」在导航、首屏、页尾与手机端保持一致，指向 `#install`。
- 版权年份在 `index.html` 页脚；`<link rel="canonical">` 与 `og:image` / `og:url` 当前指向 GitHub Pages 地址 `https://mangofisher.github.io/SiteRight/`，绑定自定义域名后需同步替换。
- 应用截图区域全部为可编辑的 HTML/CSS 界面（`.ui-sr`），不是位图；真实设备截图在本地 `marketing/` 目录中可作对照（该目录已 `gitignore`，不随仓库提交）。
