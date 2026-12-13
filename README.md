# 原子物态 · Atomic States

以赛普罗为主的 Mindustry DataPatcher 内容包。初始基线来自 V1.1 的 `AtomicStatesAssets.zip`，本地参考版本为 Mindustry v160.8 和 PatchEditor v1.19。

## 项目目录

- `assets/content/` 存放方块、单位、物品、液体、状态和天气定义。
- `assets/bundles/` 存放神曲与关联状态的中英文名称、用途和背景。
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

## 开发流程

先创建或认领 GitHub Issue，再从最新的 `main` 创建独立分支，例如 `issue-12-crystal-production`。通过 Pull Request 提交变更，正文写入 `Closes #12` 并记录验证情况。具体约定见 [AGENTS.md](AGENTS.md)。
