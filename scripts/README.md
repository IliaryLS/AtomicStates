# 原子物态 · 世界处理器

## 《辐射病》四队 PvP

[地图文件](../maps/辐射病-原子物态4队PvP.msav) 已内嵌五种脚本，共八座世界处理器，全部默认开启。MCV、反导、辐射病事件和多诺莉安生态归 1 队。四座物流处理器使用同一份脚本，各自服务所属的玩家队伍。创建新对局即可使用。旧存档保留自身的建筑、程序和开关，更换地图文件不会改写正在进行的对局。

| 位置 | 内嵌脚本和源码 | 版本 | 指令数 | 开局与运行条件 |
| --- | --- | --- | ---: | --- |
| (0,0) | [移动核心](https://github.com/IliaryLS/AtomicStates/blob/f72f227/scripts/mcv-core-wp.mlog) | 2.2 | 533 | `cell1` 连到 (1,0) 同队世界内存元，(2,0) 留空。保留默认的 `set manage.gameover 1`，提前保护末核 |
| (0,1) | [巡弋反导](https://github.com/IliaryLS/AtomicStates/blob/0fcc7e8/scripts/scathe-antimissile-wp.mlog) | 2.1 | 474 | 钛弹、有油、有射程内敌方导弹。手控优先，最多为 16 座炮记录可主动清除的射击指令 |
| 见下表 | [纠缠物流](https://github.com/IliaryLS/AtomicStates/blob/eb20ad8/scripts/entangle-logistics-wp.mlog) | 0.11 | 每座 997 | 每队 1 座，独立链接同队 512 格世界内存元。每轮最多补 96 仓。只读同队贴边装卸器，空选镜像非算子货物 |
| (2,1) | [辐射病事件](radiation-sickness-wp.mlog) | 2.1 | 173 | 600 秒爆发，完成后 `stop`。另外七座继续运行 |
| (0,2) | [多诺莉安生态](https://github.com/IliaryLS/AtomicStates/blob/2bc7450/scripts/doralia-ecology-wp.mlog) | 2.3 | 993 | 4 队负责生态，玩家队为 1、2、3、5。未预铺多诺晶矿时仍需此脚本回收日晷种子并处理全局同化 |

### 物流世处与读档验证

| 玩家队伍 | 物流世处 | 独占的 `cell1` |
|---:|---|---|
| 1 | (1,1) | (1,2) |
| 2 | (358,358) | (358,357) |
| 3 | (358,1) | (358,2) |
| 5 | (1,358) | (1,357) |

每轮用 `sensor ti @this @team` 确定服务队伍。4 队留给生态。各队使用独立的请求队列和标记编号。MCV 仍独占 (1,0)，(2,0) 留空。与上一版共享物流地图相比，除替换 (1,1) 程序外，仅把六格角落装饰墙改成另外三对设备。其他脚本、规则和地板保留。

迁移旧图时先替换共享物流，再将同一份程序分别给其他玩家队伍各放一份。只改原世处会导致其他队伍失去物流。不要让旧版与新版并行写库存。没有有效内存元的队伍每轮最多处理 4 仓。

[四队压力测试及复现步骤](https://github.com/IliaryLS/AtomicStates/blob/eb20ad8/scripts/README.md)使用 v160.8 物流执行器，在持续补充货源及两端算子的条件下，四队各 96 仓、每仓每秒消耗 60 铜、另 25 种货物满仓时，最长等待 41 tick，最低剩 58 铜。每座保留 1,000 IPT，繁忙时四座合计预算上限 4,000 条/tick。

`WpMapCheck` 核对四座的脚本一致、玩家队各一座、五条内存链接相互独立、标记编号无重叠。读档后检查四座物流轮数继续前进，逐队补仓时其他队库存保持不变。淘汰 3 队后检查其他玩家核心和所有特权设备。`--full` 另在恢复后的内存副本里让四队各 96 仓同步运行 3,600 tick，模拟供需并逐 tick 核对两端账目。测试仓远离爆发区，防止生态同化改变归属。

### 事件与地图规则

- 倒计时使用游戏时间。保护期由外部系统管理，事件仅公告活化多诺晶。部署时另核对地图的 `[@pvpProtect=600]` 标签和服务器插件，避免开局再次禁用处理器。
- 保留四组 2×2 活化晶，不额外铺矿。原落点被占时，按 90° 旋转对称在四片 8×8 区域内找同一组空位。49 组候选全部受阻时保留建筑，取消本局爆发并显示原因。
- 事件标记 `as-radiation-outbreak-v1` 随规则存档，防止读档或重置代码后重新生成。制作新地图时从开局地图开始，避免拿已触发的对局存档作初始地图。
- 移动核心要求专用的 512 格内存。0–149 为原有六队库存，150–209 和 250–300 为读条、物品表与临时数据。同队普通容器或仓库贴边时需先断开才能收核。v2.2 默认启用末核保护。由插件接管结算或原本就禁用结算的地图，应显式改为 `set manage.gameover 0`，并由外部系统负责末核保护。世处不能读取原规则值。
- v160.8 在每个 tick 开始时读取胜负规则。收起最后一座核心时，先执行 `setrule canGameOver 0`，等到下一 tick 重新检查玩家、核心、邻接仓库和库存，才生成载具并移除核心。只要还有受管队伍无核心且拥有存活的 MCV，就保持保护。所有相关队伍都展开核心或失去最后一辆载具后，恢复正常结算。

### 复查地图

在仓库根目录使用 JDK 17 和 Mindustry v160.8 服务端 JAR。每次只加载一张地图。检查只写入 `dist/` 下的临时设置和读档测试副本。

```powershell
$jar = (Resolve-Path -LiteralPath './server-release.jar').Path
$map = (Resolve-Path -LiteralPath './maps/辐射病-原子物态4队PvP.msav').Path
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map --full
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map --blocked
java "-Dfile.encoding=UTF-8" -cp $jar tools/WpMapCheck.java $map --mcv
```

第一条命令只盘点，打印坐标、队伍、开关、内存链接、编译长度、内嵌代码与源文件的规范化摘要以及缺失的 DP 常量。其他地图也可单独盘点。机械推进保留专用算力与奖励参数，蓝图实验室还有大量辅助处理器。出现 `DIFF` 时先比对用途和参数。

`--full` 从开局连续推进到爆发，检查四向对称、存读档和重复执行。可以改用 `--quick` 跳过大部分倒计时，或用 `--blocked` 预放铜墙后快速验证避让。用 `--sealed` 封住一整片候选区可验证安全取消。四种模式末尾都可追加源码目录作为第三个参数，要求八座处理器与五份脚本逐一匹配。请使用上表提交的源码。相关 PR 独立验收期间，单个分支的 `scripts/` 可能只包含其中一项更新。

`--mcv` 直接用内嵌脚本和游戏循环检查末核收放，单独运行，无需指定源码目录。测试在内存中保留本队一座核心，把辐射病缩减为两队对局，蓝图实验室则用可收起的初代核心替换卫城。先模拟长按收核、等待和重新展开，再收起一次并摧毁载具，核对胜负规则和实际游戏结束状态。测试不改写地图文件。

## 脚本配置对照

下表也列出旧地图可能使用的版本。部署《辐射病》时以上方内嵌版本为准。单个处理器最多 1,000 条指令，逐个检查程序长度、每轮实际执行量和每 tick 预算。

| 脚本 | 版本 | 指令数 | 链接要求 | 默认生效队伍 | 职责 |
| --- | --- | --- | --- | --- | --- |
| [`mcv-core-wp.mlog`](mcv-core-wp.mlog) | v2.2 | 533 | `cell1` = `world-cell`（512格） | `1..6` | 移动核心 MCV 收起 / 展开 / 碾压 / 资源跨队隔离保存（含万象合金、纠缠算子） |
| [`doralia-ecology-wp.mlog`](doralia-ecology-wp.mlog) | v2.3 | 993 | 无 | 生态方 `doralia.team=4`，目标 `1..6`（跳过自身） | 活化多诺晶扩散、共振抑制、核心趋化、生物电弧修复、单位/建筑同化、日晷种子落地 |
| [`scathe-antimissile-wp.mlog`](scathe-antimissile-wp.mlog) | v2.0 | 39 | 无 | `1..6`（拦截全部敌队） | 「巡弋」装填钛弹自动拦截敌方核弹/经纬导弹 |
| [`entangle-logistics-wp.mlog`](entangle-logistics-wp.mlog) | v0.6 | 726 | 无 | `1..6`（严格同队隔离） | 量子纠缠物流：贴边信息板说明、相织布 `@efficiency` 断供停产、贴边逻辑自动禁用+对数产出(支持 `@timescale` 超速) / 61格PoW、优先级(节点→仓＞核心→仓＞回核)、最低库存优先+同库存就近分配、单仓多物品+空分类全物品镜像(＜100拉满200，核心算子不卡30)、多核心最近匹配、空选装卸器自动暂停 |

## 单队示例布局（其他玩家队伍各自追加物流世处和内存元）

```
(x+0, y+1) [world-processor: entangle-logistics-wp.mlog] -> 链接 cell1 至 (x+3, y+1)
(x+3, y+1) [world-cell]  <- 本队物流专用
(x+1, y+1) [world-processor: scathe-antimissile-wp.mlog]
(x+2, y+1) [world-processor: doralia-ecology-wp.mlog]   <- 日晷种子和全局同化也依赖生态脚本

(x+0, y+0) [world-processor: mcv-core-wp.mlog] -> 链接 cell1 至 (x+1, y+0)
(x+1, y+0) [world-cell]                        <- 必须 512 格，严禁换 64 格 memory-cell
(x+2, y+0) [空地 air]                          <- MCV 缓存格 (cachex = @thisx + 2, cachey = @thisy)，必须留空！
```

> 不要将世处设为废墟队。每队的物流世处和专用世界内存元均归该队，两者须同队。

## 四队 PvP 阵营槽位建议（如《辐射病》）

- **推荐方案**：4 个玩家队伍使用 **`1 (@sharded 黄)`、`2 (@crux 红)`、`3 (@malis 紫)`、`5 (@blue 蓝)`**，把 **`4 (@green 绿)`** 专留给野生「活化多诺晶」（绿色阵营色与多诺晶特效完全匹配）。
- 若 4 队已有玩家，请选择空闲的生态队号，统一修改生态脚本的 `doralia.team` 与事件的 `doraliaTeam`，并核对各脚本扫描的队号范围。

## 校验记录（Mlogent v160.7）

- **静态检查 + IR 控制流**：4/4 全部 `ERR: 0, SUSPECT: 0`，全部语句可达、零 dead stores（`entangle` v0.6 的 5 条 WARN 与 `doralia` 2 条 INFO 均为 Mlogent 原版快照未收录 `@dp-*` 模组常量的预期提示）。
- **v160.7 真机仿真（`mlog_sim` / `mlog_validate`）**：已验证 `fetch buildCount` 五参语法、`sensor @team` 整数队号隔离、MCV `world-cell` 1..6 队切片隔离（`25 × 6 = 150 / 512`）、Doralia `1..6` 显式队号扫描对 5 队（蓝队）生效，以及 Entangle v0.6 31/31 项仿真断言（含节点→仓最低库存优先+距离平局打破、单仓多物品、空选分类器全物品接收与 `<100` 拉满镜像、核心算子 `>=100` 时零消耗不再卡 30、空选装卸器自动暂停、多核心最近核心匹配、混合物品节点回核、`GenericCrafter` `setprop` 注入、贴边处理器禁用+对数算力+61格PoW初始化）。
- **尚未实机验收**：带有全部 DataPatcher `@dp-*` 内容的 Mindustry 客户端/多人联机实测仍需进游戏验收。
