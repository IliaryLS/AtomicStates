# 《原子物态》图鉴文案契约

适用于中英文图鉴的新增与改写，涵盖建筑、单位、物品、液体和状态。

## 简介（`.description`）

- 先找原版同类条目，用一到两句话说清用途。能用一句说完就收笔。
- 生产建筑写“用什么，产出什么”。反应堆这类设备可以用第二句交代必要的冷却条件和危险。参考原版[钍反应堆与冲击反应堆](https://github.com/Anuken/Mindustry/blob/v160.8/core/assets/bundles/bundle_zh_CN.properties#L2523-L2524)。
- 单位直接写能做的事和作用对象。参考原版[辅助机](https://github.com/Anuken/Mindustry/blob/v160.8/core/assets/bundles/bundle_zh_CN.properties#L2707-L2711)。
- 省去外观、场景、气氛、台词和评价。简介单独读就能明白用途。

## 背景（`.details`）

以[原子物态初始提交](https://github.com/IliaryLS/AtomicStates/tree/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content)各条目的 `details` 为样本。改老条目前先读原文，保留作者的口吻、包袱和段落。背景可以详写，也可以只留一句话。没有合适的内容时留空。

整理旧文案时，逐栏对照初始提交和作者后续修订。保留现有手稿。已被改写的故事、原理和玩笑按作者原文恢复，不把失效的操作说明一起放回。

- [超临界钍反应堆](https://github.com/IliaryLS/AtomicStates/blob/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content/blocks/spc-thorium-reactor.json)用“我们”的口吻介绍钍反狂热者的设计，把增强爆炸效果也列为优点，最后才提石墨控制棒。
- [洋流发电机](https://github.com/IliaryLS/AtomicStates/blob/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content/blocks/current-generator.json)借 current 的双关开玩笑。[切流](https://github.com/IliaryLS/AtomicStates/blob/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content/blocks/cutstream.json)引一句诗，再接一个关于水刀的问题。
- [多诺晶](https://github.com/IliaryLS/AtomicStates/blob/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content/items/doralia.json)可以展开写研究经过和发现。[喻晓暮](https://github.com/IliaryLS/AtomicStates/blob/25b1ec9a187a3cfb8efb62ffe1fcf8088c3420de/assets/content/blocks/Yumu.json)则用自己的话讲身世。

## 两栏共用的规则

- 不写具体游戏机制、数值或操作指导。触发条件、判定顺序、倍率、阈值和持续时间都不进正文，也不用台词转述。
- 配方、输入输出参数和属性交给面板。弹种特有的说明放在弹药 `.info`。操作步骤、世处依赖和兼容性说明放入指南或教程。
- 英文保持同一用途、设定和语气。提交前对照现有配置，核实原文中的旧说法，检查双语名称、颜色、换行和引用。

## 超临界钍反应堆示例

**简介**

> 消耗浓缩钍，产生大量热量和电力。需要持续供水冷却，过热时会剧烈爆炸。

**背景**

> 我们之中的钍反狂热者开发出了这种建筑，拥有极高的电力密度，良好的材料易得性和增强的爆炸效果，顺便去除了无关紧要的紧急停堆功能。
>
> 据说早期实验型的超堆有自动停堆功能，可惜的是控制棒末端是石墨。
