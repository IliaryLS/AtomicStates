# #14 P1 最终验收

对照包取自 fa12150。最终内容来自 PR #16 的 assets/，沿用旧 ID。声子分流器按 #14 的更正保留主线定义，转 #15 跟踪。前两轮的菜单、蓝图、队色、墙体变体、产量、伤害、状态和 EMP 对照见[分项报告](README.md)。

## 完整生存对局

[P1Match.java](../../tools/P1Match.java) 使用 Mindustry v160.8 桌面客户端，保留游戏主循环、渲染器、HUD、波次、AI、建筑和弹丸更新。基线和候选各启动独立进程，固定 256×256 测试地图、随机种子 140016、1280×720 窗口和 1280 世界单位视野宽度。启用特效，关闭音频、垂直同步、帧率上限和泛光。测试机为 RTX 4060 Laptop、驱动 596.21、OpenGL 4.6、JDK 17。

两组 10×10 阵列分别运行嬗变室和热交换器。测试程序自动供料、收走产物并给五座 Scatter补铅。第 360 帧引爆第一座反应堆，第 365 帧断言四座全部被摧毁。第 380 帧创建四枚寂灭主弹，每隔 12 世界单位一枚。敌方每波派出 10 架 Flare，首次在 600 tick，之后每 1,800 tick 一波，持续至游戏发出胜负事件。

| 版本 | 整局秒数 | 整局 FPS | 窗口平均 ms | 窗口 P95 ms | 窗口 FPS | 结果 |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 基线 | 79.856 | 144.7 | 6.7685 | 11.4893 | 147.7 | 第 8 波胜利 |
| 最终包 | 75.753 | 152.7 | 6.5514 | 10.0208 | 152.6 | 第 8 波胜利 |

[10,800 对逐帧数据](match-frames.csv) · [基线第 550 帧](locked-base-match.png) · [最终包第 550 帧](candidate-match.png) · [最终包第 8 波](match-win.png)

每帧推进 1 tick。整局 FPS 按开局到胜负事件的实际时间计算，排除启动和载入。采样窗从第 360 帧开始，连续 10,800 帧，等于 180 秒游戏时间。按相邻客户端帧起点的时间差统计，涵盖脚本供料、游戏逻辑、渲染、交换缓冲及少量截图开销。P95 取排好序的第 10,260 个值。跑测中曾观察到后台暂停和缩放漂移，这些试跑均排除，最终用例禁用失焦暂停并逐帧检查播放状态和视野。结果只代表该测试机的一组自动对局，不外推到其他地图、联机负载或显示器刷新率。

## PatchEditor v1.19 界面往返

[P1EditorRoundTrip.java](../../tools/P1EditorRoundTrip.java) 在独立的客户端数据目录中载入真实模组。测试通过 Arc 的按钮事件操作原版资源对话框和 PatchEditor 内容编辑器。程序向系统文件选择器回调提供实际文件路径，没有模拟 Windows 鼠标和键盘操作。

1. 导入完整 ZIP，打开内容页并检查编辑按钮覆盖所有 92 个定义。
2. 依次打开蓝藻、黑藻、两种密晶体墙、微型电热器、多诺莉安熔炉、寂灭、超临界钍反应堆和热交换器。分别通过「导入文件」应用源 JSON。
3. 导出 ZIP，执行「清空全部」并确认资源数量为零，再导入导出包。
4. 导入和重新导入后均有 92 个定义，9 个 P1 定义无错误或警告，缺失资源数为 0。复核两艇的独立染色区域、队色、部件描边、完整图标及四种建筑的场内与 UI 区域。

| ZIP | 非生成文件 | sprites/generated/ | 合计 |
| --- | ---: | ---: | ---: |
| 交付包 | 552 | 92 | 644 |
| 编辑器导出包 | 552 | 122 | 674 |

两包的 552 个非生成文件路径集合相同且逐字节一致。导入时编辑器重建图标，新增的生成文件只用于验证，不回写到源目录。基线的矿石图标越界未再出现。既有 canticle 字段及音效、wake 音效和 #15 声子分流器图标警告不在本轮修改范围。客户端尝试获取社区服务器列表时出现网络超时，离线测试不依赖该列表。

[首次导入](ui-import.png) · [蓝藻编辑页](ui-editor.png) · [重新导入](ui-reimport.png)

## 强制放置微型电热器的旧图

[P1OldMap.java](../../tools/P1OldMap.java) 先加载基线包，在 48×32 地图的 (24,16) 强制放置一个 dp-micro-electricity-heater，嵌入资源保存为旧档。原有图标覆盖只能修复 UI，Block.drawBase 仍会读取缺失的场内主图。

最终包移除图标覆盖，新增 assets/sprites/micro-electricity-heater.png，逐字节复用包内 phonon-waveguide.png 的 32×32 冷态外壳。预留建筑无独立美术设计，未开放建造、未添加产热功能，也未改变声子波导。

| 基线 | 第二轮 | 最终包 |
| --- | --- | --- |
| ![基线两处错误](heater-legacy.png) | ![只有图标正常](heater-r2.png) | ![场内和图标均正常](heater-final.png) |

每张左侧为场内绘制，右侧为 UI 图标。更新资源注册表后，已放置地块仍指向旧对象。**迁移时应保存副本再重新载入。** 两次保存重载后都只有原坐标的一格，测试中的数值 ID 保持 475，仍不出现在可建列表。两个区域均能命中，缺失资源数为 0。数值 ID 仅用于此次对照，跨包识别以内容名为准。

另将仓库 360×360 地图「辐射病-原子物态4队PvP」读入，换包后在测试目录另存并重载。尺寸不变，缺失资源为 0，蓝藻和黑藻分别读取 4 和 3 个部件。原地图文件哈希保持不变。

## 复跑

在仓库根目录运行，使用 JDK 17 和可用的桌面 OpenGL 环境。把第一行换成本机 v160.8 客户端路径。所有写入均在 dist 下。完整对局应串行执行，避免多个图形测试相互争用 GPU。

~~~powershell
$jar = "D:\Mindustry\Mindustry-v160.8.jar"
New-Item -ItemType Directory -Force dist/p1 | Out-Null
git archive --format=zip --output=dist/p1/base.zip fa12150:assets
git archive --format=zip --output=dist/p1/head.zip HEAD:assets
javac -encoding UTF-8 -cp $jar -d dist/p1 tools/P1Gameplay.java tools/P1Match.java tools/P1OldMap.java tools/P1EditorRoundTrip.java
$cp = "$jar;dist/p1"
java -cp $cp P1Match dist/p1/head.zip dist/p1-match/candidate
java -cp $cp P1Match dist/p1/base.zip dist/p1-match/baseline
java -cp $cp P1OldMap dist/p1/base.zip dist/p1/head.zip "maps/辐射病-原子物态4队PvP.msav"
java -cp $cp P1EditorRoundTrip dist/p1/head.zip PatchEditor-v1.19.jar
java -cp $cp P1Gameplay dist/p1/base.zip dist/p1/head.zip
~~~
