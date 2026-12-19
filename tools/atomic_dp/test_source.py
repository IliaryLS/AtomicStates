"""Offline tests. No credentials or GitHub access required."""
import hashlib
import io
import json
from pathlib import Path
import stat
import unittest
from unittest.mock import patch
import zipfile

if __package__:
    from . import source
else:
    import source


SHA = "0123456789abcdef" * 2 + "01234567"
ROOT = f"AtomicStates-{SHA}/"
BASE = {"assets/" + name: b"{}" for name in source.REQUIRED}
PNG = (Path(__file__).resolve().parents[2] / "assets/sprites/therap.png").read_bytes()


def snapshot(files=None, *, prefix=ROOT, link=None):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for key, data in {**BASE, **(files or {})}.items():
            entry = zipfile.ZipInfo(prefix + key)
            if key == link:
                entry.external_attr = (stat.S_IFLNK | 0o777) << 16
            z.writestr(entry, data)
    return buf.getvalue()


def unpack(data):
    with zipfile.ZipFile(io.BytesIO(data)) as dp:
        return {name: dp.read(name) for name in dp.namelist()}


class SourceTests(unittest.TestCase):
    def test_assets_and_paths(self):
        archive = snapshot({"assets/sprites/blocks/environment/ore.png": PNG,
                            "assets/bundles/bundle_zh_CN.properties": "key=中文".encode(),
                            "scripts/code.mlog": b"end", "README.md": b"ignore"})
        dp = source.build(archive, SHA)
        self.assertEqual(dp, source.build(archive, SHA))
        entries = unpack(dp)
        self.assertEqual(len(entries), len(BASE) + 2)
        self.assertEqual(entries["sprites/blocks/environment/ore.png"], PNG)

    def test_archive_integrity(self):
        p = "assets/sprites/link.png"
        for archive in [b"not a zip", snapshot(prefix="other/"), snapshot({p: PNG}, link=p),
                        snapshot({p: PNG, p.upper().replace("ASSETS", "assets"): PNG}),
                        snapshot({"assets/../README": b"no"}), snapshot({"assets//x": b"no"}),
                        snapshot({"assets/content/units/a.json": b"{"}),
                        snapshot({"assets/sprites/x.png": PNG}).replace(b"sprites/x", b"sprites\\x")]:
            with self.assertRaises(ValueError):
                source.build(archive, SHA)
        with patch.object(source, "MAX_ASSETS", 2):
            with self.assertRaises(ValueError):
                source.build(snapshot(), SHA)

    def test_resource_validation(self):
        for path in ["sprites/../x.png", "content/units/../../a.json", "content/nothing/a.json",
                     "scripts/game.js", "patches/post.py", "sprites/foo.json", "sounds/x.mp3"]:
            with self.assertRaises(ValueError):
                source.validate(path, b"{}")
        for data in [b"[]", b'{"a":NaN}', b'{"a":1e999}', b'{"a":1,"a":2}', b"\xff"]:
            with self.assertRaises(ValueError):
                source.validate("content/units/example.json", data)
        for data in [PNG[:32], PNG[:-4], PNG[:-1] + b"x"]:
            with self.assertRaises(ValueError):
                source.validate("sprites/example.png", data)

    def test_therap_refresh_is_conditional_and_hash_checked(self):
        name = "therap.png"
        target = "sprites/generated/unit_test/" + name
        def checksum(data):
            return hashlib.sha256(data).hexdigest()

        fresh = (Path(__file__).resolve().parents[2] / "assets/sprites/therap-leg.png").read_bytes()
        hashes = (checksum(PNG), checksum(PNG), checksum(fresh))
        with patch.dict(source.THERAP, {name: hashes}):
            for src, cached in [(fresh, PNG), (PNG, fresh)]:
                archive = snapshot({"assets/sprites/" + name: src, "assets/" + target: cached})
                self.assertEqual(unpack(source.build(archive, SHA))[target], cached)
            archive = snapshot({"assets/sprites/" + name: PNG, "assets/" + target: PNG})
            with self.assertRaises(ValueError):
                source.build(archive, SHA, {name: PNG})
            self.assertEqual(unpack(source.build(archive, SHA, {name: fresh}))[target], fresh)

    @patch.object(source, "_download")
    def test_only_trusted_branches_and_pinned_revisions(self, download):
        for branch in ("HEAD", "main?x", "https://example.org", "refs/heads/main"):
            with self.assertRaises(ValueError):
                source.fetch(branch, Path("unused"))
        download.assert_not_called()
        download.return_value = b'{"sha":"../bad"}'
        with self.assertRaises(ValueError):
            source.fetch("main", Path("unused"))
        self.assertEqual(download.call_count, 1)
        download.side_effect = [json.dumps({"sha": SHA}).encode(), b"bad ZIP"]
        with self.assertRaises(ValueError):
            source.fetch("develop", Path("unused"))
        self.assertEqual(download.call_args.args[0],
                         f"https://codeload.github.com/IliaryLS/AtomicStates/zip/{SHA}")


if __name__ == "__main__":
    unittest.main()
