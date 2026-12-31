# 原子物态 · Atomic States

以赛普罗为主的 Mindustry DataPatcher 内容包。参考环境为 Mindustry v160.8 和 PatchEditor v1.19。

## V3.31 · 先发制人与悖论反应堆

[下载整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.31/AtomicStates-v3.31-compact.zip) · [只下载地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.31/AtomicStates-v3.31-Maps.zip) · [标准 DP](https://github.com/IliaryLS/AtomicStates/releases/download/v3.31/AtomicStates-v3.31-DP.zip) · [配套世处](https://github.com/IliaryLS/AtomicStates/releases/download/v3.31/AtomicStates-v3.31-WorldProcessors.zip)

- 新增 PvP 地图[《先发制人（重置版）》](docs/issue-261/README.md)，本版收录 15 张地图和变体。WOWS 行动与三汐海峡恢复专用舰队，联机仍需安装[服务器脚本](scripts/mapScript/)。
- 《先发制人（重置版）》关闭服务器额外的 PvP 开局保护。机械推进的 MCV 投影世处移回墙内。
- 脆变、退火和冻结两两抵消。脆变可直接施加，先退火再冻结不会自动触发脆变。
- 提高寂灭主爆炸的音量。火力击毁导弹会引发自爆，弧盾拦截时仍不会爆炸。超出地图站体积限制的地图可用[补充压缩工具](docs/issue-254/README.md)导出。
- 悖论反应堆启动时奇点逐渐长大，自持后开始放电，损毁时向内坍缩。巡弋的光解导弹可以主动索敌，增加了前弧盾。
- 两种跃迁门都能瞬移，门框固定，冷却两秒。纠缠传送带可以超速。修复 MCV 展开覆盖敌方非实心建筑和纠缠物流联机断料的问题。
- [燃烧锅炉](docs/issue-57/dependencies.md#燃烧锅炉的供热与换料)支持多种易燃物，底座固定，顶部纹理与热区随供热面旋转。更新无穷换热器贴图，修复声子波导器的旋转预览。

旧图中已放置过锅炉时，更新前请先查看[空炉迁移说明](docs/issue-57/dependencies.md#旧图里的燃烧锅炉)。

## V3.3 · 巡弋与重型跃迁门

[下载整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.3/AtomicStates-v3.3-compact.zip) · [只下载地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.3/AtomicStates-v3.3-Maps.zip) · [标准 DP](https://github.com/IliaryLS/AtomicStates/releases/download/v3.3/AtomicStates-v3.3-DP.zip) · [配套世处](https://github.com/IliaryLS/AtomicStates/releases/download/v3.3/AtomicStates-v3.3-WorldProcessors.zip)

- [巡弋](docs/issue-213/README.md)成为独立炮台，新增多诺晶导弹「分形」。原版创伤 `@scathe` 恢复原有弹药。旧图和蓝图需要另建巡弋 `@dp-peregrine`，自动反导需配套 [v2.8 世处](scripts/scathe-antimissile-wp.mlog)。
- 新增 9×9 重型跃迁门。两种跃迁门都加快了转向和蓄力。MCV 展开前会显示队色定位框，附近的友军会给核心让位。
- [燃烧锅炉](docs/issue-57/dependencies.md) `@dp-combustion-boiler` 取代 `@dp-steam-producer`，烧煤供热。旧蒸汽线需要加装热交换器并供水。纠缠传送带每格需要 10 个纠缠算子建造，运行时每秒耗电 5。
- 整合包收录 14 张地图和变体，已嵌入对应的 DP 和世处。WOWS 行动与[三汐海峡](docs/issue-43/strait.md)另需[服务器脚本](scripts/mapScript/)。

## V3.2 · 潮痕舰队与退潮以后

[下载整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.2/AtomicStates-v3.2-compact.zip) · [只下载地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.2/AtomicStates-v3.2-Maps.zip) · [标准 DP](https://github.com/IliaryLS/AtomicStates/releases/download/v3.2/AtomicStates-v3.2-DP.zip) · [配套世处](https://github.com/IliaryLS/AtomicStates/releases/download/v3.2/AtomicStates-v3.2-WorldProcessors.zip)

- 第一次接触原子物态，可以在[《退潮以后》](docs/issue-64/README.md)跟随喻晓暮修复海岛实验室。试搭蓝图和调试防线可前往《避风港》。
- [潮痕舰队](docs/issue-43/README.md)开放试航湾和纽波特防守战。《恒存城》新增潮汐、海上编队与远海试验版。WOWS 行动和[三汐海峡](docs/issue-43/strait.md)需另装[服务器脚本](scripts/mapScript/)。
- 新增纠缠传送带，重制神曲、寂灭与多组工业贴图，调整悖论反应堆和车前草系。神曲占地由 5×5 扩至 8×8，旧蓝图和存档需留意炮台周围的空间。
- 本版整合包收录 14 张地图和变体。地图按文件大小选版，两种《避风港》和《退潮以后》超过地图站限制，GitHub 保留无损版。
- 标准 DP 包使用无损贴图和原始音频。地图作者可按[打包说明](#打包)生成 Compact、AudioLite 和 Lite。

## V3.12 · 恒存城与双语图鉴

[下载压缩整合包](https://github.com/IliaryLS/AtomicStates/releases/download/v3.12/AtomicStates-v3.12-compact.zip) · [下载四张地图](https://github.com/IliaryLS/AtomicStates/releases/download/v3.12/AtomicStates-v3.12-Maps.zip) · [恒存城说明](docs/issue-122/README.md) · [English names and logic constants](docs/logic-names.md)

- 新增 448×448 环海生存地图[《恒存城》](https://github.com/IliaryLS/AtomicStates/blob/v3.12/maps/恒存城-地形初稿.msav)：动态潮汐、渐进扩图、1:1 副官 HUD、5 座可修复遗迹岛与 90 波海陆空生存，采用纯原版静态地块兼容地图站解析。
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

每批使用一个新目录。以下 PowerShell 命令从仓库根目录生成标准资源包，ZIP 顶层直接包含 bundles、content、patches、sprites 和 sounds。已通过 PatchEditor 校验的同批标准包也可以直接放到 `Full/`。

```powershell
$batch = "dist/build-001"
New-Item -ItemType Directory -Path "$batch/Full/Maps" | Out-Null
Compress-Archive -Path .\assets\* -DestinationPath "$batch/Full/AtomicStatesAssets.zip"
```

内容 JSON 变动后，先用 PatchEditor 回导检查生成缓存。将本批已更新的地图副本放入 `Full/Maps/`，有世处合集时将 `AtomicStates-WorldProcessors.zip` 放入 `Full/`。只打资源包时可以留空地图目录。每个版本只提供标准资源包，《辐射病》等地图单独保留自己的[放机参数](docs/issue-41/README.md#放机读档与旧图迁移)。

### 生成与校验

```powershell
python -m pip install Pillow zopfli
python tools/pack_variants.py $batch
python tools/pack_variants.py $batch --check
python tools/pack_variants.py $batch --server-maps
```

| 目录 | 用途 |
| --- | --- |
| `Full/` | 原始资源与地图。作为下一次编辑的底本。 |
| `Compact/` | 无损版。逐像素保留 RGBA 和原音频。独立下载包和服务器地图都用这一版。 |
| `AudioLite/` | 保留 Compact 的全部贴图，只精简六条循环音效。 |
| `Lite/` | 与 AudioLite 共用轻量音效，另合并部分近色。保留贴图尺寸、透明度、队色、遮罩和低色数图案。可见像素每个 RGB 通道最多改变 4 级。 |
| `Publish/` | 地图站待发布副本。每张图按 Compact → AudioLite → Lite 选第一个不超过 800,000 字节的成品。独立 ZIP 始终取 Compact。 |

`variants.json` 记录每个文件的字节数、SHA-256 和选版。若某张图三档均超限，打包和 `--check` 返回 1，列出体积并从 `Publish/Maps/` 排除该图。其余合格地图仍可单独验收。发布前用 `--check` 复查选版与哈希。编辑器另存可能重新压缩整张图，修改后应从原件重新生成、验收。日常试包可用 `--fast` 跳过 Zopfli。

服务器同步前用 `--server-maps` 获取经过复核的 Compact 路径、字节数和 SHA-256。地图站超限不影响这份清单。工具只写本地文件，实际同步仍按[服务器地图同步约定](AGENTS.md#服务器地图同步)核对目标、备份和校验。机械推进混合图须另做专用检查。

### 压缩范围

- Compact 对比原 PNG、滤波和调色板编码，连透明像素的 RGB 也保留。按路径、尺寸和完整像素匹配，允许编辑器对同类同名资源使用不同的摘要目录。
- 地图按 PNG 色彩类型和尺寸归类，将相同的图片数据排到一起，保留同名图片的相对次序和其他条目的位置。将世处中重复的代码与不同的参数、链接分段压缩，逐个核对解压结果和还原后的地图区块。两项优化仅在对应区块变小时采用。资源路径、JSON、其他补丁、地形、规则、世处代码和链接保持原样。
- AudioLite 和 Lite 分别从同批 Compact 生成，共用[六条 24 kHz 单声道循环音效](audio/issue-181/README.md#lite-循环音效)。只替换文件名和内容都匹配的原音频，保留地图自定义版本。日常打包无需 FFmpeg。
- 请从 Full 编辑和更新内容。勿将 AudioLite 或 Lite 回灌为下次打包的素材或底图。单独做无损对照可调用 `tools/compact_pack.py`。

## 开发流程

先创建或认领 GitHub Issue，再从最新的 `main` 创建独立分支，例如 `issue-12-crystal-production`。通过 Pull Request 提交变更，正文写入 `Closes #12` 并记录验证情况。具体约定见 [AGENTS.md](AGENTS.md)。
