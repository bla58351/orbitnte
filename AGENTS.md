# 异环助手开发约定

适用于本仓库。用中文沟通。先看 [README.md](README.md) 了解当前功能，联机调试看 [DEBUG_API.md](DEBUG_API.md)。[TESTING.md](TESTING.md) 记录了旧版实测，里面的操作和消费记录不代表本次授权。

## 真机操作边界

- **设置由用户操作。** 需要改变任务选择、轮数、出招表、预览、自动闪避、调试服务或实时画面等设置时，一次列清路径和目标值，等用户回复后再继续依赖这些设置的操作。不要代点、写偏好文件或自行恢复设置。
- 用户要求编译后直接安装时，用 `adb install -r` 覆盖安装，保留数据。安装会中断运行和共享。若当前任务仍在运行且未获准中断，先确认。系统安装确认、解锁、整屏共享和权限授权由用户完成。安装后核对手机 APK 与构建产物的 SHA-256，复查设置。
- **战斗实测默认不领奖。** 仅按当次授权进入或重新挑战，不点纪念品、领取、购买或额外扣费确认。此前允许的轮次和贝壳额度不沿用。启动前核对当前画面和任务，不能照搬旧坐标。实测限定时长或轮次，结束后暂停本次启动的队列并核实 `running=false`。
- 仅验证补饵数量或总价时，不能启动可能自动付款的流程。优先用回放或只读观察。真实下单需用户明确允许本次商品、数量、货币和总价。

## 构建与定位

在仓库根目录用 PowerShell 执行。本工作区同级的 `orbit-tools` 提供 JDK 17、SDK 35、Gradle 和缓存，脚本已包含 `assembleDebug`。

```powershell
..\orbit-tools\build.cmd --offline testDebugUnitTest
..\orbit-tools\sdk\platform-tools\adb.exe devices -l
```

没有本机脚本时按 README 配置环境，运行 `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`。产物为 `app/build/outputs/apk/debug/app-debug.apk`，包名 `dev.orbit.nte`。多设备时明确指定 `-s`。区分单元测试、真机帧回放和在线实测，缺少私有样本导致的跳过要单独报告。

Kotlin 源码在 `app/src/main/java/dev/orbit/nte/`，测试在 `app/src/test/java/dev/orbit/nte/`。从 `ScreenService` 取帧，经 `Vision`、`MobileAtlas` 识别，`MobilePilot`、`Plans` 决策，`TouchService` 发送手势。调整识别逻辑时同时补命中和误触回归用例。行为或调试字段变化时同步更新对应文档。

## 在线验证

```powershell
python tools/orbit_debug.py snapshot
python tools/orbit_debug.py stream --seconds 10 --wait 60 --output .tools/run01
```

- 调试服务只读，通过 ADB 转发。每次采集换新目录。不要提交或公开令牌、设备标识、完整画面或私有日志。连接中断先查状态，不要自动重启任务。
- 比较 `saved` 和 `active`，以当前执行配置为准。核实游戏前台、共享、无障碍、预览和画面开关。常用战斗复测配置为仅选 `combat`、开启自动闪避、关闭预览，出招表为「切换角色 → 技能 → 普攻 × 3」。
- 同一会话内按 `frameId` 对齐候选、完成日志和画面。候选可能未执行，手势完成也不能证明命中或免伤。事件有缺口时标注证据不足。预警识别到提交的估算耗时为 `waitedMs + dispatchMs`，单独报告主动等待。

## 回归重点

- **敌人检测**（`EnemyDetector`、`MobileAtlas`）同一队列验证空场停手、敌人出现自动开打、首领残血继续攻击、计数完成后立即停手。已完成的 1/1、4/4 优先于残留血条，不等胜利横幅。胜利后继续观察数秒再手动暂停，区分自动停手和队列暂停。
- **切人与闪避**（`PartyRotation`、`CombatWarning`、`MobilePilot`）四人轮换优先技能就绪者。红光按下方冲刺再普攻，严防误按上方跳跃。黄圈切人接普攻。红光手势完成后按 `swapLockMs` 禁止常规切人，黄圈响应单独统计。距离取自屏幕投影，远处预警延迟后用新帧复核。覆盖高处远程攻击、强光遮挡、锁链和爆炸误触。
- **伤害复盘** 从首次预警起观察约 1.1 秒，结合位移、最大血量和换人核对掉血。未观察到掉血不能直接算闪避成功。本机可参考 `../orbit-tools/dodge-07-timing.md`，第 195 帧和第 542 帧分别涉及黄圈衔接和远程攻击延迟到达。
- **钓鱼**（`FishingPilot`、`BaitRefill`）保留双向控条幅度。开启补饵后仅首次进入主动查库存，后续只在屏幕提示缺饵时复核。补饵与付款共用 `autoBait`。确认万能鱼饵为零后核对单价，再拉满并两次核验 99 份、495 蓝色贝壳。每轮最多一笔，确认到账、装备后才继续。价格异常、回执不明或未到账时暂停核查，不重试付款或重启绕过保护。
