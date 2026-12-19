# 声子传输机的两条生产线

[声子传输机](../../assets/content/blocks/phonon-transmitter.json)占 1×1 格。标准造价为 **4 碳化物 + 2 万象合金**。在有限资源的混合科技地图上，先跑通埃里克尔的碳化坩埚和赛普罗的[淬相冶金炉](../../assets/content/blocks/phase-quench-smelter.json)。两台设备均可在没有声子传输机时工作。

## 地图适配

v160.8 把全科技地图的星球记为 `sun`。传输机只配置 `shownPlanets: ["sun"]`。在单星地图上，建造栏和正常建造指令均受星球条件限制。[声子分流器](../../assets/content/blocks/phonon-router.json)、[无穷换热器](../../assets/content/blocks/infinite-heat-exchanger.json)和[无穷释热器](../../assets/content/blocks/infinite-heat-releaser.json)保留赛普罗建造入口，造价包含万象合金，无需碳化物。

| 地图 | 矿源和规则 | 传输机处理 |
| --- | --- | --- |
| P 辐射病四队 PvP | 赛普罗。无钨、铍，碳化坩埚受星球过滤 | 标准定义即可隐藏 |
| A 原子物态打机械推进 | 全科技。无钨、铍，禁用碳化坩埚及氧化室。预置的 10 座碳化物墙归 2 队，1 队不能拆除 | 仅在本图内嵌的传输机定义中设置 `buildVisibility: "editorOnly"`，保留 ID、编辑器入口和原图规则 |
| C 蓝图实验室 | 全科技。钨和铍各有 13 个矿位，开放原版坩埚。地图开启无限资源 | 开放传输机，适合试排产线。实际扣料另在有限资源测试场核对 |

用 v160.8 无头服务端逐张加载更新后的地图，在 1 队能放置分流器的空格上尝试建造传输机。P 图 (4,180) 和 A 图 (58,1) 均无传输机入口，`Build.validPlace` 返回 false，`Build.beginPlace` 未创建工地。C 图 (193,1) 有建造入口且成功建成。三图的分流器、无穷换热器、无穷释热器和淬相冶金炉都在建造栏内。另在有限资源场用 85 钢化玻璃、65 钛、40 相织布及 15 万象合金建成无穷释热器，核对了实际扣料。

制图时需再核对地图的禁用列表及资源。DP 无法在运行中根据全图的矿源和建筑禁令自动开关建造入口，`sun` 本身只表示混合科技。若地图缺少任一生产线，请参照 A 图隐藏传输机。无限资源、造价倍率、预置物资、显式揭示隐藏方块和编辑器放置遵循游戏规则。

v160.8 加载带有 `requirements` 的方块 JSON 时会将 `buildVisibility: "hidden"` 自动改成 `shown`。单独导入两种配置复测，`hidden` 加载后仍可见，`editorOnly` 才能在普通对局中隐藏。

双科技在这里通过两条生产线和建造扣料实现。v160.8 的 DataPatcher 关闭了 ContentParser 的 `allowPatching`。另用临时测试方块传入 `research`，游戏提示 `Modifying the tech tree is not allowed`，该方块没有生成科技节点。非战役地图的 `unlockedNowHost()` 默认通过。本包不改写战役科技树，也不向单星地图添加跨星替代配方。

## 有限资源实测

[HeatTechCheck](../../tools/HeatTechCheck.java) 在 Mindustry v160.8 无头服务端加载内容定义和补丁。72×72 测试场使用默认造价，关闭全局及 1 队无限资源。测试调用游戏的 `PlacementFragment.getUnlockedByCategory` 和 `Build.validPlace`，并尝试实际开工。

| 星球及配置 | 传输机在建造栏 | 能在同一空地开工 |
| --- | --- | --- |
| 赛普罗 | 否 | 否 |
| 埃里克尔 | 否 | 否 |
| 全科技 | 是 | 是 |
| 全科技，隐藏传输机 | 否 | 否 |

1. 供电并向 4 座原版氧化室补铍和臭氧。收集它们产生的 60 氧化物，另供 110 钨和 150 钍，实际建成原版碳化坩埚。氧化室贴四面持续供热，合计 20 点，达到坩埚额定 40 热量的一半。坩埚消耗 8 钨和 12 石墨，在 272 tick 内产出 4 碳化物。
2. 向淬相冶金炉供电、巨浪合金、矿渣和液态多诺莉安，持续取走副产物。固定分离器种子 15，在 216 tick 内抽取 9 次，得到 2 万象合金。这个时间只用于复现本次随机序列。
3. 将实际产物转入核心。分别从同一库存快照扣去 1 碳化物或 1 万象合金，两次工地都无法完工。用足额 4 + 2 再试，传输机成功落地，核心两种材料均为零。

测试直接向生产设备供应上游材料和电力，手动转运产物。没有模拟从开局采矿到建成整条工业链的对局。建造栏结果来自游戏筛选逻辑，不含画面验收。

## 复现

在仓库根目录使用 JDK 17 以上版本和 v160.8 服务端 JAR。令 `$jar` 指向 JAR 全路径。末三条命令分别要求含本次更新的独立地图文件，`$pMap`、`$aMap`、`$cMap` 为对应路径。读图模式只检查内嵌内容与实际地图条件，不写回地图。

```powershell
New-Item -ItemType Directory -Path dist/tech -Force
javac -encoding UTF-8 -cp $jar -d dist/tech tools/HeatFlowCheck.java tools/HeatTechCheck.java
java -cp "$jar;dist/tech" HeatTechCheck
java -cp "$jar;dist/tech" HeatTechCheck P $pMap
java -cp "$jar;dist/tech" HeatTechCheck A $aMap
java -cp "$jar;dist/tech" HeatTechCheck C $cMap
```
