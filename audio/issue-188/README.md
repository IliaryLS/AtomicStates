# 寂灭起爆音效

[寂灭母带](oblivion.wav) 用于 [#188](https://github.com/IliaryLS/AtomicStates/issues/188)。以 Sound 生成的原创爆炸声为基础，混入短暂的衰减共振来模拟耳鸣。全长 5.1 秒，48 kHz、16 位单声道 PCM。

命中时生成的[起爆演出单位](../../assets/content/units/meridian-oblivion-flash.json)只播放一次 `dp-as-oblivion`。[#256](https://github.com/IliaryLS/AtomicStates/issues/256) 将这把武器的 `shootSoundVolume` 从默认 1 调至 3，混音前增益约为 9.5 dB，让主爆声在建筑连爆时更容易辨认。音调固定为 1，保留距离衰减。强震、连续冲击波和 EMP 都不会重复播放这段声音。

从仓库根目录导出游戏用的 [OGG](../../assets/sounds/as-oblivion.ogg)。

```sh
ffmpeg -i audio/issue-188/oblivion.wav -map_metadata -1 -ar 32000 -ac 1 -c:a libvorbis -q:a 2 assets/sounds/as-oblivion.ogg
```
