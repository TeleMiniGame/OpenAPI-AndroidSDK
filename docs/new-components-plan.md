> 当前提交与验收结论以 [2026-11-13更新说明](sdk-update-20261113.md) 为准；下文保留对应阶段的记录。

> 2026-11-13最终更新：默认来源改为API hall_url自动登记，普通宿主不再填写商户域名。见 [自动大厅适配](auto-hall-history-20261113.md)，最新制品versionCode20261120及报告reports/auto_hall_history_20261113/README.md。下方手工域名配置为旧阶段说明；WebView真机9条一致，CCT自动选域但可信响应仍未打通。

> 2026-11-12 后续：CCT假设协议适配已实现，线上互通未验收。以 [CCT接入与验证](cct-history-20261112.md) 和工作区 reports/cct_history_20261112/README.md 为准；最新AAR/APK在 dist/components_cct_history_20261112，版本20261118。下面R4阶段结论与制品为历史。

> **2026-11-12 更新优先**：New 角标按线上 SVG/DOM 改造；默认历史切换为受限 WebView localStorage 读取，CCT 未完成。新 AAR/APK、50×2 单测、受控存储测试及未完成验收见工作区 `reports/badges_history_20261112/README.md` 与 [网页历史边界](webview-history-20261112.md)。下文涉及旧“APP 独立历史”的决定与交付状态是历史记录，已被新需求替代。

# 新组件本地实施计划（2026-11-11）

## 基线与边界

- SDK main 已 ls-remote/fetch 核验：b107620ebc7b27c449cd828c69b3b458a45419c5。
- API dev-v1.2 已 ls-remote 核验：344912c89b0296261ffd9aef0822a7a178d4e332。
- 契约：D:/work/OpenAPI/doc_update/OpenAPI.md；三张20261106参考图均已读取。
- 开发分支 feature/new-components-20261111，独立 worktree；原SDK未跟踪资料、customer-sandbox修改及API工作区均不动。
- 只做本地代码、Mock、构建和验证；不提交推送，不发真实业务请求，不修改API/Partner/数据库。

## 核对结论

Android only，模块 unite_sdk_lib + demo，无基础/CCT独立模块。老组件为独立View，XML slotId或loadSlot接入；类型由服务端slot决定。现有HttpUtil统一OkHttp/主线程回调、双签名及环境解析，SlotApi有5秒缓存/24小时过期兜底/一次失败重试，曝光50%可见800ms与ExposureStore TTL去重。游戏经GameLauncher→WebActivity；DOM storage已开但无历史桥接；闲置BrowserHelper不构成CCT支持。

## 分步执行

- [x] 保护现场，核对SHA、源码、契约、视觉；基线testDebugUnitTest通过。
- [x] 新组件请求和严格响应模型：复用HttpUtil，内部秒级ts/非空参数签名，历史无orientation；完整成功才能清理，保留原始ID查询字符串；单次显式刷新不命中旧fresh cache。
- [x] 新游/随机View：参考布局，顺序/2+2备用/可视曝光/失败保留/生命周期；未知时间隐藏，国际化文案；保持旧RandomCardsView。
- [x] HistoryGamesView：先独立请求空ID取得两个入口，按scope异步读历史provider，分批≤20查资料，全部成功且严格解析后清理明确缺项；失败保留；入口不编造上报。
- [x] 原生容器：旧入口WebView不变，新接入入口默认CCT；游戏和API历史页使用同一打开策略；入口不伪造游戏事件。
- [x] 默认本地历史：按用户最新决定，不复用大厅localStorage、不开发H5桥接；SDK持久化最近20个主动打开游戏，按商户/用户/应用/源隔离，同APP两种容器共用原生记录。
- [x] 文档与Mock示例、Debug/Release各46项JVM测试、AAR/demo/客户式host构建；输出清单与未联调边界。
- [ ] 受控设备验证：模拟器/Mock服务启动被自动审批检查拒绝，未绕过；真实业务请求也未获授权，待后续允许的测试环境验收。

## 待确认/协作

1. 用户已确认新游 detail.banner、随机/历史 detail.icon；默认映射已实现。
2. 用户明确变更历史来源为APP本地缓存，并确认My Games有历史时仍打开API历史页、无历史时打开大厅，接受H5页面记录与APP缓存不一致。不实现两者同步；H5源码和桥接不再是本轮依赖。
3. My Games没有独立事件约定，暂只跳转，不虚构content_ids。
4. 文档时间戳秒级，旧SDK毫秒目前被服务接受；只新增新组件专用请求入口，保持旧请求行为。
