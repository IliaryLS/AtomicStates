# 热量系统验收（#15）

[接管指南](../myriad-heat.md) · [热量、耗水和回路](flow.md) · [赛普罗产线与三张地图](tech.md) · [旧铜管、交叉器与迁移](recovery.md)

## 资源与客户端

用 JDK 17、Mindustry v160.8 和 PatchEditor v1.19 验证。标准包从 `assets/` 导出，地图会分别嵌入所需资源。

| 检查 | 结果 |
| --- | --- |
| 静态 | 94 份内容 JSON 和 2 份原版补丁通过解析。35 张相关贴图为 32 位 RGBA，按占地每格 32 像素。冶金炉 JSON 的变化仅限绘制器 |
| PatchEditor | 使用 [P1EditorRoundTrip](../../tools/P1EditorRoundTrip.java) 触发实际界面按钮。导入 ZIP，逐一导入下方八个方块，导出、清空、[回导](reimport.png)。582 个非缓存文件全部逐字节相同，导出含 125 个生成资源，两次加载均无缺失引用 |
| 桌面客户端 | 使用最终回导包，以中文、英文分别读取名称和说明。渲染四向预览、落地贴图、工作状态和建造图标。图中暖机、热量及库存由测试指定，实际供热另做独立测试 |
| 无头服务端 | 三张服务器地图及仓库 P 图均通过 `Preflight` 和 `HeatTechCheck`。仓库 P 图通过 `WpMapCheck --quick scripts`，包含事件、物流、存读档、淘汰及世处链接检查 |

## 贴图和旋转

![淬相冶金炉、无穷换热器和热路的冷热状态与放置方向](workshop.png)

[HeatVisualCheck](../../tools/HeatVisualCheck.java) 使用桌面客户端实际绘制。上排左侧依次为淬相冶金炉待机、工作，右侧是无穷换热器从四个方向受热的状态，下方为冷态、图标和放置预览。下三排依次为声子传输机、声子分流器和分路交叉器，从左到右展示建造图标、四向预览、四向空载和四向带载。截图取第 7 帧，以两倍最近邻采样显示像素边缘。

对照 v160.8 的碳化坩埚、分离机、小型热量传输机和热量路由器，在 [HeatSprites](../../tools/HeatSprites.java) 中用三档金属灰、45° 斜面及局部功能色重新绘制。35 张 PNG 均可从源代码生成，输出至 [assets/sprites](../../assets/sprites)。

- 淬相冶金炉的四组压头对准中央炉膛。橙色标记合金部件，斜向液窗显示多诺莉安，炉膛内可见矿渣和气泡。保留原文件名、占地、配方和产物权重。
- [无穷释热器](releaser.png)缩为 1×1。重绘 8 张 32×32 的贴图，供热集中在箭头正前方一格。上、中、下三排分别是建造预览、冷态和满热，按四倍显示。四向预览与冷态逐像素一致，旋转时两扇液窗保持原位。
- 无穷换热器的蓝色进水窗和白色蒸汽窗分列叶轮两侧，受热面单独发光。
- 传输机用双箭头指示出口，分流器用三支白箭头标出三个出口。热光遮罩避开白色箭头。两种设备单独指定 `iconOverride`，旋转层完全盖住底图的默认方向标记。测试逐像素比较 0、7、21 帧的四向放置预览和冷态实物。

## 旧版释热器迁移

用 v160.8 将旧的 2×2 释热器按四个朝向放置，正前两格各接一台传输机，再分别保存为地图和蓝图。原存档自带旧补丁，重新加载仍为 2×2。在副本替换内嵌补丁后，设备保留左下格、方向、汽水库存和热量。旧蓝图在全科技图正常放置后，周围设备的位置也没有自动调整。

| 原出口 | 换包后接通的旧传输机 | 处理 |
| --- | --- | --- |
| 右、上 | 两路均断开 | 在新出口前补一格传输机，实测恢复 400 热 |
| 左 | 下路取得 400 热 | 重新安排上路及液体管线 |
| 下 | 左路取得 400 热 | 重新安排右路及液体管线 |

[接管指南](../myriad-heat.md)列出了满水溢流与供汽控制规则。原有设备 ID 保持不变，旧布局没有自动迁移程序。

## 地图核对

标准 ZIP 的 SHA-256 为 `8f8975ade462e9e37aef070b2ee3897ba9155128d7d8313046f621f4fa640b99`。本次先将无穷释热器缩为一格，再更新溢流行为与声子传输机造价。服务器在两次同步之间有独立的飞机更新。最终同步从含该更新的各图备份制作副本，逐项核对两台设备以外的 DP 资源及中英文条目，并比较解压后 DP 区域外的所有字节。下表为服务器最后一次同步前后及仓库本次提交前后的 SHA-256 前 16 位。

| 地图 | 资源数 | 更新前 | 更新后 |
| --- | ---: | --- | --- |
| P 辐射病 | 720 | `4647cbf466d483b9` | `7fe13ca14a2928a7` |
| C 蓝图实验室 | 720 | `ce56a7e45deb4426` | `b1ee0ce1c152372d` |
| A 机械推进 | 719 | `11290fc34d0cc015` | `810aefba12375bfc` |
| 仓库 P 图 | 707 | `d8e0a2e075a11a26` | `102edf91c460df86` |

- 仓库 P 图内嵌内容与本分支标准包一致。服务器三图保留 #42 的飞机更新和 #50 的地幔钻机贴图。仓库图和服务器图各自保留内容名对照、世处、规则、事件及地形。
- A 图沿用原版扩展 CP、机械推进专用说明和原有处理器。传输机现使用标准赛普罗定义。已从空暂存目录运行 `prepare_mechanical_map.py` 并对其输出执行 `--check`，通过游戏加载后同步。没有加入瞬拆 E 电力节点的补丁。

## 复跑图形检查

在仓库根目录执行。将 `$desktop` 和 `$editor` 分别设为客户端 JAR 和编辑器模组 JAR 的完整路径。使用已提交的资源，每次使用独立游戏目录。

~~~powershell
$work = "dist/heat-visual"
New-Item -ItemType Directory -Force -Path $work | Out-Null
git archive --format=zip --output="$work/assets.zip" HEAD:assets
javac -encoding UTF-8 -cp $desktop -d $work tools/P1Gameplay.java tools/P1EditorRoundTrip.java tools/HeatVisualCheck.java tools/HeatSprites.java
java -cp $work HeatSprites "$work/sprites"
java "-Dfile.encoding=UTF-8" "-Dtest.output=$work/editor" -cp "$desktop;$work" P1EditorRoundTrip "$work/assets.zip" $editor infinite-heat-exchanger infinite-heat-releaser phonon-transmitter phonon-router phase-quench-smelter phonon-waveguide steam-router copper-junction
$pack = (Get-ChildItem "$work/editor" -Recurse -Filter roundtrip.zip | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
java "-Duser.language=zh" "-Duser.country=CN" -cp "$desktop;$work" HeatVisualCheck $pack "$work/zh"
java "-Duser.language=en" "-Duser.country=US" -cp "$desktop;$work" HeatVisualCheck $pack "$work/en"
~~~

桌面端使用禁音隐藏窗口，主线对照及新包均报告 `dp-sonar`，更早的铜管对照包还会报旧音效名。部分运行中社区服务器列表请求超时，本地导入、导出和回导完成。未验证声音、公开服务器联机整局和任意玩家旧档。无穷换热器因汽仓接近满载而损失进水，以及人为交替步长下的超额产汽仍可复现，数值见[热量实测](flow.md)。
