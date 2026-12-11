# UniteSDK for Android

UniteSDK 让 Android 应用通过原生 View 展示小游戏，并在用户点击后打开游戏或商户大厅。SDK 负责请求组件、加载素材以及上报组件曝光和点击。仓库包含 SDK 源码和可自行构建的 WebView 示例应用。

[1.1.2 客户和 API 侧升级说明](docs/upgrade-1.1.2.md)

| 接入目标 | 从这里开始 |
|---|---|
| 在现有 App 中展示一个组件 | 按下方步骤引入 SDK、初始化并添加 View |
| 体验完整示例或参考宿主代码 | [示例工程的配置与构建说明](demo/README.md) |
| 查看公开接口和实现 | [SDK 库模块](unite_sdk_lib/) |

## 引入 SDK

本仓库使用 JDK 17 和 Android SDK Platform 36 构建。SDK 模块声明 `minSdk = 21`，示例应用要求 Android 7.0（API 24）及以上。宿主的最低版本还需满足最终解析的依赖要求。

在本工程中，demo 通过 Gradle 源码模块依赖引入 SDK：

```kotlin
dependencies {
    implementation(project(":unite_sdk_lib"))
}
```

### 构建 AAR

要在独立 Android 工程中使用 AAR，请在本仓库根目录执行：

```bash
sh ./gradlew :unite_sdk_lib:exportReleaseAar
```

Windows PowerShell 使用 `.\gradlew.bat :unite_sdk_lib:exportReleaseAar`。默认导出的版本化文件为 `unite_sdk_lib/build/outputs/aar/unite-sdk-1.1.2.aar`。将该文件复制到宿主应用模块的 `libs/` 目录。直接引用本地 AAR 时，Gradle 需要宿主声明 SDK 的运行依赖。在应用模块的 `build.gradle.kts` 中添加：

```kotlin
dependencies {
    implementation(files("libs/unite-sdk-1.1.2.aar"))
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

升级 SDK 时，请同步核对 [库模块依赖](unite_sdk_lib/build.gradle.kts)、[版本目录](gradle/libs.versions.toml)和 [AAR 名称与版本](gradle.properties)。

## 展示第一个组件

**1. 初始化 SDK。** 在宿主的 `Application.onCreate()` 中调用一次。下面的 `clientId`、`apiKey` 和 `currentUserId` 分别代表宿主提供的商户 ID、API Key 和当前用户标识。商户凭证和组件 ID 应属于同一环境。请通过私有构建配置提供凭证，避免将真实值提交到仓库。

```kotlin
import com.unite.sdk.GameSlotSdk

// 在 Application.onCreate() 中
GameSlotSdk.init(
    this,
    GameSlotSdk.GameSlotConfig(
        clientId = clientId,
        secretKey = apiKey,
        uid = currentUserId,
        environment = GameSlotSdk.Environment.PROD
    )
)
```

沙箱使用 `Environment.DEV`，生产使用 `Environment.PROD`。省略环境时，`AUTO` 根据 **SDK 库自身**的构建类型选择环境。使用 release AAR 的宿主即使构建 debug APK，默认也会访问生产环境。

**2. 在布局中添加组件。** 以下示例使用 bigCard 类型的组件。在 XML 中设置 `app:slotId`，视图挂载后会自动加载：

```xml
<com.unite.sdk.view.BigCardView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:slotId="YOUR_BIG_CARD_SLOT_ID" />
```

组件由宿主动态决定时，省略 XML 中的 `app:slotId`，在代码中调用 `view.loadSlot(slotId)`。需要监听加载、曝光或点击时，通过 `setSlotListener` 注册监听器，覆写所需回调即可。见 [SlotListener](unite_sdk_lib/src/main/java/com/unite/sdk/slot/SlotListener.kt)。

**3. 确认打开方式。** 进程初始默认使用 WebView，上面的 `init` 保留当前打开方式。显式调用 `initForNewIntegration` 会将默认方式设为 Chrome Custom Tabs（CCT）。本仓库 demo 明确选择 WebView。CCT 的网页历史互通还依赖站点支持和通过浏览器验证的消息通道。见 [初始化与打开方式](unite_sdk_lib/src/main/java/com/unite/sdk/GameSlotSdk.kt)。

## 支持的组件

| 组件 | SDK View | 展示内容 |
|---|---|---|
| bigCard | `BigCardView` | 横版游戏封面、游戏名和操作入口 |
| threeCards | `ThreeCardsView` | 三联游戏卡片，可选择在底部显示游戏名或保留 PLAY 按钮 |
| bigVideo | `BigVideoView` | 游戏视频预览与封面 |
| gameCenter | `GameCenterView` | 商户游戏大厅入口 |
| newGames | `NewGamesView` | 新游双横幅 |
| gameFlow | `GameFlowView` | 每组三列、最多九款游戏，支持两组共享分页和去重 |
| randomGames | `RandomGamesView` | For You 随机游戏列表 |
| historyGames | `HistoryGamesView` | 最近玩过的游戏和 My Games 入口 |
| longBanner | `LongBannerView` | 多规格长条横幅，默认设计尺寸为 746×90 |

## 运行示例

在仓库外创建[商户配置模板](demo/customer.properties.example)的副本，填写商户凭证和组件 ID，将环境变量 `UNITE_PRIVATE_PROPERTIES` 指向该副本。在仓库根目录运行 `bash build_demo.sh`，默认 APK 输出到 `demo/build/outputs/apk/debug/demo-debug.apk`。

示例启动后进入 **Native Components** 页，底部的 **Game Center** 导航可切换到商户大厅。游戏页演示分享、加到桌面和离开游戏时的推荐与横幅广告。有关组件字段、签名和安装，请参阅[示例工程说明](demo/README.md)。
