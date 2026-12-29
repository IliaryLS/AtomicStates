# 《原子物态》贴图参照页

本页收集当前内容包的像素贴图和颜色样例。色块用于快速对照，正式绘制仍以风格契约与游戏预览为准。

## DP 主题色

| 色块 | 颜色 | 含义 |
| --- | --- | --- |
| <span style="display:inline-block;width:3em;height:1.2em;background:#ffffff;border:1px solid #888"></span> | 白色 | 蒸汽与热量科技 |
| <span style="display:inline-block;width:3em;height:1.2em;background:#8abcd1"></span> | #8abcd1 | 锿科技 |
| <span style="display:inline-block;width:3em;height:1.2em;background:#ffb6c1"></span> | #ffb6c1 | 浓缩钍科技 |
| <span style="display:inline-block;width:3em;height:1.2em;background:#4fb648"></span> | #4fb648 | 多诺莉安侵略性用途 / 病毒 |
| <span style="display:inline-block;width:3em;height:1.2em;background:#eac34f"></span> | #eac34f | 多诺莉安防御性用途 / 建筑 |

## 当前包贴图示例

### 原子嬗变室

灰色金属主体配合四层等离子体贴图，运行时按层着色。下图展示主体和第一层。

![原子嬗变室主体](../assets/sprites/atomic-transmutator.png)
![原子嬗变室等离子体第一层](../assets/sprites/atomic-transmutator-plasma-0.png)

[旧版独立发光层](issue-226/atomic-transmutator-glow.png)仅供对照。

对应的 Pixil 源工程文件名为 atomic-transmutatior.pixil，与 PNG 的 atomic-transmutator 名称有拼写差异，查找源工程时需留意。

### 资源色示例

晶态钍使用粉色，多诺莉安使用金色，锿使用浅蓝色。

| 晶态钍 | 多诺莉安 | 锿 |
| --- | --- | --- |
| ![晶态钍](../assets/sprites/crystal-thorium.png) | ![多诺莉安](../assets/sprites/doralia.png) | ![锿](../assets/sprites/einsteinium.png) |

### 洋流发电机

一组 1 × 1 贴图由主体、淡化层和发光层组成，可参考该建筑在 DP 中通过绘制器叠层的方式。

![洋流发电机主体层](../assets/sprites/current-generator-main.png)
![洋流发电机发光层](../assets/sprites/current-generator-glow.png)

## Mindustry 原版参照

- [原版「浪涌」贴图 Ripple](https://github.com/Anuken/Mindustry/blob/master/core/assets-raw/sprites/blocks/turrets/ripple.png)
- [Mindustry Wiki 的炮台阴影与结构示例](https://mindustrygame.github.io/wiki/modding/4-spriting/)
- [Mindustry Wiki 的贴图尺寸与 PNG 格式说明](https://mindustrygame.github.io/wiki/modding/1-modding/)
