# My Games 入口素材

来源页面：https://minigame.com/zh

原始 SVG：https://minigame.com/mini/my-minis.svg （2026-11-11 获取）

原件保存于 `assets/my-minis.original.svg`。源图 viewBox 为 48×48，包含 25 条填色路径，无嵌入位图、渐变、滤镜或变换。Android 资源 `unite_my_games_mascot.xml` 保留所有路径及顺序，将 CSS `var(--fill-0, color)` 转为其原默认颜色；不重绘、不放大栅格图、不引入外部加载请求。

入口按原站移动端比例 5.39:3.56 适配为约 121×80dp；背景为 #FFB382 → #FF6400 的垂直渐变，角色为右上角 30×30dp，距右/上各 10dp。底部为动态本地化文字及独立矢量箭头，距左/右 10dp、距底 13dp。入口支持整体点击和无障碍名称；长文案单行省略。

素材本身透明，角色空白区域透出入口渐变。使用原始矢量，不需要 AI 清晰化。来源 SVG 仅为文档原件，APK 打包 Android drawable；尺寸和 AAR 增量见本次构建记录。历史数据与入口跳转逻辑不变。

本轮验证：Debug JVM 46 项通过，Release AAR 和七组件正式环境测试 APK 构建成功，APK 签名验证通过。AAR 为 388,624 字节，比前一版增加 6,832 字节。未启动 APP，设备视觉仍待人工确认。测试包为工作区 `dist/components_prod_20261111/UniteSDK-7Components-PROD-20261111-MyGames.apk`，可覆盖上一版安装。
