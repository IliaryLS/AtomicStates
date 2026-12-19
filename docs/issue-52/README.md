# 浓缩钍与多诺晶

![v160.8 物品图标对照](crystal-items.png)

从左到右依次为原版钍、**浓缩钍**、銰、万象合金、**多诺晶**和原版巨浪合金。上排使用物品栏的 24 像素尺寸和客户端默认过滤，下排使用四倍最近邻放大。

浓缩钍由三块规格相同的六边形粉色晶体压合而成，上排两块、下排一块，保留原版钍的三角布局。多诺晶以泰伯利亚晶簇的生长形态为参考，五根长短不一的金色晶柱共用根部，向上及两侧伸展。两张图均为 32×32 透明 PNG，每张使用三种实色。矿层、墙体、活化多诺晶、物品定义和配方保持原样。

## 万象合金形变

![多诺晶、变形中的万象合金与浓缩钍](alloy-phases.gif)

左侧为多诺晶，右侧为浓缩钍。中间按原速度播放第 60～120 帧，略过开头的长时间静止。游戏内仍为完整的 120 帧，每帧 8 tick，60 tick/s 下一个循环为 16 秒。

旧序列没有标注各形态的名称。根据原本的双斜晶条和三粒晶块，本次将两段定为下表所示。物品和对应的合金形态使用同一份绘图坐标，合金保留原有的深红、橙色和亮橙色。

| 物品 | 更新的过渡和停留帧 | 与物品轮廓一致的帧 |
| --- | --- | --- |
| 多诺晶 | 61～82 | 71～73 |
| 浓缩钍 | 98～120 | 107～109 |

![上排为多诺晶，下排为浓缩钍。各排最后一格为物品原色。](myriad-transitions.png)

图中为 v160.8 客户端渲染结果。合金基态、1～60 和 83～97 帧保持原样。过渡按外轮廓、中间色和高光三层分别计算到边缘的距离，随时间插值，避免在晶体之间出现半透明重影。

## 复测

在仓库根目录使用 JDK 17。令 `$client` 指向 v160.8 桌面 JAR，`$pack` 指向 PatchEditor 导出的 DP 资源 ZIP。

~~~powershell
$out = "dist/crystal-items"
New-Item -ItemType Directory -Path $out -Force | Out-Null
javac -encoding UTF-8 -cp $client -d $out tools/CrystalSprites.java tools/P1Gameplay.java tools/CrystalItemCheck.java
java -cp $out CrystalSprites "$out/sprites"
java -cp "$client;$out" CrystalItemCheck $pack "$out/client"
~~~

[绘图源码](../../tools/CrystalSprites.java)读取原有的第 60、83、97 和 1 帧，输出两张物品图及 45 张合金帧。[客户端检查](../../tools/CrystalItemCheck.java)核对物品图集绑定、120 帧的实际切换、末帧回到首帧、各帧非空、三色调色板以及六张停留帧与物品的轮廓。输出 `crystal-items.png`、`myriad-transitions.png` 和 `myriad-frames.png`。

- 标准包通过 PatchEditor v1.19 导入、逐项应用三件物品、导出和回导。554 个非缓存文件内容一致，回导 675 项，无缺失引用。
- 仓库 P 图及服务器 P、C、A 副本均通过 v160.8 加载。每张图仅两张物品图和 45 张关联形变帧发生变化，保留其余资源、地图规则、地形和世处。仓库 P 图另通过 `WpMapCheck --quick scripts`。
- 桌面端使用禁音窗口，仍有旧包的 `dp-sonar` 提示。未做联机整局或所有界面缩放比例的检查。
