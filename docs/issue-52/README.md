# 浓缩钍与多诺晶

![v160.8 物品图标对照](crystal-items.png)

从左到右依次为原版钍、**浓缩钍**、銰、万象合金、**多诺晶**和原版巨浪合金。上排使用物品栏的 24 像素尺寸和客户端默认过滤，下排使用四倍最近邻放大。

两张图均为 32×32 透明 PNG，每张仅用三种实色。浓缩钍的三根燃料棒用暗槽分隔，端部保留粉色切面。多诺晶以直立的菱形晶尖和两枚错落的金色侧芽区分于合金锭。只替换物品图标，矿层、晶墙、活化晶体、物品定义和配方保持原样。

## 复测

在仓库根目录使用 JDK 17。令 `$client` 指向 v160.8 桌面 JAR，`$pack` 指向 PatchEditor 导出的 DP 资源 ZIP。

~~~powershell
$out = "dist/crystal-items"
New-Item -ItemType Directory -Path $out -Force | Out-Null
javac -encoding UTF-8 -cp $client -d $out tools/CrystalSprites.java tools/P1Gameplay.java tools/CrystalItemCheck.java
java -cp $out CrystalSprites "$out/sprites"
java -cp "$client;$out" CrystalItemCheck $pack "$out/client"
~~~

[绘图源码](../../tools/CrystalSprites.java)仅生成两张图。[客户端检查](../../tools/CrystalItemCheck.java)核对物品图集绑定和实际绘制结果，输出 `client/crystal-items.png`。

- 标准包通过 PatchEditor v1.19 导入、应用两件物品、导出和回导。554 个非缓存文件内容一致，回导 675 项，无缺失引用。
- 仓库 P 图及服务器 P、C、A 副本均通过 v160.8 加载。每张图仅两项物品 PNG 发生变化，保留其余资源、地图规则、地形和世处。仓库 P 图另通过 `WpMapCheck --quick scripts`。
- 桌面端使用禁音窗口，仍有旧包的 `dp-sonar` 提示。未做联机整局或所有界面缩放比例的检查。
