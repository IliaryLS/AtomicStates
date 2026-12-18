[CmdletBinding()]
param(
    [string]$MindustrySprites = (Join-Path (Split-Path $PSScriptRoot -Parent) '..\MAR-upstream\core\assets-raw\sprites'),
    [string]$OutputName = ('AtomicStates-sprite-reference-{0}' -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.IO.Compression.FileSystem

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$MindustrySprites = (Resolve-Path -LiteralPath $MindustrySprites).Path
$distRoot = Join-Path $repoRoot 'dist'
$packageRoot = Join-Path $distRoot $OutputName
$archivePath = Join-Path $distRoot "$OutputName.zip"

if (-not (Test-Path -LiteralPath $distRoot)) {
    New-Item -ItemType Directory -Path $distRoot | Out-Null
}
if ((Test-Path -LiteralPath $packageRoot) -or (Test-Path -LiteralPath $archivePath)) {
    throw "Output already exists. Move it aside before rebuilding: $packageRoot"
}

$null = New-Item -ItemType Directory -Path $packageRoot
$previewRoot = Join-Path $packageRoot 'preview'
$null = New-Item -ItemType Directory -Path $previewRoot
$sourceRoot = Join-Path $packageRoot 'source'
$null = New-Item -ItemType Directory -Path $sourceRoot
$null = New-Item -ItemType Directory -Path (Join-Path $packageRoot 'reference')

$categoryNames = [ordered]@{
    'vanilla-buildings' = '原版建筑集'
    'dp-buildings'      = 'DP 建筑集'
    'vanilla-turrets'   = '原版炮台集'
    'dp-turrets'        = 'DP 炮台集'
    'vanilla-items'     = '原版物品集'
}
$records = New-Object 'System.Collections.Generic.List[object]'
$recordLookup = @{}
$blockRows = New-Object 'System.Collections.Generic.List[object]'
$unpicturedRows = New-Object 'System.Collections.Generic.List[object]'

function Add-AssetRecord {
    param(
        [string]$Category,
        [System.IO.FileInfo]$File,
        [string]$SourceGroup,
        [string]$OriginalPath,
        [string]$ContentId = ''
    )
    $recordKey = ('{0}|{1}' -f $Category, $File.FullName).ToLowerInvariant()
    if ($script:recordLookup.ContainsKey($recordKey)) {
        $existing = $script:recordLookup[$recordKey]
        $existingContentIds = @($existing.ContentId -split '; ')
        if ($ContentId -and ($ContentId -notin $existingContentIds)) {
            $existing.ContentId = if ($existing.ContentId) { "$($existing.ContentId); $ContentId" } else { $ContentId }
        }
        return
    }
    $record = [PSCustomObject]@{
        Category     = $Category
        Index        = 0
        SourcePath   = $File.FullName
        SourceGroup  = $SourceGroup
        OriginalPath = $OriginalPath.Replace('\', '/')
        ContentId    = $ContentId
        FileName     = $File.Name
        Width        = 0
        Height       = 0
        ZipPath      = ''
    }
    $script:recordLookup[$recordKey] = $record
    [void]$script:records.Add($record)
}

function Get-RelativePathText {
    param([string]$Root, [string]$Path)
    $rootFull = [System.IO.Path]::GetFullPath($Root).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    $pathFull = [System.IO.Path]::GetFullPath($Path)
    if (-not $pathFull.StartsWith($rootFull, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Path is outside the expected root: $pathFull"
    }
    return $pathFull.Substring($rootFull.Length).Replace('\', '/')
}

# Vanilla structures: include block families, excluding turrets, terrain, effects, props and unit art.
$vanillaBuildingFolders = @(
    'campaign', 'defense', 'distribution', 'drills', 'liquid', 'logic',
    'payload', 'power', 'production', 'sandbox', 'storage', 'walls'
)
foreach ($folder in $vanillaBuildingFolders) {
    $folderPath = Join-Path $MindustrySprites (Join-Path 'blocks' $folder)
    if (-not (Test-Path -LiteralPath $folderPath)) { continue }
    Get-ChildItem -LiteralPath $folderPath -Recurse -File -Filter '*.png' | Sort-Object FullName | ForEach-Object {
        $relative = Get-RelativePathText -Root $MindustrySprites -Path $_.FullName
        Add-AssetRecord -Category 'vanilla-buildings' -File $_ -SourceGroup 'vanilla' -OriginalPath $relative
    }
}

# Vanilla turrets and solid item icons come directly from Mindustry v160.8 raw assets.
$vanillaTurretRoot = Join-Path $MindustrySprites 'blocks\turrets'
if (-not (Test-Path -LiteralPath $vanillaTurretRoot)) { throw "Missing vanilla turret assets: $vanillaTurretRoot" }
Get-ChildItem -LiteralPath $vanillaTurretRoot -Recurse -File -Filter '*.png' | Sort-Object FullName | ForEach-Object {
    $relative = Get-RelativePathText -Root $MindustrySprites -Path $_.FullName
    Add-AssetRecord -Category 'vanilla-turrets' -File $_ -SourceGroup 'vanilla' -OriginalPath $relative
}
$vanillaItemsRoot = Join-Path $MindustrySprites 'items'
if (-not (Test-Path -LiteralPath $vanillaItemsRoot)) { throw "Missing vanilla item assets: $vanillaItemsRoot" }
Get-ChildItem -LiteralPath $vanillaItemsRoot -File -Filter 'item-*.png' | Sort-Object Name | ForEach-Object {
    $relative = Get-RelativePathText -Root $MindustrySprites -Path $_.FullName
    Add-AssetRecord -Category 'vanilla-items' -File $_ -SourceGroup 'vanilla' -OriginalPath $relative
}

# Associate DP sprites with their block JSON by the block ID and its layer suffixes.
$dpSpriteRoot = Join-Path $repoRoot 'assets\sprites'
$dpSpriteFiles = @(Get-ChildItem -LiteralPath $dpSpriteRoot -Recurse -File -Filter '*.png' | Sort-Object FullName)
$pixilRoot = Join-Path $repoRoot 'pixil'
$pixilFiles = @(Get-ChildItem -LiteralPath $pixilRoot -Recurse -File -Filter '*.pixil' | Sort-Object Name)
$pixilByName = @{}
foreach ($project in $pixilFiles) {
    $pixilByName[$project.BaseName.ToLowerInvariant()] = $project.Name
}
$pixilAliases = @{
    'atomic-transmutator' = 'atomic-transmutatior'
    'overdrive-compacted' = 'overdrive-compact'
    'starweave' = 'starwave'
    'sundial-turret' = 'sundial'
    'payload-forward-conveyor' = 'payloadforward-set'
    'payload-forward-router' = 'payloadforward-set'
}

$blocksRoot = Join-Path $repoRoot 'assets\content\blocks'
foreach ($definitionFile in (Get-ChildItem -LiteralPath $blocksRoot -File -Filter '*.json' | Sort-Object Name)) {
    try {
        $definition = Get-Content -LiteralPath $definitionFile.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        throw "Cannot parse block JSON: $($definitionFile.FullName): $($_.Exception.Message)"
    }
    $id = $definitionFile.BaseName
    $isTurret = ($definition.category -eq 'turret') -or ($definition.type -match 'Turret') -or ($id -eq 'divine')
    $category = if ($isTurret) { 'dp-turrets' } else { 'dp-buildings' }
    $spriteMatches = @($dpSpriteFiles | Where-Object {
        $_.BaseName.Equals($id, [System.StringComparison]::OrdinalIgnoreCase) -or
        $_.BaseName.StartsWith("$id-", [System.StringComparison]::OrdinalIgnoreCase)
    })
    $projectKey = $id.ToLowerInvariant()
    if ($pixilAliases.ContainsKey($projectKey)) { $projectKey = $pixilAliases[$projectKey] }
    $pixilName = if ($pixilByName.ContainsKey($projectKey)) { $pixilByName[$projectKey] } else { '' }
    $spritePaths = @()
    foreach ($sprite in $spriteMatches) {
        $relative = Get-RelativePathText -Root $dpSpriteRoot -Path $sprite.FullName
        $spritePaths += "assets/sprites/$relative"
        Add-AssetRecord -Category $category -File $sprite -SourceGroup 'dp' -OriginalPath "assets/sprites/$relative" -ContentId $id
    }
    $blockRow = [PSCustomObject]@{
        Category       = $category
        ContentId      = $id
        LocalizedName  = [string]$definition.localizedName
        Type           = [string]$definition.type
        SpriteCount    = $spriteMatches.Count
        PixilProject   = $pixilName
        SpritePaths    = ($spritePaths -join '; ')
    }
    [void]$blockRows.Add($blockRow)
    if ($spriteMatches.Count -eq 0) { [void]$unpicturedRows.Add($blockRow) }
}

function Draw-Checkerboard {
    param([System.Drawing.Graphics]$Graphics, [int]$X, [int]$Y, [int]$Width, [int]$Height)
    $square = 12
    $light = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(224, 224, 224))
    $dark = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(190, 194, 198))
    try {
        for ($row = 0; $row -lt [Math]::Ceiling($Height / $square); $row++) {
            for ($column = 0; $column -lt [Math]::Ceiling($Width / $square); $column++) {
                $brush = if ((($row + $column) % 2) -eq 0) { $light } else { $dark }
                $drawWidth = [Math]::Min($square, $Width - ($column * $square))
                $drawHeight = [Math]::Min($square, $Height - ($row * $square))
                $Graphics.FillRectangle($brush, $X + ($column * $square), $Y + ($row * $square), $drawWidth, $drawHeight)
            }
        }
    } finally {
        $light.Dispose()
        $dark.Dispose()
    }
}

function Write-ContactSheets {
    param([string]$Category, [string]$DisplayName, [object[]]$Assets)
    $columns = 6
    $rows = 10
    $perPage = $columns * $rows
    $cellWidth = 180
    $cellHeight = 166
    $headerHeight = 48
    $previewWidth = 144
    $previewHeight = 124
    $sorted = @($Assets | Sort-Object OriginalPath, FileName)
    for ($i = 0; $i -lt $sorted.Count; $i++) { $sorted[$i].Index = $i + 1 }
    if ($sorted.Count -eq 0) { return 0 }
    $pageCount = [int][Math]::Ceiling($sorted.Count / [double]$perPage)
    for ($page = 0; $page -lt $pageCount; $page++) {
        $bitmap = New-Object System.Drawing.Bitmap(($columns * $cellWidth), ($headerHeight + ($rows * $cellHeight)))
        $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
        $titleFont = New-Object System.Drawing.Font('Segoe UI', 14, [System.Drawing.FontStyle]::Bold)
        $labelFont = New-Object System.Drawing.Font('Segoe UI', 8, [System.Drawing.FontStyle]::Regular)
        $headerBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(39, 48, 59))
        $textBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(35, 40, 45))
        $format = New-Object System.Drawing.StringFormat
        $format.Trimming = [System.Drawing.StringTrimming]::EllipsisCharacter
        try {
            $graphics.Clear([System.Drawing.Color]::FromArgb(242, 244, 247))
            $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
            $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
            $graphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::None
            $graphics.DrawString("$DisplayName  |  Page $($page + 1) / $pageCount  |  $($sorted.Count) sprites", $titleFont, $headerBrush, 14, 12)
            $start = $page * $perPage
            $end = [Math]::Min($start + $perPage, $sorted.Count)
            for ($assetIndex = $start; $assetIndex -lt $end; $assetIndex++) {
                $asset = $sorted[$assetIndex]
                $slot = $assetIndex - $start
                $column = $slot % $columns
                $row = [int][Math]::Floor($slot / $columns)
                $cellX = $column * $cellWidth
                $cellY = $headerHeight + ($row * $cellHeight)
                $graphics.FillRectangle([System.Drawing.Brushes]::White, $cellX + 3, $cellY + 3, $cellWidth - 6, $cellHeight - 6)
                $previewX = $cellX + [int](($cellWidth - $previewWidth) / 2)
                $previewY = $cellY + 5
                Draw-Checkerboard -Graphics $graphics -X $previewX -Y $previewY -Width $previewWidth -Height $previewHeight
                $image = [System.Drawing.Image]::FromFile($asset.SourcePath)
                try {
                    $asset.Width = $image.Width
                    $asset.Height = $image.Height
                    $scale = [Math]::Min(($previewWidth - 12) / [double]$image.Width, ($previewHeight - 12) / [double]$image.Height)
                    $drawWidth = [Math]::Max(1, [int][Math]::Round($image.Width * $scale))
                    $drawHeight = [Math]::Max(1, [int][Math]::Round($image.Height * $scale))
                    $drawX = $previewX + [int](($previewWidth - $drawWidth) / 2)
                    $drawY = $previewY + [int](($previewHeight - $drawHeight) / 2)
                    $graphics.DrawImage($image, $drawX, $drawY, $drawWidth, $drawHeight)
                } finally {
                    $image.Dispose()
                }
                $asset.ZipPath = switch ($asset.Category) {
                    'vanilla-buildings' { "source/vanilla-buildings/$($asset.OriginalPath)"; break }
                    'vanilla-turrets'   { "source/vanilla-turrets/$($asset.OriginalPath)"; break }
                    'vanilla-items'     { "source/vanilla-items/$($asset.OriginalPath)"; break }
                    'dp-buildings'      { "source/dp-buildings/$($asset.OriginalPath)"; break }
                    'dp-turrets'        { "source/dp-turrets/$($asset.OriginalPath)"; break }
                }
                $label = ('{0:D3} {1}' -f $asset.Index, $asset.FileName)
                $labelRect = New-Object System.Drawing.RectangleF(($cellX + 6), ($previewY + $previewHeight + 4), ($cellWidth - 12), 25)
                $graphics.DrawString($label, $labelFont, $textBrush, $labelRect, $format)
            }
            $sheetName = '{0}-{1:D2}.png' -f $Category, ($page + 1)
            $sheetPath = Join-Path $previewRoot $sheetName
            $bitmap.Save($sheetPath, [System.Drawing.Imaging.ImageFormat]::Png)
        } finally {
            $format.Dispose()
            $textBrush.Dispose()
            $headerBrush.Dispose()
            $labelFont.Dispose()
            $titleFont.Dispose()
            $graphics.Dispose()
            $bitmap.Dispose()
        }
    }
    return $pageCount
}

# Create five separately labeled preview sets.
$pageCounts = @{}
foreach ($category in $categoryNames.Keys) {
    $items = @($records | Where-Object { $_.Category -eq $category })
    $pageCounts[$category] = Write-ContactSheets -Category $category -DisplayName $categoryNames[$category] -Assets $items
}

# Copy source PNGs without modifying their pixels or file names.
foreach ($asset in $records) {
    $targetPath = Join-Path $packageRoot ($asset.ZipPath.Replace('/', '\'))
    $targetDirectory = Split-Path -Parent $targetPath
    if (-not (Test-Path -LiteralPath $targetDirectory)) { New-Item -ItemType Directory -Path $targetDirectory | Out-Null }
    Copy-Item -LiteralPath $asset.SourcePath -Destination $targetPath
}

# Include all editable DP Pixil projects, even when a project contains multiple exported layers.
$pixilTargetRoot = Join-Path $sourceRoot 'dp\pixil'
$null = New-Item -ItemType Directory -Path $pixilTargetRoot
foreach ($project in $pixilFiles) { Copy-Item -LiteralPath $project.FullName -Destination (Join-Path $pixilTargetRoot $project.Name) }

$mindustryLicense = Join-Path (Split-Path $MindustrySprites -Parent | Split-Path -Parent | Split-Path -Parent) 'LICENSE'
if (Test-Path -LiteralPath $mindustryLicense) {
    $vanillaSourceRoot = Join-Path $sourceRoot 'vanilla'
    if (-not (Test-Path -LiteralPath $vanillaSourceRoot)) { New-Item -ItemType Directory -Path $vanillaSourceRoot | Out-Null }
    Copy-Item -LiteralPath $mindustryLicense -Destination (Join-Path $sourceRoot 'vanilla\LICENSE-Mindustry-GPL-3.0.txt')
}

$records | Select-Object Category, Index, ContentId, OriginalPath, FileName, Width, Height, ZipPath |
    Export-Csv -LiteralPath (Join-Path $packageRoot 'sprite-index.csv') -Encoding UTF8
$blockRows | Export-Csv -LiteralPath (Join-Path $packageRoot 'dp-block-index.csv') -Encoding UTF8
$unpicturedRows | Export-Csv -LiteralPath (Join-Path $packageRoot 'dp-definitions-without-sprite.csv') -Encoding UTF8

$guide = @'
# 《原子物态》贴图交接说明

此包用于把现有游戏贴图作为视觉参考交给其它模型或美术协作者。

## 五类图集

- `preview/vanilla-buildings-*.png` 与 `source/vanilla-buildings/`：原版非炮台建筑。包含战役、护盾、防御、物流、钻头、液体、逻辑、载荷、电力、生产、沙盒和储存建筑，以及墙。
- `preview/dp-buildings-*.png` 与 `source/dp-buildings/`：本包建筑定义可关联到的贴图及各层 PNG。
- `preview/vanilla-turrets-*.png` 与 `source/vanilla-turrets/`：Mindustry v160.8 原版炮台贴图。
- `preview/dp-turrets-*.png` 与 `source/dp-turrets/`：本包炮台定义可关联到的贴图。神曲当前仍是 WIP 占位定义，无正式贴图；详见 `dp-definitions-without-sprite.csv`。
- `preview/vanilla-items-*.png` 与 `source/vanilla-items/`：原版固体物品图标。

联系表使用最近邻缩放和棋盘透明底。图格左下的编号对应 `sprite-index.csv`，路径列指向 ZIP 中的原始 PNG；原始文件未缩放或重绘。

## 贴图设计约束

- 建筑外轮廓、结构线和表面纹理的每段线遵守 45° 增量，只沿 0°、45°、90°、135° 方向；阶梯曲线由这些线段拼接。
- 蒸汽与热量主题使用白色；锿主题 `#8abcd1`；浓缩钍主题 `#ffb6c1`；多诺莉安侵略/病毒主题 `#4fb648`，防御/结构主题 `#eac34f`。主题色用于功能标识和装饰，机体继续保持原版金属色阶。
- 「荒原」方向：4×4 单管霰弹炮，借鉴浪涌的像素画法；硫化物燃烧、多诺莉安病毒、锿落点聚拢近似效果。
- 「神曲」方向：5×5 终局炮台，左天堂右地狱、顶部亮底部暗，加入原子轨道主题。
- 图层后缀如 `-bottom`、`-top`、`-glow` 应作为同一建筑的独立层查看，不要误当成不同建筑。

## 范围与来源

- 这是一份联系表与源素材 ZIP，**不是 Mindustry 运行时 `.atlas`**。本包和当前 `dist/AtomicStatesAssets.zip` 都没有 `.atlas` 文件。
- DP 图片来自本仓库 `assets/sprites/`，分别按建筑和炮台分类；Pixil 工程集中在 `source/dp/pixil/`。
- 原版图片来自 Mindustry v160.8 的 `core/assets-raw/sprites/`，源目录结构保留在 `source/vanilla/`。随包提供上游 GPL-3.0 许可文本。
- 本图集只提供现有素材参考，不包含荒原或神曲的最终贴图。DP 原始 sprite 许可和授权仍以本项目仓库说明为准。
'@
Set-Content -LiteralPath (Join-Path $packageRoot 'README.md') -Value $guide -Encoding UTF8

# Include current project art notes when they are available in this checkout.
foreach ($relativeDoc in @('docs/art-style-contract.md', 'docs/art-style-reference.md')) {
    $docPath = Join-Path $repoRoot $relativeDoc
    if (Test-Path -LiteralPath $docPath) {
        $target = Join-Path $packageRoot (Join-Path 'reference' (Split-Path $relativeDoc -Leaf))
        Copy-Item -LiteralPath $docPath -Destination $target
    }
}

$counts = @{}
foreach ($category in $categoryNames.Keys) { $counts[$categoryNames[$category]] = @($records | Where-Object Category -eq $category).Count }
$summary = $categoryNames.Keys | ForEach-Object { '{0}: {1} PNG, {2} contact-sheet page(s)' -f $categoryNames[$_], $counts[$categoryNames[$_]], $pageCounts[$_] }
Write-Output ($summary -join [Environment]::NewLine)
Write-Output ("Pixil source projects: {0}" -f $pixilFiles.Count)

[System.IO.Compression.ZipFile]::CreateFromDirectory($packageRoot, $archivePath, [System.IO.Compression.CompressionLevel]::Optimal, $false)
Write-Output "Created: $archivePath"
