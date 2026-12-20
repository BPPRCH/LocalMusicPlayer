# T3 Smoke Report (v1.0)

> **Date:** 2026-10-24 ｜ **Runner:** command-line `E:\gradle\gradle-8.11.1\bin\gradle.bat`（bypasses AS / src.zip issue entirely）
> **Tasks:** `:app:assembleDebug` + `:app:testDebugUnitTest` ｜ **Result: PASS**

## Verdict

- **BUILD SUCCESSFUL** in 3m 3s (41 tasks: 13 executed, 28 up-to-date)
- **APK produced:** `app/build/outputs/apk/debug/app-debug.apk` — **14,604,869 bytes** (14.6 MB, Media3 bundled)
- **Unit tests:** `tests="17" skipped="0" failures="0" errors="0"` — **17/17 PASS**（TrackGrouperTest，修正：此前清单写 18 为口误，实际 17 条）

## Fixes applied during smoke (3 rounds)

| # | File | Symptom | Root cause | Fix |
|---|---|---|---|---|
| 1 | TrackGrouper.kt | split chain overload ambiguity + unresolved `it` | `String.split(CharArray)` overload does not exist (only `vararg Char`) | spread: `split(*MULTI_ARTIST_SEPARATOR)` |
| 2 | MediaStoreDataSource.kt | `Unresolved reference 'ContentObserver'` | import 写错包：`android.content` → 正确为 `android.database` | import 修正 |
| 3 | MediaStoreDataSource.kt | `Unresolved reference 'ARTISTS'`（两条路径均失败） | **公共 Android SDK 不存在 ARTISTS 常量**（Media 与 AudioColumns 均无；Kotlin 亦不解析经 Java 接口继承的静态成员）。字面量硬查在无此列设备会抛 IllegalArgumentException | **回退**：索引层不读多艺人列，`Track.artists` 恒 null；Grouper 的 `\u0000` 拆分逻辑与字段**保留为预留通道**；歌手实际拆分 = 单艺人 + 中文顿号 |

> ⚠ **对 T2 冻结规则的实质修正（需 Hugo 追认）**：歌手多值拆分由"`\u0000`（ARTISTS 列）+ 顿号"实际变为"**顿号 only**（\u0000 通道预留）"。语义收窄原因：ARTISTS 列不在公共 SDK，无法编译期引用。AC/DC 等乐队名不受影响（本就不拆）。

## Non-blocking warnings

- 3× `'TITLE_KEY' is deprecated`（API 30 起平台建议改用 `COLLATE NOCASE` 排序）。M1 保留 TITLE_KEY：26–35 全版本可用、系统拼音序正确，替换决策后置到 T4 后统一评估，不阻塞。

## AS-side remaining action (independent of this result)

- 命令行构建完全绕开 IDE，src.zip 卡死不影响本报告结论。
- AS 体验修复仍按前述：`Settings → Build, Execution, Deployment → Build Tools → Gradle → Use Gradle from → Specified location = E:\gradle\gradle-8.11.1`（Gradle JVM = jdk-21）。
- 本机 Gradle 9.x 缓存与 AGP 8.9.1 不兼容，勿指过去。

## Next

- T4（等指令）：UI 层——三视图列表消费 `LibraryViewModel.uiState`、播放页/迷你条消费 `PlayerViewModel.uiState`、DENIED 授权引导、fatalError 对话框。
