# Atomic States — Multi-Team Gameplay World Processor Suite

本目录收纳《原子物态 · Atomic States》全部**核心玩法世处**（已从战役图 `蚀月沙洲-原子物态DP战役测试(81%).msav` 剥离剧情/副官世处，并完成多队伍 PvP 适配与 Mlogent v160.7 静态+仿真校验）。

## 辐射病地图专用事件

[`radiation-sickness-wp.mlog`](radiation-sickness-wp.mlog) 是[辐射病四队 PvP](../maps/辐射病-原子物态4队PvP.msav) 的额外事件世处。它按 360×360 地图中心矿区布局，在 600 秒保护期结束时生成活化多诺晶，之后由生态世处接管。下方四个通用世处的布局和历史校验记录均不含这一项。

检查地图内嵌版本后再部署。事件中的 `doraliaTeam` 和生态脚本中的 `doralia.team` 默认均为 4。若 4 队由玩家使用，两个脚本应同步改用空闲队号，同时核对保护期和事件倒计时。

## 套件清单（4 世处 + 1 世界内存元 = 5 格角落集群）

| 脚本 | 版本 | 指令数 | 链接要求 | 默认生效队伍 | 职责 |
| --- | --- | --- | --- | --- | --- |
| [`mcv-core-wp.mlog`](mcv-core-wp.mlog) | v2.0 | 336 | `cell1` = `world-cell`（512格） | `1..6` | 移动核心 MCV 收起 / 展开 / 碾压 / 资源跨队隔离保存（含万象合金、纠缠算子） |
| [`doralia-ecology-wp.mlog`](doralia-ecology-wp.mlog) | v2.0 | 882 | 无 | 生态方 `doralia.team=4`，目标 `1..6`（跳过自身） | 活化多诺晶扩散、共振抑制、核心趋化、生物电弧修复、单位/建筑同化（地图无野生多诺晶时可省略） |
| [`scathe-antimissile-wp.mlog`](scathe-antimissile-wp.mlog) | v2.0 | 39 | 无 | `1..6`（拦截全部敌队） | 「巡弋」装填钛弹自动拦截敌方核弹/经纬导弹 |
| [`entangle-logistics-wp.mlog`](entangle-logistics-wp.mlog) | v0.7 | 659 | 无 | `1..6`（严格同队隔离） | 量子纠缠物流：贴边信息板说明、相织布 `@efficiency` 断供停产、贴边逻辑自动禁用+对数产出(支持 `@timescale` 超速) / 61格PoW、优先级(节点→仓＞核心→仓＞回核)、最低库存优先+同库存就近分配、只读同队贴边装卸器配置，空选镜像全部非算子物品（单项低于 100 时最多补至 200，核心保留 30 算子），支持多核心就近分配 |

> **为什么拆分为 4 个独立世处而非合并为 1 个？**
> 1. Mindustry 单个处理器硬上限为 **1000 条指令**（`LExecutor.java:41`），4 套逻辑总计 1,983 条指令，物理上无法合入单核。
> 2. MCV 收起/展开存在 0.5s~1.0s 阻塞读条且动态切换 `setrate 50 ↔ 1000`，独立运行可避免拖慢反导拦截、纠缠迁跃与多诺晶心跳。

## 推荐摆放布局（地图角落 4×2 封闭区）

```
(x+0, y+1) [world-processor: entangle-logistics-wp.mlog]
(x+1, y+1) [world-processor: scathe-antimissile-wp.mlog]
(x+2, y+1) [world-processor: doralia-ecology-wp.mlog]   <- 无野生活化多诺晶的图可不放

(x+0, y+0) [world-processor: mcv-core-wp.mlog] -> 链接 cell1 至 (x+1, y+0)
(x+1, y+0) [world-cell]                        <- 必须 512 格，严禁换 64 格 memory-cell
(x+2, y+0) [空地 air]                          <- MCV 缓存格 (cachex = @thisx + 2, cachey = @thisy)，必须留空！
```

> **重要**：所有 `world-processor` 与 `world-cell` **严禁放在灰队（`team 0 / derelict`）**——Mindustry 源码 `BuildingComp.allowUpdate()` 会直接跳过 `Team.derelict` 导致全部世处停转！请统一放在**黄队（`team 1 / @sharded`）**或其他非废墟队伍（且 `mcv-core-wp` 与 `world-cell` 须同队以维持 `cell1` 链接）。

## 四队 PvP 阵营槽位建议（如《辐射病》）

- **推荐方案**：4 个玩家队伍使用 **`1 (@sharded 黄)`、`2 (@crux 红)`、`3 (@malis 紫)`、`5 (@blue 蓝)`**，把 **`4 (@green 绿)`** 专留给野生「活化多诺晶」（绿色阵营色与多诺晶特效完全匹配）。
- **备选方案**：若地图必须让玩家占 `1, 2, 3, 4`，且仍想保留野生活化多诺晶，只需把 `doralia-ecology-wp.mlog` 顶部的 `set doralia.team 4` 改为 `set doralia.team 6`（或任意未占用的自定义队号 `7..255`）。若地图无野生多诺晶，直接不放 `doralia-ecology-wp.mlog` 即可。

## 校验记录（Mlogent v160.7）

- **静态检查 + IR 控制流**：4/4 全部 `ERR: 0, SUSPECT: 0`，全部语句可达、零 dead stores（`entangle` v0.6 的 5 条 WARN 与 `doralia` 2 条 INFO 均为 Mlogent 原版快照未收录 `@dp-*` 模组常量的预期提示）。
- **v160.7 真机仿真（`mlog_sim` / `mlog_validate`）**：已验证 `fetch buildCount` 五参语法、`sensor @team` 整数队号隔离、MCV `world-cell` 1..6 队切片隔离（`25 × 6 = 150 / 512`）、Doralia `1..6` 显式队号扫描对 5 队（蓝队）生效，以及旧版 Entangle v0.6 31/31 项仿真断言（含节点→仓最低库存优先+距离平局打破、单仓多物品、空选分类器全物品接收与 `<100` 拉满镜像、核心算子 `>=100` 时零消耗不再卡 30、空选装卸器自动暂停、多核心最近核心匹配、混合物品节点回核、`GenericCrafter` `setprop` 注入、贴边处理器禁用+对数算力+61格PoW初始化）。
- **尚未实机验收**：带有全部 DataPatcher `@dp-*` 内容的 Mindustry 客户端/多人联机实测仍需进游戏验收。

### 纠缠物流 v0.7 迁移

将接收仓旁用作请求的分类器换成装卸器。选定物品时只请求该物品，空选时镜像全部可传送物品。世处不改装卸器的开关或配置，旧版曾停用的装卸器请检查开关。纠缠算子只作跃迁燃料，允许原版装卸器直接取出。注意空选装卸器也可能取走燃料，耗尽后接收仓会暂停收货。既有地图需要同步替换内嵌物流世处，旧版仿真结果不覆盖本次改动。
