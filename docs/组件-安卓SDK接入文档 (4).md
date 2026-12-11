# 组件-安卓SDK接入文档

> 本文档面向安卓应用接入方，说明 MiniGame 组件安卓 SDK 的获取方式、依赖配置、初始化方式、组件接入和参数获取方式。

## 0. SDK 获取（开源）

SDK 已开源，源码托管于 GitHub：

- **开源地址：<https://github.com/TeleMiniGame/OpenAPI-AndroidSDK>**

如需使用 §3.5–§3.9 的组件（历史页跳转规则见 §3.7），请使用最新 AAR 或对应源码。

从源码构建 AAR：

```bash
git clone https://github.com/TeleMiniGame/OpenAPI-AndroidSDK.git
cd OpenAPI-AndroidSDK
./gradlew :unite_sdk_lib:assembleRelease
# 产物：unite_sdk_lib/build/outputs/aar/unite-sdk-1.1.2.aar
```

对应源码中的 `demo` 模块提供 WebView 接入示例（minSdk 24），可直接参照。
也可以不打 AAR、直接以源码模块方式引入 `unite_sdk_lib`。

## 1. 接入要求

- **minSdk 21**（Android 5.0）及以上；
- 登录 partner 平台获取当前商户的接入凭证，并创建所需类型的组件。将平台生成的 `slot_id` 填入示例中的 `YOUR_SLOT_ID` 或 `YOUR_HALL_SLOT_ID`。

### 1.1 依赖引入

将构建出的 AAR 放入宿主项目的 `libs` 目录，并在应用模块中引入以下依赖：

```kotlin
dependencies {
    implementation(files("libs/unite-sdk-1.1.2.aar"))

    // SDK 运行所需依赖（AAR 不传递依赖，需宿主声明）
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("androidx.browser:browser:1.8.0")
    implementation("io.coil-kt:coil:2.6.0")
    implementation("io.coil-kt:coil-svg:2.6.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}
```

> 版本以仓库 `unite_sdk_lib/build.gradle.kts` 与 `gradle/libs.versions.toml` 为准；
> 宿主已有同库不同版本时，注意依赖冲突（尤其 Media3）。

### 1.2 权限配置

在宿主应用的 `AndroidManifest.xml` 中声明网络权限：

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
```

## 2. 初始化

### 2.1 初始化参数

在 partner 平台获取当前商户的 `client_id` 和 `api_key`，分别填入 SDK 的 `clientId` 和 `secretKey`。测试环境和生产环境共用同一套商户凭证和组件 ID（`slot_id`）。通过 `environment` 选择 SDK 的请求环境。

| 参数 | 类型 | 说明 |
|------|------|------|
| `context` | `Context` | `Application Context` |
| `clientId` | `String` | partner 平台的 `client_id` |
| `secretKey` | `String` | partner 平台的 `api_key` |
| `uid` | `String` | 宿主 App 内的用户唯一标识 |
| `appId` | `String` | 宿主 App 包名（**可不填**，自动取包名） |
| `appVersion` | `String` | 宿主 App 版本号（**可不填**，自动取 versionName） |
| `environment` | `Environment` | `DEV` / `PROD` / `AUTO`（**可不填**，默认 AUTO；对接调试期间请显式传 `DEV`） |

### 2.2 初始化

一次调用完成配置，建议放在 `Application` 或首个承载组件的 `Activity` 中：

```kotlin
import com.unite.sdk.GameSlotSdk

GameSlotSdk.init(
    applicationContext,
    GameSlotSdk.GameSlotConfig(
        clientId = "YOUR_CLIENT_ID",
        secretKey = "YOUR_SECRET_KEY",
        uid = "USER_ID",
        environment = GameSlotSdk.Environment.DEV   // 联调用 DEV；上线改 PROD 或不传
    )
)
```

按上述方式初始化后，SDK 默认在 App 内的 WebView 中打开游戏。

### 2.3 语言与地区（可选）

```kotlin
GameSlotSdk.setLanguage("en")   // 游戏内容语言；不调用则跟随系统语言
GameSlotSdk.setCountry("US")    // ISO 3166 两位码；不调用则按网络/SIM/系统地区自动判定
```

游戏卡片的标题、描述等内容语言由服务端按请求语言返回，宿主 App 内切换多语言后调用 `setLanguage` 即可生效（下次加载起）。

## 3. 组件接入

### 3.0 零代码接入（推荐）

单个组件可在布局 XML 中配置 `app:slotId`，挂载时自动加载。两个 GameFlow 共用分页时，请使用 §3.9 的配对加载方式。

```xml
<com.unite.sdk.view.BigCardView
    android:id="@+id/bigCardView"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content"
    app:slotId="YOUR_SLOT_ID" />
