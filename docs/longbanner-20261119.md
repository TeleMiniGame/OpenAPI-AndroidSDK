# longBanner 实现与本地集成验收说明

2026-11-19。本轮从 SDK `4aac3cbd07a2e11c3a983fcd55ed9458aac4876c` 开发，当前改动未提交、未发布。此文件是内部说明，不替代客户文档。测试结果以 `D:/work/SDK_test/reports/longbanner_20261119/README.md` 最终报告为准，本文不声称测试通过。

## 公共接入与展示生命周期

`com.unite.sdk.view.LongBannerView` 支持 XML 和程序化创建，相关方法在主线程调用：`loadSlot(slotId)`、`refresh()`、`setBannerSize(size)`、`setSlotListener(listener)`。

`com.unite.sdk.slot.LongBannerSize` 的全部选项为：

| Kotlin 枚举 | XML longBannerSize | 素材规格 |
| --- | --- | --- |
| BANNER_720_90 | banner720x90 | 720 × 90 |
| BANNER_746_90 | banner746x90 | 746 × 90，默认 |
| BANNER_750_200 | banner750x200 | 750 × 200 |

```xml
<com.unite.sdk.view.LongBannerView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:slotId="YOUR_LONG_BANNER_SLOT"
    app:longBannerSize="banner746x90" />
```

每次显式 `loadSlot` 或 `refresh` 开始新的一次展示周期。尺寸切换与 detach/attach 保留该周期的已曝光状态（shown），不能借此重复计曝光。规格表示原图比例，不是宿主必须提供的 dp 宽度；控件按可用宽度等比适配。

仅从 `detail.banner_variants` 中选取尺寸精确匹配的 URL，保持服务端 URL 原样。按同次响应顺序尝试主游戏、备用游戏；规格缺失或图片失败可尝试备用，全部不可用则隐藏，不借用其他规格或旧 banner。备用收到不算曝光，实际显示且满足可见条件才上报。

## 契约、M 标与请求关联

通过 `SlotApi.loadLongBannerSlots` 复用 SDK 取数与缓存路径；尺寸选择是本地操作，不增加尺寸 HTTP 参数，不因切规格重新请求组件接口。过期缓存、后台回填、身份与异步回调隔离沿用实现中的有效性判断，不能把临时缓存视作本次有效曝光。

严格按响应 `m_icon_mode` 分支。`composited` 保持素材原样，不根据 URL 是否含 watermark 再补叠。`overlay` 使用 `detail.m_icon` 在右下角叠加，宽度为图片宽度的 4.03%，水平与垂直内缩为零；用户已确认 overlay 素材缺失或加载失败时使用 SDK 内置 M 标兜底。此规则不改变旧竖卡的历史处理。

点击使用当前实际显示游戏的完整 link。曝光与点击的 Slot、游戏 ID 和请求关联都来自该次显示快照；通过已有 `session_id` 关联取数 `request_id`，不新增事件协议字段 `request_id`。链接及签名参数不能由另一轮响应混入。

默认746×90、未知模式不展示和角标异常回退均是本轮用户确认的SDK选择，不是API新增约定。角标使用浮点矩阵保持固有宽高比并贴齐实际图片区域，避免窄屏整数取整产生内缩。长条show与click使用现有实时事件发送路径；失败不阻断游戏打开，但不保证持久化重传，显式下一次展示可重新上报。

## 标准 fixture 与独立 AAR 宿主

标准调试入口位于本 worktree `demo/src/debug`，Activity 全类名为 `com.unite.sdk.demo.ComponentsDemoActivity`。本地组件、素材、点击页面及事件服务使用 `http://127.0.0.1:8766`；数据与凭据为合成 fixture，不将真实业务数据、私有配置或真实凭据打包进去。

独立宿主仍为原 `D:/work/SDK_test/host_demo`，直接消费 AAR，不建立临时复制工程。默认构建继续使用原 `app/libs/unite-sdk-1.1.0.aar`；`sdkAar` 参数选择本轮 AAR。`fixtureSourceDir` 参数只对 debug 引入标准 fixture Java/res，使用宿主独立 manifest 的全类名入口，移除真实 DEV MainActivity，包名为 `com.client.hostdemo.longbannerfixture`，避免覆盖原宿主应用。

fixture变体同时排除原宿主MainActivity源码，防止其原测试配置被D8打包；原文件和默认构建仍保留。最终APK核验结果见报告中的fixture-package-check.json。

PowerShell 构建示例（先完成 SDK 本轮 AAR 导出，再填写其实际绝对路径）：

```powershell
. D:/work/SDK_test/scripts/activate.ps1
Set-Location D:/work/SDK_test/.worktrees/long-banner-20261119
.\gradlew.bat :unite_sdk_lib:exportReleaseAar --offline --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8'

$longBannerAar = 'D:/absolute/path/to/current/unite-sdk-1.1.0.aar'
Set-Location D:/work/SDK_test/host_demo
.\gradlew.bat :app:assembleDebug "-PsdkAar=$longBannerAar" '-PfixtureSourceDir=D:/work/SDK_test/.worktrees/long-banner-20261119/demo/src/debug' --offline --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8'
```

记录实际输入 AAR 与输出 APK 的 SHA256。离线依赖缺失时如实报告，不自动改为联网下载。构建与模拟器串行，控制内存。宿主代码兼容性需通过重新编译确认；这里不保证给旧 JVM 二进制直接替换 AAR 的二进制兼容性。

## 隔离运行与验收范围

只授权 local fixture 验收。SDK init 仍无条件发起 PublicIp/IpCountry 外网探测；设置本地组件/事件地址或 setCountry 都不会关闭探测。须先落实外网阻断，再启动测试应用。单纯设置 fixture URL 不构成隔离；仅 HTTP 代理也不覆盖所有 UDP 流量。设备规则应同时覆盖 IPv4/IPv6，fixture 通过 adb reverse 的 loopback 通道访问。初始化前同时设置组件和事件端点，防止恢复待发曝光访问真实服务。

在已隔离、已授权的本轮模拟器中，启动本地 fixture 服务并确认所有素材/链接均为本地后：

```powershell
. D:/work/SDK_test/scripts/activate.ps1
$fixtureSerial = 'emulator-5554' # 替换为本轮实际 serial
adb -s $fixtureSerial reverse tcp:8766 tcp:8766
adb -s $fixtureSerial install -r D:/work/SDK_test/host_demo/app/build/outputs/apk/debug/app-debug.apk
adb -s $fixtureSerial shell am start -n com.client.hostdemo.longbannerfixture/com.unite.sdk.demo.ComponentsDemoActivity
```

在 fixture 界面选择 Long Banner，覆盖三种规格、XML与程序化接入、主备失败、空响应、模式分支、尺寸切换、遮挡/可见性、detach/attach、刷新及请求关联。以本地服务事件日志验证曝光与点击，不产生真实事件。执行脚本应使用 finally 关闭本轮模拟器并移除本轮 reverse/临时隔离资源；禁止清空原 AVD 数据，不终止其他任务设备。

旧 CCT 线上历史同步限制、网站中文 history 路由等问题不在本轮修复范围。fixture 使用的历史提供器不能作为线上 H5 历史同步证据。本轮覆盖与未验证项目统一记录在最终 reports 报告。
