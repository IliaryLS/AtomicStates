# 地幔钻机重绘与验证

[任务 #50](https://github.com/IliaryLS/AtomicStates/issues/50) 把原版石油钻井的四向钻臂和粗轴心，与 [#17](https://github.com/IliaryLS/AtomicStates/pull/17) 淬相冶金炉的金属切面和橙色合金结合起来。钻机四角用分段护甲，冶金炉保留菱形液窗。四个热压头随钻臂绕固定轴套旋转，臂间露出矿渣。机座和轴套保留原来的震动效果。

![组合包客户端对照，左侧为地幔钻机，右侧为淬相冶金炉](mantle-drill-and-smelter.png)

上图在组合包中以相同比例渲染两台设备，钻机为 3×3，炉子为 4×4。下图单独展示本分支的地幔钻机。

![地幔钻机的图标、放置、冷态、半仓及旋转状态](mantle-drill.png)

上排从左到右是建造图标、放置预览、空机和半仓。下排是矿渣满仓时钻臂的四个角度。这组图来自 v160.8 桌面客户端，截图时指定液位与进度，按两倍最近邻采样。生产与停机另在游戏内运行检查。

## 范围与结果

- [方块定义](../../assets/content/blocks/mantle-drill.json)未改。沿用 `dp-mantle-drill`、七个文件名、原有耗电、耗汽、钻速、地热加成和造价。
- [分层像素源](../../tools/MantleDrillSprites.java)生成机座、矿渣遮罩、旋转钻臂、轴套、两张部件图标和一张完整图标。七张均为 96×96 的 32 位 RGBA PNG。生成器会拒绝偏离 45° 增量的切面边缘，重复生成的七张图与定稿逐字节相同。
- 分支以 `e4e907e` 为底，93 份 JSON 通过解析。PatchEditor v1.19 读入含 644 个文件的 ZIP，逐一应用地幔钻机和淬相冶金炉，导出后清空并回导 675 项，554 个非缓存文件字节一致，无缺失引用。
- 组合包以 #17 的 `e12beb0` 和 #53 的 `7ead489` 为基础，替换钻机七张源图并重新生成缓存图标。PatchEditor 回导 707 项，582 个非缓存文件一致。与上一版组合包相比，只有上述八项变动。分支包与组合包的地幔钻机客户端截图逐字节相同。
- [客户端检查](../../tools/MantleDrillCheck.java)在分支包和组合包中固定满供电，测 120 tick 的投入产出。下表记录 #50 重绘时的数值，[地热加成调整后的产量](../myriad-heat.md#地幔钻机选址)见选址说明。另测断汽 120 tick、满仓暂停和排空恢复，均通过。

| 地面 | 生产倍率 | 耗临界蒸汽 | 产矿渣 |
| --- | ---: | ---: | ---: |
| 石地 | 1 | 12 | 36 |
| 岩浆岩 | 1.75 | 12 | 63 |

## 地图

以本次重绘前的分支提交 `d7b78e5` 和三张服务器原图为基线，分别只替换钻机的七张贴图和一张缓存图标。其余 DP 资源与解压后 DP 区域外的字节均与各自原图一致。服务器三图保留原有热量系统、飞机、物品和万象合金更新。机械推进 A 图还保留原版扩展 CP，先在空目录运行专用准备工具，再对其输出执行 `--check`。四张地图均由 v160.8 加载，仓库图另通过 `WpMapCheck --quick scripts`。下表为 SHA-256 前 16 位。

| 地图 | 更新前 | 校验后 |
| --- | --- | --- |
| 仓库 P 图 | `9d34f61107862552` | `5593a7f4c3349bd1` |
| 服务器 P 图 | `cde40541b4f4a33e` | `f77ce32886324640` |
| 服务器 C 图 | `fc65a5fc77e6b7e7` | `83e4c9b7dd5c7c7f` |
| 服务器 A 图 | `916e7c4272db36aa` | `5594aba1f9314c44` |

仓库 P 图沿用主线已有的旧资源版本，和服务器上的 P 图不同。若与其他改动了同一份二进制地图的分支合并，应把钻机图层叠加到目标图，避免覆盖其他更新。服务器三图写回原文件名后，回读哈希与通过加载校验的副本一致。没有切换正在进行的对局。禁音客户端仍报告已有的 `dp-sonar` 提示，未验证声音和联机整局。

## 复跑

在仓库根目录执行，使用 JDK 17。将 `$desktop` 和 `$editor` 设为 v160.8 客户端与 PatchEditor v1.19 的 JAR 路径。

~~~powershell
$work = "dist/drill-review"
New-Item -ItemType Directory -Force -Path $work | Out-Null
javac -encoding UTF-8 -cp "$desktop" -d $work tools/MantleDrillSprites.java tools/MantleDrillCheck.java tools/P1EditorRoundTrip.java
java -cp $work MantleDrillSprites "$work/sprites"
git archive --format=zip --output="$work/input.zip" HEAD:assets
java "-Dfile.encoding=UTF-8" "-Dtest.output=$work/editor" -cp "$desktop;$work" P1EditorRoundTrip "$work/input.zip" $editor mantle-drill phase-quench-smelter
$pack = (Get-ChildItem "$work/editor" -Recurse -Filter roundtrip.zip | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
java "-Dfile.encoding=UTF-8" -cp "$desktop;$work" MantleDrillCheck $pack "$work/preview"
~~~
