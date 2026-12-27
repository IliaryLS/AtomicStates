# 失环 · Lost Ring

[下载进攻地图](../../maps/A-失环.msav) · [全景原图](overview.png) · [设计与验收 #187](https://github.com/IliaryLS/AtomicStates/issues/187)

水淹没了城，环线却还在送电。

在 Mindustry v160.8 的地图编辑器中导入，选择进攻模式新开一局。标准单位建造速度，单队对守军，无定时波次。地图沿东西方向展开，长 1008 格，宽 96 格。西端车场有铜、铅、煤、沙和水。起步物资为铜 850、铅 650、石墨 120、硅 160、钢化玻璃 60。

![失环全线，西起车场，东至双环](overview.png)

## 怎么推进

前六站打掉敌核后，在原址的核心区建起己方核心，再出发。领地按最近的核心划分，跳过建核可能让下一片矿区仍在敌方控制下。终点的两座核心可以任选先后。允许侦察和远程越级拆点，八座敌核全部摧毁才会胜利。

沿断墙走到琥珀色接线台或浅蓝色卸货口，可以看出哪条线通往炮位。切电后，已装填并对准目标的蓝瑟还可能射出一轮。断带后，沿途的弹药和炮膛里的存弹都要打完。三座机场使用仓储硅生产星辉，前哨失守才会起飞。切断当地电网或拆掉工厂可以提前阻止出击。

![北岸的检修道通向地热井，四座蓝瑟守着正面桥头](bridge.png)

<details>
<summary>据点坐标与攻略线索</summary>

| 据点 | 敌核 | 可观察的弱点 |
| --- | --- | --- |
| 北岸断桥 | 163,44 | 北岸的地热站向桥头四座蓝瑟供电。打通后可在东侧接入钛矿。 |
| 旧军械库 | 287,53 | 南岸弹库用石墨供应两座齐射。护盾独立供电。 |
| 航站 | 414,41 | 北线同时供应机场与电炮。桥头的浪涌炮仍有单独的石墨储备。 |
| 双渠闸门 | 544,48 | 主桥分流，北线管蓝瑟和力墙，南线用钢化玻璃向气旋供弹。 |
| 织造厅 | 677,51 | 织星同时消耗电力与相织布。南线电网还带着机场。 |
| 铸炮厂 | 813,45 | 北线给后排厄兆供电，南岸弹库向两座幽灵供钍。 |
| 双环终站 | 954,65 和 954,31 | 两座地热站分别供应各自桥头。织星从中央水道两侧交叉射击。 |

</details>

![双环终站的两条桥、两套电网与两座核心](finale.png)

## 制图与复验

使用 JDK 17、原版 v160.8 服务端与桌面客户端。在仓库根目录运行。以下 PowerShell 示例把重建的副本和检查结果留在 `dist/`。

```powershell
$server = 'D:\Mindustry\server-release.jar'
$client = 'D:\Mindustry\Mindustry.jar'
$map = 'dist/ruin/A-失环.msav'
New-Item -ItemType Directory -Path dist/ruin -Force | Out-Null
javac -encoding UTF-8 -cp $server -d dist/ruin tools/RuinMap.java tools/RuinMapIO.java tools/RuinCheck.java tools/WpMapCheck.java
java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" RuinMapIO $map
java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" RuinCheck $map
foreach ($mode in '--miners','--entangle','--scathe','--mcv') {
    java '-Dfile.encoding=UTF-8' -cp "$server;dist/ruin" WpMapCheck $map $mode
}
javac -encoding UTF-8 -cp $client -d dist/ruin tools/RuinPreview.java
java '-Dfile.encoding=UTF-8' -cp "$client;dist/ruin" RuinPreview $map dist/ruin/view 'bridge,134,48,13' 'finale,933,48,13'
```

- [地形与阵地](../../tools/RuinMap.java)根据固定种子生成岸线、断环和庭院，显式布置矿床、仓储、电网和机场。调整核心或机场坐标时同步修改[关卡世处](../../scripts/lost-ring-wp.mlog)和[测试](../../tools/RuinCheck.java)。
- [地图读写](../../tools/RuinMapIO.java)从 `assets/` 装入当前标准 DP，部署移动核心、巡弋反导、纠缠物流、算子、生态与采掘。移动核心保留末核。关卡世处在 (6,1)，免链接。原版进攻模式负责胜负。
- [客户端验证](../../tools/RuinPreview.java)用隔离的游戏数据目录导入、保存、重新打开并截图。编辑器的普通保存可能引用本机缓存，跨机器分发请使用「导出文件」。生成器直接写入完整资源。静态地形与守军使用原子物态地块及织星，仅读原版地块的第三方预览器可能无法显示。
- 本版在 v160.8 通过原图载入、七座世处检查和编辑器回读。无头检查在内存中放靶、拆节点、用掉存弹、移除核心并逐站检查实际建造许可和胜利事件。地面连通检查将可拆除的敌方建筑视作已清除，要求地形能通过 3×3 占地。此项无法衡量实战损耗。
- 尚待人工从零开局打通全线、多人同推与断线重连试验。重点观察远程炮台和空军越级收益、铸炮厂的压制范围、终站双桥的进攻成本。
