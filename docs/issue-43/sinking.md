# 舰队倾没效果

**已接入原版平衡与远海对决两版正式内容及两张试航湾地图。** 潮痕、潮汐、潮涌、潮极四舰沉没时均按吨位分级触发三段式侧倾入水动画；潮界原有的 `dp-frontier-wreck` 负责延迟殉爆，保留原逻辑。

![Steam 160.9 客户端中的潮极倾没残骸，含随船体侧倾的炮塔，按 0%、25%、50%、75%、94% 倾没进度取样](sinking.png)

## 分级时长与三段演出

| 舰船 | 残骸单位 | 爆炸停顿（0~14%） | 总倾没时长 | 震撼震屏 / 爆炸音效 | 随沉炮塔数 |
| --- | --- | ---: | ---: | --- | ---: |
| 潮痕 | `dp-wake-sinking` | 约 1.1s | 450 帧（7.5s） | 4 / `unitExplode2` | 2 |
| 潮汐 | `dp-flux-sinking` | 约 1.3s | 575 帧（9.6s） | 7 / `explosionArtilleryShock` | 4 |
| 潮涌 | `dp-momentum-sinking` | 约 1.7s | 725 帧（12.1s） | 12 / `explosionArtilleryShockBig` | 10 |
| 潮极 | `dp-apex-sinking` | 约 2.2s | 950 帧（15.8s） | 18 / `explosionTitan` | 9 |

1. **首爆与连环殉爆（先爆炸）**：原舰关闭 `createScorch` 与 `createWreck`，击沉瞬间按吨位触发强震屏（`deathShake`）、重型爆炸音效（`deathSound`）与多段 `deathExplosionEffect`——白金闪光核、烈焰冲击波、海面扩散环、高耸橙红火球与厚重黑烟、高速飞溅炽热碎屑与水柱，并借由 `startDelay` 在 +18 帧与 +28~42 帧连环引爆二次弹药/锅炉殉爆。
2. **燃烧停顿与甲板次爆（life 0% ~ 14%）**：`SpawnDeathAbility` 生成的限时残骸在生命前 14% 通过 `compress(0.14, 1.0)` 保持船体正浮不急于缩小，同时由甲板爆燃 `EffectSpawnerPart`（`life 0% ~ 24%`）沿船身持续窜出橙红次生爆燃与浓烟，还原《战舰世界》击沉瞬间的猛烈爆炸观感。
3. **缓慢侧倾与炮塔随沉（life 14% ~ 100%）**：爆炸烈焰稍歇后，船体与各炮塔 `RegionPart` 经 `compress(0.14, 1.0)` + `pow2In` 曲线按仿射比例同步侧倾下沉（宽度收至 18%、长度收至 86%），逐步浸暗入海；同时沸腾白青海面泡沫随进水渐起，黑烟逐渐熄灭。
4. **没入涌泡**：残骸在生命结束彻底淡出后，由自身 `deathExplosionEffect` 补出一圈缓慢扩散的海面涌泡与深水气泡（100~110 帧）。

## 原舰与水花

在 [潮极定义](../../assets/content/units/apex.json) 中合并下列字段。已有能力时只追加一条。原生 `deathExplosionEffect` 收到的角度参数是爆炸尺寸，适合画径向水花。舰体交给 `SpawnDeathAbility`，即便原舰处于缴械状态也能生成。`spread` 为零使出生点重合，`faceOutwards` 关闭时朝向仍有约 ±5° 的随机偏转。

```json
{
  "createScorch": false,
  "deathExplosionEffect": {
    "type": "MultiEffect",
    "effects": [
      {"type": "WaveEffect", "lifetime": 68, "sizeFrom": 8, "sizeTo": 58,
       "strokeFrom": 3, "strokeTo": 0, "colorFrom": "c7f5ffff", "colorTo": "80cafa00"},
      {"type": "ParticleEffect", "particles": 18, "lifetime": 40, "length": 38,
       "sizeFrom": 3, "sizeTo": 0, "colorFrom": "f6ffffff", "colorTo": "9aeaff00",
       "lightOpacity": 0, "followParent": false}
    ]
  },
  "abilities": [
    {"type": "SpawnDeathAbility", "unit": "dp-apex-sinking",
     "amount": 1, "spread": 0, "faceOutwards": false}
  ]
}
```

## 限时残骸

新建 `assets/content/units/apex-sinking.json`。将 [1 × 1 透明图](../../assets/sprites/doralia-seed.png) 复制为 `assets/sprites/apex-sinking.png`。即使 `drawBody` 关闭，省略同名底图仍会触发缺少单位图标的警告。可见部分采用原舰的 `dp-apex`，只包含船体。要保留炮塔和队色，可另画整舰残骸图并修改 `RegionPart.name`。独立炮塔的临终角度不会随图继承。

```json
{
  "type": "missile", "hidden": true, "hideDatabase": true,
  "lifetime": 150, "speed": 0, "rotateSpeed": 0, "homingDelay": 9999,
  "flying": true, "wobble": false, "targetGround": false, "autoFindTarget": false,
  "drawBody": false, "drawCell": false, "outlines": false,
  "drawSoftShadow": false, "drawMinimap": false, "engineSize": 0, "trailLength": 0,
  "lightRadius": 0, "lightOpacity": 0, "fogRadius": 0, "hitSize": 1,
  "playerControllable": false, "logicControllable": false, "useUnitCap": false,
  "physics": false, "hittable": false, "targetable": false, "hoverable": false,
  "isEnemy": false, "allowedInPayloads": false,
  "createWreck": false, "createScorch": false, "deathShake": 0,
  "deathExplosionEffect": "none", "deathSound": "none", "loopSound": "none",
  "parts": [
    {"type": "RegionPart", "name": "dp-apex", "mirror": false, "outline": false,
     "layer": 20, "progress": "life", "growProgress": "life",
     "growX": -0.85, "growY": -0.1, "moveX": 3,
     "color": "ffffffff", "colorTo": "30668c00"}
  ]
}
```

`missile` 提供限时单位的 `life` 进度。`progress` 驱动位移和颜色，`growProgress` 驱动缩放。`wobble` 必须关闭，否则静止的实体也会漂动。该残骸无武器，不占单位上限，存续期间仍是独立实体。

## 验证范围

Steam 160.9 桌面客户端已加载临时 DP 并重建贴图，舰体引用解析为 176 × 336，带透明底图时缺失资源 0。静音测试仍有原来的 `dp-sonar` 警告。无头测试在 0°、90°、185°、305° 四种朝向击沉缴械的潮极，核对出生位置、朝向、逐帧进度和第 150 帧移除。截图采用指定进度摆位。尚未验证实战连续画面、编辑器往返导入或多人同步。
