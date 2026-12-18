"""Offline regression tests. Run python -B tools/test_develop_sync.py."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import develop_sync as sync


class SelectionTests(unittest.TestCase):
    def test_open_same_repo_non_drafts_in_number_order(self):
        def pr(number, repo="team/test", base="main", ref="change", state="open", draft=False):
            return dict(number=number, state=state, draft=draft, base=dict(ref=base),
                        head=dict(repo=dict(full_name=repo), ref=ref, sha=f"{number:040x}"))

        pulls = [pr(9), pr(2, repo="fork/test"), pr(3, base="other"), pr(4, ref="develop"),
                 pr(5, state="closed"), pr(6, draft=True), pr(7, draft=None), pr(1)]
        self.assertEqual(list(sync.eligible("team/test", pulls)), [1, 9])
        pulls[0]["head"]["sha"] = "--upload-pack"
        with self.assertRaises(RuntimeError):
            sync.eligible("team/test", pulls)


class OfflineTests(unittest.TestCase):
    """Local Git remote, API snapshot supplied by the test. No shared Git refs."""

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(tmp.name)
        env = patch.dict(os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1",
                         GIT_CONFIG_COUNT="0", GITHUB_STEP_SUMMARY=str(Path("summary").absolute()))
        env.start()
        self.addCleanup(env.stop)
        for key in ("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE",
                    "GIT_AUTHOR_NAME", "GIT_AUTHOR_EMAIL", "GIT_COMMITTER_NAME", "GIT_COMMITTER_EMAIL"):
            os.environ.pop(key, None)
        self.remote = str(Path("origin.git").absolute())
        sync.git("init", "-q", "--bare", "-b", "main", self.remote)
        self.base = self.make_commit(sync.MAIN, None, "assets/a", "base")
        self.origin("update-ref", sync.DEVELOP, self.base)
        anchor = patch.object(sync, "INITIAL", self.base)
        anchor.start()
        self.addCleanup(anchor.stop)
        self.round = 0

    def origin(self, *args):
        return sync.git("--git-dir", self.remote, *args)

    def make_commit(self, ref, parent, path, data):
        self.origin("read-tree", parent or "--empty")
        blob = subprocess.check_output(["git", "--git-dir", self.remote, "hash-object", "-w", "--stdin"],
                                       input=data.encode()).decode().strip()
        self.origin("update-index", "--add", "--cacheinfo", f"100644,{blob},{path}")
        tree = self.origin("write-tree")
        parents = ["-p", parent] if parent else []
        sha = self.origin("-c", "user.name=person", "-c", "user.email=person@example.org",
                          "commit-tree", tree, *parents, "-m", data)
        self.origin("update-ref", ref, sha)
        return sha

    def run_once(self, heads):
        self.round += 1
        dest = Path(self.remote).parent / f"job-{self.round}.git"
        sync.git("clone", "-q", "--bare", "--single-branch", "--branch", "main", self.remote, str(dest))
        os.chdir(dest)
        return sync.sync(heads if callable(heads) else lambda: heads)

    def test_conflicts_workflow_guard_rebuild_and_new_main(self):
        heads = {n: self.make_commit(f"refs/pull/{n}/head", self.base, path, text)
                 for n, path, text in [(1, "assets/a", "ok"), (2, "assets/a", "conflict"),
                                       (3, "assets/b", "next"), (4, ".github/workflows/x.yml", "unsafe")]}
        first = self.run_once(heads)
        self.assertEqual(self.origin("show", "develop:assets/a"), "ok")
        self.assertEqual(self.origin("show", "develop:assets/b"), "next")
        self.assertEqual(self.origin("ls-tree", "develop", ".github"), "")
        self.assertEqual(self.origin("rev-parse", "main"), self.base)
        self.assertEqual(self.origin("show", "-s", "--format=%P", first), self.base)
        self.assertEqual(self.origin("rev-parse", "refs/pull/1/head"), heads[1])
        summary = Path(os.environ["GITHUB_STEP_SUMMARY"]).read_text(encoding="utf8")
        self.assertIn("跳过 PR #2", summary)
        self.assertIn("assets/a", summary)
        self.assertIn("跳过 PR #4", summary)
        self.assertEqual(first, self.run_once(heads))
        # PR #1 is now closed, #3 converted to draft. #2 can merge.
        new_main = self.make_commit(sync.MAIN, self.base, "assets/c", "main update")
        second = self.run_once({2: heads[2]})
        self.assertEqual(self.origin("show", "develop:assets/a"), "conflict")
        self.assertEqual(self.origin("ls-tree", "develop", "assets/b"), "")
        self.assertEqual(self.origin("show", "develop:assets/c"), "main update")
        self.assertEqual(self.origin("show", "-s", "--format=%P", second), f"{first} {new_main}")
        last = self.run_once({})
        self.assertEqual(self.origin("rev-parse", "develop^{tree}"), self.origin("rev-parse", "main^{tree}"))
        self.assertEqual(last, self.run_once({}))

    def test_manual_push_is_preserved(self):
        tip = self.make_commit(sync.DEVELOP, self.base, "assets/a", "manual")
        with self.assertRaisesRegex(RuntimeError, "Unrecognized"):
            self.run_once({})
        self.assertEqual(self.origin("rev-parse", "develop"), tip)

    def test_head_races_and_exact_lease(self):
        sha = self.make_commit("refs/pull/1/head", self.base, "assets/a", "change")
        with self.assertRaisesRegex(RuntimeError, "changed during fetch"):
            self.run_once({1: self.base})
        queries = iter([{1: sha}, {}])
        with self.assertRaisesRegex(RuntimeError, "PR set changed"):
            self.run_once(lambda: next(queries))
        self.assertEqual(self.origin("rev-parse", "develop"), self.base)
        calls = []

        def race():
            if calls:
                calls.append(self.make_commit(sync.DEVELOP, self.base, "assets/a", "concurrent"))
            else:
                calls.append(None)
            return {1: sha}

        with self.assertRaisesRegex(RuntimeError, "git push"):
            self.run_once(race)
        self.assertEqual(self.origin("rev-parse", "develop"), calls[-1])


if __name__ == "__main__":
    unittest.main()