```

> 前提：SDK 已初始化（见 §2.2）。回调监听（§4）按需另行设置。
> 也可以不写 `app:slotId`，用代码 `loadSlot(...)` 主动加载，两种方式二选一。

### 3.1 BigCardView（大卡片组件）

`BigCardView` 适用于单个大卡片组件展示。组件会处理点击行为，并在用户点击卡片或按钮时触发点击上报并打开游戏。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `BigCardView` | 在 partner 平台为当前商户创建大卡片组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.BigCardView
    android:id="@+id/bigCardView"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val bigCardView = findViewById<BigCardView>(R.id.bigCardView)
bigCardView.setSlotListener(listener)
bigCardView.loadSlot("YOUR_SLOT_ID")
```

### 3.2 BigVideoView（视频组件）

`BigVideoView` 适用于带视频展示能力的组件：满足可见与网络条件时自动播放视频预览（静音循环），弱网 / 非 WiFi 环境自动降级为封面图。宿主项目需确保已引入 `androidx.media3` 相关依赖。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `BigVideoView` | 在 partner 平台为当前商户创建视频组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.BigVideoView
    android:id="@+id/bigVideoView"
    android:layout_width="wrap_content"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val bigVideoView = findViewById<BigVideoView>(R.id.bigVideoView)
bigVideoView.setSlotListener(listener)
bigVideoView.loadSlot("YOUR_SLOT_ID")
```

### 3.3 ThreeCardsView（三联卡片组件）

`ThreeCardsView` 一次展示三张游戏竖卡（106×188 规范卡型），默认显示底部标题蒙版和 PLAY。调用 `setPlayButtonVisible(false)` 可隐藏该实例的按钮，游戏名称显示在卡片底部，蒙版和整卡点击仍然有效。如需在内容超过三条时轮播，请用 `setRotateIntervalMillis(...)` 设置正数毫秒间隔。

如需在推荐列表中排除当前游戏，请在加载组件前调用 `threeCardsView.setGameFilter { it.id != currentGameId }`，其中 `currentGameId` 为当前游戏 ID。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `ThreeCardsView` | 在 partner 平台为当前商户创建三联卡片组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.ThreeCardsView
    android:id="@+id/threeCardsView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val threeCardsView = findViewById<ThreeCardsView>(R.id.threeCardsView)
threeCardsView.setSlotListener(listener)
threeCardsView.loadSlot("YOUR_SLOT_ID")        // 或 loadSlot("YOUR_SLOT_ID", 3)
```

### 3.4 GameCenterView（游戏中心入口）

`GameCenterView` 用于在宿主 App 中放置一个「游戏大厅」入口：加载**大厅组件**后，点击即按初始化选定的打开方式进入游戏中心页面，曝光 / 点击自动按该组件上报。大厅页地址由接口动态下发，宿主**不要**硬编码任何域名。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `GameCenterView` | 在 partner 平台为当前商户创建游戏中心组件，复制其 `slot_id`。 |

```xml
<com.unite.sdk.view.GameCenterView
    android:id="@+id/gameCenterView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:slotId="YOUR_HALL_SLOT_ID" />
```

```kotlin
val gameCenterView = findViewById<GameCenterView>(R.id.gameCenterView)
gameCenterView.setSlotListener(listener)
// 上方 XML 已配置 app:slotId；若省略该属性，再调用 gameCenterView.loadSlot("YOUR_HALL_SLOT_ID")
// 入口自身的展示素材（图片 / 标题）由宿主提供：
gameCenterView.setConfig(url = "", imageUrl = "https://...", title = "游戏中心")
```

在宿主 WebView 中展示大厅时，每次进入（包括恢复页面后）调用 `GameCenterEntry.resolve(hallSlotId, previousEntry, false) { result -> … }`（包名 `com.unite.sdk.slot`），首次传入 null。入口与当前配置匹配，且距 API 成功取址不足 24 小时时可复用；已到期或旧状态缺少可信时间戳时会重新取址。成功后使用完整的 `entry.url`；若 `entry.hasSameDestination(previousEntry)` 为 true 且页面正常，可保留浏览进度。页面失败后用户重试时将第三个参数传 true，重新取址并打开返回的链接。实际打开时调用 `entry.reportOpen()`，达到可见条件时调用 `entry.reportImpression(ImpressionPage.forOwner(this))`（此例的页面所有者为 Fragment）。标准 `GameCenterView` 自动处理上述行为。

