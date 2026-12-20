# LocalMusicPlayer · 开源 & 上架计划（草案，2026-12-20）

> 对应清单第 8 项「计划上架 / github 开源」。
> 现状：工程无 git 仓库、只有 debug 签名（`app-debug.apk`，versionName `12.20V4`）、无 LICENSE / README / 隐私政策；`tools/musicfree-bundle`、`assets/plugins/bilibili.js` 在工程内。
> 结论先说：**先 GitHub 开源 + Releases 分发 APK，不建议直接上国内应用商店**（商店要软著/APP 备案/隐私政策/审核，周期与成本远高于自用项目的收益；且应用可导入第三方音源，商店审核风险高）。分两步走，每步都可停。

## 一、推荐路线（按顺序做）

### 阶段 A：GitHub 开源（1–2 小时可完成，风险低、收益：备份 + 作品留档）
1. **拍板许可证**（二选一，我推荐 GPL-3.0）：
   - **GPL-3.0（推荐）**：防止别人拿去做闭源套壳/二次分发；Media3(Apache-2.0)、MMKV(BSD-3)、Coil(Apache-2.0)、QuickJS(MIT) 均与 GPL 兼容（GPL 义务只约束分发者）。
   - MIT：最省事、最宽松；但别人可闭源拿去卖。
2. **清理仓库内容**（重要）：
   - `tools/musicfree-bundle/node_modules` 不入库（`.gitignore` 追加 `tools/`、`**/build/`、`.gradle/`、`local.properties`、`*.jks`）。
   - **合规决策（需 Hugo 拍板）**：`app/src/main/assets/plugins/bilibili.js` 是 MusicFree 官方 bilibili 插件，随应用打包 + 设置页「导入内置示例插件（bilibili·未混淆）」。PRD 口径是「App 不内置任何平台接口」，**开源/发布前建议移除该内置插件与按钮**（保留「导入本地文件 / URL 导入 / 导入订阅源」三种用户自导入方式），否则有平台条款与合规争议。
   - `app/src/main/assets/musicfree-runtime.js`（MusicFree Runtime，MIT/Apache 需确认其许可并保留声明）。
3. **补文件**：
   - `README.md`：简介、功能清单（本地无损 / 搜索聚合 / 歌单 / 音质 / 倍速 / 后台播放等）、截图（用 `acc/` 里截图）、构建方法（JDK 17、Android SDK 36、Gradle wrapper）、权限清单与原因、**免责声明**（不内置音源接口；音源插件由用户自行导入并自负合法性；仅个人学习/自用）、致谢与许可证。
   - `LICENSE`（GPL-3.0 全文或 MIT）。
   - `.gitignore` 已有 `.gitignore`，补 `*.jks`、`keystore.properties`、`docs/` 是否入库可自行决定。
4. **本地 git 初始化并首提**（可由 Buddy 在下一轮执行）：
   ```
   git init
   git add .
   git commit -m "init: LocalMusicPlayer 12.20V4"
   git branch -M main
   git remote add origin https://github.com/<你的账号>/LocalMusicPlayer.git
   git push -u origin main
   ```
5. **GitHub Releases 分发**：打 tag `v12.20V4`（或语义版 `v0.3.0`），上传 APK + 更新说明。可选：GitHub Actions 自动 assembleDebug/Release。

### 阶段 B：上架应用商店（可选，先不急；满足以下条件再启动）
- 需要：**软件著作权**（约 30–60 工作日 / 可加急）、**工信部 APP 备案**（联网类必填，需域名/主体）、**隐私政策页**、应用图标/截图/软著/备案号；各商店（华为/小米/OPPO/vivo/应用宝）分别提审。
- 我们的额外风险：应用可加载第三方音源 JS 插件 → 审核可能以「内容不可控」驳回；内置 bilibili 示例插件先移除可降低风险。
- 建议：如果只是自用/小圈子，**停在阶段 A** 就够了。

## 二、Release 构建（需要时再做）
1. 生成正式签名（示例命令，密码自行保管，勿入库）：
   ```
   keytool -genkeypair -v -keystore E:\LocalMusicPlayer\keystore\localmusic-release.jks -alias localmusic -keyalg RSA -keysize 2048 -validity 3650
   ```
2. `app/build.gradle.kts` 加 `signingConfigs.release`（从 `keystore.properties` 读取，文件不进 git）；`buildTypes.release` 指定 `signingConfig`。
3. `gradlew :app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk`；同时生成 `.aab`（`bundleRelease`，上架/Google Play 用）。
4. 记得开启：`isMinifyEnabled=false` 保持（当前依赖含 QuickJS/Media3 反射风险，先不混淆）；若要混淆需单独规则+回归。
5. Release 前回归：跑 `docs/VERSION_LOG.md` 基线 14 条 + 12.19/12.20 新增项。

## 三、当前状态勾选（2026-12-20 更新）
- [x] 规划文档（本文件）
- [x] LICENSE：**GPL-3.0**（`LICENSE` 已落盘）
- [x] 决策：内置 bilibili 示例插件先保留（README 已写明免责声明与删除方式；如需移除另开版本）
- [x] README + LICENSE 落盘（`README.md`、`LICENSE`、`docs/screenshots/` 4 张截图）
- [x] git init + 首次 commit（仓库：https://github.com/BPPRCH/LocalMusicPlayer ，公开）
- [x] 推送到 GitHub：`BPPRCH/LocalMusicPlayer` · main · 提交 `7dbaca0`（2026-12-20，经 GitHub Git Data API 上传 111 个文件）
- [ ] 生成 release 签名 + 打 release 包（当前只发布 debug 签名 APK）
- [x] GitHub Release / tag 发布：`v12.20V4`，附 `LocalMusicPlayer-12.20V4-debug.apk`（29,989,025 字节，SHA-256 `a4edb19c…03238d`）
- [ ] （可选）软著 / 备案 / 商店上架
