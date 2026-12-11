# Android SDK 1.1.2 升级说明

## 替换 AAR

将 `unite-sdk-1.1.2.aar` 放入应用模块的 `libs/`，将 Gradle 依赖改为 `implementation(files("libs/unite-sdk-1.1.2.aar"))`，移除旧 AAR 的依赖后重新构建 App。沿用原商户配置、组件、初始化方法及依赖。源码接入方升级到本版源码并重新构建。

## 游戏列表和 GameFlow

新游按服务端顺序展示前两款，随机组件最多展示前 20 款，历史组件继续按该用户的游玩顺序展示最多 20 款。长横幅只展示一款，按服务端顺序查找匹配尺寸且能够加载的素材。列表容量扩大后，额外返回的款数不会自动产生曝光。

单独使用 GameFlow 时仍可调用 `grid.loadSlot(slotId)`，两组共享组件时仍可调用 `first.loadSlot(slotId, second)`。原调用默认每页 10，首个请求省略 `page_size`。需要指定页长时使用 `grid.loadSlot(slotId, 50)` 或 `first.loadSlot(slotId, second, 50)`，有效范围为 1–50。SDK 对首页显式页长签名，续页携带原会话 ID，继承首页页长。更改页长要重新加载。单组最多展示 9 款，双组合计最多 18 款。

## 大厅

使用标准 `GameCenterView` 的客户直接升级 AAR 即可。在自己的 WebView 中承载大厅时，每次进入（含标签切回和恢复状态后）使用 `com.unite.sdk.slot.GameCenterEntry.resolve(slotId, previousEntry, false, callback)`，首次传入 null。成功后在主线程保存新 entry，使用完整的 `entry.url`。只有新旧入口的 `hasSameDestination` 返回 true 且当前网页正常时才复用页面进度。实际打开时调用 `entry.reportOpen()`，达到曝光条件时调用 `entry.reportImpression(ImpressionPage.forOwner(this))`（Fragment 页面）。

大厅链接自 API 成功响应起最多复用 24 小时。达到 24 小时、商户/配置/组件改变或恢复的状态没有可信时间戳时重新取址。用户点击错误页的重试按钮时将 `forceRefresh` 传 true；取址失败时允许再次重试。可参考 demo 的 [HallFragment](../demo/src/main/java/com/unite/sdk/demo/HallFragment.kt) 管理旧网页回调和快照。

## 曝光周期

标准 View 对同一页面周期中的每个 `(slot_id, content_id)` 只记一次有效曝光，门槛是连续至少 800 毫秒可见面积达到 50%。普通曝光默认在三分钟窗口内批量发送。同款游戏在不同组件分别计数。用户退出页面后再打开，同位同款可再次计数。一次刷新、切到大厅再返回、从游戏返回、旋转或仅重建 View 都沿用原页面周期。

SDK 优先使用最近显式绑定的根视图，其次使用 View 树的 AndroidX ViewModelStoreOwner。普通 Activity 以 Activity 页面为作用域。使用 Fragment 作为独立页面时，可像官方 demo 一样明确绑定页面所有者：

```kotlin
override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    com.unite.sdk.tracking.ImpressionPage.forOwner(this).bindTo(view)
}
```

如果同一个宿主管理多个没有独立 AndroidX 所有者的逻辑页面，为每个页面持有一个 `ImpressionPage()`，在对应的根 View 上调用 `bindTo(root)`。该页面暂时离开或因配置变化重建时保留同一实例，真正退出后丢弃。在卡片开始展示前完成绑定。客户无需在 `onSlotShow` 中补发曝光事件。

## 客户与 API 侧的升级顺序

已知 GitLab `fe685c0f` 和 GitHub `041e4a9` 对应的旧实现仍有原数量校验和按游戏合并曝光的行为。具体客户版本以 AAR 交付记录和 App 构建版本为准。客户须随 App 升级 AAR；服务端改变响应不会更新已安装的 SDK。API 侧可先对已确认升级的 App 版本开放扩容，再随升级覆盖率分批扩大。历史上被合并且没有单独保存的曝光或归因无法由新客户端还原。
