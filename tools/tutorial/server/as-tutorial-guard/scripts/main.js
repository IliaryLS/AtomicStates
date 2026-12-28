// Dedicated server only. The map carries the list; no map content is executable here.
(function (root) {
    if (!Vars.headless) return;

    function install() {
        var admins = Vars.netServer.admins;
        var Administration = Packages.mindustry.net.Administration;
        var types = Administration.ActionType;
        var prior = root.asTutorialGuard;
        if (prior && prior.version === 1 && prior.registered()) return;

        var fixed = null, lastWarning = {}, epoch = -1;

        function loadSites() {
            var map = Vars.state.map;
            var rules = Vars.state.rules;
            if (!map || !rules || String(map.name()) !== "退潮以后" ||
                    !Vars.world.build(262, 89) || String(Vars.world.build(262, 89).block.name) !== "world-processor" ||
                    !Vars.world.build(219, 171) || String(Vars.world.build(219, 171).block.name) !== "world-processor") return null;
            // Rules survive saves where extra map metadata may no longer be present.
            var tags = rules.tags && rules.tags.containsKey("asMaintenance") ? rules.tags : map.tags;
            if (String(tags.get("asMaintenance")) !== "1") return null;
            var text = tags.get("asProtected");
            if (!text) return null;
            var sites = {}, count = 0;
            var rows = String(text).trim().split("\n");
            for (var i = 0; i < rows.length; i++) {
                var pair = rows[i].trim().split(",");
                var x = Number(pair[0]), y = Number(pair[1]);
                if (pair.length !== 3 || !pair[2] || x !== (x | 0) || y !== (y | 0) ||
                    String(x) !== pair[0] || String(y) !== pair[1] || x < 0 || y < 0 || x >= 512 || y >= 384) return null;
                var key = x + 512 * y;
                if (sites[key]) return null;
                sites[key] = pair[2];
                count++;
            }
            return { sites: sites, count: count };
        }

        function current() {
            if (Vars.world.width() !== 512 || Vars.world.height() !== 384) return null;
            var id = java.lang.System.identityHashCode(Vars.world.tiles);
            if (id !== epoch) {
                fixed = loadSites();
                epoch = id;
                lastWarning = {};
            }
            return fixed;
        }

        function occupied(tile, sites) {
            var building = tile && tile.build;
            // Every linked tile of a multiblock refers to the same anchor. Ignore
            // construction frames, foreign obstructions and the same type elsewhere.
            return !!building && building.team === Team.sharded &&
                sites[building.tile.x + 512 * building.tile.y] === String(building.block.name);
        }

        function blocked(action, sites) {
            if (action.type !== types.placeBlock || !action.block) return occupied(action.tile, sites);
            // Check all touched cells, including off-centre replacements.
            var n = action.block.size;
            var x = action.tile.x - Math.floor((n - 1) / 2);
            var y = action.tile.y - Math.floor((n - 1) / 2);
            for (var i = 0; i < n; i++)
                for (var j = 0; j < n; j++)
                    if (occupied(Vars.world.tile(x + i, y + j), sites)) return true;
            return false;
        }

        var guard = new Administration.ActionFilter({
            allow: function (action) {
                if (!action.tile || (action.type !== types.breakBlock &&
                        action.type !== types.placeBlock && action.type !== types.pickupBlock)) return true;
                var data = current();
                if (!data || !blocked(action, data.sites)) return true;
                var p = action.player;
                var now = Number(java.lang.System.currentTimeMillis());
                if (p && p.con && (!lastWarning[p.id] || now - lastWarning[p.id] >= 4000)) {
                    lastWarning[p.id] = now;
                    p.sendMessage("[accent]设施维护[]  固定设备受保护。需要重做实验时，请使用本区复位开关。");
                }
                return false;
            }
        });
        var controller = {
            version: 1,
            registered: function () { return admins.actionFilters.contains(guard, true); },
            uninstall: function () { return admins.actionFilters.remove(guard, true); },
            status: function () {
                if (!this.registered()) return "disabled";
                var data = current();
                return data ? "active " + data.count : "standby";
            }
        };
        if (prior) prior.uninstall();
        admins.addActionFilter(guard);
        root.asTutorialGuard = controller;
    }

    if (Vars.netServer) install();
    else Events.on(ServerLoadEvent, install);
})(this);
