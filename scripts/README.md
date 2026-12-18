# 原子物态 · 世界处理器

## 《辐射病》四队 PvP

[地图文件](../maps/辐射病-原子物态4队PvP.msav) 已内嵌五份脚本，五座世界处理器均归 1 队且默认开启。创建新对局即可使用。旧存档保留自身的建筑、程序和开关，更换地图文件不会改写正在进行的对局。

| 位置 | 内嵌脚本和源码 | 版本 | 指令数 | 开局与运行条件 |
| --- | --- | --- | ---: | --- |
| (0,0) | [移动核心](https://github.com/IliaryLS/AtomicStates/blob/aac615d/scripts/mcv-core-wp.mlog) | 2.1 | 529 | `cell1` 连到 (1,0) 同队世界内存元，(2,0) 留空。此图原本启用常规结算，内嵌版选用 `set manage.gameover 1` |
| (0,1) | [巡弋反导](https://github.com/IliaryLS/AtomicStates/blob/0fcc7e8/scripts/scathe-antimissile-wp.mlog) | 2.1 | 474 | 钛弹、有油、有射程内敌方导弹。手控优先，最多为 16 座炮记录可主动清除的射击指令 |
| (1,1) | [纠缠物流](https://github.com/IliaryLS/AtomicStates/blob/8dfad62/scripts/entangle-logistics-wp.mlog) | 0.10 | 999 | `cell1` 独占 (1,2) 的 512 格同队世界内存元。每队每轮最多补 96 仓。发送节点容量 60。单种 31 起发，仓内单种低于 100 才接收。仅读取同队贴边装卸器，空选镜像全部非算子货物 |
| (2,1) | [辐射病事件](radiation-sickness-wp.mlog) | 2.1 | 173 | 600 秒爆发，完成后 `stop`。另外四座继续运行 |
| (0,2) | [多诺莉安生态](https://github.com/IliaryLS/AtomicStates/blob/2bc7450/scripts/doralia-ecology-wp.mlog) | 2.3 | 993 | 4 队负责生态，玩家队为 1、2、3、5。未预铺多诺晶矿时仍需此脚本回收日晷种子并处理全局同化 |

### 核心补仓与读档验证

物流世处在 (1,1) 独立完成检测和分配。原 (1,2) 的一格 `dark-metal` 装饰墙已换成物流专用世界内存元。MCV 仍独占 (1,0) 的内存元，(2,0) 留空。两座世处各自使用链接名 `cell1`。不要将它们连到同一格。物流没有可用链接时每轮每队最多补 4 仓。

[四队压力测试及复现步骤](https://github.com/IliaryLS/AtomicStates/blob/8dfad62/scripts/README.md)使用 v160.8 物流执行器，其他货位全满时同时消耗铜。每队 64 仓、每仓每秒消耗 60 件时，最低剩 3 件。每队 67 仓时首轮出现缺口。真实对局还受算子、核心库存、节点和装卸器速度影响。

`WpMapCheck` 在开局和恢复存档后核对两条独立链接。读档测试会确认物流轮数继续前进，再在内存副本给 6 队配置五仓请求，检查内嵌世处一轮补齐 1,000 铜且核心保留 30 算子。

### 事件与地图规则

- 倒计时使用游戏时间。保护期由外部系统管理，事件仅公告活化多诺晶。部署时另核对地图的 `[@pvpProtect=600]` 标签和服务器插件，避免开局再次禁用处理器。
- 保留四组 2×2 活化晶，不额外铺矿。原落点被占时，按 90° 旋转对称在四片 8×8 区域内找同一组空位。49 组候选全部受阻时保留建筑，取消本局爆发并显示原因。
- 事件标记 `as-radiation-outbreak-v1` 随规则存档，防止读档或重置代码后重新生成。制作新地图时从开局地图开始，避免拿已触发的对局存档作初始地图。
- 移动核心要求专用的 512 格内存。0–149 为原有六队库存，150–209 和 250–300 为读条、物品表与临时数据。同队普通容器或仓库贴边时需先断开才能收核。由插件接管结算或原本禁用结算的地图沿用通用脚本的 `manage.gameover 0`。

### 复查地图

在仓库根目录使用 JDK 17 和 Mindustry v160.8 服务端 JAR。每次只加载一张地图。检查只写入 `dist/` 下的临时设置和读档测试副本。

```powershell
$jar = (Resolve-Path -LiteralPath './server-release.jar').Path
$map = (Resolve-Path -LiteralPath './maps/辐射病-原子物态4队PvP.msav').Path
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map --full
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map --blocked
```

第一条命令只盘点，打印坐标、队伍、开关、内存链接、编译长度、内嵌代码与源文件的规范化摘要以及缺失的 DP 常量。其他地图也可单独盘点。机械推进保留专用算力与奖励参数，蓝图实验室还有大量辅助处理器。出现 `DIFF` 时先比对用途和参数。

`--full` 从开局连续推进到爆发，检查四向对称、存读档和重复执行。可以改用 `--quick` 跳过大部分倒计时，或用 `--blocked` 预放铜墙后快速验证避让。用 `--sealed` 封住一整片候选区可验证安全取消。四种模式末尾都可追加源码目录作为第三个参数，要求五份脚本逐一匹配。请使用上表提交的源码。相关 PR 独立验收期间，单个分支的 `scripts/` 可能只包含其中一项更新。

## 脚本配置对照

下表也列出旧地图可能使用的版本。部署《辐射病》时以上方内嵌版本为准。单个处理器最多 1,000 条指令，逐个检查程序长度、每轮实际执行量和每 tick 预算。

| 脚本 | 版本 | 指令数 | 链接要求 | 默认生效队伍 | 职责 |
| --- | --- | --- | --- | --- | --- |
| [`mcv-core-wp.mlog`](mcv-core-wp.mlog) | v2.1 | 529 | `cell1` = `world-cell`（512格） | `1..6` | 移动核心 MCV 收起 / 展开 / 碾压 / 资源跨队隔离保存（含万象合金、纠缠算子） |
| [`doralia-ecology-wp.mlog`](doralia-ecology-wp.mlog) | v2.3 | 993 | 无 | 生态方 `doralia.team=4`，目标 `1..6`（跳过自身） | 活化多诺晶扩散、共振抑制、核心趋化、生物电弧修复、单位/建筑同化、日晷种子落地 |
| [`scathe-antimissile-wp.mlog`](scathe-antimissile-wp.mlog) | v2.0 | 39 | 无 | `1..6`（拦截全部敌队） | 「巡弋」装填钛弹自动拦截敌方核弹/经纬导弹 |
| [`entangle-logistics-wp.mlog`](entangle-logistics-wp.mlog) | v0.6 | 726 | 无 | `1..6`（严格同队隔离） | 量子纠缠物流：贴边信息板说明、相织布 `@efficiency` 断供停产、贴边逻辑自动禁用+对数产出(支持 `@timescale` 超速) / 61格PoW、优先级(节点→仓＞核心→仓＞回核)、最低库存优先+同库存就近分配、单仓多物品+空分类全物品镜像(＜100拉满200，核心算子不卡30)、多核心最近匹配、空选装卸器自动暂停 |

## 推荐摆放布局（地图角落 4×2 封闭区）

```
(x+0, y+1) [world-processor: entangle-logistics-wp.mlog]
(x+1, y+1) [world-processor: scathe-antimissile-wp.mlog]
(x+2, y+1) [world-processor: doralia-ecology-wp.mlog]   <- 日晷种子和全局同化也依赖生态脚本

(x+0, y+0) [world-processor: mcv-core-wp.mlog] -> 链接 cell1 至 (x+1, y+0)
(x+1, y+0) [world-cell]                        <- 必须 512 格，严禁换 64 格 memory-cell
(x+2, y+0) [空地 air]                          <- MCV 缓存格 (cachex = @thisx + 2, cachey = @thisy)，必须留空！
```

> **重要**：所有 `world-processor` 与 `world-cell` **严禁放在灰队（`team 0 / derelict`）**——Mindustry 源码 `BuildingComp.allowUpdate()` 会直接跳过 `Team.derelict` 导致全部世处停转！请统一放在**黄队（`team 1 / @sharded`）**或其他非废墟队伍（且 `mcv-core-wp` 与 `world-cell` 须同队以维持 `cell1` 链接）。

## 四队 PvP 阵营槽位建议（如《辐射病》）

- **推荐方案**：4 个玩家队伍使用 **`1 (@sharded 黄)`、`2 (@crux 红)`、`3 (@malis 紫)`、`5 (@blue 蓝)`**，把 **`4 (@green 绿)`** 专留给野生「活化多诺晶」（绿色阵营色与多诺晶特效完全匹配）。
- 若 4 队已有玩家，请选择空闲的生态队号，统一修改生态脚本的 `doralia.team` 与事件的 `doraliaTeam`，并核对各脚本扫描的队号范围。

## 校验记录（Mlogent v160.7）

- **静态检查 + IR 控制流**：4/4 全部 `ERR: 0, SUSPECT: 0`，全部语句可达、零 dead stores（`entangle` v0.6 的 5 条 WARN 与 `doralia` 2 条 INFO 均为 Mlogent 原版快照未收录 `@dp-*` 模组常量的预期提示）。
- **v160.7 真机仿真（`mlog_sim` / `mlog_validate`）**：已验证 `fetch buildCount` 五参语法、`sensor @team` 整数队号隔离、MCV `world-cell` 1..6 队切片隔离（`25 × 6 = 150 / 512`）、Doralia `1..6` 显式队号扫描对 5 队（蓝队）生效，以及 Entangle v0.6 31/31 项仿真断言（含节点→仓最低库存优先+距离平局打破、单仓多物品、空选分类器全物品接收与 `<100` 拉满镜像、核心算子 `>=100` 时零消耗不再卡 30、空选装卸器自动暂停、多核心最近核心匹配、混合物品节点回核、`GenericCrafter` `setprop` 注入、贴边处理器禁用+对数算力+61格PoW初始化）。
- **尚未实机验收**：带有全部 DataPatcher `@dp-*` 内容的 Mindustry 客户端/多人联机实测仍需进游戏验收。
