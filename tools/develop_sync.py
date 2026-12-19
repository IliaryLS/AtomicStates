"""Build one develop snapshot in the Actions job's disposable bare clone.

Only main supplies executable code. PRs are fetched as Git objects and their
heads never become parents of the published snapshot. Requires Git >= 2.38.
"""
import json
import os
import re
import subprocess
from pathlib import Path
from urllib.parse import quote

INITIAL = "83f30144c248cff7daee0b12dd9f226de61d089b"
MAIN = "refs/heads/main"
DEVELOP = "refs/heads/develop"
BOT = "github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>"
SUBJECT = "AtomicStates automatic develop snapshot from "


def command(*args, allowed=(0,)):
    result = subprocess.run(args, capture_output=True, encoding="utf-8", errors="replace")
    if result.returncode not in allowed:
        # Never emit raw messages containing PR-controlled paths as Actions commands.
        detail = quote(result.stderr[:500])
        raise RuntimeError(f"{args[0]} {args[1]} exited {result.returncode} ({detail})")
    return result


def git(*args):
    return command("git", *args).stdout.strip()


def report(line):
    print(line, flush=True)
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as stream:
            stream.write(line + "\n\n")


def eligible(repo, pulls):
    heads = {}
    for pr in pulls:
        head = pr["head"]
        if (pr["state"] != "open" or pr.get("draft") is not False
                or pr["base"]["ref"] != "main" or head["ref"] in ("main", "develop")
                or (head.get("repo") or {}).get("full_name") != repo):
            continue
        number, sha = pr["number"], head["sha"]
        if (type(number) is not int or number <= 0 or number in heads
                or not re.fullmatch("[0-9a-f]{40}", sha)):
            raise RuntimeError("Invalid or duplicate PR head. Retry the workflow.")
        heads[number] = sha
    return dict(sorted(heads.items()))


def github_heads():
    repo = os.environ["GITHUB_REPOSITORY"]
    url = f"repos/{repo}/pulls?state=open&base=main&sort=created&direction=asc&per_page=100"
    pages = json.loads(command("gh", "api", "--paginate", "--slurp", url).stdout)
    return eligible(repo, (pr for page in pages for pr in page))


def check_managed(tip):
    """Refuse human commits or a force-pushed history with a different root."""
    fmt = "%P%x00%an <%ae>%x00%cn <%ce>%x00%s"
    history = git("log", "--first-parent", f"--format={fmt}", f"{INITIAL}..{tip}")
    for line in history.splitlines():
        parents, author, committer, subject = line.split("\0")
        base = subject.removeprefix(SUBJECT)
        if (author != BOT or committer != BOT or not subject.startswith(SUBJECT)
                or not re.fullmatch("[0-9a-f]{40}", base)
                or parents not in (base, parents.split(" ")[0] + " " + base)):
            raise RuntimeError("Unrecognized develop commit. Inspect the branch manually.")
        tip = parents.split()[0]
    if tip != INITIAL:
        raise RuntimeError("Unexpected develop history. Inspect the branch manually.")


def commit(tree, previous, other, message):
    name, email = BOT[:-1].split(" <")
    parents = ["-p", previous]
    if previous != other:
        parents.extend(["-p", other])
    return git("-c", f"user.name={name}", "-c", f"user.email={email}",
               "commit-tree", tree, *parents, "-m", message)


def integrate(base, heads):
    candidate = base
    accepted = []
    for number, sha in heads.items():
        label = f"PR #{number} @ {sha}"
        merged = command("git", "merge-tree", "--write-tree", "--name-only", "-z",
                         candidate, sha, allowed=(0, 1))
        tree, *paths = merged.stdout.split("\0\0", 1)[0].split("\0")
        if merged.returncode:
            report(f"跳过 {label}，冲突文件 " + ", ".join(quote(p) for p in paths))
            continue
        # A PR must not introduce runnable workflows into the integration branch.
        if command("git", "diff-tree", "--quiet", base, tree, "--",
                   ".github/workflows", allowed=(0, 1)).returncode:
            report(f"跳过 {label}，工作流变更需先在 main 审核")
            continue
        # Preserve the merge bases for later PRs only inside this throwaway clone.
        candidate = commit(tree, candidate, sha, label)
        accepted.append(label)
        report(f"已集成 {label}")
    return git("rev-parse", candidate + "^{tree}"), accepted


def sync(get_heads=github_heads):
    base = git("rev-parse", MAIN)
    report(f"## develop 集成基线 {base}")
    heads = get_heads()
    git("fetch", "--quiet", "--no-tags", "origin", f"{DEVELOP}:refs/sync/develop",
        *(f"refs/pull/{n}/head:refs/sync/pr/{n}" for n in heads))
    old = git("rev-parse", "refs/sync/develop")
    check_managed(old)
    for number, sha in heads.items():
        if git("rev-parse", f"refs/sync/pr/{number}") != sha:
            raise RuntimeError(f"PR #{number} changed during fetch. Retry the workflow.")

    tree, accepted = integrate(base, heads)
    message = SUBJECT + base
    if accepted:
        message += "\n\n" + "\n".join(accepted)
    if (tree == git("rev-parse", old + "^{tree}")
            and (old == base or git("show", "-s", "--format=%B", old) == message)):
        report(f"内容未变，保留 develop {old}")
        return old

    snapshot = commit(tree, old, base, message)
    current = {ref: sha for sha, ref in
               (line.split() for line in git("ls-remote", "--refs", "origin", MAIN, DEVELOP).splitlines())}
    if current != {MAIN: base, DEVELOP: old} or get_heads() != heads:
        raise RuntimeError("Branch or PR set changed. Retry the workflow.")
    # The old tip is always the first parent. The exact lease also detects rewinds.
    git("push", "--quiet", f"--force-with-lease={DEVELOP}:{old}",
        "origin", f"{snapshot}:{DEVELOP}")
    report(f"已更新 develop {snapshot}，集成 {len(accepted)} 个 PR")
    return snapshot


if __name__ == "__main__":
    sync()
