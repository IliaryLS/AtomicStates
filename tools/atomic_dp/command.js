// Installed in the server's trusted Rhino console. No command argument becomes code or a filename.
(function () {
    var root = this;
    var home = new Packages.arc.files.Fi(__ASDP_HOME__);
    var build = __ASDP_BUILD__;
    var handler = Vars.netServer.clientCommands;
    var active = null, running = false, previous = null;
    var IO = Packages.mindustry.io.SaveIO;
    function registered() {
        var list = handler.getCommandList();
        for (var i = 0; i < list.size; i++) if (String(list.get(i).text) === 'asdp') return true;
        return false;
    }
    if (root.asdp && root.asdp.build === build && registered()) { sb.append('registered'); return; }
    if (registered() && !root.asdp) throw new Error('command already in use');
    function clock() { return Number(java.lang.System.currentTimeMillis()); }
    function identity(o) { return java.lang.System.identityHashCode(o); }
    function worldKey() {
        return [identity(Vars.state), identity(Vars.state.map), identity(Vars.state.rules),
                identity(Vars.world.tiles)].join('/');
    }
    function admin(p) { return !!(p && p.admin && p.con && p.isAdded()); }
    function tell(p, message) { p.sendMessage('[accent]ASDP[] ' + message); }
    function current() {
        var j = active;
        if (j && (clock() >= j.until || !admin(j.player) || !j.con.equals(j.player.con) ||
                  worldKey() !== j.world || !Vars.state.isGame() || Vars.state.gameOver)) active = null;
        return active;
    }
    function save(file) {
        if (file.exists()) throw new Error('snapshot exists');
        var opts = new Packages.mindustry.io.SaveOptions();
        opts.embedAssets = true;
        IO.save(file, opts);
        if (!file.exists() || file.length() < 32) throw new Error('snapshot unavailable');
    }
    function digest(bytes) {
        return String(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance('SHA-256').digest(bytes)));
    }
    // The approved DP payload is the only part allowed to change. Capture the live
    // world again on the confirmation tick, including its latest entities and rules.
    function splice(before, next, j) {
        var input = new java.io.DataInputStream(new java.util.zip.InflaterInputStream(before.read()));
        try {
            var payload = j.dir.child('region.bin').readBytes();
            if (digest(payload) !== j.info.after) throw new Error('candidate changed');
            var magic = input.readInt(), ver = input.readInt();
            if (magic !== 0x4d534156 || ver !== 13) throw new Error('unexpected save version');
            var meta = input.readNBytes(input.readInt());
            var old = input.readNBytes(input.readInt());
            if (digest(old) !== j.info.before) throw new Error('current DP changed');
            var output = new java.io.DataOutputStream(new java.util.zip.DeflaterOutputStream(next.write(false)));
            try {
                output.writeInt(magic); output.writeInt(ver);
                output.writeInt(meta.length); output.write(meta);
                output.writeInt(payload.length); output.write(payload);
                input.transferTo(output);
            } finally { output.close(); }
        } finally { input.close(); }
    }
    function restore(file, expected) {
        IO.load(file);
        if (expected && (!Vars.content.block('dp-atomic-transmutator') ||
            Vars.state.data.getAllAssets().size !== expected || !Vars.state.data.getMissingAssets().isEmpty()))
            throw new Error('live DP verification failed');
        Vars.state.set(Packages.mindustry.core.GameState$State.playing);
    }
    function switchWorld(j) {
        var before = j.dir.child('before.msav'), next = j.dir.child('updated.msav');
        save(before);
        splice(before, next, j);
        var players = [], iter = Groups.player.iterator();
        while (iter.hasNext()) {
            var p = iter.next();
            if (!p.isLocal()) players.push({p:p, team:p.team(), admin:p.admin});
        }
        var reload = new Packages.mindustry.net.WorldReloader();
        var ok = false;
        try {
            reload.begin();
            restore(next, j.info.total);
            ok = true;
        } catch (error) {
            Packages.arc.util.Log.err('ASDP candidate failed, restoring ' + j.id + ' ' + error);
            restore(before, 0);
        } finally {
            // Mirror WorldReloader.end but keep each original team instead of reassigning PvP players.
            for (var i = 0; i < players.length; i++) {
                var row = players[i], player = row.p;
                if (!player.con) continue;
                try {
                    player.reset();
                    player.admin = row.admin;
                    player.team(row.team);
                    Vars.netServer.sendWorldAndAssets(player);
                } catch (syncError) { Packages.arc.util.Log.err('ASDP player sync failed ' + syncError); }
            }
        }
        previous = (ok ? '已应用 ' : '加载失败，已回退 ') + j.branch + ' ' + j.info.sha.slice(0, 12);
        Packages.arc.util.Log.info('ASDP ' + j.id + ' ' + previous);
        tell(j.player, previous);
    }
    function execute(j) {
        if (current() !== j || j.phase !== 'confirmed' || running) return;
        active = null; running = true;
        try { switchWorld(j); }
        catch (e) {
            Packages.arc.util.Log.err('ASDP switch failed ' + j.id + ' ' + e);
            tell(j.player, '[scarlet]切换未完成，请检查服务端日志及备份。[]');
        } finally { running = false; }
    }
    function describe(j) {
        var v = j.info;
        return j.branch + ' ' + v.sha.slice(0, 12) + '  共 ' + v.total +
               ' 项，新增 ' + v.added + '，替换 ' + v.changed + '，保留 ' + v.kept +
               (v.warning ? '\n[orange]' + v.warning + '[]' : '') +
               '\n[orange]将从当前世界副本重新载入，所有玩家会短暂中断。只更新 DP，世处保持原样。[]' +
               '\n' + Math.ceil((j.until - clock()) / 1000) + ' 秒内输入 /asdp confirm ' + j.code +
               ' 或 /asdp cancel';
    }
    function command(p, text) {
        if (!admin(p)) { if (p && p.con) tell(p, '[scarlet]仅限在线服务器管理员。[]'); return; }
        var arg = String(text || '').trim().split(' ').filter(function(s){return s.length > 0;});
        var op = arg[0], branch = arg[1] || 'develop', j = current();
        if (running) { tell(p, '正在切换世界。'); return; }
        if (op === 'status') {
            tell(p, !j ? (previous || '当前没有预检任务。') :
                (!j.con.equals(p.con) ? '另一名管理员正在操作。' :
                (j.phase === 'ready' ? describe(j) : '正在预检 ' + j.branch + '，请稍候。')));
            return;
        }
        if (op === 'cancel' || op === 'confirm') {
            if (!j || !j.con.equals(p.con)) { tell(p, '没有属于此连接的有效预检。'); return; }
            if (op === 'cancel') { active = null; tell(p, '已取消。'); return; }
            if (j.phase !== 'ready' || arg.length !== 2 || j.code !== arg[1]) {
                tell(p, '确认码错误或预检未就绪。'); return;
            }
            j.phase = 'confirmed';
            Core.app.post(new JavaAdapter(java.lang.Runnable, {run:function(){execute(j);}}));
            return;
        }
        if (op !== 'check' || arg.length > 2 || (branch !== 'main' && branch !== 'develop')) {
            tell(p, '/asdp check develop  或  /asdp check main\n/asdp status  ·  /asdp cancel'); return;
        }
        if (j) { tell(p, '已有预检，请使用 /asdp status 查看。'); return; }
        if (!Vars.state.isGame() || Vars.state.gameOver) { tell(p, '请在对局中使用。'); return; }
        var id = String(java.util.UUID.randomUUID()).replace(/-/g,'');
        active = {id:id, player:p, con:p.con, world:worldKey(), phase:'new', branch:branch,
                  dir:home.child(id), until:clock()+480000};
        try {
            home.child('pending').writeString(id, false);
            tell(p, '正在拉取 ' + branch + ' 并独立验证，完成前不会切图。');
        } catch (e) { active = null; tell(p, '预检队列不可用。'); }
    }
    function rpc(op, id, value) {
        var j = current();
        if (!j || j.id !== id) return 'expired';
        if (op === 'take' && j.phase === 'new') { j.phase = 'checking'; return j.branch; }
        if (j.phase !== 'checking') return 'expired';
        if (op === 'snapshot') { save(j.dir.child('preview.msav')); return 'saved'; }
        if (op === 'unchanged') { active = null; tell(j.player, value + ' 与当前内容一致，无需切图。'); return 'unchanged'; }
        if (op === 'fail') { active = null; tell(j.player, '[scarlet]预检失败，未切图。[] ' + value); return 'failed'; }
        if (op === 'ready') {
            j.info = value; j.phase = 'ready'; j.until = clock()+180000;
            j.code = String(java.util.UUID.randomUUID()).slice(0,8);
            tell(j.player, describe(j)); return 'ready';
        }
        return 'unknown';
    }
    if (root.asdp) root.asdp.remove();
    var runner = new JavaAdapter(Packages.arc.util.CommandHandler$CommandRunner, {
        accept:function(args,p){command(p, args.length ? String(args[0]) : '');}
    });
    handler.register('asdp','[args...]','管理员预检并确认更新原子物态 DP',runner);
    root.asdp = {build:build, rpc:rpc, command:command, registered:registered, remove:function(){
        active = null; handler.removeCommand('asdp'); delete root.asdp;
    }};
    sb.append('registered');
})();
