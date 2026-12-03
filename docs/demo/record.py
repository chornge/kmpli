#!/usr/bin/env python3
"""Record the session that demo.html replays, from the real kmpli binary.

Each scene runs the binary in a pseudo-terminal and keeps the exact bytes it prints, with their
timing, so the demo shows what the program does rather than a mock-up. The wizard scene answers
its prompts one key at a time, the way a person would.

Usage:  python3 docs/demo/record.py [path-to-binary]
"""
import fcntl
import json
import os
import pty
import select
import shlex
import shutil
import struct
import subprocess
import sys
import tempfile
import termios
import time

COLS, ROWS = 96, 19
SHOWN_DIR = "/Users/dev/code"
LONGEST_PAUSE = 2.5

DOWN, UP, ENTER = b"\x1b[B", b"\x1b[A", b"\r"


def typed(text, first=0.9, gap=0.11):
    return [(first if i == 0 else gap, ch.encode()) for i, ch in enumerate(text)]


WIZARD_KEYS = [
    (1.6, DOWN),
    (0.7, UP),
    (0.8, ENTER),
    (1.2, DOWN),
    (0.9, ENTER),
    *typed("MyApp"),
    (0.6, ENTER),
    (1.4, ENTER),
    (2.4, ENTER),
]

SCENES = [
    {"command": "kmpli", "keys": WIZARD_KEYS},
    {"command": 'kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios(swiftui),desktop"',
     "keys": [], "project": "MyApp"},
]


def run(binary, scene):
    workdir = tempfile.mkdtemp(prefix="kmpli-demo-")
    master, slave = pty.openpty()
    fcntl.ioctl(slave, termios.TIOCSWINSZ, struct.pack("HHHH", ROWS, COLS, 0, 0))
    env = dict(os.environ, TERM="xterm-256color", COLUMNS=str(COLS), LINES=str(ROWS))
    argv = [binary] + shlex.split(scene["command"])[1:]
    proc = subprocess.Popen(argv, stdin=slave, stdout=slave, stderr=slave, cwd=workdir, env=env, close_fds=True)
    os.close(slave)

    start = time.time()
    events = []

    def drain(until):
        while time.time() < until:
            ready, _, _ = select.select([master], [], [], 0.02)
            if not ready:
                if proc.poll() is not None:
                    return False
                continue
            try:
                data = os.read(master, 65536)
            except OSError:
                return False
            if not data:
                return False
            events.append([time.time() - start, data])
        return True

    for delay, keys in scene["keys"]:
        if not drain(time.time() + delay):
            break
        os.write(master, keys)
    drain(time.time() + 60)
    proc.wait(timeout=10)
    os.close(master)
    if proc.returncode != 0:
        sys.exit(f"`{scene['command']}` exited with {proc.returncode}")

    project = scene.get("project")
    folders = sorted(
        entry.name for entry in os.scandir(os.path.join(workdir, project))
        if entry.is_dir() and not entry.name.startswith(".")
    ) if project else None

    shown = []
    for path in (os.path.realpath(workdir), workdir):
        shown.append((path.encode(), SHOWN_DIR.encode()))
    clock, last = 0.0, 0.0
    replay = []
    for at, data in events:
        clock += min(at - last, LONGEST_PAUSE)
        last = at
        for real, fake in shown:
            data = data.replace(real, fake)
        replay.append([round(clock, 3), data.decode("utf-8", "replace")])
    shutil.rmtree(workdir, ignore_errors=True)

    result = {"command": scene["command"], "events": replay}
    if folders is not None:
        result["folders"] = folders
    return result


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    default = os.path.join(here, "..", "..", "composeApp", "build", "bin", "macosArm64", "releaseExecutable", "kmpli.kexe")
    if not os.path.exists(default):
        default = default.replace("macosArm64", "macosX64")
    binary = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else default)

    session = {"cols": COLS, "rows": ROWS, "scenes": [run(binary, scene) for scene in SCENES]}
    out = os.path.join(here, "session.js")
    with open(out, "w") as f:
        f.write("const SESSION = " + json.dumps(session, ensure_ascii=False, indent=1) + ";\n")
    for scene in session["scenes"]:
        print(f"{scene['command'][:40]:40}  {len(scene['events'])} chunks, {scene['events'][-1][0]:.1f}s")


if __name__ == "__main__":
    main()
