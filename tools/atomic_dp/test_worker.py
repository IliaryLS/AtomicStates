"""Service state transitions with a fake game and no network."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from tools.atomic_dp import worker


class Game:
    def __init__(self):
        self.requests = []
        self.saved = True

    def call(self, req, timeout, hs):
        assert hs == {"pid": 1}
        args = json.loads("[" + req["code"].removeprefix("sb.append(this.asdp.rpc(").removesuffix("));") + "]")
        self.requests.append(args)
        return {"ok": True, "lines": [{"take": "develop", "snapshot": "saved" if self.saved else "expired",
                                      "ready": "ready", "unchanged": "unchanged", "fail": "failed"}[args[0]]]}


class TestBridge(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name)
        self.world = Game()
        self.task = worker.Bridge(self.world, self.path, self.path, self.path)
        self.job = "0" * 32

    def drive(self, changed=1, error=None):
        with patch.object(worker.source, "fetch", return_value="a"*40) as fetch, \
                patch.object(worker.assemble, "prepare", return_value={"added": 0, "changed": changed}), \
                patch.object(worker, "preflight", side_effect=error) as verify:
            self.task.check({"pid": 1}, self.job)
        fetch.assert_called_once_with("develop", self.path/self.job/"content.zip")
        return verify

    def test_pins_commit_and_never_applies(self):
        self.drive().assert_called_once()
        self.assertEqual([r[0] for r in self.world.requests], ["take", "snapshot", "ready"])
        self.assertEqual(self.world.requests[-1][2]["sha"], "a"*40)

    def test_failed_load_does_not_offer_confirm(self):
        with self.assertLogs("atomic-dp", level="ERROR"):
            self.drive(error=RuntimeError("load rejected"))
        self.assertEqual([r[0] for r in self.world.requests], ["take", "snapshot", "fail"])

    def test_noop_and_cancel(self):
        self.drive(changed=0)
        self.assertEqual(self.world.requests[-1][0], "unchanged")
        self.job = "1" * 32
        self.world.saved = False
        self.drive().assert_not_called()
        self.assertEqual(self.world.requests[-1][0], "snapshot")

    def test_never_accepts_path_as_job(self):
        self.task.check({"pid": 1}, "../123")
        self.assertEqual(self.world.requests, [])

    def test_backup_survives_cleanup(self):
        folder = self.path / self.job
        folder.mkdir()
        backup = folder / "before.msav"
        backup.write_bytes(b"world")
        with patch.object(worker.time, "time", return_value=folder.stat().st_mtime + 90000):
            worker.cleanup(self.path)
        self.assertEqual(backup.read_bytes(), b"world")
