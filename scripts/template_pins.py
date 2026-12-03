#!/usr/bin/env python3
"""Read or update the template pins in Template.kt.

    template_pins.py list
        One line per template: id repo branch commit content-sha256

    template_pins.py set REPO BRANCH COMMIT CONTENT_SHA256
        Repin every template built from REPO's BRANCH.

    template_pins.py hash ZIP
        Print the content SHA-256 of the archive ZIP, or of standard input when ZIP is "-".
"""
import hashlib
import io
import pathlib
import re
import sys
import zipfile

TEMPLATE_KT = pathlib.Path(__file__).resolve().parent.parent / \
    "composeApp/src/commonMain/kotlin/io/chornge/kmpli/Template.kt"

PIN = re.compile(
    r'id = "(?P<id>[^"]+)".*?'
    r'repo = "(?P<repo>[^"]+)",\s*'
    r'branch = "(?P<branch>[^"]+)",\s*'
    r'commit = "(?P<commit>[0-9a-f]{40})",\s*'
    r'contentSha256 = "(?P<sha256>[0-9a-f]{64})"',
    re.DOTALL,
)

UTF8_NAME = 0x800
UNIX = 3
FILE_TYPE = 0xF000
DIRECTORY = 0x4000
SYMLINK = 0xA000


def safe_segments(name):
    if name.startswith("/") or any(c in name for c in "\\:\0\n"):
        return None
    segments = [s for s in name.split("/") if s not in ("", ".")]
    return None if ".." in segments else segments


def content_sha256(archive):
    """The SHA-256 of an archive's files, as Zip.contentSha256 in kmpli computes it.

    One line per regular file inside the top-level folder, "<SHA-256 of its content>  <path>\\n",
    sorted by the UTF-8 bytes of the path, then the SHA-256 of all the lines. Directories and
    symbolic links are left out.
    """
    lines = []
    with zipfile.ZipFile(io.BytesIO(archive)) as archive_zip:
        for info in archive_zip.infolist():
            encoding = "utf-8" if info.flag_bits & UTF8_NAME else "cp437"
            name = info.orig_filename.encode(encoding).decode("utf-8", errors="replace")
            mode = (info.external_attr >> 16) & 0xFFFF if info.create_system == UNIX else None
            if name.endswith("/") or (mode is not None and mode & FILE_TYPE in (DIRECTORY, SYMLINK)):
                continue
            segments = safe_segments(name)
            if segments is None or len(segments) < 2:
                sys.exit(f"{name!r} is not a file inside the archive's top-level folder")
            path = "/".join(segments[1:])
            digest = hashlib.sha256(archive_zip.read(info)).hexdigest()
            lines.append((path.encode("utf-8"), f"{digest}  {path}\n"))
    lines.sort(key=lambda line: line[0])
    return hashlib.sha256("".join(text for _, text in lines).encode("utf-8")).hexdigest()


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
            r'",\s*commit = ")[0-9a-f]{40}(",\s*contentSha256 = ")[0-9a-f]{64}(")'
        )
        updated, count = block.subn(lambda m: m.group(1) + commit + m.group(2) + sha256 + m.group(3), source)
        if count == 0:
            sys.exit(f"no template is pinned to {repo} {branch}")
        TEMPLATE_KT.write_text(updated)
        return
    if len(argv) == 2 and argv[0] == "hash":
        data = sys.stdin.buffer.read() if argv[1] == "-" else pathlib.Path(argv[1]).read_bytes()
        try:
            print(content_sha256(data))
        except zipfile.BadZipFile as error:
            sys.exit(f"not a usable zip archive: {error}")
        return
    sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
