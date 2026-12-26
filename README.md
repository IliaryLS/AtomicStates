# 原子物态 · Atomic States

以赛普罗为主的 Mindustry DataPatcher 内容包。参考环境为 Mindustry v160.8 和 PatchEditor v1.19。

## V3.12 · 恒存城与双语图鉴

[下载压缩整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.12/AtomicStates-v3.12-compact.zip) · [下载四张地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.12/AtomicStates-v3.12-Maps.zip) · [恒存城说明](docs/issue-122/README.md) · [English names and logic constants](docs/logic-names.md)

- 新增 448×448 环海生存地图[《恒存城》](maps/恒存城-地形初稿.msav)：动态潮汐、渐进扩图、1:1 副官 HUD、5 座可修复遗迹岛与 90 波海陆空生存，采用纯原版静态地块兼容地图站解析。
- 同步中英文图鉴简介，恢复纠缠算子双奇点旧版背景，勘误多处文案，并为经纬、跃迁门、织星、退火、共振晶塔、量子处理器、掠影与野百合补全或润色冷峻风格的背景文案。

## V3.11 · 图鉴与逻辑名称

[下载压缩整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.11/AtomicStates-v3.11-compact.zip) · [下载三张地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.11/AtomicStates-v3.11-Maps.zip) · [English names and logic constants](docs/logic-names.md)

