> 当前提交与验收结论以 [2026-11-13更新说明](sdk-update-20261113.md) 为准；下文保留对应阶段的记录。

# 从商户 API 自动适配大厅历史

2026-11-13 用户确认：商户的对接参数和组件请求可获取其大厅 hall_url，宿主不应再次填写域名。本版默认实现已据此调整。此文优先于此前手工白名单/商户target配置说明。

## 宿主接入

照常提供 clientId、api_key、uid、appId 和组件 slotId，初始化 SDK 后加载历史组件即可。不要为普通商户接入设置 CctHistoryOptions 或自定义 GameHistoryProvider；默认 BrowserGameHistoryProvider 会自动使用 API 大厅来源。旧显式 provider/options 继续优先，属于人工覆盖模式，不会被自动更改。

SDK在历史组件调用现有 historyGames 接口时，使用当前商户签名参数获取 hall_url/history_url。没有额外发现接口、没有硬编码客户域名或改造API。newGames/randomGames契约不保证hall_url，自动信任登记以历史组件自身的成功响应为入口；先只打开其它卡片而未加载历史组件时，浏览器照常打开，但不会凭游戏跳转URL授予历史读取权限。

## 来源与身份约束

- 只有配置的HTTPS API端点返回、完整响应解析成功、SDK请求身份未变的 historyGames 响应才能登记。已有解析要求 hall/history/返回游戏同源。组件传输关闭重定向，避免签名头跨端点以及把跳转结果当可信响应；旧transport行为不变。HTTP开发接口可照常请求，但不自动授权浏览器历史读取。
- 提取 scheme/host/effective port，忽略语言路径、查询和片段作为origin比较依据；实际打开仍使用API原始完整URL。hall来源必须HTTPS，无userinfo；精确匹配，不信任所有子域或任意网页重定向。
- 内存登记按当前client/user/app、API地址/环境、凭据摘要和配置revision隔离，摘要不输出/不持久化。A→B→A配置回切也会使旧请求失效。按slot保留最后成功来源、拒绝该slot过期回包；同slot域更换撤销旧来源，其他slot独立。最多保存64个slot，进程重启须重新通过API响应获取授权。
- 失败响应不添加来源，也不清已有网页历史。已有旧响应的来源仅在当前配置和尚未被该slot新域替换时可继续使用。不会从持久缓存自行恢复跨配置授权。

## WebView

默认Provider只为API已登记的origin创建只读WebView存储读取器，并在回调时再次核对配置/来源。不会依赖minigame.com或chaorenjie.minigame.com的静态白名单。读取器的首次网页用户/SDK身份绑定、gameHistoryList格式校验及网络禁用不变。单独手工使用WebViewLocalStorageHistoryProvider的旧默认参数保留兼容，不是自动Provider的信任来源。

网站仍需使用兼容gameHistoryList对象数组；不同来源/容器的历史不合并。网页登录身份与SDK身份的首次对应仍需业务保证，API返回域名不能证明当前浏览器登录账号。

## CCT

默认source和target均来自已登记hall origin，建立真实CustomTabsSession并继续验证DAL。source只是待浏览器验证的候选身份，API返回hall_url不等于DAL已授权。网站须配置宿主包名/签名对应的use_as_origin关系，并响应getGameHistoryList假设协议。若实际source由其它统一站点提供，宿主仍可使用已有CctHistoryOptions显式覆盖完整配置；这属于高级覆盖，不是默认接入要求。

缺少授权或响应时仍正常打开网页，历史返回缓存/Unavailable，不复用WebView存储、不绕过DAL、不注入或代写网页历史。

## 本轮验证

Debug/Release各60项通过，覆盖任意客户域、同源精确比较、域替换、多slot、旧回包、无效URL、配置隔离与配置回切。SDK和host_demo构建通过。独立静态审查未发现重要问题。

STF OPPO CPH2269 Android11，宿主完全移除域名/CCT配置，仅保留正常商户对接参数。WebView157自动读已有8条，新打开Rebound Star后原生与网页全部9条内容、顺序一致；当前法语页面和游戏页英语路径均落在同一origin。Chrome94下CCT自动选域，但仍无可信历史响应；本轮未单独获取DAL回调，不能把旧模拟器结果当新证据。未测试第二个真实商户账号，多商户/域更换边界由单测覆盖，不等于所有网站已端到端验证。

报告：工作区 reports/auto_hall_history_20261113/README.md；最新制品 dist/components_auto_hall_history_20261113，APK versionCode20261120。
