# 炮台的边缘、后坐与图层

保留 [切流](../../assets/content/blocks/cutstream.json)、[织星](../../assets/content/blocks/starweave.json) 和 [退火](../../assets/content/blocks/annealing.json) 现有图层、图标覆盖名与资源路径。三座炮台在 v160.8 的实测均未发现轮廓裁切或液面、热区错位。

## 客户端对照

[P2Turrets](../../tools/P2Turrets.java) 启动 v160.8 桌面客户端，在平坦地图上放置建筑。用固定的 208×208 帧缓冲区逐座调用建筑的 `draw()`，取样间距为每世界单位 4 像素。设备为 RTX 4060 Laptop，OpenGL 4.6。测试固定了炮口朝向、后坐进度、热度与库存，排除弹道和其他特效干扰。这是客户端绘制回归，未测射击频率或伤害。

| 行 | 炮台及朝向 | 第 1、2 列 | 第 3、4 列 |
| --- | --- | --- | --- |
| 1–3 | 切流，向右 0°、右上 45°、向上 90° | 无后坐，空仓与满水 | 最大后坐，空仓与满水 |
| 4–6 | 织星，同上 | 无后坐，冷态与满热 | 最大后坐，冷态与满热 |
| 7–9 | 退火，同上 | 后坐恒为 0，冷态与满热 | 切流、织星、退火各自的 UI 图标与建造计划预览 |

![切流、织星与退火的客户端对照](turrets.png)

## 边缘和指示灯

- 切流的 128×128 源图底部留白 4 px，织星的 96×96 源图顶部留白 5 px。两者描边半径均为 4 px，生成的同名机体图相应留白为 0、1 px。在源图四边额外留出一个半径再调用 Arc 的 `Pixmaps.outline`，与放在相同位置的生成图对比，连同画布外扩部分，可见像素差均为 0。切流的描边刚好抵达图边。
- 切流、织星的后坐进度分别设为 0 和 1，令 `updateTile()` 在时间步为 0 时求出偏移，实测长度为 0 和 1 世界单位。45° 与最大后坐时机体可以伸出底座，仍能完整绘制。将每组空满或冷热画面的差异与相同角度、相同偏移的独立液面或热区蒙版比较，两座炮台各 6 组，退火另 3 组，15 组均有可见变化，蒙版外变化均为 0。
- 织星 [热区](../../assets/sprites/starweave-heat.png) 的 178 个像素在 [源图](../../assets/sprites/starweave.png) 上全透明，生成描边后全部落在暗色区域。[完整图标](../../assets/sprites/starweave-full.png) 对应位置全部是亮色。90° 静止时从冷态切到满热，178 个采样位置的红通道均增加超过 64 级。保留冷态暗槽、升温点亮的表现。斜向旋转和纹理过滤会影响屏幕上变化的像素数。

## 退火与编辑器往返

退火的 [机体](../../assets/sprites/annealing.png)、[顶盖](../../assets/sprites/annealing-top.png) 与生成的 `annealing-outline.png` 可见像素一致，描边半径为 0。客户端的 `DrawTurret` 自动取得 `dp-annealing-top`、`dp-annealing-heat` 和 `dp-annealing-outline`。当前 `parts` 为空，独立描边不参与该绘制分支。测试在内存中分别禁用单个图层，并在 45° 冷态重绘。停用独立描边时差异为 0，停用顶盖时出现边缘变化。保留顶盖叠绘及自动生成资源。

三座炮台的 `uiIcon` 和 `fullIcon` 均指向各自的 `dp-名称-full`，独立于 `generated` 下的 `block-dp-名称-full.png`。PatchEditor v1.19 导出后，退火的生成版完整图标从 64×64 变为 1×1，切流和织星的生成版完整图标始终为 1×1。退火独立描边仍与主图一致。

对照正常启用所有图层时的画面，轴向、UI 和建造计划预览逐像素一致。下表统计 45° 画面全部像素的差异，RGB 通道最多相差 1 级，透明度不变。斜向纹理采样有轻微舍入差异，复跑时个数可变。回归断言只在 45° 场内画面允许 RGB 通道相差 1 级。

| 对照的两份资源包 | 45° 差异像素数 | 分别停用退火顶盖时变化的像素数 |
| --- | ---: | ---: |
| P1 `59931bc` 与其编辑器导出包 | 162 | 300、313 |
| P1 与 P2 交付包（SHA-256 前八位 `C5A961C0`） | 192 | 300、300 |
| P2 交付包与其编辑器导出包（641 项 → 672 项） | 143 | 300、300 |

## 复跑

在仓库根目录使用 JDK 17 和 PowerShell。将 `$jar` 指向 v160.8 桌面客户端，将 `$sourceZip` 和 `$exportZip` 分别指向待测资源 ZIP 和该包经 PatchEditor v1.19 导出的 ZIP。截图保存在 `$work` 下。

```powershell
$work = Join-Path $env:TEMP 'AtomicStates14-P2-Turrets'
New-Item -ItemType Directory -Force -Path $work | Out-Null
javac -encoding UTF-8 -cp $jar -d $work tools/P1Gameplay.java tools/P2Turrets.java
java "-Dfile.encoding=UTF-8" "-Dp2.output=$work" -cp "$jar;$work" P2Turrets $sourceZip $exportZip
```
