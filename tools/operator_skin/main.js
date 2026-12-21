// DP loads after the mod atlas and drives its own animation every update.
// Borrow just the two icon regions while a draw pass is active.
if (!Vars.headless) {
    Events.on(ClientLoadEvent, cons(function () {
        const key = "atomicstates-operator-skin";
        const frames = [];
        for (let i = 0; i < __FRAME_COUNT__; i++) {
            const name = key + "-frame" + i;
            if (!Core.atlas.has(name)) {
                Log.warn("Operator skin missing " + name);
                return;
            }
            frames.push(Core.atlas.find(name));
        }
        Vars.ui.settings.graphics.checkPref(key, true);

        function bind(begin, end) {
            const full = new TextureRegion();
            const ui = new TextureRegion();
            let active = null;
            Events.run(begin, run(function () {
                if (!Core.settings.getBool(key, true)) return;
                const item = Vars.content.item("dp-entangle-operator");
                if (item == null || !item.isPatchContent() || item.fullIcon == null || item.uiIcon == null) return;
                const cycle = item.frames * (item.transitionFrames + 1) * item.frameTime;
                if (cycle <= 0) return;
                const frame = frames[Math.floor((Time.globalTime % cycle) * frames.length / cycle)];
                full.set(item.fullIcon);
                ui.set(item.uiIcon);
                active = item;
                item.fullIcon.set(frame);
                item.uiIcon.set(frame);
            }));
            Events.run(end, run(function () {
                if (active == null) return;
                active.fullIcon.set(full);
                active.uiIcon.set(ui);
                active = null;
            }));
        }
        bind(Trigger.preDraw, Trigger.postDraw);
        bind(Trigger.uiDrawBegin, Trigger.uiDrawEnd);
    }));
}