### 3.5 NewGamesView（新游组件）

`NewGamesView` 按服务端顺序解析完整列表，使用前两款游戏的封面并排展示。一款时显示一款，零款时进入空态。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `NewGamesView` | 在 partner 平台为当前商户创建新游组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.NewGamesView
    android:id="@+id/newGamesView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val newGamesView = findViewById<NewGamesView>(R.id.newGamesView)
newGamesView.setSlotListener(listener)
newGamesView.loadSlot("YOUR_SLOT_ID")
```

### 3.6 RandomGamesView（随机组件）

`RandomGamesView` 展示随机游戏图标，按接口顺序最多展示前 20 款，默认带有 For You 标题。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `RandomGamesView` | 在 partner 平台为当前商户创建随机组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.RandomGamesView
    android:id="@+id/randomGamesView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val randomGamesView = findViewById<RandomGamesView>(R.id.randomGamesView)
randomGamesView.setSlotListener(listener)
// 如需由宿主绘制区块标题，可在加载前调用 randomGamesView.setTitleVisible(false)。
randomGamesView.loadSlot("YOUR_SLOT_ID")
```

### 3.7 HistoryGamesView（历史组件）

`HistoryGamesView` 默认提供 My Games 入口。WebView 模式根据可信响应中的 `hall_url` 自动识别商户来源，读取该来源的游玩记录，按游玩顺序展示最多 20 款，并使用历史组件返回的游戏图标。响应中的额外游戏不会加入用户的历史记录。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `HistoryGamesView` | 在 partner 平台为当前商户创建历史组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.HistoryGamesView
    android:id="@+id/historyGamesView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val historyGamesView = findViewById<HistoryGamesView>(R.id.historyGamesView)
historyGamesView.setSlotListener(listener)
historyGamesView.loadSlot("YOUR_SLOT_ID")
```

**历史页跳转。** 标准 My Games 在确认历史为空时打开原 `hall_url`。选定历史页时，SDK 使用可信响应的 `history_url`：如果路径为 `/{lang}/recetlyplayed`（可带尾部斜杠），且语言为 `zh`、`vi`、`ar`、`ja`、`ko`、`id`、`th` 或 `tr`，仅将该语言段改为 `en`。协议、商户域名、显式端口、尾部斜杠、查询参数和片段均保留；其他语言和自定义路径原样打开。接入方无需配置商户域名。

如需使用自定义标题（例如“最近玩过”）作为历史页入口，可在加载前调用 `setMyGamesEntryVisible(false)`，通过 `setHistoryStateListener` 在 `CONTENT` 时展示区块、在 `EMPTY` 时收起。点击标题调用 `openHistoryPage()`，即可复用上述历史页规则。

### 3.8 LongBannerView（长横幅组件）

`LongBannerView` 默认使用 746×90 的横幅，也支持 720×90 和 750×200。需要其他规格时，在加载前调用 `setBannerSize(...)`。每次只显示一条横幅；尺寸不匹配或图片加载失败时，按返回顺序尝试下一个候选。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `LongBannerView` | 在 partner 平台为当前商户创建长横幅组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.LongBannerView
    android:id="@+id/longBannerView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val longBannerView = findViewById<LongBannerView>(R.id.longBannerView)
longBannerView.setSlotListener(listener)
// 例如选用 750×200：
// longBannerView.setBannerSize(LongBannerSize.BANNER_750_200)
longBannerView.loadSlot("YOUR_SLOT_ID")
```

规格枚举为 `com.unite.sdk.slot.LongBannerSize`。

### 3.9 GameFlowView（游戏库组件）

`GameFlowView` 以三列九宫格展示游戏，每组最多 9 款，默认仅显示方形图标。需要在图标下显示游戏名时，可逐实例调用 `setGameTitlesEnabled(true)`。

| 组件 | `slot_id` 获取方式 |
|------|--------------------|
| `GameFlowView` | 在 partner 平台为当前商户创建游戏库组件，复制其 `slot_id`。 |

XML 布局：

