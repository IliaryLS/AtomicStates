"""Approved loops shared by AudioLite and Lite. Only the offline export step needs FFmpeg."""
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import zipfile


ROOT = Path(__file__).resolve().parents[1]
MASTERS = ROOT / "audio" / "issue-181"
LITE = MASTERS / "lite"
LOOPS = {
    "as-annealing.ogg": "03-annealing.wav",
    "as-mantle-drill.ogg": "07-mantle-drill.wav",
    "as-quench.ogg": "08-quench.wav",
    "as-reactor.ogg": "09-reactor.wav",
    "as-cutstream.ogg": "14-cutstream.wav",
    "as-stirling.ogg": "15-stirling.wav",
}


def replacements(pack):
    """Match the standard pack first, then require identical sound bytes in each map."""
    index = json.loads((LITE / "sha256.json").read_text(encoding="utf-8"))
    result = {}
    with zipfile.ZipFile(pack) as archive:
        for name in LOOPS:
            path = "sounds/" + name
            if path not in archive.namelist():
                continue
            original = archive.read(path)
            if sha256(original).hexdigest() != index[name]["original"]:
                continue  # Different revision or a custom sound with the same path.
            encoded = (LITE / name).read_bytes()
            if sha256(encoded).hexdigest() != index[name]["lite"] or len(encoded) >= len(original):
                raise ValueError(f"invalid Lite loop: {name}")
            result[name, original] = encoded
    return result


def export():
    """Rebuild the checked-in variants from PCM masters, never transcode the DP OGGs."""
    clips = {}
    index = {}
    for name, source in LOOPS.items():
        master = MASTERS / source
        original = (ROOT / "assets" / "sounds" / name).read_bytes()
        # At q0 the sustained jet measures 1.1 LU louder than its 32 kHz counterpart.
        gain = ["-af", "volume=-1dB"] if name == "as-cutstream.ogg" else []
        encoded = subprocess.check_output([
            "ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", str(master),
            "-fflags", "+bitexact", "-flags:a", "+bitexact", "-map_metadata", "-1",
            *gain, "-ar", "24000", "-ac", "1", "-c:a", "libvorbis", "-q:a", "0",
            "-f", "ogg", "pipe:1",
        ])
        if not encoded.startswith(b"OggS") or len(encoded) >= len(original):
            raise ValueError(f"failed to shrink {name}")
        clips[name] = encoded
        index[name] = {
            "master": sha256(master.read_bytes()).hexdigest(),
            "original": sha256(original).hexdigest(),
            "lite": sha256(encoded).hexdigest(),
        }
    LITE.mkdir(exist_ok=True)
    for name, data in clips.items():
        (LITE / name).write_bytes(data)
    (LITE / "sha256.json").write_bytes((json.dumps(index, indent=2) + "\n").encode("utf-8"))


if __name__ == "__main__":
    export()