- 英文显示名沿用内部标识符的分词，省略前缀，用空格分词。例如 `Spc Thorium Reactor` 对应 `@dp-spc-thorium-reactor`。旧蓝图和逻辑使用的内部名称不变。
- 图鉴简介精简为用途，背景恢复原有的故事、原理和彩蛋。
- 超临界钍反应堆满料发电 6340/s，堆温稳定在 85% 时每面输出 160 热量，单格 40。详见[供热与控温](docs/myriad-heat.md#超临界钍反应堆的供热)。
- 车前草系调整了芙蓉超速和彼岸花的机动与支援能力，珠芽可以维修友军和建筑。详见[车前草系](docs/issue-41/README.md)。

## V3.1 · 悖论反应堆与图鉴

- 悖论反应堆消耗纠缠算子和临界蒸汽发电。它能大量储存算子，蒸汽满仓可供满功率运行两秒。多座反应堆共用供料线时，建议均分算子。反应堆被摧毁后形成的黑洞会吸引附近单位，随后爆炸。
- 中英文图鉴精简了用途和背景。巡弋的反导条件列在钛弹下，日晷的种矿条件列在多诺晶弹下。两项功能都需要地图放置并启用对应的世界处理器。

## V3.0 · 跃迁门与单位改装

[下载 V3.0](https://github.com/IliaryLS/AtomicStates/releases/tag/v3.0) · [世处部署](scripts/README.md) · [热量系统](docs/myriad-heat.md)

直接游玩请下载地图合集，解压后导入其中一张 `.msav` 并新开一局。三张地图均已内置内容包和世处。制图时按单位建造倍率选用标准或双倍 DP。发行包采用无损压缩，完整素材保留在 `assets/`。

- 跃迁门可以在同队两座门之间转运单位和建筑载荷。全队仅剩一辆移动核心时，请勿将它送入跃迁门，运输期间可能判负。
- 车前草系支持采矿、治疗和压制。浮光系包含对空拦截机、隐形轰炸机和天衡。
- 万象合金热量系统支持临界蒸汽储热与释热。纠缠物流按队独立调度，移动核心收起时可将溢出的物资留在全队共享缓存中。

准备教程图时可按[七站教学路线](docs/issue-57/README.md)安排物资和分工，或在[科技依赖速查](docs/issue-57/dependencies.md)里查建造成本、运行条件、单位改装与世处要求。

## V2.0 · 万象合金与纠缠物流

| 模块 | 本轮内容 | 跟踪 |
| --- | --- | --- |
| 工业 | 地幔钻机抽取矿渣，淬相冶金炉可产出万象合金，神曲建造和炼狱弹使用合金 | [#13](https://github.com/IliaryLS/AtomicStates/issues/13) |
| 纠缠物流 | 算子发生器、发送节点、接收仓、控制器与多队伍调度 | [#11](https://github.com/IliaryLS/AtomicStates/issues/11) |
| 多诺莉安生态 | 日晷多诺晶陨石、晶种、扩散与同化 | [#12](https://github.com/IliaryLS/AtomicStates/issues/12) |
| 防御 | 神曲三弹种、荒原三种区域压制弹、日晷陨石、经纬装填指示 | [#1](https://github.com/IliaryLS/AtomicStates/issues/1) · [#8](https://github.com/IliaryLS/AtomicStates/issues/8) |

### 加载与迁移

1. 在 PatchEditor 中导入下方打包步骤生成的资源 ZIP。仅检查炮台、贴图和双语面板时可直接使用内容包。
2. 地图作者按[世处部署说明](scripts/README.md)配置移动核心、纠缠物流、生态和反导。导入 ZIP 不会把脚本写入地图。已有地图先检查内置世处，避免重复执行。
3. [辐射病四队 PvP 地图](maps/辐射病-原子物态4队PvP.msav) 有专用事件脚本。联机前核对地图内嵌脚本版本及生态队号。

从 V1.1 升级时，请用地图副本验收。神曲的方块 ID 从 `dp-divine` 改为 `dp-canticle`，旧的 `dp-entanglement-processor` 定义已移除。检查原位置的建筑、库存和逻辑链接，必要时重新放置并连接。旧存档迁移尚未实测。

## 万象合金热量系统

[接管与迁移指南](docs/myriad-heat.md)介绍 2×2 无穷换热器和三种 1×1 设备。声子传输机现可用赛普罗产线建造，每格需要 8 巨浪合金和 4 万象合金。声子分流器将热量三等分。无穷释热器单口最高输出 400 热，水满时丢弃溢出的冷凝水。淬相冶金炉已重绘，配方和产物权重不变。旧版释热器和占位分流器缩为一格，原有布局需要检查接管位置。旧正反铜管请先排空并拆除，再换包重建分路交叉器。

## 项目目录

- `assets/content/` 存放方块、单位、物品、液体、状态和天气定义。
- `assets/bundles/` 存放中英文内容文案、弹药说明和纠缠算子指南。
- `assets/patches/` 存放对已有内容的补丁。
- `assets/sprites/` 和 `assets/sounds/` 存放游戏资源。
- `pixil/` 存放像素画源工程。

游戏核心、编辑器、存档及本地导出包不纳入版本控制。

## 打包

在仓库根目录使用 PowerShell 执行以下命令。ZIP 顶层应直接包含 bundles、content、patches、sprites 和 sounds。

```powershell
New-Item -ItemType Directory -Force -Path dist | Out-Null
Compress-Archive -Path .\assets\* -DestinationPath .\dist\AtomicStatesAssets.zip -Force
```

以上是标准建造速度的资源包。为《辐射病》等双倍单位建造速度的地图导入资源时，用以下命令另存双倍版。工具只调整珠芽的寿命和对应的轮廓缓存路径，输出文件须使用新文件名。[放机间隔与存档兼容性](docs/issue-41/README.md#放机读档与旧图迁移)

```powershell
python tools/prepare_bulbil_pack.py dist/AtomicStatesAssets.zip dist/AtomicStatesAssets-2x.zip
```

### 地图站压缩版

先生成上面的标准包和双倍包，再把准备发布的地图副本和对应资源包一起传给工具。输出目录里的文件沿用原名，遇到同名文件会停止。请为每次打包选择新目录。

```powershell
python -m pip install Pillow zopfli
python tools/compact_pack.py --strong --output-dir dist/compact `
  dist/AtomicStatesAssets.zip dist/AtomicStatesAssets-2x.zip `
  "maps/辐射病-原子物态4队PvP.msav"
```

命令末尾可追加多张 `.msav`，也可以只传资源 ZIP。日常试包可去掉 `--strong`，只需 Pillow。强压模式额外尝试 Zopfli，游戏端无需安装依赖。

- 使用完整 RGBA 颜色表，最多 256 色的贴图可选用 8 位索引 PNG。更多颜色的贴图保持 RGBA。逐张比较尺寸和像素，包含透明像素的 RGB。原图更小时保留原图。
- 地图只重编码与所给 ZIP **路径、原始字节都一致**的 PNG。原有 JSON、生成缓存路径、补丁、地图规则和世处保持不变。旧地图需要先单独更新内容。机械推进混合图仍按 [同步约定](AGENTS.md) 处理。
- 上传时选输出目录里的 `.msav`。工具按每张图 800,000 字节检查，超限时保留文件并返回退出码 1，可用 `--limit` 调整。游戏或编辑器另存可能改变压缩率，发布前请核对最终文件大小。

## 开发流程

先创建或认领 GitHub Issue，再从最新的 `main` 创建独立分支，例如 `issue-12-crystal-production`。通过 Pull Request 提交变更，正文写入 `Closes #12` 并记录验证情况。具体约定见 [AGENTS.md](AGENTS.md)。
