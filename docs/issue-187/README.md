# 失环 · Lost Ring

[下载进攻地图](../../maps/A-失环.msav) · [全景原图](overview.png) · [设计与验收 #187](https://github.com/IliaryLS/AtomicStates/issues/187)

[MBO 集群试排副本与实测](cluster/README.md)将航站浪涌改为贴炮压制石墨，在铸炮厂后排用双炉供给厄兆。下文仍介绍原版关卡。

水淹没了城，环线却还在送电。

在 Mindustry v160.8 的地图编辑器中导入，选择进攻模式新开一局。标准单位建造速度，单队对守军，无定时波次。地图沿东西方向展开，长 1008 格，宽 96 格。西端车场有铜、铅、煤、沙和水。起步物资为铜 850、铅 650、石墨 120、硅 160、钢化玻璃 60。

![失环全线，西起车场，东至双环](overview.png)

## 怎么推进

前六站打掉敌核后，在原址的核心区建起己方核心，再出发。领地按最近的核心划分，跳过建核可能让下一片矿区仍在敌方控制下。终点的两座核心可以任选先后。允许侦察和远程越级拆点，八座敌核全部摧毁才会胜利。

沿断墙找琥珀色接线台和浅蓝色检修台。前者接通地热电网，后者有从守军核心送往炮群的弹带。切电后，已经对准目标的蓝瑟还可能射出一轮。断带后，沿途的弹药和炮膛里的存弹都要打完。三座机场也从当地核心卸硅，前哨失守才会起飞。断电能立即停产，断硅则要等现有物资耗尽。

![北岸的检修道通向地热井，四座蓝瑟守着正面桥头](bridge.png)

![旧军械库的石墨从右侧核心出发，经南岸输送带桥和浅蓝色检修台送到三座齐射](arsenal.png)

<details>
<summary>据点坐标与攻略线索</summary>

| 据点 | 敌核 | 可观察的弱点 |
| --- | --- | --- |
| 北岸断桥 | 163,44 | 北岸的地热站向桥头四座蓝瑟供电。打通后可在东侧接入钛矿。 |
| 旧军械库 | 287,53 | 三座错位的齐射共用一条石墨线。南岸 (259,15) 断带后，护盾仍有电。 |
| 航站 | 414,41 | 北线同时供应机场与电炮。桥头的浪涌通过另一条带从核心取石墨。 |
| 双渠闸门 | 544,48 | 主桥分流，北线管蓝瑟和力墙，南岸 (514,15) 的钢化玻璃带供应两座气旋。 |
| 织造厅 | 677,51 | 织星同时消耗电力与相织布。南线电网还带着机场，北岸 (645,80) 是相织布线。 |
| 铸炮厂 | 813,45 | 南岸 (779,15) 的石墨线供应两座幽灵。后排厄兆单独卸巨浪合金，由北线供电。 |
| 双环终站 | 954,65 和 954,31 | 两座地热站分别供应各自桥头。南北环各从自己的核心卸相织布，织星从水道两侧交叉射击。 |

</details>

![铸炮厂的巨浪合金线从右侧核心跨过墙体直达厄兆，石墨线绕过南岸供给两座幽灵](foundry.png)

![双环终站的两条桥、两套电网与两座核心](finale.png)

## 配置炮位和供弹

[炮位表](../../tools/lost-ring-batteries.json)按核心和弹种分组。修改 `guns` 中的炮种或坐标后重建地图，生成器会重新选择卸载口、钛带走向和路由器位置。例如旧军械库使用以下配置。

```json
{
  "name": "旧军械库",
  "core": [287, 53],
  "via": [[282, 15], [259, 15]],
  "ammo": "graphite",
  "guns": [["salvo", 254, 48], ["salvo", 253, 53], ["salvo", 255, 58]]
}
```

- 坐标用游戏格，向右为东，向上为北。炮位使用游戏的建筑锚点。需要电力的炮组用 `power` 指定已布设的电力节点。
- `via` 可省略，按出货顺序指定主干必经格。例中第一格在输送带桥前，第二格是岸边检修台。所有分支均在最后一个途经点之后。地形保留三格深水缺口，桥带的落点和方向由寻路器决定。
- [通用脚本](../../tools/AmmoRouter.java)在制图时运行。向 `AmmoRouter.route(source, item, targets, outlet, checkpoints)` 传入已放置的己方核心或仓库、物品、同队炮台或已选择生产计划的工厂、可选卸载口和有序途经格。只传前三项即可自动选口、直接布线。返回本次放置的卸载器、钛带、分支和桥带两端位置。
- 每段用四向 A* 从目标边缘反向搜索，按到最近候选接点的曼哈顿距离估算剩余路程。先选最短路线，距离相同时先减少桥带，再减少转弯。先接远炮，再把其余炮接入已有线路。工具避开建筑、矿物、液面和相邻分流口。找不到线路时该组不会留下半截带，需调整炮位或途经格。各组按表中顺序布线，不保证全图总长度最短。
- 遇到连续一至三格障碍时，寻路器会比较绕行和搭普通输送带桥的路线。两端同轴，相距二至四格，直进直出，保留桥下的深水、墙或传送带。当前 8 组弹线和 3 条机场硅线共使用 11 个贴核卸载器、536 格钛带、5 个路由器和 7 对桥带。4 对桥跨过三格深水，另外 3 对跨过守军的墙。
- 守军各核心共用有限库存。关卡世处仅在开局给守军装货一次，读档、失核均不补满。新增弹种时同步核对[开局库存](../../scripts/lost-ring-wp.mlog)。同一核心的每种物品在本图只设一个卸载口，三座机场另走硅线。开局需要等待弹带装满。

## 制图与复验

使用 JDK 17、原版 v160.8 服务端与桌面客户端。在仓库根目录运行。以下 PowerShell 示例把重建的副本和检查结果留在 `dist/`。

```powershell
$server = 'D:\Mindustry\server-release.jar'
$client = 'D:\Mindustry\Mindustry.jar'
$map = 'dist/ruin/A-失环.msav'
New-Item -ItemType Directory -Path dist/ruin -Force | Out-Null
javac -encoding UTF-8 -cp $server -d dist/ruin tools/AmmoRouter.java tools/AmmoRouterCheck.java tools/RuinMap.java tools/RuinMapIO.java tools/RuinCheck.java tools/WpMapCheck.java
$layout = 'tools/lost-ring-batteries.json'
java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" AmmoRouterCheck
java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" RuinMapIO $map $layout
java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" RuinCheck $map $layout
foreach ($mode in '--miners','--entangle','--scathe','--mcv') {
    java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" WpMapCheck $map $mode
}
javac -encoding UTF-8 -cp $client -d dist/ruin tools/RuinPreview.java
java '-Dfile.encoding=UTF-8' '-Druin.ticks=2000' -cp "$client;dist/ruin" RuinPreview $map dist/ruin/view 'bridge,134,48,13' 'arsenal,270,36,18' 'foundry,781,33,18' 'finale,933,48,13'
```

- [地形与阵地](../../tools/RuinMap.java)根据固定种子生成岸线、断环和庭院，显式布置矿床、跨水桥、电网和机场。调整核心或机场坐标时同步修改[关卡世处](../../scripts/lost-ring-wp.mlog)和[测试](../../tools/RuinCheck.java)。
- [地图读写](../../tools/RuinMapIO.java)从 `assets/` 装入当前标准 DP，部署移动核心、巡弋反导、纠缠物流、算子、生态与采掘。移动核心保留末核。关卡世处在 (6,1)，免链接。原版进攻模式负责胜负。
- [客户端验证](../../tools/RuinPreview.java)用隔离的游戏数据目录导入、保存、重新打开并截图。编辑器的普通保存可能引用本机缓存，跨机器分发请使用「导出文件」。生成器直接写入完整资源。静态地形与守军使用原子物态地块及织星，仅读原版地块的第三方预览器可能无法显示。
- 本版在 v160.8 通过原图载入、七座世处检查和编辑器回读。无头检查在内存中放靶、拆节点，按基础射速模拟 2400 tick 同时耗弹，分批截断八组补给。另用临时存档验证摧毁北核后南环仍可补弹、读档不重置库存，再逐站检查建造许可与胜利事件。地面连通检查将可拆除的敌方建筑视作已清除，要求地形能通过 3×3 占地。此项无法衡量实战损耗。
- 尚待人工从零开局打通全线、多人同推与断线重连试验。重点观察远程炮台和空军越级收益、铸炮厂的压制范围、终站双桥的进攻成本。
