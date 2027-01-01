# v3.31 地图站副本

| 底图 | 新世处 | 第 1 刻生成 |
| --- | --- | --- |
| 先发制人（重置版） | 南极逻辑室 (374, 2) | 23 座巡弋、150 格贫化多诺晶矿 |
| 原子物态打机械推进 | 西南厚墙 (23, 9) | 9 座巡弋 |

从已校验的 `Publish/Maps` 取这两张底图。普通版《先发制人》不适用。保留带颜色标签的原文件名，输出另存到空目录。机推若已有这版开局世处，请按下方手稿流程处理。

```powershell
python tools/site_bootstrap.py "$firstStrike" --output-dir "$stage"
python tools/site_bootstrap.py "$mechanical" --output-dir "$stage"
python tools/prepare_mechanical_map.py "$stagedMechanical" --output-dir "$checked"
python tools/prepare_mechanical_map.py "$checkedMechanical" --check
```

工具读取 v13 地块和建筑记录，保留其他区段、已有世处、装卸器选项与物品源。两张底图均无 DP 地板。发现新种类、地板、非空炮台、数量或机房布局变化时停止，避免丢失配置。只在首次开局放置，读档保留已拆除和已清理的地块。

机推的 (27, 8) 留给 MCV。世处按原格向写入巡弋，v160.8 生成的炮管初始朝上。随后由原有瞄准逻辑控制。强制转向会占用炮台的射击控制权。

## 机推手稿

带九座巡弋还原逻辑的机推手稿新增了一座 Crux 电磁离心浓缩机。此模式只处理未开局的对应手稿。先保留原文件，用带 `A-` 前缀的副本运行。

```powershell
python tools/site_bootstrap.py "$editedMechanical" --mechanical-revision --output-dir "$stage"
python tools/prepare_mechanical_map.py "$stagedMechanical" --output-dir "$checked"
python tools/prepare_mechanical_map.py "$checkedMechanical" --check
```

- 原世处 (23, 9) 在首刻还原 (352, 41) 的浓缩机，世处总数仍为 20。仅当 (344, 51) 为空时才在同一刻放置并收回电力节点，让原有电网立即接通新建筑。
- 启用 Crux 的 137 台抽水机，其中 13 台原已启用。修正 (912, 10) 和 (849, 55) 的失效供电连接，分别双向连接到 (907, 8) 和 (847, 60)。其余水泵、电力连接及装卸器配置保持原样。
- 服务器使用手稿的地块和文案，另从同批无损资源生成 A 图。保留原服文件名、机械推进及扩展补丁。对最终无损副本单独运行上述机推预处理和校验，游戏加载通过后方可同步。

## 验证

```powershell
python -m unittest discover -s tools -p test_site_bootstrap.py
./tools/first_strike/run.ps1 -ClientJar $jar -ArcHeadless $arc -MapPath "$stagedFirstStrike" -Cases 'bootstrap,layout,check,reservePause,reserveSave,demo,save' -Desktop -Network reserve
```

机推另用 `WpMapCheck <已检查的 A 图> --mcv` 验证收核、部署和判负。进游戏检查 (347, 38) 和 (658, 64) 两个处理器能连回原炮台。地图站交付使用通过验证的副本，编辑器重新保存会改变压缩结果。
