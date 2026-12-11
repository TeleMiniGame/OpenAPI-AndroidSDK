# Android 客户示例

示例应用「游戏中心」（Game Center）使用 WebView 打开游戏。启动后默认进入底部左侧的 Native Components 页，可浏览原生组件并下拉刷新。点击右侧 Game Center 可切换至商户大厅。游戏页提供分享、加到桌面和离开游戏时的确认弹窗。

## 构建与运行

准备 JDK 17、Android SDK Platform 36 和 Android SDK Build Tools。安装到设备还需要 Platform Tools。使用 Bash（Windows 可用 Git Bash）在仓库根目录执行下列命令。设置 `JAVA_HOME` 或将 Java 加入 `PATH`，通过 `ANDROID_HOME` 或根目录 `local.properties` 中的 `sdk.dir` 指定 Android SDK。工程使用自带的 Gradle 8.13 Wrapper，首次构建需要访问项目配置的依赖仓库。

```bash
cp demo/customer.properties.example ../customer-demo.properties
```

在副本中填写同一商户的 ID、Key 和九个组件，再执行：

```bash
export UNITE_PRIVATE_PROPERTIES="../customer-demo.properties"
bash build_demo.sh
```

脚本相对仓库根目录解析上述私有路径。也可以在 Android Studio 中打开仓库根目录，将 `UNITE_PRIVATE_PROPERTIES=../customer-demo.properties` 写入根目录的 `local.properties`，同步后运行 `demo` 配置。Windows properties 路径使用正斜杠。配置会编译进 APK，体验包请按商户允许的范围交付。模板见 [customer.properties.example](customer.properties.example)。

| 用途 | 命令或输出 |
|---|---|
| Debug APK | `demo/build/outputs/apk/debug/demo-debug.apk` |
| 构建并安装到已连接设备 | `bash build_demo.sh -i`，多台设备时先设置 `ANDROID_SERIAL` |
| 使用已有依赖缓存离线构建 | `bash build_demo.sh -o` |
| 清除 demo 的构建输出后重新构建 | `bash build_demo.sh -c` |
| 构建 release | `bash build_demo.sh -r` |
| 签名 release APK | 设置 `DEMO_STORE_FILE`、`DEMO_STORE_PASSWORD`、`DEMO_KEY_ALIAS`、`DEMO_KEY_PASSWORD`，输出 `demo/build/outputs/apk/release/demo-release.apk` |
| 未配置 release 签名 | 输出 `demo/build/outputs/apk/release/demo-release-unsigned.apk`，需签名后安装 |
| SDK 单元测试 | `sh gradlew :unite_sdk_lib:testDebugUnitTest :unite_sdk_lib:testReleaseUnitTest`，Windows 可直接用 `gradlew.bat` |

示例包名为 `com.unite.sdk.demo.customer`，支持 Android 7.0（API 24）及以上设备。系统固定快捷方式还需要 Android 8.0（API 26）及以上及受支持的启动器。

## 商户配置

字段写入 UTF-8 properties 文件。环境变量优先，其次是 `UNITE_PRIVATE_PROPERTIES` 指定的文件，最后是根目录 `local.properties`。商户 ID 与 Key 必须成对取自同一来源。单独的私有文件也接受 `CLIENT_ID` 和 `API_KEY` 这对字段名。

| 字段 | 含义 |
|---|---|
| `UNITE_CLIENT_ID`、`UNITE_SECRET_KEY` | 运营分配的商户 ID（x-md-global-cid）和 API Key |
| `UNITE_UID` | 用户标识。留空时，demo 首次安装生成 UUID 并保存，后续启动沿用 |
| `UNITE_COMPONENT_BASE_URL` | HTTPS 源站，默认 `https://openapi.minigame.ai`，SDK 追加 `/openapi/v4/game/slot` |
| `UNITE_EVENT_BASE_URL` | HTTPS 源站，默认 `https://stats.minigame.com`，SDK 追加 `/api/wy/report/{event_id}` |
| `UNITE_M_ICON_ENABLED` | `false`（demo 默认）或 `true`，更改后重新构建 |
| `UNITE_EXIT_RECOMMENDATION_SLOT_ID` | 可选，配置获准用于退弹推荐的 threeCards 位 |
| `UNITE_EXIT_AD_SLOT_ID` | 可选，配置获准用于退弹广告的 longBanner 位。缺少适用配置时留空 |

使用九个标准组件时，每类填写同一商户分配的一个组件，保持原始大小写。原生组件页省略未配置的组件。底部 Game Center 导航使用独立的大厅组件，HallFragment 通过 SDK 的 GameCenterEntry 获取商户大厅地址，再用 WebView 展示。