```xml
<com.unite.sdk.view.GameFlowView
    android:id="@+id/gameFlowView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

代码接入：

```kotlin
val gameFlowView = findViewById<GameFlowView>(R.id.gameFlowView)
gameFlowView.setSlotListener(listener)
gameFlowView.loadSlot("YOUR_SLOT_ID")
```

**两个九宫格共用组件（可选）。** 如需分两处展示同一游戏库，在布局中放置两个 `GameFlowView`，ID 分别为 `gameFlowView` 和 `moreGamesView`。两者均省略 XML 的 `app:slotId`，将上面的单组件加载示例替换为：

```kotlin
val first = findViewById<GameFlowView>(R.id.gameFlowView)
val second = findViewById<GameFlowView>(R.id.moreGamesView)
first.setSlotListener(listener)
second.setSlotListener(listener)
first.loadSlot("YOUR_SLOT_ID", second)
```

只需由第一组发起这一次配对加载。SDK 在同一次分页中按游戏 ID 去重：第一组展示前 9 款，第二组接续最多 9 款；库存不足时按实际数量展示。

原调用省略 `page_size`，默认每页 10 款。单网格可调用 `first.loadSlot(slotId, pageSize)`，双网格可调用 `first.loadSlot(slotId, second, pageSize)`，页长为 1–50。SDK 将显式页长纳入首页签名，续页继承该值。更换页长时重新调用加载方法开始新会话。每组仍最多展示 9 款。

## 4. 回调说明

宿主应用可通过 `SlotListener` 监听组件加载、展示、点击和游戏打开关闭事件。
**所有方法均有默认空实现**，只需覆写关心的回调：

```kotlin
view.setSlotListener(object : SlotListener {
    override fun onSlotClick(gs: GameSlot, slotId: String) { /* 只关心点击时这样写即可 */ }
})
```

| 回调 | 触发时机 |
|------|----------|
| `onSlotLoaded(gs: GameSlot, slotId: String)` | 组件加载成功 |
| `onSlotFailed(message: String, slotId: String)` | 组件加载失败 |
| `onSlotShow(gs: GameSlot, slotId: String)` | 组件展示 |
| `onSlotClick(gs: GameSlot, slotId: String)` | 用户点击组件 |
| `onGameStart(gs: GameSlot)` | 游戏开始打开 |
| `onGameClose(gs: GameSlot)` | 游戏关闭 |

## 5. 接入注意事项

- SDK 初始化应早于组件 `loadSlot` 调用（XML `app:slotId` 自动加载同样要求初始化在先）。
- 一张卡片的可见面积连续 800 毫秒达到 50% 时，SDK 按页面展示周期、组件 ID 和游戏 ID 记一次曝光。返回保留的原页面、刷新或旋转沿用同一周期；退出页面再新建时开始下一周期。默认 3 分钟用于批量发送。SDK 自动上报。以 Fragment 为页面时，可在 `onViewCreated` 内调用 `ImpressionPage.forOwner(this).bindTo(view)`（包名 `com.unite.sdk.tracking`），由 Fragment 持有周期。若一个宿主自行管理多个逻辑页面，为每页保留独立的 `ImpressionPage()`，该页重建根 View 时绑定原实例。
- **M 标**默认由 SDK 与服务端协同展示。使用无标模式时，请在创建组件前调用 `GameSlotSdk.setMIconEnabled(false)`，并使用组件提供的无标素材。宿主不要裁剪、遮盖或自行叠标。
- 视频组件依赖 Media3，若宿主项目已有不同版本，需要关注依赖冲突。
- 正式上线前应验证无网、弱网、接口失败、游戏打开失败和页面销毁等异常路径。

## 6. 更新日志

| 版本 | 日期 | 更新内容 |
|------|------|----------|
| v1.1.2 | 2026-12-08 | 兼容扩容响应，支持自选 GameFlow 页长、大厅入口有效期与失败重试，并按页面展示周期统计曝光。 |
| v1.1.1 | 2026-12-01 | 补充新游、随机、历史、长横幅和游戏库组件的接入说明，涵盖可选样式、两个九宫格共用组件并共享分页，以及历史页语言回退规则。宿主可在自己的 WebView 中展示游戏大厅；三联卡可按需排除指定游戏，例如用户正在玩的游戏。 |
| v1.1.0 | 2026-07-25 | 首个对外开放接入版本。① SDK 开源，从 GitHub 获取源码构建 AAR；② 组件：`BigCardView` 大卡片、`BigVideoView` 视频卡、`ThreeCardsView` 三联卡、`GameCenterView` 游戏中心大厅位（大厅位对应 API 文档 v4.5.0 的 `gameCenter` 组件）；③ 支持 `GameSlotConfig` 一次性初始化与布局 XML `app:slotId` 零代码接入；④ 支持 `setLanguage` / `setCountry` 语言与地区设置；⑤ 曝光 / 点击 / 视频播放时长自动上报，M 标合规标识自动展示（对应 API v4.5.0 的 `m_icon_mode`），均无需接入方处理。|
