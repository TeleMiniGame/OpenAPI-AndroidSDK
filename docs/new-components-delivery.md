> 当前提交与验收结论以 [2026-11-13更新说明](sdk-update-20261113.md) 为准；下文保留对应阶段的记录。

> 2026-11-13最终更新：默认来源改为API hall_url自动登记，普通宿主不再填写商户域名。见 [自动大厅适配](auto-hall-history-20261113.md)，最新制品versionCode20261120及报告reports/auto_hall_history_20261113/README.md。下方手工域名配置为旧阶段说明；WebView真机9条一致，CCT自动选域但可信响应仍未打通。

> 2026-11-13 商户域后续：WebView默认精确支持minigame.com与chaorenjie.minigame.com。商户CCT须用现有CctHistoryOptions显式设置target=chaorenjie.minigame.com，source仍需独立DAL授权。最新测试包versionCode20261119在dist/components_merchant_history_20261113；WebView真机7款历史一致，CCT门禁解除但无可信响应。权威报告：工作区reports/merchant_history_20261113/README.md；下方旧制品/测试结论为历史。

> 2026-11-12 后续：CCT假设协议适配已实现，线上互通未验收。以 [CCT接入与验证](cct-history-20261112.md) 和工作区 reports/cct_history_20261112/README.md 为准；最新AAR/APK在 dist/components_cct_history_20261112，版本20261118。下面R4阶段结论与制品为历史。

> **2026-11-12 更新优先**：New 角标按线上 SVG/DOM 改造；默认历史切换为受限 WebView localStorage 读取，CCT 未完成。新 AAR/APK、50×2 单测、受控存储测试及未完成验收见工作区 `reports/badges_history_20261112/README.md` 与 [网页历史边界](webview-history-20261112.md)。下文涉及旧“APP 独立历史”的决定与交付状态是历史记录，已被新需求替代。

# 新组件本地开发交付（2026-11-11）

## 基线与交付状态

SDK 基线为远端 main `b107620ebc7b27c449cd828c69b3b458a45419c5`；API 基线为远端 dev-v1.2 `344912c89b0296261ffd9aef0822a7a178d4e332`。开始开发时已核对远端 SHA，契约依据工作区最新 `OpenAPI.md` 和该 API 源码。

代码位于独立分支 `feature/new-components-20261111`、工作树 `.worktrees/new-components-20261111`。没有提交、推送或发布，没有调用真实业务接口、修改 API/Partner/数据库。原 SDK 工作区与 customer-sandbox 的已有修改保留。

本地实现和构建已完成；**设备运行、视觉验收及真实服务联调尚未执行，不能视为已通过发布验收。**

## 实现与兼容

- `NewGamesView`：API 顺序、最多四项、两张并排 Banner，后两项仅在图片失败时补位；真实 Unix 秒上架时间，中英文已上架文案，未知/未来值隐藏。
- `RandomGamesView`：最多二十项，两行横向滑动，保留 API 顺序，无定时请求或组件内刷新按钮。
- `HistoryGamesView`：独立获取入口并查询历史资料；默认本地保存最近二十个主动打开游戏，去重置顶；跨进程保存由 SharedPreferences 实现。按商户/用户/APP/origin 隔离，WebView/CCT 共用 APP 本地记录。
- 历史只在主动刷新且所有查询完整成功后清理明确不可用项。请求级快照防止旧响应误删期间新建或重玩的记录；网络、鉴权、解析、部分批次失败不清理。
- 按用户最终确认，My Games 有历史仍打开 API 的 `history_url`，空历史打开 `hall_url`；API 历史页与 APP 本地记录可能不同，不同步、不开发 H5 桥接。
- 原初始化签名、GameSlotConfig、原组件和依赖保持；旧入口默认 WebView。新入口 `initForNewIntegration` 显式采用 CCT，游戏与大厅/历史链接统一走同一打开策略。CCT 不伪造 WebView 的游戏开始/关闭回调。
- 新请求复用现有 HTTP/鉴权框架，按发布契约使用秒级 ts、过滤空参数；旧 HTTP 入口行为不变。曝光沿用 50% 可见、800ms 和现有去重；后台停留不累计，备用/屏幕外游戏不计曝光。

API 文档的 icon 类型允许 string/object，而固定发布代码实际生成 string；当前按已发布 string 解析。用户另行确认图片映射为新游 `detail.banner`、随机/历史 `detail.icon`，已作为默认，无需客户手动配置。

