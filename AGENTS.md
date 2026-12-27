# 原子物态开发约定

- 每项开发任务先查找对应的 GitHub Issue。没有合适的 Issue 时先创建，写清目标和验收条件。
- 从最新的 `origin/main` 创建 `issue-<编号>-<英文短描述>` 分支。同一 Issue 的后续修改沿用已有分支和 PR。不要直接向 main 推送开发改动。
- 以 assets/ 为内容包源目录，保留原有内容 ID 和资源路径。涉及兼容性变更时在 Issue 和 PR 中说明影响。
- 提交前检查改动范围、JSON 语法和涉及的资源引用。区分静态检查、游戏实测与编辑器导入验证，列出尚未验证的项目。
- 将任务分支推送到 origin，创建或更新指向 main 的 PR，正文使用 Closes #<编号> 关联 Issue。验收未完成时保留草稿，等待用户明确要求后再合并。

## 图鉴文案

- 新增或改写中英文图鉴时遵守[图鉴文案契约](docs/copy-style-contract.md)。简介参照原版同类条目，用一到两句话说清用途，省去额外描写。背景以 DP 初始提交的原文为例，可以详写。两栏都不写游戏机制、数值或操作指导。

## 打包和地图站发布

- 同一批次使用独立的新目录。把验收的标准 `AtomicStatesAssets.zip`、可选的 `AtomicStates-WorldProcessors.zip` 和本批 `Maps/*.msav` 放在 `Full/`，运行 `python tools/pack_variants.py <批次目录>`，同时生成无损 `Compact/`、轻量 `Lite/` 和待发布副本 `Publish/`。不再生成或分发双倍包。保留各地图内的珠芽参数和缓存路径。
- 始终从同批原件生成，禁用 Lite 回灌源素材或后续打包底图。服务器沿用无损 Compact，按下方约定逐个核对目标、备份与哈希。普通打包不上传地图站或发布 Release。
- Lite 的标准包和内嵌地图只压缩[指定的六条循环音效](audio/issue-181/README.md#lite-循环音效)，使用从 WAV 母带导出的 24 kHz 单声道 Vorbis q0 副本。保留同名异源的地图音效。Full、Compact 的音频保持原样。
- 发布前运行 `python tools/pack_variants.py <批次目录> --check`。地图站逐张按成品字节数选择，Compact 不超过 800,000 字节就使用 Compact，超限才用同批合格的 Lite。两版都超限时报告对应地图并停止发布该图。只从 `Publish/Maps/` 取已验收且已核对站点映射的地图，独立资源包默认用 Compact。校验失败或文件另存后重新生成、验收。

## 服务器地图同步

- 每次打包时，除原有同步目标外，运行 `python tools/additional_sync_maps.py <服务器地图目录>` 解析附加目标，将返回的地图一并纳入同步。目录取本机挂载的服务器 config/maps。若目录不可用或匹配异常，报告未同步的地图。
- 对“原子物态打机械推进”从服务器当前文件制作备份和更新副本。只替换原子物态补丁和已确认对应的旧版世处，保留机械推进、其他补丁、规则及地形。校验成功后写回原文件名，保留颜色标签。不要用纯原子物态地图覆盖混合地图。
- 机械推进 A 图不再使用“瞬间拆除E电力节点”。每次完成 A 图更新后，先在本地运行 `python tools/prepare_mechanical_map.py "<A图候选文件>" --output-dir "<空暂存目录>"`，再对输出副本运行 `python tools/prepare_mechanical_map.py "<输出文件>" --check`。只同步通过校验并经游戏加载检查的输出副本。工具仅移除已确认的独立补丁，保留原版扩展 CP。找不到扩展 CP、地图身份不符或补丁有变时停止同步 A 图并核对。标准包和 P、C 图无需此步骤。
