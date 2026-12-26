# 潮极倾没试验

**候选方案，试玩图和正式内容均未启用。** 只用临时内容包验证了潮极。潮界原有的 `dp-frontier-wreck` 负责延迟爆炸，仍按原逻辑运行。

![Steam 160.9 客户端中的倾没残骸，分别取第 0、37、74、111、148 帧](sinking.png)

上图从左到右取第 0、37、74、111、148 帧，单独展示舰体。沉没时水花在原地展开，残骸向一舷偏移，宽度收至 15%，长度收至 90%，同时染蓝淡出。按每秒 60 帧计算，全程 2.5 秒。这是俯视贴图模拟的侧倾，尚无真实的翻转或水线遮挡。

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
