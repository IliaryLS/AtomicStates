# 热量系统验收（#15）

[接管指南](../myriad-heat.md) · [热量、耗水和回路](flow.md) · [双生产线与三张地图](tech.md) · [旧铜管、交叉器与迁移](recovery.md)

## 资源与客户端

用 JDK 17、Mindustry v160.8 和 PatchEditor v1.19 验证。标准包从 `assets/` 导出，地图会分别嵌入所需资源。

| 检查 | 结果 |
| --- | --- |
| 静态 | 93 份内容 JSON 和 2 份原版补丁通过解析。27 张相关贴图为 32 位 RGBA，按占地每格 32 像素。冶金炉 JSON 的变化仅限绘制器 |
| PatchEditor | 使用 [P1EditorRoundTrip](../../tools/P1EditorRoundTrip.java) 触发实际界面按钮。导入 ZIP，逐一导入下方七个方块，导出、清空、[回导](reimport.png)。573 个非缓存文件全部逐字节相同，导出含 124 个生成资源，两次加载均无缺失引用 |
| 桌面客户端 | 使用最终回导包，以中文、英文分别读取名称和说明。渲染四向预览、落地贴图、工作状态和建造图标。图中暖机、热量及库存由测试指定，实际供热另做独立测试 |
| 无头服务端 | 三张服务器地图及仓库 P 图均通过 `Preflight` 和 `HeatTechCheck`。仓库 P 图通过 `WpMapCheck --quick scripts`，包含事件、物流、存读档、淘汰及世处链接检查 |

[工作状态对照图](workshop.png)取自 [HeatVisualCheck](../../tools/HeatVisualCheck.java) 的第 7 帧。传输机用双箭头指示出口，分流器用三支白箭头标出三个出口。高热遮罩避开箭头。两种设备单独指定 `iconOverride`，避免编辑器只把相同的固定底座画入建造图标。无穷换热器的白色、蓝色液位窗和四面热条均为独立图层。

淬相冶金炉的静态盖板、底座、矿渣、液态多诺莉安、活塞、炉心光和图标沿用原有文件名。四组活塞向中央炉膛推进，绿色小窗显示多诺莉安。程序只调整气泡、火星和发光强度，未改生产参数。像素源见 [HeatSprites](../../tools/HeatSprites.java)，输出位于 [assets/sprites](../../assets/sprites)。构图参考由内置 ImageGen 生成，最终各层通过 Java 按目标画布逐像素绘制。

<details>
<summary>冶金炉构图参考提示词</summary>

Original top-down pixel art concept for a phase-quench alloy smelter for a factory-building game. One full square machine centered in a square frame, orthographic directly overhead. Four powerful steel forging pistons pointing inward from the cardinal directions, octagonal blazing orange molten slag crucible with a small white-hot diamond crystal in its center, paired gold coolant channels around the crucible, wide beveled graphite armor plates with short intake slots on the diagonal corners. Silhouette square with chamfered corners. Restrained 128×128 pixel art resolution, chunky continuous pixel clusters, all edges at 45 or 90 degrees, strong directional top-right lighting with 3 shades of cool industrial steel and crisp deep purple-gray outline. Understated orange and gold functional accents on a dark neutral factory. No text, no letters, no terrain, no cast shadow, no perspective, no gradients or blur, no texture noise. Entire building visible, fills image, transparent background.

</details>

## 地图核对

标准 ZIP 的 SHA-256 为 `e5bfaab1181fc7edb4200dd0daf06fd816e4884610e509633324c4df52dfdc8a`。2026-12-19 的三张服务器图分别从原文件副本生成，保留原文件名和各自的非 DP 区域。下表为写回后读出的 SHA-256 前 16 位。仓库 P 图从仓库自己的旧版更新，单独核对。

| 地图 | 资源数 | 原图 | 更新后 |
| --- | ---: | --- | --- |
| P 辐射病 | 697 | `4ab1c403208dd225` | `d7ac251adcc9014a` |
| C 蓝图实验室 | 697 | `3ce905704ca1e3dd` | `0b4d71bd95960dcf` |
| A 机械推进 | 696 | `b4b3e269e05dd6ed` | `f3d60334497bccc5` |
| 仓库 P 图 | 697 | `46ede79fdbd8f4dd` | `29ab07998d95d524` |

- 仓库 P 图原来仍含两种旧铜管，旧图未放置 DP 建筑。只换成标准资源区，保留内容名对照、世处、规则、事件和地形。服务器 P 图有独立的历史更新，两图校验值不同。
- A 图保留原版扩展 CP 的路径与内容、机械推进专用说明和原有处理器。传输机仅编辑器可见。已从空暂存目录运行 `prepare_mechanical_map.py` 并对其输出执行 `--check`，通过游戏加载后同步。没有加入瞬拆 E 电力节点的补丁。

## 复跑图形检查

在仓库根目录执行。将 `$desktop` 和 `$editor` 分别设为客户端 JAR 和编辑器模组 JAR 的完整路径。使用已提交的资源，每次使用独立游戏目录。

~~~powershell
$work = "dist/heat-visual"
New-Item -ItemType Directory -Force -Path $work | Out-Null
git archive --format=zip --output="$work/assets.zip" HEAD:assets
javac -encoding UTF-8 -cp $desktop -d $work tools/P1Gameplay.java tools/P1EditorRoundTrip.java tools/HeatVisualCheck.java tools/HeatSprites.java
java -cp $work HeatSprites "$work/sprites"
java "-Dfile.encoding=UTF-8" "-Dtest.output=$work/editor" -cp "$desktop;$work" P1EditorRoundTrip "$work/assets.zip" $editor infinite-heat-exchanger phonon-transmitter phonon-router phase-quench-smelter phonon-waveguide steam-router copper-junction
$pack = (Get-ChildItem "$work/editor" -Recurse -Filter roundtrip.zip | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
java "-Duser.language=zh" "-Duser.country=CN" -cp "$desktop;$work" HeatVisualCheck $pack "$work/zh"
java "-Duser.language=en" "-Duser.country=US" -cp "$desktop;$work" HeatVisualCheck $pack "$work/en"
~~~

桌面端使用禁音隐藏窗口，主线对照及新包均报告 `dp-sonar`，更早的铜管对照包还会报旧音效名。未验证声音、公开服务器联机整局和任意玩家旧档。背压水损和人为交替步长下的超额产汽仍可复现，数值见[热量实测](flow.md)。
