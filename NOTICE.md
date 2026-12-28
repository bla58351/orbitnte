# 第三方资源

来自 [BnanZ0/ok-nte](https://github.com/BnanZ0/ok-nte/tree/e82e5d5aa1e09619ef6d4ee5c72d972902ac017b) 的按钮图和物品图，仓库采用 GPL-3.0。游戏名称、图标及相关游戏素材权利归各自权利人所有，项目与游戏官方无关联。未复制其 Python 源码。

`app/src/main/assets/buttons` 下的 19 个非 boss 图标取自上游 `assets/templates`，去掉了文件名中的分辨率与坐标后缀，图片内容保持原样。以下是其他图片的来源。

| 本地名称 | 上游目录 | 原始 PNG 文件名 |
| --- | --- | --- |
| boss0 | assets/game/worldboss_item | A Page from Delusion's Shore |
| boss1 | assets/game/worldboss_item | Charging Knight Spark Plug |
| boss2 | assets/game/worldboss_item | Colorful Ticket Stub |
| boss3 | assets/game/worldboss_item | Confessional Flower Seed |
| boss4 | assets/game/worldboss_item | Nest Guard Fragment |
| boss5 | assets/game/worldboss_item | Tear of the Sea |
| boss6 | assets/game/worldboss_item | Water Moon Pick |
| boss7 | assets/game/weeklyboss_item | Good Boy Stamp |
| boss8 | assets/game/weeklyboss_item | Dress Sleeves of Vanity |
| boss9 | assets/game/weeklyboss_item | Eternal Memory |
| boss10 | assets/game/weeklyboss_item | Hollowflower Seeds |

AndroidX、Jetpack Compose、Kotlin、协程及 Gradle Wrapper 以各自开源许可提供。离线文字识别通过 Google ML Kit 的 Android SDK 依赖引入，依其自身[使用条款](https://developers.google.com/ml-kit/terms)使用。源码归档不含 SDK、JDK、依赖缓存或签名私钥。

自 0.2.0 起，`app/src/main/assets/mobile.dat` 包含从授权测试机上采集的游戏 UI 局部亮度特征。仅提取控件、目标标记和固定界面标题的稀疏采样数据，不包含整屏、用户 ID、账号、聊天或邮件正文。游戏 UI 的权利归原权利人所有。

