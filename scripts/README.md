# Atomic States — Multi-Team Gameplay World Processor Suite

本目录收纳《原子物态 · Atomic States》全部**核心玩法世处**（已从战役图 `蚀月沙洲-原子物态DP战役测试(81%).msav` 剥离剧情/副官世处，并完成多队伍 PvP 适配与 Mlogent v160.7 静态+仿真校验）。

## 套件清单（4 世处 + 1 世界内存元 = 5 格角落集群）

| 脚本 | 版本 | 指令数 | 链接要求 | 默认生效队伍 | 职责 |
| --- | --- | --- | --- | --- | --- |
| [`mcv-core-wp.mlog`](mcv-core-wp.mlog) | v2.0 | 336 | `cell1` = `world-cell`（512格） | `1..6` | 移动核心 MCV 收起 / 展开 / 碾压 / 资源跨队隔离保存（含万象合金、纠缠算子） |
| [`doralia-ecology-wp.mlog`](doralia-ecology-wp.mlog) | v2.0 | 882 | 无 | 生态方 `doralia.team=4`，目标 `1..6`（跳过自身） | 活化多诺晶扩散、共振抑制、核心趋化、生物电弧修复、单位/建筑同化（地图无野生多诺晶时可省略） |
| [`scathe-antimissile-wp.mlog`](scathe-antimissile-wp.mlog) | v2.0 | 39 | 无 | `1..6`（拦截全部敌队） | 「巡弋」装填钛弹自动拦截敌方核弹/经纬导弹 |
| [`entangle-logistics-wp.mlog`](entangle-logistics-wp.mlog) | v0.5 | 446 | 无 | `1..6`（严格同队隔离） | 量子纠缠物流：贴边信息板自动写指南、贴边处理器自动禁用+对数算力 / 61格PoW产出算子、锚点直存满10批迁跃（锚点零算子消耗）、核心保留30算子防耗尽、双色波纹/方块特效+半透明渐变连线+锚点/接收仓顶部旋转菱形标记 |

> **为什么拆分为 4 个独立世处而非合并为 1 个？**
> 1. Mindustry 单个处理器硬上限为 **1000 条指令**（`LExecutor.java:41`），4 套逻辑总计 1,703 条指令，物理上无法合入单核。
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

## 四队 PvP 阵营槽位建议（如《辐射病》）

- **推荐方案**：4 个玩家队伍使用 **`1 (@sharded 黄)`、`2 (@crux 红)`、`3 (@malis 紫)`、`5 (@blue 蓝)`**，把 **`4 (@green 绿)`** 专留给野生「活化多诺晶」（绿色阵营色与多诺晶特效完全匹配）。
- **备选方案**：若地图必须让玩家占 `1, 2, 3, 4`，且仍想保留野生活化多诺晶，只需把 `doralia-ecology-wp.mlog` 顶部的 `set doralia.team 4` 改为 `set doralia.team 6`（或任意未占用的自定义队号 `7..255`）。若地图无野生多诺晶，直接不放 `doralia-ecology-wp.mlog` 即可。

## 校验记录（Mlogent v160.7）

- **静态检查 + IR 控制流**：4/4 全部 `ERR: 0, SUSPECT: 0`，全部语句可达、零 dead stores（`entangle` v0.5 的 4 条 WARN 与 `doralia` 2 条 INFO 均为 Mlogent 原版快照未收录 `@dp-*` 模组常量的预期提示）。
- **v160.7 真机仿真（`mlog_sim`）**：已验证 `fetch buildCount` 五参语法、`sensor @team` 整数队号隔离、MCV `world-cell` 1..6 队切片隔离（`25 × 6 = 150 / 512`）、Doralia `1..6` 显式队号扫描对 5 队（蓝队）生效，以及 Entangle v0.5 贴边处理器自动禁用与去重、对数算力（`op log`）、贴边信息板/61格PoW、`batchSize=10`+锚点零算子+`coreOpReserve=30` 防耗尽、Team 1 & Team 5 跨队隔离、`effect wave`/`hitSquare` + `makemarker line`/`shape` 渲染。
- **尚未实机验收**：带有全部 DataPatcher `@dp-*` 内容的 Mindustry 客户端/多人联机实测仍需进游戏验收。
