# SitRight

产品网站：[https://mangofisher.github.io/SitRight/](https://mangofisher.github.io/SitRight/)（[English](https://mangofisher.github.io/SitRight/en/)）

孩子使用手机 / 平板看视频时的本地守护应用：

- **时长管控**：每日累计观看达到上限后，受管应用上方出现常驻全屏遮罩，需家长 PIN 加时或解除今日限制（次日自动重置）。
- **视距提醒**：按孩子自己的录入基准估算距离，过近时弹出半透明遮罩并语音提醒，坐远后自动消失；累计提醒次数达到上限后强制休息倒计时。
- **坐姿提醒**：按“偏离个人基准”判断歪头、低头、趴桌/滑落、侧靠。
- **隐私**：画面仅在设备本地智能分析，不保存、不上传；记录只存文本事件。
- **语言**：自动跟随系统语言切换简体中文 / English，非中文语言默认显示英文。

需求与技术方案见 [`docs/需求与技术方案.md`](docs/需求与技术方案.md)。

## 环境

- JDK 17、Android SDK（platform `android-37.0`、build-tools `36.0.0`）
- Gradle Wrapper 9.8.2、AGP 9.4.1（内置 Kotlin），Compose BOM 2026.09.00

## 构建与测试

```bash
./gradlew :app:assembleDebug        # 输出 app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # 状态机、人脸判定与录入准入单元测试
./gradlew :app:installDebug         # 安装到已连接的设备（需开启 USB 调试）
```

## 发布安装包

网站上的「下载 APK」指向 GitHub Releases 的最新版资源：
`https://github.com/MangoFisher/SitRight/releases/latest/download/SitRight.apk`，资源名固定为 `SitRight.apk`，发布工作流会自动按此名归档。

推送 `v*` 标签即可发布新版本：

```bash
git tag v0.1.0
git push origin v0.1.0
```

`.github/workflows/release.yml` 会构建 `:app:assembleRelease`，将版本名设为标签去掉 `v` 前缀、版本号使用 CI 运行序号，并把 APK 附到对应 Release。也可以在 Actions 中手动触发工作流，此时只上传 Actions artifact，不创建 Release。

正式发布前在仓库 Secrets 中配置发布签名：

- `ANDROID_KEYSTORE_BASE64`：release keystore 的 base64（如 `base64 -i release.jks`）
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

未配置时构建会退回 debug 签名（APK 仍可安装），但每次 CI 生成的 debug 签名不同，后续版本无法覆盖安装，只适合临时测试。

## 首次使用

1. 安装并打开 App，设置 6 位家长密码。
2. 在首页「权限检查」完成授权：相机、悬浮窗、使用情况访问、通知；建议同时打开应用详情允许自启动 / 关闭电池优化。
3. 「受管应用」里勾选孩子常看的视频类 App（如视频 App、浏览器）。
4. 「孩子坐姿档案与基准」：新建孩子档案，让孩子自然坐在平时观看的位置，距离约 50 cm（45–60 cm 均可），脸完整出现在预览画面中（动态引导框会跟随人脸），保持 10 秒完成录入（按实际使用的横屏 / 竖屏分别录入，只需录入会用到的方向）。
5. 首页「规则与提醒」可调语音提醒、连续确认时长、提醒冷却时长、恢复判定时长、提醒次数上限、强制休息时长、离开后清零次数，并可「重置提醒次数」；「时长限制」可调每日上限、到期前提示，并可「重置今日已观看时长」；「家长密码」可修改 6 位家长密码。
6. 回到首页点击「开启守护」。通知栏会出现常驻通知；受管应用在前台时状态栏会显示相机使用指示。

## 真机连接

1. 平板：设置 → 关于平板 → 连续点击「版本号」7 次开启开发者选项。
2. 设置 → 系统和更新 → 开发人员选项 → 打开「USB 调试」。
3. 重新插拔数据线，平板上弹出「允许 USB 调试吗？」时勾选「始终允许」并确定。
4. 电脑上 `adb devices -l` 能看到设备后执行 `./gradlew :app:installDebug`。

> 注：仅支持可安装 APK 的系统（HarmonyOS 4 及以下 / Android）。若平板是 HarmonyOS NEXT，则无法安装 APK。

## 已知限制

- 应用悬浮窗盖不住系统状态栏与下拉通知栏，孩子仍可能通过通知栏进入系统设置；第一版不做无障碍服务拦截。
- 退出受管应用超过 10 分钟、完成强制休息或家长重置后提醒次数清零；每日观看时长跨天零点清零。
- 守护服务被系统强杀期间无法计时与检测，首页会提示「守护已中断」，需要家长重新点击开启。
- 坐姿检测仅基于前摄可见的头部姿态（歪头 / 低头 / 趴桌），不能判断驼背。