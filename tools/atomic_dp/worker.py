"""Privileged local world bridge. Run as the existing game account, never from a PR checkout."""
import argparse
import hashlib
import json
import logging
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import assemble
import source

LOG = logging.getLogger("atomic-dp")
JOB = re.compile("[0-9a-f]{32}")


def preflight(folder, java, jar):
    # Prevent state from an old invocation or installed plugins entering the test.
    with tempfile.TemporaryDirectory(dir=folder) as tmp, (folder / "preflight.log").open("wb") as out:
        subprocess.run([str(java), "-Xmx112m", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1",
                        "-Dfile.encoding=UTF-8", "-cp", os.pathsep.join([str(HERE), str(jar)]),
                        "Preflight", str(folder / "candidate.msav")],
                       check=True, cwd=tmp, timeout=60, stdin=subprocess.DEVNULL,
                       stdout=out, stderr=subprocess.STDOUT)
    lines = (folder / "preflight.log").read_text(errors="replace").splitlines()
    if not lines or not lines[-1].startswith("ASDP-OK "):
        raise RuntimeError("No successful game load")
    LOG.info("%s %s", folder.name, lines[-1])


def problem(exc):
    if isinstance(exc, ValueError) and str(exc).startswith("incompatible"):
        return "地图含专用补丁或不同版本的图集，请使用专用包。"
    if isinstance(exc, subprocess.SubprocessError):
        return "独立服务端未能加载候选地图。"
    if isinstance(exc, OSError):
        return "下载或存储失败，请稍后重试。"
    return "资源或地图校验失败，详见服务日志。"


def cleanup(home):
    # Only disposable prechecks, never remove a confirmed round's recovery save.
    for path in home.iterdir():
        if (JOB.fullmatch(path.name) and not path.is_symlink() and path.is_dir()
                and time.time() - path.stat().st_mtime > 86400 and not (path / "before.msav").exists()):
            shutil.rmtree(path)


class Bridge:
    def __init__(self, world, home, java, jar):
        self.world, self.home, self.java, self.jar = world, home.resolve(), java.resolve(), jar.resolve()
        self.home.mkdir(exist_ok=True, mode=0o700)
        js = (HERE / "command.js").read_text(encoding="utf-8").replace("__ASDP_HOME__", json.dumps(str(self.home)))
        self.version = hashlib.sha256(js.encode()).hexdigest()[:16]
        self.install_code = js.replace("__ASDP_BUILD__", json.dumps(self.version))

    def call(self, hs, script):
        # Pin the running daemon. Never auto-start or wake a server for this service.
        reply = self.world.call({"op": "js", "code": script, "timeout": 30}, timeout=35, hs=hs)
        lines = reply.get("lines") or []
        if not reply.get("ok") or len(lines) != 1 or lines[0].startswith("ERR"):
            raise RuntimeError("console request failed: " + str(lines)[:180])
        return lines[0]

    def register(self, hs):
        if self.call(hs, self.install_code) != "registered":
            raise RuntimeError("command unavailable")
        LOG.info("Registered /asdp %s", self.version)

    def rpc(self, hs, action, job, value=None):
        args = ",".join(json.dumps(x, ensure_ascii=True) for x in (action, job, value))
        return self.call(hs, "sb.append(this.asdp.rpc(" + args + "));")

    def check(self, hs, job):
        if not JOB.fullmatch(job):
            return
        branch = self.rpc(hs, "take", job)
        if branch not in ("main", "develop"):
            return
        try:
            folder = self.home / job
            folder.mkdir(mode=0o700)
            pack = folder / "content.zip"
            sha = source.fetch(branch, pack)
            LOG.info("%s %s resolved %s", job, branch, sha)
            if self.rpc(hs, "snapshot", job) != "saved":
                return
            stats = assemble.prepare(folder / "preview.msav", pack, folder / "candidate.msav", folder / "region.bin")
            stats.update(sha=sha, branch=branch)
            (folder / "manifest.json").write_text(json.dumps(stats, ensure_ascii=False), encoding="utf-8")
            preflight(folder, self.java, self.jar)
            if not (stats["added"] or stats["changed"]):
                self.rpc(hs, "unchanged", job, sha[:12])
                return
            LOG.info("%s %s", job, self.rpc(hs, "ready", job, stats))
        except Exception as exc:
            LOG.exception("Preflight rejected %s", job)
            self.rpc(hs, "fail", job, problem(exc))

    def run(self):
        pending = self.home / "pending"
        generation = last_error = None
        inspect_at = clean_at = 0
        while True:
            now = time.monotonic()
            try:
                if now >= clean_at:
                    cleanup(self.home)
                    clean_at = now + 3600
                if now >= inspect_at or pending.exists():
                    hs = self.world.handshake()
                    key = (hs["pid"], hs["apiPort"])
                    if generation != key:
                        self.register(hs)
                        generation = key
                    if pending.exists():
                        job = pending.read_text(encoding="ascii").strip()
                        if JOB.fullmatch(job):
                            pending.unlink()
                            self.check(hs, job)
                    inspect_at = now + 10
                    last_error = None
            except Exception as exc:
                # A sleeping world can have an absent or stale handshake.
                generation = None
                if last_error != type(exc):
                    LOG.warning("Waiting for active world: %s", str(exc)[:200])
                last_error = type(exc)
                time.sleep(10)
            time.sleep(1)


def main():
    parser = argparse.ArgumentParser()
    for key in ("tools", "home", "java", "jar"):
        parser.add_argument("--" + key, required=True, type=Path)
    parser.add_argument("--unregister", action="store_true")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO)
    sys.path.insert(0, str(args.tools.resolve()))
    import world_client
    instance = Bridge(world_client, args.home, args.java, args.jar)
    if args.unregister:
        instance.call(world_client.handshake(),
                      "if(this.asdp) this.asdp.remove();sb.append('removed');")
    else:
        instance.run()


if __name__ == "__main__":
    main()