新增素材均为程序化圆角、渐变、文字和 XML 资源，没有把参考图或示例游戏打包进 SDK，没有新增位图或第三方依赖。Banner 图片区按 3:2 适配；随机图标为 64 designPx，历史图标为 80dp。实际窄屏、大字体和设备视觉仍需验收。

## 验证结果与边界

最终 SDK 构建命令（先激活工作区工具）：

```powershell
. D:\work\SDK_test\scripts\activate.ps1
.\gradlew.bat :unite_sdk_lib:testDebugUnitTest :unite_sdk_lib:testReleaseUnitTest :unite_sdk_lib:exportReleaseAar :demo:assembleDebug '-PUNITE_SDK_AAR_VERSION=1.1.0-new-components-local'
```

Debug/Release 各 **46 项 JVM 测试通过，0 failure/error**，AAR 与 Demo 构建成功。独立 `host_consumer` 使用原 host_demo 的 Gradle/依赖配置、直接消费新 AAR，`:app:assembleDebug` 成功；原 host_demo 未修改。宿主构建首次 Kotlin daemon 启动有恢复性提示，Gradle 最终退出码为 0。

| 验证范围 | 已有证据 | 尚需设备/真实环境验证 |
|---|---|---|
| 新组件请求/解析 | 9 项契约测试，0～4、0～20、顺序、参数/同源/部分数据拒绝 | 实际网络签名交互与正常渲染 |
| 新游时间/备用 | 4 项策略测试，边界与备用消费；资源编译成功 | 图片失败补位、文案和窄屏视觉 |
| 历史清理 | 4 项批次策略测试、请求失败不授权删除 | 超时/断网后的 UI 保留 |
| 本地历史 | 10 项存储策略测试，注入存储验证实例重建、隔离、容量、快照及写入失败 | 真机 SharedPreferences、APP 重启、点击后回到历史页 |
| 回调/打开模式 | 5 项回调测试、3 项容器策略测试 | WebView/CCT 实际启动、返回、无浏览器及打开失败提示 |
| 原组件回归 | 原有 11 项角标/遮挡测试，原 Demo 与新 AAR 消费工程编译通过 | 原组件运行、真实鉴权与事件上报 |
| 曝光/生命周期 | 代码审查、既有 tracker 复用与后台计时保护 | 滑动曝光、重复点击、后台切换及事件去重 |

自动审批检查拒绝了启动模拟器与本地 Mock 服务的命令，未提供具体原因；本轮没有绕过该限制。Mock 脚本和 debug 示例已交付，但没有将 Mock 或静态分析当作设备/生产验收。

## 文件与制品

接入方式见 [new-components-integration.md](new-components-integration.md)。完整改动文件清单见 [new-components-files.txt](new-components-files.txt)。工作区验证日志位于 `reports/new_components_20261111/`：`final-build.log`、`host-build.log`。

- SDK：`unite_sdk_lib/build/outputs/aar/unite-sdk-1.1.0-new-components-local.aar`，381,792 字节（约 373 KiB），仅本地开发版；不是客户 APK 的体积增量。
- Demo：`demo/build/outputs/apk/debug/demo-debug.apk`。
- 独立 AAR 宿主：工作区 `reports/new_components_20261111/host_consumer/app/build/outputs/apk/debug/app-debug.apk`。
- 本地 API fixture：`demo/fixtures/component_server.py`；debug 入口 `ComponentsDemoActivity`。默认验证 SDK 本地历史；`historyfixture=true` 才使用临时内存历史。

制品哈希见工作区 `reports/new_components_20261111/artifacts.json`。Demo/宿主均为 debug 验证包，不是生产发行包。

## 后续验收与发布

1. 在允许的设备测试环境运行上述待验收项，保存截图、logcat 和本地 fixture 请求/事件记录。SDK 负责人验证布局、生命周期与缓存；接入方验证实际宿主兼容。
2. 用户确认后使用受控账号联调真实 API 和事件上报；核对 slot_id、游戏 ID、备用不曝光、失败不阻断打开。当前没有真实环境业务请求授权。
3. 本轮历史方案不再需要 H5 团队配合；若未来要求 API 历史页与本地列表一致，需另行设计同步方案，不能假设已经互通。
4. 设备和服务验收通过后，由用户确认正式版本号、提交/合并及发布。再按仓库流程重建和发布 AAR；本轮仅保留本地改动，不执行这些动作。
