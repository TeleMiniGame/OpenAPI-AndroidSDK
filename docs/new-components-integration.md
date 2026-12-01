# 新组件接入说明

当前实现与未完成项见 [2026-11-13更新与验收状态](sdk-update-20261113.md)。

## AAR 与依赖

将本次本地开发版 AAR 放入宿主 `app/libs/`，通过 `implementation(files("libs/unite-sdk-1.1.0-mygames-label-20261113.aar"))` 引入，不要与旧版 AAR 同时引用。正式版本号尚未发布。沿用现有 SDK 接入文档中的 AndroidX、Material、OkHttp、Gson、Coil、Browser、Media3 依赖；本次组件没有新增外部依赖。

新组件为 `NewGamesView`、`RandomGamesView`、`HistoryGamesView`。现有 `BigCardView`、`RandomCardsView` 等类及其接入方式保留。不要用旧 `RandomCardsView` 代替新的两行随机组件。

## 初始化与打开方式

沿用已有 `GameSlotSdk.init(context, config)` 的客户无需修改初始化入口；SDK 默认沿用 WebView 打开。新接入客户可以显式使用 `GameSlotSdk.initForNewIntegration(context, config)` 选择 Custom Tabs 默认策略，或用 `setGameOpenMode` 明确选择。默认 BrowserGameHistoryProvider 读取 WebView 网页存储，CCT 尝试 DAL 验证后的假设协议适配；线上协议仍未验证，不复用 WebView 数据。老默认 WebView / 新接入默认 CCT 的打开策略不变。

在初始化前按客户实际配置设置服务地址、事件地址、语言和国家。生产示例不提供测试密钥或臆测服务地址。

## 新游与随机组件

```kotlin
val newGames = NewGamesView(context)
newGames.setSlotListener(listener) // 可选
container.addView(newGames)
newGames.loadSlot(newGamesSlotId)

val randomGames = RandomGamesView(context)
container.addView(randomGames)
randomGames.loadSlot(randomGamesSlotId)
```

XML 可直接使用完整类名，并通过现有 `app:slotId` 属性设置游戏位。视图挂载后加载；显式调用 `loadSlot` 或 `refresh()` 会请求最新数据。组件方法在主线程调用。

图片默认使用已确认字段：新游使用 `detail.banner`，随机与历史使用 `detail.icon`。客户无需设置图片 provider；`setImageUrlProvider` 仅作为可选覆盖入口，不会自动猜测其它素材字段。

新游最多接收前四项，两张并排展示，剩余项仅用于图片失败补位。按固定槽位顺序处理候选，防止网络完成顺序改变备用分配；右侧图片可能等待左侧候选处理完毕。没有轮播、定时刷新或 PLAY 按钮。时间标签依据 Unix 秒时间显示已上架天数，未知、非法和未来时间隐藏；当天显示“今天上架”。

随机组件最多显示二十项，按接口顺序先填第一行再填第二行，用户手动横向滚动。组件内没有刷新、More 按钮或自动滚动。

同游戏位请求失败保留已显示结果；切换游戏位立即清除旧内容。成功空响应清除游戏内容。图片全部失败通过 `onSlotFailed` 通知；失败图片不响应点击、不计曝光。曝光沿用至少 50% 可见并持续 800ms 的规则，图片加载成功后才参与计时。游戏打开与点击上报沿用 SDK 公共链路。

## 历史组件与网页记录（2026-11-12 本地验收实现）

```kotlin
val historyGames = HistoryGamesView(context)
container.addView(historyGames)
historyGames.loadSlot(historyGamesSlotId)
// 恢复可见时会重新读取；宿主也可显式刷新。
historyGames.refresh()
```