| 组件 | 示例使用的 SDK 接口 | 组件字段 |
|---|---|---|
| bigCard | `BigCardView` | `UNITE_BIG_CARD_SLOT_ID` |
| threeCards | `ThreeCardsView` | `UNITE_THREE_CARDS_SLOT_ID` |
| bigVideo | `BigVideoView` | `UNITE_BIG_VIDEO_SLOT_ID` |
| gameCenter | `GameCenterEntry` | `UNITE_HALL_SLOT_ID` |
| newGames | `NewGamesView` | `UNITE_NEW_GAMES_SLOT_ID` |
| gameFlow | `GameFlowView` | `UNITE_GAME_FLOW_SLOT_ID` |
| randomGames | `RandomGamesView` | `UNITE_RANDOM_GAMES_SLOT_ID` |
| historyGames | `HistoryGamesView` | `UNITE_HISTORY_GAMES_SLOT_ID` |
| longBanner | `LongBannerView` | `UNITE_LONG_BANNER_SLOT_ID` |

## 在宿主中接入

demo 通过 `implementation(project(":unite_sdk_lib"))` 引用同一 checkout 的 SDK。使用 AAR 的宿主需同步声明运行依赖，见[仓库接入说明](../README.md#构建-aar)。

在 `Application.onCreate` 初始化一次，向 Manifest 注册 `Application` 和 `android:exported="false"` 的自定义游戏 Activity。这样从桌面快捷方式冷启动也会先完成 SDK 初始化。参考 [CustomerDemoApp.kt](src/main/java/com/unite/sdk/demo/CustomerDemoApp.kt) 和 [AndroidManifest.xml](src/main/AndroidManifest.xml)。

```kotlin
GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
GameSlotSdk.setMIconEnabled(false)
GameLauncher.setWebViewActivity(CustomerGameActivity::class.java)
GameSlotSdk.init(this, GameSlotSdk.GameSlotConfig(
    clientId = clientId, secretKey = apiKey, uid = currentUserId,
    environment = GameSlotSdk.Environment.PROD
))
```

`setWebViewActivity` 接受 `WebActivity` 子类。传入 `null` 恢复 SDK 内置游戏页。已有宿主继续使用原有入口和默认角标策略。示例在挂载组件后触发加载。双九宫格通过一次配对调用加载，其余组件分别调用自己的加载接口。以历史组件为例：

```kotlin
val history = HistoryGamesView(this)
container.addView(history)
history.loadSlot(historySlotId)
```

使用 XML 的宿主也可以按照相应组件的文档设置 `app:slotId` 自动加载。选择一种加载方式即可。SDK 负责签名、曝光去重、点击和跳转，`SlotListener` 可用于更新宿主界面。原生组件的绑定见 [NativeComponentsFragment.kt](src/main/java/com/unite/sdk/demo/NativeComponentsFragment.kt)，大厅加载见 [HallFragment.kt](src/main/java/com/unite/sdk/demo/HallFragment.kt)，底部导航切换见 [MainActivity.kt](src/main/java/com/unite/sdk/demo/MainActivity.kt)。

### 首页加载与刷新

组件均已配置时，原生组件页从上到下依次为 historyGames、bigVideo、threeCards、第一组 gameFlow、longBanner、newGames、bigCard、第二组 gameFlow 和 randomGames。确认历史为空时，示例收起历史区块。首次加载时各区独立显示扫光，标准组件的素材可展示后在原位交叉淡入。在首页顶部下拉可刷新配置的组件，刷新期间保留已显示的内容。

需要在自己的宿主中为普通组件展示骨架时，可在加载前注册 `HomeContentSource.setContentStateListener`。回调的 `READY` 表示组件可展示，`EMPTY` 表示未填充，`FAILED` 表示请求或素材加载失败。继续使用标准 View 处理曝光和点击。

下拉时，示例在原组件后面挂载新实例，等待素材就绪再替换。对 bigCard、threeCards、bigVideo 和 longBanner，加载前注册此监听器会等待 SDK 的最终缓存或网络结果。过期缓存的临时回调不会提前撤走旧封面，网络失败时仍可使用 SDK 允许的缓存回退。

### 游戏历史入口

`HistoryGamesView` 从可信组件响应的 `hall_url` 确定网页存储来源，用当前 WebView 的记录读取标准组件数据。示例将整个“最近玩过 ›”标题作为历史页入口，缩略图沿用 `GameSlot.icon`。用户点击缩略图进入对应游戏。

标准 My Games 入口选定历史页时，与示例标题共用 SDK 的跳转规则。SDK 读取当前商户可信响应的完整 `history_url`。当路径恰为 `/{lang}/recetlyplayed`（可带末尾斜杠），且语言为 `zh、vi、ar、ja、ko、id、th、tr` 之一时，SDK 仅将该路径段替换为 `en`。例如，`https://games.example:8443/ja/recetlyplayed/?source=history#recent` 会打开 `https://games.example:8443/en/recetlyplayed/?source=history#recent`。其他语言、自定义路径、查询参数和片段均原样保留。自有域名也适用，接入方无需设置商户域名或编写点击转换逻辑。

该规则仅用于打开历史页。已确认空历史时，默认 My Games 入口仍打开 API 返回的大厅，demo 隐藏“最近玩过”区块。组件请求语言及读取网页历史的来源沿用 SDK 配置。

若要采用同样的布局，在加载前调用 `history.setMyGamesEntryVisible(false)`，通过 `setHistoryStateListener` 监听状态。收到 `CONTENT` 后展示标题和列表，点击标题时调用 `history.openHistoryPage()`。收到 `EMPTY` 后连同间距一起收起；对 `LOADING` 等待结果，对 `FAILED` 结束加载并允许刷新重试。沿用原有接入的客户默认显示内置 My Games 入口。

### gameFlow 九宫格

两个九宫格共用 `UNITE_GAME_FLOW_SLOT_ID`。数据充足时第一组展示前九款，第二组展示其后九款。两组共享一次分页会话，按游戏 ID 去重，在各自的三列网格中展示组件返回的标准方图。库存不足时按实际数量分配，第二组为空时收起整个区块。

将两个 View 挂载到各自的位置后，在第一个 View 上启动一次配对加载：

```kotlin
val first = GameFlowView(this).apply { setGameTitlesEnabled(true) }
val second = GameFlowView(this).apply { setGameTitlesEnabled(true) }
firstContainer.addView(first)
secondContainer.addView(second)
first.loadSlot(gameFlowSlotId, second)
```

主动刷新可在第一个 View 调用 `first.refresh()`。demo 为保留旧画面，在每次下拉时准备一对新 View 并执行一次配对加载。SDK 保留条目在原始分页结果中的位置，用于曝光与点击归因。只展示一个九宫格的宿主仍可使用 `first.loadSlot(gameFlowSlotId)`。

### 首页组件样式

首页在创建 threeCards 实例时调用 `setPlayButtonVisible(false)`，将已有游戏名放在卡片底部。点击名称和封面均打开该卡的游戏。其他实例默认显示 PLAY。

两个 GameFlow 实例分别调用 `setGameTitlesEnabled(true)`，在方形图标下显示当前游戏名。长标题单行省略，点击图标或标题都会打开该项游戏。默认布局仅显示图标。

首页使用公共区块标题显示英文 For You，并在对应的 RandomGamesView 上调用 `setTitleVisible(false)`。需要组件自行绘制标题的宿主可以沿用默认配置。

### 长条横幅与 M 标

首页在首次加载和刷新前对横幅调用 `setBannerSize(LongBannerSize.BANNER_750_200)`，按 750×200 的比例布局，并按同一规格选择主备素材。首页在包裹骨架、主图和备用图的共同容器上使用与 bigCard、bigVideo 封面一致的 `designPx(8)` 圆角裁切。SDK 的默认规格仍为 746×90，退弹的广告位可单独配置。demo 默认关闭 M 标，切换 `UNITE_M_ICON_ENABLED=true` 并重新构建可体验带标策略。

**分享与加到桌面**　游戏右上角的悬浮胶囊提供系统分享和固定快捷方式。分享标题及链接按当前页面更新。可分享的游戏使用公开 HTTPS 游戏路径，公开链接排除查询参数和片段。大厅、历史页或无法识别的页面会提示先打开游戏。桌面图标使用可用游戏图标或兜底图；固定由系统确认，已固定的同一游戏可以更新。快捷方式凭本地标识查找游戏，清除应用数据后需要重新添加。见 [游戏页](src/main/java/com/unite/sdk/demo/CustomerGameActivity.kt) 和 [桌面快捷方式](src/main/java/com/unite/sdk/demo/GameShortcuts.kt)。

**返回与推荐**　游戏页优先执行 WebView 的网页回退。真正离开时，竖屏显示底部退弹，横屏显示居中卡片。可选择继续玩，保留当前 WebView 状态，或返回首页。推荐区使用 threeCards 位，逐项排除当前游戏，点击任一卡片可打开对应游戏。下方 Banner 独立使用 longBanner 位。没有合适推荐或广告无填充时，仅收起对应区域。继续玩与返回首页始终可用。

使用自己的设备验收时，可从首页进入两款不同游戏，分别打开系统分享面板检查名称与链接，再确认固定其中一款，结束进程后从桌面图标进入同一款游戏。回到首页后检查最近游玩的缩略图与标题入口。若商户组件无填充或设备无法连接素材服务，需结合该组件配置和网络分别核对。

### 升级到 SDK 1.1.2

新游只绑定服务端排序的前两款。随机和历史保留原展示范围，长横幅按服务端顺序寻找匹配规格的可用素材。GameFlow 默认页长仍为 10；单网格可调用 `first.loadSlot(slotId, 50)`，配对网格可调用 `first.loadSlot(slotId, second, 50)`。页长取值 1–50，两组展示上限合计 18 款。

大厅 Fragment 每次进入都核验入口。距成功取址满 24 小时，或商户、配置、组件不匹配时，重新向 API 取址。网页失败后的重试强制取址，返回完整新链接再加载。

首页 Fragment 在根 View 上绑定 `ImpressionPage.forOwner(this)`。返回原页、刷新、旋转均沿用原周期；退出后新建页面才开始新周期。每个组件中的同款游戏连续 800 毫秒至少 50% 可见后记一次，3 分钟为普通曝光批量发送窗口。客户升级步骤见[兼容性升级说明](../docs/upgrade-1.1.2.md)。
