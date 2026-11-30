"""Check tracked paths, text and commit messages against publication naming policy."""
from pathlib import Path
import argparse
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
TERMS = [
    "".join(map(chr, points))
    for points in (
        (119, 97, 107, 101, 117, 112),
        (36870, 21521),
        (21453, 32534, 35793),
    )
]

def git(*args):
    result = subprocess.run(["git", *args], cwd=ROOT, capture_output=True)
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    return result.stdout

def blocked(value):
    return any(term in value.casefold() for term in TERMS)

def safe(value):
    for term in TERMS:
        import re
        value = re.sub(re.escape(term), "[restricted]", value, flags=re.I)
    return value

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--history", action="store_true", help="Audit every reachable revision; requires full history")
    args = parser.parse_args()
    if args.history and git("rev-parse", "--is-shallow-repository").strip() == b"true":
        parser.error("Historical checks require a full clone")
    revisions = git("rev-list", "--all").decode().splitlines() if args.history else ["HEAD"]
    failures = []
    seen = set()
    for revision in revisions:
        if blocked(git("show", "-s", "--format=%B", revision).decode("utf-8", errors="replace")):
            failures.append(revision[:12] + " commit message")
        if args.history:
            entries = git("ls-tree", "-rz", revision).split(b"\0")
            files = []
            for entry in entries:
                if not entry: continue
                metadata, name = entry.split(b"\t", 1)
                if metadata.split()[1] == b"blob":
                    files.append((name.decode("utf-8"), metadata.split()[2].decode()))
        else:
            files = [(x.decode("utf-8"), None) for x in git("ls-files", "-z", "--cached", "--others", "--exclude-standard").split(b"\0") if x]
        for name, blob in files:
            if blocked(name): failures.append(revision[:12] + " path " + safe(name))
            if blob and blob in seen: continue
            if blob: seen.add(blob)
            data = git("cat-file", "blob", blob) if blob else (ROOT / name).read_bytes()
            if b"\0" in data: continue
            try: text = data.decode("utf-8")
            except UnicodeDecodeError: continue
            for number, line in enumerate(text.splitlines(), 1):
                if blocked(line): failures.append(revision[:12] + " " + safe(name) + ":" + str(number))
    if failures:
        print("Publication naming check failed:", file=sys.stderr)
        for item in sorted(set(failures)): print(item, file=sys.stderr)
        return 1
    print("Publication naming check passed" + (" for full reachable history" if args.history else " for current files"))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
