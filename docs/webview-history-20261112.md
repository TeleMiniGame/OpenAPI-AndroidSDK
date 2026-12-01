> 当前提交与验收结论以 [2026-11-13更新说明](sdk-update-20261113.md) 为准；下文保留对应阶段的记录。

> 2026-11-12 后续更新：默认 Provider 已组合 WebView 与 CCT 消息适配，详见 [CCT 接入与验证](cct-history-20261112.md)。下方描述为 R4 阶段的 WebView 实现与当时 CCT 缺项，不能再据此判定 CCT 尚无代码。线上互通仍未验收。

# 网页历史读取：本地验收实现与边界（2026-11-12）

本轮用户以新需求替代“APP 独立历史、接受网页不一致”的旧决定，并进一步提出从 localStorage 读取。当前实现 WebView 只读适配；CCT 尚未完成。没有修改 H5、部署网站、配置 DAL 或进行生产游玩。

## 已从线上静态代码确认

`https://minigame.com/_next/static/chunks/737-3d62057a11948955.js` 定义 `HISTORY_KEY="gameHistoryList"`。
`1496-76c1abbb9094b811.js` 的历史存储类使用 localStorage JSON 数组，形如 `[{"id":"game-b","communityId":"7"},{"id":"game-a"}]`。ID 为字符串，前插去重，最近在前；没有时间戳。可选 communityId 接受旧 community_id 归一化。setHistoryGame 的容量参数 0 表示不截断；读取端按数组顺序展示；有删除函数。该键未按网站账号划分，与同一 origin 的 favorites 按用户后缀分区方式不同。

证据：工作区 `reports/badges_history_20261112/website-history-source.json`。只读静态代码确认不代表 SDK 的 API 实际返回域名、游戏页写入触发点、跨域跳转、SPA 行为全部已生产验收。

关联旧 developer-site 的 `mg_game_histories` 格式不同，不能误用。TWA 的 init/ping/event 属于已有事件通道，未找到与本需求匹配的历史请求/响应，未复活旧 superseded_bridge 的自拟协议。

## SDK 读取流程

默认 `WebViewLocalStorageHistoryProvider` → 限定 HTTPS origin 和 `webview:<宿主包名>` → 创建 SDK 自有本地文档（loadDataWithBaseURL，WebView DOM storage 开启、网络/文件/content 访问关闭）→ 仅执行固定 localStorage.getItem 表达式 → 校验返回 origin/JSON/大小/ID → 完整有序快照 → HistoryGamesView 查询前 20 个 ID 的 API 资料。

这不是向真实 H5 注入补丁：不加载真实网页，不安装网页监听器，不改写 H5，不用 addJavascriptInterface，不暴露原生方法，不发送 API Key。已有 WebActivity 同样启用 DOM storage；读取器使用相同进程/默认 WebView 配置，受控 Android 测试确认两份 WebView 的同源存储共享且进程重启后保持。

确认空数组或缺少该键为完整空；非法 JSON、错误项、超 64KiB/4096 项、错误 origin、超时为失败，不能把部分列表当完整快照。ID 校验长度 1..128，字符 A-Z/a-z/0-9/下划线/点/横线，拒绝路径片段。超限保留网页原数据，不截断后冒充完整读取。

读取串行执行，单次 4 秒超时，回调只完成一次；页面隐藏时丢弃旧组件请求代次，恢复可见或显式刷新重新读取。无增量协议、无并发消息合并、无后台定时轮询；双窗口同时可见时需宿主刷新。不承诺网页刚写入与原生读取之间具有事务隔离。

## 数据权威、升级与失败

- 网页记录为权威；recordOpen 不写入“尝试打开”的原生记录，真实网页写入时机仍由网页决定。
- API 缺少资料只影响当前可展示项，不删除网页历史；完整网页列表不受组件 20 项上限影响。
- 旧 `unite_sdk_game_history` 完整保留，不自动向网页迁移/合并。它没有可对齐网页顺序的版本/时间依据，自动合并可能恢复已删除记录。需要旧行为可显式选 LocalGameHistoryProvider，但不得称为网页互通。
- 默认没有第二份持久化游戏列表；原生视图仅保留已渲染内容。读取失败/超时不抹除它。重启后离线也能读取 WebView 持久化记录，游戏资料仍需 API。无法读取时不把旧 APP 列表伪装为新权威数据。
- My Games 只使用 API 完整链接；可信空快照进 hall_url；非空或未知进 history_url，保留 recetlyplayed；初次入口 API 本身失败时无链接。

## 身份与容器限制

默认只允许 `https://minigame.com:443`。商户域名不能自动视为同一存储或支持同一格式。核实后可显式设置：

```kotlin
GameSlotSdk.setGameHistoryProvider(
    WebViewLocalStorageHistoryProvider(context, setOf("https://verified.example"))
)
```

来源首次成功读取后，在独立 metadata prefs 中绑定 SDK client/user/app 的哈希；之后身份不同返回 Unavailable，既不迁移也不清理网站数据。不同浏览器/容器/来源不复用结果。

**重要未解决边界**：网站键本身没有账号信息，首次读取无法证明网页登录账号与 SDK uid 对应；宿主须保证一致。切换身份的拒绝是防串数据措施，不等于已实现多账号切换。不同 WebView data-directory/process profile 的隔离接入尚未验证。不能为恢复读取随意清除设备、网页或 metadata 数据。

## CCT 当前阻塞

AndroidX Browser 1.8.0，原 GameLauncher 正常打开 CustomTab，未新增虚构历史协议或强制 WebView 回退。CCT 无法通过本适配器读取浏览器 localStorage，返回 Unavailable，My Games 网页入口仍可使用。未声称 Service/Session/来源验证/channel ready/MessagePort/请求响应已跑通。

minigame.com 的 `/.well-known/assetlinks.json` 本轮 GET 最终返回 `/zh` HTML，未取得有效声明；实际代表 APP 的 source origin 仍待 H5/宿主负责人确认，不能把 target/storage origin 直接当成它。测试 APK 包名/签名不能代替客户 APK。需要确认实际 source/target/storage origin、宿主包名、debug/release/商店证书及 `delegate_permission/common.use_as_origin`，以及 H5 接收 MessagePort 和读取历史的真实协议。参考 [Chrome 官方说明](https://developer.chrome.com/docs/android/post-message-twa)。

最小下一步：网页负责人提供现有协议或确认不存在；宿主负责人核对身份和真实签名；必要的 H5/DAL 改动及真实手机/生产联调必须另获用户批准。不能只因“游戏能打开”宣布 CCT 历史互通。
