# 寂灭起爆音效

[寂灭母带](oblivion.wav) 用于 [#188](https://github.com/IliaryLS/AtomicStates/issues/188)。以 Sound 生成的原创爆炸声为基础，混入短暂的衰减共振来模拟耳鸣。全长 5.1 秒，48 kHz、16 位单声道 PCM。

死亡武器的 `shootSound` 在起爆时播放一次 `dp-as-oblivion`。音调固定为 1，关闭单位原来的通用死亡音，强震、连续冲击波和 EMP 都不会重复播放这段声音。

从仓库根目录导出游戏用的 [OGG](../../assets/sounds/as-oblivion.ogg)。

```sh
ffmpeg -i audio/issue-188/oblivion.wav -map_metadata -1 -ar 32000 -ac 1 -c:a libvorbis -q:a 2 assets/sounds/as-oblivion.ogg
```
