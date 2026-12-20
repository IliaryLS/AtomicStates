# 声子传输机的赛普罗产线

[声子传输机](../../assets/content/blocks/phonon-transmitter.json)占 1×1 格，每格需 **8 巨浪合金和 4 万象合金**。在赛普罗用合金冶炼厂生产巨浪合金，留出直接建造的份额，再用[淬相冶金炉](../../assets/content/blocks/phase-quench-smelter.json)提取万象合金。无需钨、铍和碳化坩埚。

## 地图适配

传输机与声子分流器共用 `shownPlanets: ["serpulo"]` 和 `buildVisibility: "shown"`。v160.8 中，赛普罗与全科技地图均能使用，纯埃里克尔不开放。机械推进 A 图已移除原先专为传输机设置的 `editorOnly` 限制，保留地图对碳化坩埚等设备的原有禁令。旧地图若只更新外部 ZIP，仍使用原来的内嵌定义，需要重新导入。

| 地图 | 星球与规则 | 实际落点 | 建造结果 |
| --- | --- | --- | --- |
| P 辐射病四队 PvP，仓库和服务器各一份 | 赛普罗，有限资源 | (4,180) | 可见，扣除 8 + 4 后建成 |
| A 原子物态打机械推进 | 全科技，有限资源 | (58,1) | 可见，扣除 8 + 4 后建成 |
| C 蓝图实验室 | 全科技，无限资源 | (193,1) | 可见，按原图规则直接建成 |

四份地图的建造倍率均为 1。测试在内存中给 P 和 A 图的 1 队核心放入足额材料，核对实际扣料。在同一格临时切换为纯埃里克尔，传输机从建造栏消失，`Build.validPlace` 返回 false，`Build.beginPlace` 不会创建工地。随后恢复地图原有星球。没有写回测试用的库存、建筑或规则。

v160.8 的地图 DataPatcher 不允许修改战役科技树。这里的单 S 科技指地图中的星球筛选和全套建材均可走赛普罗产线。第三方地图仍受各自的禁用列表、建造倍率和原料供应限制。

## 有限资源实测

[HeatTechCheck](../../tools/HeatTechCheck.java) 在 v160.8 无头服务端创建 72×72 的纯赛普罗场地，关闭全局和 1 队无限资源，使用默认造价。

1. 给原版合金冶炼厂供应铜、铅、钛、硅和电力。前 8 件巨浪合金存入核心，后续产物送进淬相冶金炉，并提供电力、矿渣和液态多诺莉安，持续取走副产物。
2. 固定分离器种子 15，两台设备运行 2799 tick。合金冶炼厂产出 37 件巨浪合金，淬相冶金炉使用其中 29 件，析出 4 件万象合金。此数值仅用于复现该次随机抽取。
3. 分别从核心中取走一件巨浪合金或万象合金。7 + 4 和 8 + 3 的工地均无法完工。恢复 8 + 4 后传输机建成，核心库存归零。
4. 按 [#79](https://github.com/IliaryLS/AtomicStates/issues/79) 的新配方，备齐 75 钢化玻璃、60 钛、35 相织布。12 万象合金不足，补到 13 后实际建成 1×1 无穷释热器。检查释热器允许水满继续工作，无穷换热器仍保留满汽停机限制。

生产测试直接提供上游原料和电力，手动转运产物。未模拟从开局采矿到整条工业链投产的对局。建造栏检查使用游戏的 `PlacementFragment.getUnlockedByCategory`，未对建造菜单做截图验收。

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
