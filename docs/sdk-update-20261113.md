# SDK 组件更新与验收状态（2026-11-13）

本次提交包含三个新组件、历史读取与打开方式适配、BigCard UI 对齐，以及对应测试、素材和示例。源码合入不等于已发布正式 AAR；生产集成前应阅读下列已知限制。

## 实现内容

- NewGamesView：两张展示、两张图片失败备用；使用 banner，New 角标与上架时间标注，未知时间不显示天数。
- RandomGamesView：最多20项、两行手动横向滚动，所有语言标题固定 For You。
- HistoryGamesView：默认 WebView 读取当前商户 origin 的 gameHistoryList，按历史顺序向 API 查询游戏资料；不改写网页历史。My Games 所有语言统一英文；非空/未知历史使用完整 history_url，可信实时空历史使用 hall_url。
- 商户域名从当前签名 HTTPS historyGames 成功响应的 hall_url 自动登记，无需 App 重复配置。精确来源、配置切换和请求时序校验，组件请求不跟随重定向；显式 Provider/CCT options 仍优先。
- 保留普通 init 的 WebView 默认行为；显式 initForNewIntegration 默认 CCT。CCT 有 DAL/postMessage 通道与缓存适配，但尚未完成线上历史同步。
- BigCard 按 UI 标注调整外圆角12、底部图标44×44、按钮64×28/圆角40；封面按实际内宽维持327:219.88，骨架屏同步。建议宿主高度使用 wrap_content。
- 保留服务端合成 M 标避免重复叠加的约定，及既有曝光/点击链路。

## 验证与限制

2026-11-13 在 OPPO CPH2269 / Android11 / WebView157 / Chrome94 上保留数据升级至测试App versionCode20261122。七组件基本加载成功；新游角标与时间可见；当前 BigCard 素材 M 标完整；游戏中心打开商户大厅；随机游戏打开 Penguin Run 后网页历史9→10，返回原生首项更新。

以下问题仍未解决，不应将此提交描述为全部功能完成：

1. 当前测试商户网站的 /zh/recetlyplayed 重定向到大厅 /；英文与法文历史路径不重定向。中文有记录仍跳大厅已复现，非 My Games 文字导致。需 API 链接与网站语言路由协同修复，SDK 本次未硬编码替换语言。
2. CCT 返回 No verified CCT history response，网页可打开，但原生历史同步未通过；未确定唯一 DAL/H5 失败原因。
3. 成功空列表没有 onSlotLoaded 游戏回调，当前示例宿主依赖该回调的加载文字会持续显示；需要单独完善空态。
4. BigCard 的 CENTER_CROP 仍可能裁剪比例不符素材内的 M 标；本轮当前素材通过不代表全部素材通过。BigCard New/Hot 缺少明确接口状态字段，未启用 ID 散列模拟标签。
5. 本轮未完成全机型/全部语言、弱网、旋转、生命周期矩阵，亦未验证事件服务端入库；图片备用切换与跨商户实际联调不是本轮真机覆盖。

JUnit Debug/Release各60项通过（提交前重新执行）；SDK release及demo debug构建验证。此前独立AAR宿主构建已通过。测试凭据、APK/AAR、签名、设备日志保留在授权测试工作区，不进入此仓库。

## 接入入口

- [新组件接入说明](new-components-integration.md)
- [商户大厅自动适配](auto-hall-history-20261113.md)
- [WebView历史读取边界](webview-history-20261112.md)
- [CCT协议与限制](cct-history-20261112.md)

其它按日期记录的计划和交付说明是历史阶段记录；存在冲突时以本文件和当前源码为准。
