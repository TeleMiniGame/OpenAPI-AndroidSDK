> 当前提交与验收结论以 [2026-11-13更新说明](sdk-update-20261113.md) 为准；下文保留对应阶段的记录。

> 2026-11-13最终更新：默认来源改为API hall_url自动登记，普通宿主不再填写商户域名。见 [自动大厅适配](auto-hall-history-20261113.md)，最新制品versionCode20261120及报告reports/auto_hall_history_20261113/README.md。下方手工域名配置为旧阶段说明；WebView真机9条一致，CCT自动选域但可信响应仍未打通。

> 2026-11-13 商户域后续：WebView默认精确支持minigame.com与chaorenjie.minigame.com。商户CCT须用现有CctHistoryOptions显式设置target=chaorenjie.minigame.com，source仍需独立DAL授权。最新测试包versionCode20261119在dist/components_merchant_history_20261113；WebView真机7款历史一致，CCT门禁解除但无可信响应。权威报告：工作区reports/merchant_history_20261113/README.md；下方旧制品/测试结论为历史。

# CCT gameHistoryList 适配（2026-11-12）

用户明确同意先假设网页返回 `gameHistoryList`，实现适配后测试。此假设替代“等待协议才能开发”，不代表线上网页已有协议，不授权修改网站、DAL、API或部署。

## 实现与接入

默认历史 Provider 改为 `BrowserGameHistoryProvider`：WebView 仍委托原只读 localStorage Provider；CCT 绑定选定浏览器的 CustomTabsService，创建真实 Session，并将此 Session 用于打开页面。Manifest 合并 AndroidX PostMessageService。老 init 默认 WebView、新接入显式 initForNewIntegration 默认 CCT 不变。宿主自定义 Provider 仍优先。

默认 source/target 均为 `https://minigame.com`。source 是 APP 在网页消息中的身份，必须由该域 DAL 对宿主真实包名和签名声明 `delegate_permission/common.use_as_origin`。target 是允许接收消息的网页 origin，可以与 source 不同。SDK 必须收到浏览器验证成功后才请求显式 target 的消息通道，没有绕过 DAL 的路径。

```kotlin
// 在 init 前设置；source 必须由宿主/网站负责人实际配置 DAL。
GameSlotSdk.setCctHistoryOptions(CctHistoryOptions(
    sourceOrigin = "https://authorized.example",
    targetOrigin = "https://minigame.com"
))
GameSlotSdk.initForNewIntegration(context, config)
```

无需设置即可尝试默认域；配置不是验证成功。不能把示例 source 当成可用地址。商户有自己的 wire format 时可实现 `CctHistoryProtocol` 并传入 options.protocol；必须返回与请求匹配的完整快照，不能把不相关消息当成历史。

## 本轮假设的 wire format

SDK 请求：

```json
{"type":"getGameHistoryList","requestId":"每次生成的唯一ID"}
```

网页通过收到的 MessagePort 返回：

```json
{"type":"gameHistoryList","requestId":"原样返回请求ID","complete":true,"gameHistoryList":[{"id":"game_b"},{"id":"game_a"}]}
```

`type`、`complete` 可省略；存在时必须分别为 `gameHistoryList` 和 true。`requestId`、`gameHistoryList` 必须存在；不接受无关联 ID 的数组、缺失字段、null、部分列表和非法 ID。空数组是可信空快照。保持网页顺序、按 ID 去重；整份消息不超过64KiB、列表不超过4096项。默认沿用网页对象数组格式，ID为字符串；不是字符串ID数组。

网页必须在窗口 message 事件接收首条请求及 MessagePort，并处理后续 port.onmessage，从自己的 localStorage 读取数据后响应。SDK 不注入网页 JS，不能直接访问 Chrome localStorage。仅有 localStorage 键或 TWA 的 init/ping/event 不代表具备上述协议。

## 刷新、缓存与失败边界

- 通道 ready 后读取；打开期间每2秒尝试一次，单请求4秒超时。请求 ID 防止旧回复和重放覆盖数据，导航开始/失败会废弃待处理请求。浏览器隐藏/断开释放连接，来源验证10秒超时释放，最长会话30分钟。
- 绑定800ms未就绪或不支持时仍按原选定浏览器打开；不混用 WebView，不自动换浏览器，不生成游戏历史。
- 只有校验通过的完整快照写入 SDK 私有缓存，按 source、target、浏览器包、client/user/app 全部隔离。浏览器存储首次成功后绑定 SDK 身份，改变身份拒绝读取。网页账户本身无法由这个协议证明，首次绑定一致性仍由宿主负责；不支持多账号共享此浏览器缓存。
- 返回 APP 后组件按原可见性逻辑刷新，使用最后已确认快照。`GameHistoryResult.Data.fromCache=true` 明示缓存；缓存可能落后于最后一次游玩、外部浏览器操作或网页账号切换，不能保证关闭前最后2秒的变更已返回。
- 无可信快照返回 Unavailable；错误/超时保留缓存，不当成空列表。缓存空列表也不把 My Games 导向大厅，继续使用完整 API history_url；仅实时确认空列表才可用 hall_url。
- 不写 localStorage，不删除网页历史，不将 native click 或旧 APP 本地记录合并到网站。API仍仅按前20个历史ID查资料；My Games网页历史允许与缓存暂时不同。

## 验证结论

详见工作区 `reports/cct_history_20261112/README.md`。受控 fake CustomTabsService 只替换浏览器端，SDK真实Session/Binder/Provider/缓存路径参与测试；这些测试证明适配逻辑，不能证明真实H5支持。

真实 Android14 / Chrome113 的只读 DAL 探测（不导航网站）在与交付包相同包名和调试签名下返回 `use_as_origin_validated=false`。这证明当前验证未通过，回调不提供具体根因；不能仅据此断言网站永远没有DAL或所有客户都失败。此前默认域 assetlinks GET 返回首页HTML仅作为另一条已有证据。

**适配已实现；线上 CCT 同步尚未验收。** 下一步需要网站/宿主负责人确认真正 source origin、对应包名/签名的 DAL，以及网页是否支持假设协议。获得环境变更及真实联调授权后，再验证同一账号游玩→网页写入→APP返回列表更新；不应把“游戏能打开”或受控测试通过当作线上同步完成。

官方机制依据：[Chrome postMessage 指南](https://developer.chrome.com/docs/android/post-message-twa)、[AndroidX CustomTabsSession](https://developer.android.com/reference/androidx/browser/customtabs/CustomTabsSession)。Chrome指南中115版本门槛针对TWA，本轮使用CCT，不能混为一谈。
