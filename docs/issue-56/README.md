# 教程关徽标

在地图编辑器中选「原子物态 AS」放在空出的 2×2 区域。普通对局的建造菜单中不显示该装饰。下图是 Mindustry v160.8 读档后的画面，左侧为金属地板，右侧为沙地。

![同一徽标在两种地面上的效果](logos.png)

下图为《退潮以后》长桥片头的实机效果。测试使用 [#65 的地图副本](https://github.com/IliaryLS/AtomicStates/commit/fd0e91b6d8a83ed5dfcda4b57d3c969d74297d73)，仅替换了副本内嵌的两张徽标贴图。标题世处取用地面徽标的图标。

![B1 在长桥标题中的效果](title-card.png)

## 资源与兼容性

- 保留 `dp-AtomicStates`、中英文名称、`StaticProp` 和原贴图路径。[#67 的 B1 定稿](https://github.com/IliaryLS/AtomicStates/issues/67) 为 64×64 透明 PNG，三条椭圆轨道围绕粉色裂核，省去轨道上的电子，蓝色碎片从外环断口向外飞散。
- 在 v160.8 中，单独增大静态装饰的 `size` 会留下四个独立中心。设为 `update: true` 让四格共享一个建筑实体，并关闭踩碎、被索敌和阵营标记。装饰仍可通行。
- 已使用 [#58](https://github.com/IliaryLS/AtomicStates/pull/58) 的 2×2 徽标时，更新地图内嵌的 `AtomicStates.png` 和 `block-dp-AtomicStates-full.png` 即可，原有放置和链接都能保留。更早的 1×1 版本仍需先移除旧徽标，再留出 2×2 空间重放。

## 复验

使用 JDK 17。下面的命令从仓库根目录运行，`$jar` 指向 Mindustry v160.8 客户端，`$pack` 指向 PatchEditor 导出的 ZIP。生成器输出到临时目录，便于与已提交的贴图比较。

```powershell
New-Item -ItemType Directory -Force -Path dist/logo | Out-Null
javac -encoding UTF-8 -cp "$jar" -d dist/logo tools/TutorialLogoSprite.java tools/P1Gameplay.java tools/TutorialLogoCheck.java
java -cp dist/logo TutorialLogoSprite dist/logo/regen
Get-FileHash -LiteralPath dist/logo/regen/AtomicStates.png,assets/sprites/AtomicStates.png
java "-Dfile.encoding=UTF-8" -cp "$jar;dist/logo" TutorialLogoCheck "$pack" dist/logo/client
```

- 生成图与定稿的 SHA-256 一致。更换原画后需在 PatchEditor 中重新生成 `block-dp-AtomicStates-full.png`，移除旧缓存。
- PatchEditor v1.19 导入、应用、导出并清空回导通过，共 721 项资源、98 项内容，徽标检查缺失数为 0。加载时仍有原有的 `dp-sonar` 音效缺失警告。
- 客户端用编辑器画笔放置两枚徽标，写入带资源的存档后再加载。放置和读档时均有 8 格和 2 个中心，贴图及两种图标均为 64×64。从第一枚右上格移除后，第二枚保持 4 格和 1 个中心。测试输出为 `logos.msav` 和 `logos.png`。
- v160.8 加载仓库 P 图和《退潮以后》测试副本通过。P 图通过 `WpMapCheck --quick scripts`。两张图均只变更两张 PNG，其余资源以及解压后资源区段外的数据保持一致。教程图副本另验证了实体徽标、桥头标题和图标引用。未测试多人联机。
