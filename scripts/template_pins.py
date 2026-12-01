#!/usr/bin/env python3
"""Read or update the template pins in Template.kt.

    template_pins.py list
        One line per template: id repo branch commit sha256

    template_pins.py set REPO BRANCH COMMIT SHA256
        Repin every template built from REPO's BRANCH.
"""
import pathlib
import re
import sys

TEMPLATE_KT = pathlib.Path(__file__).resolve().parent.parent / \
    "composeApp/src/commonMain/kotlin/io/chornge/kmpli/Template.kt"

PIN = re.compile(
    r'id = "(?P<id>[^"]+)".*?'
    r'repo = "(?P<repo>[^"]+)",\s*'
    r'branch = "(?P<branch>[^"]+)",\s*'
    r'commit = "(?P<commit>[0-9a-f]{40})",\s*'
    r'sha256 = "(?P<sha256>[0-9a-f]{64})"',
    re.DOTALL,
)


def pins(source):
    found = [m.groupdict() for m in PIN.finditer(source)]
    if not found:
        sys.exit(f"no pins found in {TEMPLATE_KT}")
    return found


def main(argv):
    source = TEMPLATE_KT.read_text()
    if argv[:1] == ["list"]:
        for pin in pins(source):
            print(pin["id"], pin["repo"], pin["branch"], pin["commit"], pin["sha256"])
        return
    if len(argv) == 5 and argv[0] == "set":
        _, repo, branch, commit, sha256 = argv
        if not re.fullmatch(r"[0-9a-f]{40}", commit) or not re.fullmatch(r"[0-9a-f]{64}", sha256):
            sys.exit("commit must be 40 hex characters and sha256 64")
        block = re.compile(
            r'(repo = "' + re.escape(repo) + r'",\s*branch = "' + re.escape(branch) +
            r'",\s*commit = ")[0-9a-f]{40}(",\s*sha256 = ")[0-9a-f]{64}(")'
        )
        updated, count = block.subn(lambda m: m.group(1) + commit + m.group(2) + sha256 + m.group(3), source)
        if count == 0:
            sys.exit(f"no template is pinned to {repo} {branch}")
        TEMPLATE_KT.write_text(updated)
        return
    sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