默认 Provider 的 WebView 分支从同一 App WebView 配置中由当前签名 HTTPS historyGames 响应 hall_url 自动登记的商户 origin 读取 gameHistoryList；本地读取文档禁止联网、不改网页、不写历史。完整网页快照保留；仅前 20 个 ID 查询 API 游戏资料，缺资料不删除网页记录。旧 APP 本地历史文件不自动合并或清理。未知/失败不是空历史，保留已有列表；My Games 在可信空时用 hall_url，选择历史页时使用当前商户可信响应的 history_url。标准路径 /{lang}/recetlyplayed 中的 zh、vi、ar、ja、ko、id、th、tr 自动回退到 en。商户域名、端口、尾部斜杠、查询和片段均保留；其他语言和自定义路径原样打开。自有域名无需额外配置，调用 openHistoryPage() 的宿主标题也使用同一规则。

CCT 的 localStorage 无法由 SDK 直接读取，现已加入 Session 消息与只读快照缓存适配；来源验证或网页协议不支持时返回缓存/不可用，游戏打开和网页入口继续可用，不强制 WebView。见 [CCT 接入与假设协议](cct-history-20261112.md)。商户无需重复填写域名，默认 CCT 来源和目标取 API 大厅 origin，但仍需有效 DAL 和网页协议。用户首次绑定限制、迁移与真实联调缺项详见 [网页历史实现与边界](webview-history-20261112.md)。默认实现不是“所有容器互通已完成”。


## 本地 fixture 验证入口

SDK demo 的 debug 构建提供 `com.unite.sdk.demo.ComponentsDemoActivity`，页面始终显示 `LOCAL MOCK API — no H5 history synchronization`。默认服务与事件地址均为 `http://127.0.0.1:8766`，仅使用虚拟凭据。此旧 demo 显式选择 LocalGameHistoryProvider，以便保留旧 APP 持久化缓存场景；它不代表新的生产默认历史来源，可以通过点击游戏、返回、重启 APP 后加载 History 验证。只有显式传入 `historyfixture=true` 时才替换为临时内存测试 provider；页面会单独标明该模式。

本地 fixture 服务脚本为 SDK 工程的 `demo/fixtures/component_server.py`，在 SDK 工程目录执行 `python demo/fixtures/component_server.py --log fixture-traffic.jsonl` 启动（需要 Pillow）。先保证设备外部网络关闭：SDK 初始化中的公网 IP 探测仍尝试 HTTPS，debug 网络配置仅限制明文访问，不能替代断开外网。需要访问主机服务时，由测试方配置 `adb reverse tcp:8766 tcp:8766`。

```powershell
# 从测试工作区根目录激活工具；以下命令须在准备好的测试设备和 fixture 服务上执行。
. .\scripts\activate.ps1
adb shell am start -n com.unite.sdk.demo/.ComponentsDemoActivity --es component new --ei count 2
```

Intent 参数：`component=new|random|history|old`；`mode=cct`；`count=0..4` 指定新游数量；`fail=true` 选择新游图片失败场景。`historyfixture=true` 启用临时内存历史测试模式，其下 `historyempty=true` 使用空历史，否则预置 game-1/game-2；不指定 historyfixture 时 historyempty 不影响真实 APP 缓存。页面 Load/Refresh 按钮仅属于演示工具，不是组件 UI。游戏位分别为 `local-new`、`local-random`、`local-history`、`local-old`，数量/失败变体为 `local-new-N`、`local-new-fail`。

独立 AAR 消费工程位于测试工作区 `reports/new_components_20261111/host_consumer`，使用原 `host_demo` 的构建与依赖配置，但不复制原业务 Activity。其 applicationId 为 `com.client.hostdemo`，启动类为 `com.unite.sdk.demo.ComponentsDemoActivity`。新 AAR 已复制进该工程，并按其原依赖文件名保存为 `unite-sdk-1.1.0.aar`；宿主 APK 构建通过，原 host_demo 未修改。

这些本地场景用于验证组件、请求、打开模式及 APP 本地历史；可选内存模式用于控制测试数据。API 使用 Mock，不代表生产服务验收，也不提供 H5 历史互通保证。已完成的测试、构建及尚未执行的设备项目见 [交付报告](new-components-delivery.md)。
