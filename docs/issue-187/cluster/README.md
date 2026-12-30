# 失环 · 前线贴炮与后方冶炼试排

[试排地图](A-失环-集群试排.msav) · [原图](../../../maps/A-失环.msav) · [关卡说明](../README.md) · [落块与供电坐标](install.json)

在 v160.8 地图编辑器中导入试排地图，新开进攻局。地图名末尾有「试排」。原图仍可单独游玩。试验只替换航站浪涌与铸炮厂厄兆两条独立的成品弹路。两座炮保留原位，旧军械库、双渠、织造厅、幽灵与终站的检修线路、三条机场硅线均保留。

## 看哪两处

**航站桥头**　浪涌在 (379,37)。顺着炮身向北看，多重压缩机在 (379,40)，地下抽水机在 (378,42)。三座建筑排进 3×8 格。航站核心卸煤，皮带从东方跨过钛墙。压缩机直接把石墨送进炮膛，不用成品带。可以切断 (381,40) 的煤带，也可以沿北岸切电。

![航站核心向西卸煤，石墨在盾内加工，北侧的抽水机紧贴多重压缩机](hangar.png)

**铸炮厂后排**　厄兆在 (799,45)。西炉 (803,45) 贴炮直供，东炉 (817,41) 靠近核心，合金从南侧绕回炮位。两炉独立从当地核心卸铜、铅、钛、硅。只打掉下面的合金带，西炉仍能补弹。要让两炉同时停产，可拆 (805,46) 的铅桥端和 (816,43) 的铅卸载器。北岸电网也能切断两炉与厄兆的电力。

![厄兆东边第一座合金炉直接送弹，第二座炉位于核心右下角，成品线从下方绕回炮位](foundry.png)

试排沿用开局只发一次的守军共享库存。取消 300 份巨浪合金，换成铜 960、铅 1280、钛 640，硅从 1800 增至 2760。另加煤 660。其他炮组仍需原有成品库存。没有补给循环、外接电源或地形填平。

## 如何选址

使用 MBO 本地版本 `2a76dfd`。在原图副本中从两个卸载器沿实际方向和桥链追到对应炮台，再移除这两条线路。导出原有障碍、液面、矿格和保留的运输块。按两个窗口分别规划，前线左下角为 (370,28)，后方为 (792,36)。两区均优先核心卸料，保留既有电网断点。MBO 计算工厂和运输位置，地图适配脚本负责挂接附近已有电网。每种策略最多试排 64 次。

| 位置和策略 | 厂区外框 | 物品线长 | 桥对数 | 交付方式 |
|---|---:|---:|---:|---|
| 航站紧凑，入图 | 3×8 | 32 | 1 | 石墨贴炮 |
| 航站短线，对照 | 4×8 | 31 | 1 | 石墨贴炮 |
| 铸炮厂短线，入图 | 21×8 | 76 | 7 | 一炉贴炮，一炉带送 |
| 铸炮厂紧凑，对照 | 7×7 | 123 | 8 | 两炉贴炮 |

厂区外框包含炮、生产设备与地下抽水机。线长按卸载器、物流块及桥跨过的格子合计。航站紧凑模式尝试 40 次，得到 20 种可行布局。铸炮厂短线模式尝试 64 次，得到 58 种可行布局。该方案用 54 格原料线和 22 格成品线，比同样需要冶炼的紧凑方案短 47 格。原图直接从核心卸成品，两处线路分别只有 34 格与 9 格。表中的两种对照方案只做过规划计算。

## 实测

原版 v160.8 服务端分别载入试排地图和客户端编辑器导出副本。原生生产、运输和供电运行，记录接收端 `handleItem`。预热后用 `useAmmo()` 持续腾空弹仓，舍弃首 600 tick，统计随后 1800 tick 的交付能力。以下均为压力测试值，正常战斗消耗受射速、目标和库存影响。

| 炮台 | 首次具备弹药 | 30 秒收到的物品 | 压测件/秒 | 基础射速需求件/秒 |
|---|---:|---|---:|---:|
| 浪涌 | 451 tick | 120 石墨，全部直送 | 4.00 | 0.50 |
| 厄兆 | 555 tick | 24 合金直送、24 合金带送 | 1.60 | 1.50 |

断煤和断两路铅后，核心仍有煤 248、铅 783。浪涌余弹为 0，厄兆剩 1 弹值，均无法再开火。原有通路、电网隔断、机场启停、核心重建和八核胜利检查通过。已验证编辑器导入、保存、回读和导出。未做人工全程推进、多人对局或重连验证。本副本为独立试验，未发布。

## 复验与重建

在仓库根目录使用 JDK 17 和 v160.8 服务端。可以直接测试现成副本，也可从原图和落块表重建，无需安装 MBO。重新选址才需要带有 `mbo.cluster` 的 MBO 工作区。

```powershell
$server = 'D:\Mindustry\server-release.jar'
$run = Join-Path $env:TEMP ("lost-ring-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $run | Out-Null
$cp = "$server;$run"
javac -encoding UTF-8 -cp $server -d $run tools/RuinClusters.java tools/RuinCheck.java tools/RuinClusterCheck.java
if ($LASTEXITCODE -ne 0) { throw 'compile' }
$base = 'maps/A-失环.msav'
$trial = 'A-失环-集群试排.msav'
java '-Dfile.encoding=UTF-8' -cp $cp RuinClusterCheck "docs/issue-187/cluster/$trial"
if ($LASTEXITCODE -ne 0) { throw 'trial' }
java '-Dfile.encoding=UTF-8' -cp $cp RuinClusters $base $run
if ($LASTEXITCODE -ne 0) { throw 'terrain' }
Copy-Item -LiteralPath docs/issue-187/cluster/install.json -Destination $run
# 如需重新选址，用下一行替换上一行。按需修改 MBO 路径。
# python -B -X utf8 tools/lost_ring_clusters.py $run D:\Develop\MBO --compare
java '-Dfile.encoding=UTF-8' -cp $cp RuinClusters $base $run --apply
if ($LASTEXITCODE -ne 0) { throw 'apply' }
java '-Dfile.encoding=UTF-8' -cp $cp RuinClusterCheck "$run/$trial"
```

`--compare` 会额外输出交换两种策略后的报告。请求和评分报告采用窗口相对坐标，`install.json`、供电链接和模拟日志均为全图坐标。

两张截图均来自 v160.8 桌面客户端第 2000 tick。使用 [RuinPreview](../../../tools/RuinPreview.java) 复拍时，传入 `-Druin.ticks=2000`，机位参数为 `hangar,396,40,36` 和 `foundry,803,45,48`。工具同时固定模拟步长和 SDL 帧长，截图前检查关卡时钟。
