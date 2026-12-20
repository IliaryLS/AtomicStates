"""Build the bilingual cue sheet embedded in the tutorial world processor."""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/tutorial-story-wp.mlog"
DIALOGUE = ROOT / "tools/tutorial/dialogue.json"
BEGIN = "# BEGIN dialogue"
END = "# END dialogue"
FACES = ["常", "笑", "疑", "工"]


def render(data):
    # Each cue is exactly three instructions so any scene can be replayed directly.
    code, offsets = [], {}
    for key, page in data.items():
        if not page or not 1 <= len(page) <= 5:
            raise ValueError(key)
        offsets[key] = len(code) // 3
        for index, (face, target, zh, en) in enumerate(page):
            if any(not text or len(text) >= 80 or text.count("\n") > 1 or
                   any(ch in text for ch in ['"', "\\", "\r", "\t"]) for text in (zh, en)):
                raise ValueError(f"Invalid dialogue at {key}/{index}")
            # Low digit stores portrait and final-line flag. Half-tile coordinates
            # align with even-sized blocks. No pin = 0, the moving MCV = 1.
            point = 0
            if target == "车":
                point = 1
            elif target is not None:
                x, y = target
                if not (0 < x < 512 and 0 < y < 384 and x*2 == int(x*2) and y*2 == int(y*2)):
                    raise ValueError(target)
                point = int(x*2)*1000 + int(y*2)
            last = index == len(page)-1 and key not in ("lit", "pen")
            cue = 10*point + FACES.index(face) + 4*last
            quote = lambda s: json.dumps(s, ensure_ascii=False)
            code += [f"set cue {cue}", f"select line equal english 1 {quote(en)} {quote(zh)}", "jump speak always 0 0"]
    # Select the first cue, then apply local variants without changing scene IDs.
    numeric = sorted(int(key) for key in offsets if key.isdecimal())
    if numeric != list(range(len(numeric))) or len(numeric) > 53 or len(code) > 300:
        raise ValueError("Expected consecutive scene IDs 0..52 and at most 100 rows")
    if any(len(data[k]) != n for k, n in {"2": 2, "7": 3, "16": 1, "28": 3, "29": 3, "lit": 1,
                                         "keepsake": 2, "touch": 1, "pen": 2}.items()):
        raise ValueError("Changed the length of a scene with alternate lines")
    starts = [offsets[str(i)] for i in numeric]
    tens = "".join(str(i//10) for i in starts)
    units = "".join(str(i%10) for i in starts)
    table = [
        "# 场景号索引两串十进制数字。read 取字符码，按 '0' = 48 还原首句行号。",
        f'read tens "{tens}" scene',
        f'read units "{units}" scene',
        "op sub tens tens 48",
        "op sub units units 48",
        "op mul row tens 10",
        "op add row row units",
        "op add row row beat",
        "jump platformLine equal knewReef 0",
        f"select row equal row {offsets['2']} {offsets['lit']} row",
        f"select row equal row {offsets['7']+1} {offsets['keepsake']} row",
        f"select row equal row {offsets['7']+2} {offsets['keepsake']+1} row",
        "jump platformLine equal penStory 0",
        f"select row equal row {offsets['28']+1} {offsets['pen']} row",
        f"select row equal row {offsets['29']} {offsets['pen']+1} row",
        "platformLine:",
        "jump emit equal @clientMobile 0",
        f"select row equal scene 16 {offsets['touch']} row",
        "emit:",
        "op mul offset row 3",
        "op add @counter @counter offset",
    ]
    for key, start in offsets.items():
        table.append(f"# {key}")
        table += code[3*start:3*(start+len(data[key]))]
    return "\n".join(table)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    opts = parser.parse_args()
    data = json.loads(DIALOGUE.read_text(encoding="utf8"))
    text = SCRIPT.read_text(encoding="utf8")
    before, after = text.split(BEGIN)
    _, after = after.split(END)
    replacement = before + BEGIN + "\n" + render(data) + "\n" + END + after
    ops = [s for s in replacement.splitlines() if s and not s.startswith("#") and not s.endswith(":")]
    print(f"{sum(map(len, data.values()))} cues, {len(ops)} instructions")
    if len(ops) > 1000:
        raise SystemExit("Exceeds Mindustry instruction limit")
    if opts.check:
        if text != replacement:
            raise SystemExit("Run python tools/tutorial_dialogue.py to regenerate the embedded dialogue")
    elif text != replacement:
        SCRIPT.write_text(replacement, encoding="utf8", newline="\n")


if __name__ == "__main__":
    main()
