[![Build](https://github.com/chornge/kmpli/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/chornge/kmpli/actions/workflows/build.yml)
![Downloads](https://img.shields.io/github/downloads/chornge/kmpli/total)

# Kmpli

Pronounced `"Comply"`

Generate Kotlin and Compose Multiplatform projects from your terminal.

A single native binary: no IDE, no browser, no JVM.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/kmpli-dark.gif">
    <img src="docs/kmpli-light.gif" width="820" alt="Two terminal sessions. In the first, kmpli's wizard picks the native-ui template, takes the name MyApp, accepts the suggested package, and creates the project. In the second, one kmpli command with --name, --pid and --platforms creates MyApp for Android, iOS with SwiftUI, and desktop, and its androidApp, iosApp, desktopApp, sharedUI and sharedLogic folders are listed.">
  </picture>
</p>

## Why a CLI

[kmp.jetbrains.com](https://kmp.jetbrains.com) is the usual way to start a Kotlin Multiplatform
project, and it works well for a person clicking through it once. kmpli covers what a web form
cannot:

- **Scripting and CI.** Generate a project inside a pipeline, a Makefile, or a setup script. Errors
  go to stderr with a distinct exit code, and nothing is written unless generation succeeds.
- **Reproducible templates.** Every `--template` is pinned to an exact upstream commit and checked
  against a SHA-256 of its files before it is used, so the same command produces the same project
  until a new kmpli release moves the pin. `--platforms` projects come from JetBrains' live
  wizard, so they follow whatever kmp.jetbrains.com generates that day.
- **Offline once cached.** `kmpli --prefetch` stores every pinned template, and `--offline`
  generates from that cache without touching the network.
- **Staying in the terminal.** An interactive wizard is also available.

Cloning a template repository, or downloading its archive with curl, gets you its code as
upstream left it. The app templates use `com.jetbrains.kmpapp` everywhere and a Compose resource
package named after the template. The Gradle ones also have an iOS bundle ID named after the
template, and a `template-cleanup.yml` workflow that deletes `LICENSE` and `.github` on your first
push to `main`. The library template uses `io.github.kotlin.fibonacci`. kmpli renames all of that
to your project, removes the template repository's own scaffolding, keeps links to upstream
intact, and can commit the result with `--git`. See
[What kmpli changes in a template](#what-kmpli-changes-in-a-template).

The article
[Beyond "Clone and Rename": A Terminal Alternative to the KMP Wizard](https://blog.watermelonkode.com/beyond-clone-and-rename-a-terminal-alternative-to-the-kmp-wizard-f85f14c1ffbf)
explains why kmpli is written in Kotlin/Native and the problems that took the most work to get
right.

## Quick Start

Install it:

```bash
curl -fsSL https://raw.githubusercontent.com/chornge/kmpli/main/install.sh | bash
```

On Linux, `ca-certificates` needs to be present; see [Prerequisites](#prerequisites). macOS and
Windows need nothing.

Then run it:

```bash
kmpli
```

Running `kmpli` with no arguments opens the wizard shown above. Or skip it entirely:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios(swiftui),desktop"
```

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="library"
```

## Built with kmpli

- **[Halotap](https://github.com/chornge/halotap)**, a personal-safety app for Wear OS and Apple
  Watch, started from `kmpli --platforms="android,ios(swiftui)"`. Its Wear OS and watchOS apps
  were added to that project afterwards.
- **[kmpeer](https://github.com/chornge/kmpeer)**, a Kotlin Multiplatform library on Maven Central
  for phone-to-watch sync on Wear OS and Apple Watch. Its first commit is the unedited output of
  `kmpli --name="kmpeer" --pid="io.github.chornge.kmpeer" --template="library" --git`, and its code
  and history were merged in after that.

## Supported Platforms

| OS | Architecture |
| --- | --- |
| macOS | arm64 (Apple Silicon) |
| macOS | x86_64 (Intel) |
| Linux | x86_64 |
| Linux | aarch64 / arm64 |
| Windows | x86_64 |

Every release publishes a binary for each row. The Linux aarch64 binary is cross-compiled
from an x86_64 host, because Kotlin/Native publishes no linux-aarch64 host compiler.

## Installation

### Prerequisites

kmpli links curl and its TLS library statically and unpacks archives itself, so none of curl,
OpenSSL or unzip has to be installed to run it. What it does need:

- **A certificate store on Linux.** `ca-certificates` provides it. Without one, every download
  fails verification, because the bundled TLS library has no trust store of its own. macOS and
  Windows read theirs from the OS and need nothing.
- **`curl`, for the macOS and Linux launcher only.** The launcher downloads the binary with it,
  and `install.sh` uses curl or wget. macOS ships curl. On Windows the installer and launcher use
  PowerShell and need nothing.
- **`git`, for `--git` only**, with `user.name` and `user.email` set, since it commits.

macOS and Windows need nothing installed. On Debian or Ubuntu:

```bash
sudo apt-get install -y ca-certificates curl
```

### Homebrew (macOS and Linux)

```bash
brew tap chornge/kmpli https://github.com/chornge/kmpli
```

```bash
brew install kmpli
```

### Scoop (Windows)

```powershell
scoop bucket add kmpli https://github.com/chornge/kmpli
```

```powershell
scoop install kmpli
```

### Docker

Nothing to install. The image is published for `linux/amd64` and `linux/arm64`, which covers
Docker on macOS and Windows hosts too, since those run Linux containers. The commands below are
for a POSIX shell; on Windows, run them from WSL or Git Bash:

```bash
docker run --rm -v "$PWD:/out" --user "$(id -u):$(id -g)" \
  ghcr.io/chornge/kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios"
```

`-v "$PWD:/out"` is where the project lands, because generation writes to the working directory
and `/out` is the image's. `--user` makes the result yours: everything in a container runs 
as root otherwise, so the project would arrive root-owned.

The image has no `git`, so `--git` is refused there; run `git init` on the host instead.

The entrypoint is `kmpli` itself, so flags pass straight through and `--help` works as usual.
For the wizard, attach a terminal and pass no arguments:

```bash
docker run --rm -it -v "$PWD:/out" --user "$(id -u):$(id -g)" ghcr.io/chornge/kmpli
```

Without `-it` there is no terminal for the wizard to read from, so kmpli reports that and exits
non-zero rather than printing a prompt and claiming success.

### Install script

macOS and Linux:

```bash
curl -fsSL https://raw.githubusercontent.com/chornge/kmpli/main/install.sh | bash
```

Windows:

```powershell
irm https://raw.githubusercontent.com/chornge/kmpli/main/install.ps1 | iex
```

The installer puts a small launcher script on your PATH: `/usr/local/bin/kmpli` on macOS and
Linux (asking for `sudo` only if that directory is not writable; set `KMPLI_INSTALL_DIR` to
install elsewhere, such as `~/.local/bin`), and `%USERPROFILE%\.kmpli` on Windows, which it adds
to your user PATH. On first run the launcher downloads the latest release's binary for your
platform, checks it against that release's `SHA256SUMS`, and refuses to run it if they differ.
It keeps using that version until you run `kmpli --update`; see [Updating](#updating).

The installer always downloads the launcher from this repository. It never copies one from the
current directory, so running it from a clone installs the same launcher. To run a binary you
built yourself, see [Building from Source](#building-from-source-optional).

## Updating

| Installed with | Update with |
| --- | --- |
| Install script | `kmpli --update` |
| Homebrew | `brew upgrade kmpli` |
| Scoop | `scoop update kmpli` |
| Docker | `docker pull ghcr.io/chornge/kmpli` |

`kmpli --update` through the launcher downloads the latest release, verifies it against its
`SHA256SUMS`, switches to it, and removes the old binary. Once a day, when you run kmpli in a
terminal, the launcher also checks for a newer release and prints a one-line notice to stderr if
there is one. It never checks when stderr is not a terminal, so scripts and CI are not slowed down.

- `KMPLI_VERSION=v1.8.0 kmpli ...` runs that exact release instead, downloading and verifying it
  if needed. Useful for pinning kmpli itself in CI.
- `KMPLI_NO_UPDATE_CHECK=1` turns the daily check off.

Run without the launcher (Homebrew, Scoop, Docker or a manual download), `kmpli --update` reports
whether a newer release exists and how to install it, since it cannot replace a binary that a
package manager owns.

Launchers installed before v1.8.0 never check for updates and keep running whichever binary they
first downloaded. Rerun the install script once to replace yours.

## Verifying downloads

Every release publishes a `SHA256SUMS` file covering each binary and the source archive, and a
signed [build provenance attestation](https://docs.github.com/en/actions/security-for-github-actions/using-artifact-attestations)
for each, recording the exact workflow run and commit that built it. The launcher checks the
checksum automatically. To verify a manual download:

```bash
shasum -a 256 -c SHA256SUMS --ignore-missing
```

```bash
gh attestation verify kmpli-macos-arm64 --repo chornge/kmpli
```

The container image carries an attestation too:

```bash
gh attestation verify oci://ghcr.io/chornge/kmpli:1.8.0 --repo chornge/kmpli
```

The macOS binaries are not signed or notarized by Apple. A binary downloaded by the launcher,
Homebrew or curl runs normally; one downloaded through a browser is quarantined by Gatekeeper,
which `xattr -d com.apple.quarantine kmpli-macos-arm64` clears.

## Uninstalling

From a clone of this repository:

```bash
make uninstall
```

That removes the Homebrew formula or Scoop package if either is present, the launcher in
`/usr/local/bin`, and everything under `~/.kmpli`: cached binaries and templates, and on Windows
the launcher itself. On Windows it also removes the `%USERPROFILE%\.kmpli` entry that
`install.ps1` added to your PATH. If you installed somewhere else with `KMPLI_INSTALL_DIR`, pass
the same directory: `make uninstall INSTALL_DIR=~/.local/bin`. If the installer needed `sudo`,
removing the launcher does too. The Docker image is not removed.

Or remove it by hand, using whichever applies:

| Installed with | Remove with |
| --- | --- |
| Homebrew | `brew uninstall kmpli` |
| Scoop | `scoop uninstall kmpli` |
| Install script (macOS/Linux) | `rm -f /usr/local/bin/kmpli` (or your `KMPLI_INSTALL_DIR`), with `sudo` if the installer used it |
| Install script (Windows) | `Remove-Item -Recurse -Force "$env:USERPROFILE\.kmpli"`, then remove that folder from your user PATH |
| Docker | `docker rmi ghcr.io/chornge/kmpli` |
| Any (cached binaries and templates) | `rm -rf ~/.kmpli` |

## Building from Source (Optional)

If you prefer to build from source or need to contribute:

**Requirements:** JDK-17+, Git, and the platform-specific dependencies below. Gradle itself comes
from the wrapper checked into this repository, so there is no need to install it. Building needs
macOS, Linux x86_64 or Windows x86_64: Kotlin/Native has no Linux arm64 host compiler, so on
Linux arm64 use a release binary.

- **macOS**: nothing beyond the above. TLS resolves against `Security.framework` from the SDK.
- **Linux**: `sudo apt-get install -y zlib1g-dev`, which supplies the `libz.so` symlink the link
  step resolves `-lz` against. libcurl and OpenSSL are not needed: ktor's klib bundles
  prebuilt static copies and the build does not link the system ones.
- **Windows**: `choco install -y curl openssl.light`

**Build:**

```bash
chmod +x gradlew
```

```bash
./gradlew build
```

A `Makefile` wraps the common tasks for whichever platform you are on. Run `make help` to list them:

| Target | What it does |
| --- | --- |
| `make build` | Assemble and check the host target, running its tests too |
| `make test` | Run the unit tests (`./gradlew allTests`, exactly as CI does) |
| `make lint` | Run detekt static analysis |
| `make release` | Link the optimized release binary |
| `make install` | Build the release binary and copy it to the install directory |
| `make uninstall` | Remove kmpli installed by any supported method |
| `make clean` | Delete Gradle build outputs |
| `make sanity` | Run clean, lint, test, then build, in that order |

Run the binary you built directly, for example
`composeApp/build/bin/macosArm64/releaseExecutable/kmpli.kexe --help`, or copy it onto your PATH
with `make install`. The launcher never runs a local build: it only runs release binaries that
match their published checksums.

The animation at the top of this README replays a session that `docs/demo/record.py` records from
a macOS release build, drawn by `docs/demo/demo.html`. On a Mac, run `make release`, then
`python3 docs/demo/record.py` (or pass it another binary's path), then `node docs/demo/render.mjs`,
which needs Node 22 or newer, Google Chrome and ffmpeg. Set `CHROME` if Chrome is not in
`/Applications`.

## Usage

### Interactive Mode (Recommended)

Run `kmpli` with no arguments:

```bash
kmpli
```

It walks through template or platform choice, project name and package ID, then for platform
projects whether to include sample tests and which build system to use, and finally a summary to
confirm before anything is written. Every answer is checked as you give it, against the same rules
as the command line, so a name that is invalid or already taken is asked for again rather than
failing at the end.

Arrow keys work on terminals that support them; everywhere else it falls back to numbered
choices, where a mistyped number is asked for again and `q` quits.

### Command-Line Mode

For scripting and CI, pass flags instead:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp"
```

### Usage Options

```
Usage: kmpli [options]
       kmpli                (no options: interactive wizard)

Options:
  --name TEXT          Project name: Latin letters, digits, spaces, '_' and '-', starting
                       with a letter (1-50 chars). Default: CMPProject
  --pid TEXT           Package ID with at least two segments, e.g. com.example.app
                       (max 100 chars). Default: org.cmp.<name>
  --template ID        Start from a template: shared-ui, native-ui, library, shared-ui-toolchain, native-ui-toolchain
  --platforms LIST     Comma-separated targets, each NAME or NAME(UI):
                       android, ios(compose|swiftui), desktop, web(compose|react), server
                       Default: android(compose),ios(compose)
  --build-system ID    gradle (default) or kotlin, for --platforms only
  --include-tests      Include sample tests, for --platforms only
  --output DIR         Directory to create the project in. Default: the current directory
  --force              Replace an existing project directory of the same name: one that is
                       empty or has settings.gradle.kts, settings.gradle or project.yaml
  --git                Initialize a git repository and commit the generated project
  --offline            Use only the template cache, never the network (--template only)
  --prefetch           Download every pinned template into the cache, then exit
  --update             Check for a newer release and say how to install it
  --help, -h           Show this help
  --version, -v        Show the installed version

Exit codes: 0 success, 1 generation failed, 2 invalid command line.
```

The templates:

| Id | What it is |
| --- | --- |
| `shared-ui` | Shared UI App (Compose) |
| `native-ui` | Native UI App (Compose + SwiftUI) |
| `library` | Bare-bones Multiplatform Library |
| `shared-ui-toolchain` | Shared UI App, configured with the Kotlin Toolchain |
| `native-ui-toolchain` | Native UI App, configured with the Kotlin Toolchain |

Values may be given as either `--flag=value` or `--flag value`. Options are matched exactly, and the
command line is checked in full before anything is downloaded. An unknown or misspelled option, a
stray argument, an option given twice, a value that breaks the rules above, or options that cannot
be combined (`--template` with `--platforms`, `--include-tests` or `--build-system`, and
`--offline` without `--template`) are all reported, with a suggestion for a likely typo, and
nothing is generated.

Names and package IDs follow the same rules as kmp.jetbrains.com: a name starts with a Latin
letter, and a package ID has at least two segments, none of them a Java keyword. kmpli also
rejects Kotlin keywords such as `fun` or `object`, which the generator accepts but which would
produce a package that does not compile, and a name that ends in a space, which would become a
directory whose name ends in one.

**Output and exit codes.** Progress goes to stdout and every error to stderr. The exit code is
worth relying on in a script or CI job:

| Code | Meaning |
| --- | --- |
| `0` | The project was created, or `--help`, `--version`, `--prefetch` or `--update` succeeded |
| `1` | Generation failed: the target exists, a download or server error, a checksum mismatch, a template missing from the offline cache, or a failed `git` step. Nothing was created |
| `2` | The command line was invalid, or `--force` named something that is not a project directory. Nothing was downloaded or created |
| `130` | Interrupted by Ctrl-C (`143` for SIGTERM, `129` for SIGHUP, `0xC000013A` on Windows). Any staging directory was removed first |

When kmp.jetbrains.com rejects a request, its own explanation is shown rather than a bare HTTP
status.

Every platform, with SwiftUI for iOS and React for web, including sample tests:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios(swiftui),desktop,web(react),server" --include-tests
```

A subset, all on Compose UI, without tests:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="ios,desktop,web,server"
```

From a template, using any id from the list above:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="shared-ui"
```

With the Kotlin Toolchain instead of Gradle:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios" --build-system="kotlin"
```

Both Kotlin Toolchain templates:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="shared-ui-toolchain"
```

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="native-ui-toolchain"
```

Into another directory, as a git repository with one commit:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="shared-ui" --output="$HOME/projects" --git
```

### Where the project goes

kmpli creates `<output>/<name>`, where `--output` defaults to the current directory and is created
if it does not exist. It downloads and unpacks the archive into a hidden staging directory inside
that output directory, rewrites the project and runs `git` there, and only then renames the result
into place. A run that fails or is interrupted therefore never leaves a half-written project, and
the staging directory is removed either way. An interrupt that arrives while the project is staged
(SIGINT, SIGTERM or SIGHUP, or Ctrl-C, Ctrl-Break or closing the console on Windows) stops the run
at its next step, and kmpli removes the staging directory before ending as the interrupt asked.
Nothing outside the staging directory is read or changed, and symbolic links are never followed or
created.

If `<output>/<name>` already exists, kmpli stops before downloading anything. `--force` replaces
it instead, deleting the old directory once the new project is ready, but only if it is an empty
directory or a project, meaning one with a `settings.gradle.kts`, `settings.gradle` or (for the
Kotlin Toolchain) `project.yaml` at its root. Anything else, including a file, is refused with exit
code 2 and left untouched, so `--force` cannot delete a directory that only shares the project's
name. A symbolic link is replaced as a link, and what it points to is never touched.

The final line of output is always `Created ` followed by the absolute path of the new project,
with or without `--git`, so a script can read the path from it.

### What kmpli changes in a template

Templates are written for their own repositories, so kmpli renames them to your project:

- the package ID, everywhere it appears, and the source directories that mirror it
- `rootProject.name`, with spaces removed as kmp.jetbrains.com does, and the Compose Multiplatform
  resource package derived from it
- the Android `namespace` and `applicationId`, and the library template's Maven `group`
- the iOS bundle ID in `Config.xcconfig`, reduced to the letters, digits, `-` and `.` that Apple
  allows, and the app's display name on every platform

Links back to the upstream repositories are left alone, because the apps fetch their sample data
from them. kmpli also removes what belongs to the template repository rather than your project:
`.github` in the app templates (in the Gradle ones, `template-cleanup.yml` deletes `LICENSE` and
`.github` on the first push to `main` in any repository but Kotlin's own, and the other
workflows run only in Kotlin's), `list.json`, and in `shared-ui` and `native-ui` the template's
own README, replaced by the short one the template provides for this purpose. The other
templates keep their upstream README. The license file is kept.

Projects from `--platforms` are left as kmp.jetbrains.com generated them, except for the iOS
bundle ID, which the generator copies straight from the package ID, underscores included.

### Offline use

Template archives are cached under `~/.kmpli/cache` (`%USERPROFILE%\.kmpli\cache` on Windows),
named after the commit they were pinned to, and checked against the SHA-256 of their files every
time they are used. Any `--template` run fills the cache, and a cached template is never
downloaded again.

```bash
kmpli --prefetch
```

downloads all of them at once. After that, `--offline` refuses the network entirely:

```bash
kmpli --name="MyApp" --pid="com.acme.myapp" --template="library" --offline
```

If a template was never cached, `--offline` fails and says so. Set `KMPLI_CACHE_DIR` to keep the
cache somewhere else, such as a CI cache directory. `--platforms` cannot work offline, because
kmp.jetbrains.com generates those projects on request.

### What kmpli sends

kmpli has no telemetry, analytics or crash reporting. It makes these requests and no others:

- `--platforms` asks kmp.jetbrains.com to generate the project, at
  `https://kmp.jetbrains.com/generateKmtProject?name=…&id=…&spec=…`. The query string holds the
  project name, the package ID, and the chosen platforms, UI frameworks, build system and tests
  option.
- `--template` and `--prefetch` download a pinned template from
  `https://codeload.github.com/<repository>/zip/<commit>`. The URL names only the template, and
  kmpli renames it to your project locally, so the project name and package ID never leave your
  machine. A cached template is not downloaded again, and `--offline` makes no request at all.
- `--update` reads `https://api.github.com/repos/chornge/kmpli/releases/latest`.
- The launcher that the install scripts put on your PATH reads the same URL on its first run, on
  `kmpli --update`, and at most once a day when stderr is a terminal. It downloads the binary and
  `SHA256SUMS` from `https://github.com/chornge/kmpli/releases/download/<tag>/`. Homebrew, Scoop
  and Docker installs have no launcher.

Every request the kmpli binary makes carries the User-Agent `kmpli/<version>`, and kmpli neither
stores nor sends cookies. The servers see the IP address each request comes from, as any web
server does. Except for `--update`, kmpli prints each URL before it requests it; the launcher
prints none of its own. `--git` creates the repository and its first commit locally and never
pushes.

## Troubleshooting

### SSL/TLS Certificate Errors

If you encounter an error like:

```
TLS verification failed for request
SSL peer certificate or SSH remote key was not OK
```

This means kmpli could not find a certificate store to verify against. Almost always Linux, where
the bundled TLS library has no trust store of its own.

**Solution:**

1. **Install a certificate store:**

   Debian or Ubuntu:

   ```bash
   sudo apt-get install -y ca-certificates
   ```

   Fedora or RHEL:

   ```bash
   sudo dnf install -y ca-certificates
   ```

   macOS and Windows read the OS trust store, so there is nothing to install there.

2. **Check that a bundle exists where kmpli looks:**

   Debian or Ubuntu:

   ```bash
   ls -la /etc/ssl/certs/ca-certificates.crt
   ```

   Fedora or RHEL:

   ```bash
   ls -la /etc/pki/tls/certs/ca-bundle.crt
   ```

3. **Name your bundle explicitly** if it lives somewhere else. kmpli checks the usual paths on
   Linux, but an explicit setting always wins:

   ```bash
   export CURL_CA_BUNDLE=/path/to/cert.pem
   ```

   ```bash
   kmpli --name="MyApp" --pid="com.acme.myapp"
   ```

4. **Which store each platform uses.** macOS verifies through `Security.framework` and Windows
   through Schannel, both of which read the OS trust store, so a failure on either is more
   likely a proxy or antivirus intercepting TLS than a missing certificate. Linux is the case
   worth checking: kmpli looks for `/etc/ssl/certs/ca-certificates.crt`,
   `/etc/pki/tls/certs/ca-bundle.crt`, `/etc/ssl/ca-bundle.pem`, `/etc/pki/tls/cacert.pem` and
   `/etc/ssl/cert.pem`, in that order, then falls back to the `/etc/ssl/certs` directory. If your
   store is somewhere else, name it with `CURL_CA_BUNDLE` or `SSL_CERT_FILE`.

   Versions up to v1.6.1 linked Homebrew's curl on macOS and needed `brew install curl`. Later
   builds bundle their own, so that is no longer required.

### Linux aarch64: `libssh.so.4` not found (v1.6.1 and earlier)

On a clean Debian aarch64 system the arm64 binary refuses to start:

```
kmpli: error while loading shared libraries: libssh.so.4: cannot open shared object file
```

Either upgrade kmpli, or install libssh:

```sh
sudo apt-get install -y libssh-4
```

Only the aarch64 binary was affected, and only up to v1.6.1. Those builds linked a libcurl built
with SSH support, so the binary asked for `libssh.so.4` directly. Debian satisfies libcurl with
libssh2 and ships no `libssh.so.4`, while Ubuntu builds libcurl against libssh and normally
already has it, which is why the same binary ran on one and not the other. Later builds bundle
libcurl without SSH support and no longer reference it.

### Alpine, or any other musl-based distribution

kmpli's Linux binaries are linked against glibc and do not run reliably on musl, even with
Alpine's `gcompat` compatibility layer. Use the published image instead, which is Debian-based
whatever your host is:

```sh
docker run --rm -v "$PWD:/out" --user "$(id -u):$(id -g)" \
  ghcr.io/chornge/kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios"
```

**What it looks like without gcompat.** The download succeeds, then the binary fails to start
with a misleading message along the lines of:

```
sh: kmpli: not found
```

The file is there. What is missing is the dynamic loader it asks for:

```sh
ls /lib64/ld-linux-x86-64.so.2
# No such file or directory  ->  this is the problem
```

**Why gcompat is not enough.** It gets the binary to start, but not to finish. The Kotlin/Native
runtime inside kmpli is built with libstdc++, which turns its locks on only when the glibc-only
symbol `__pthread_key_create` exists. musl and gcompat do not provide it, so every lock in the
runtime does nothing, and its threads can wait for a wakeup that has already happened. kmpli
then stops partway through and never exits, usually after "Verified SHA-256" or during
`--prefetch`. In a loop of `--prefetch`, 58 of 60 runs hung on aarch64 and 49 of 54 on x86_64.
Providing the symbol does not help: the runtime's locks then run on musl's mutexes with the
initial values glibc uses, and kmpli deadlocks before it prints anything. Building from source
does not change any of this, because Kotlin/Native links against its own glibc sysroot.

To use a glibc container of your own instead of the image, writing the project into the current
directory:

```sh
docker run --rm -v "$PWD:/out" -w /out debian:stable-slim sh -c '
  set -e
  apt-get update -qq && apt-get install -y -qq curl ca-certificates >/dev/null
  curl -fsSL https://raw.githubusercontent.com/chornge/kmpli/main/kmpli -o /usr/local/bin/kmpli
  chmod +x /usr/local/bin/kmpli
  kmpli --name="MyApp" --pid="com.acme.myapp" --platforms="android,ios"
  chown -R '"$(id -u):$(id -g)"' /out
'
```

The final `chown` matters. Everything inside the container runs as root, so without it the
generated project would be owned by root on your host. The `$(id -u)` and `$(id -g)` expand on
your machine, not inside the container.

Two other details are easy to get wrong. The launcher is fetched directly rather than piped
through `install.sh`, because that script may need `sudo`, which slim images do not ship. And
`set -e` is what makes a failure visible at all: without it the trailing `chown` succeeds
regardless, so the container exits 0 having generated nothing.

### Other Issues

- **Binary not found**: Make sure you've run the installer and restarted your terminal
- **Permission denied**: On Unix systems, ensure the binary is executable: `chmod +x ~/.kmpli/bin/*/kmpli-*`
- **Checksum mismatch from the launcher**: the download did not match the release's `SHA256SUMS`,
  so it was discarded. Retry; if it persists, a proxy may be rewriting downloads, and the release
  page lists the expected checksums
- **Command not found**: Check that the install directory is in your PATH

## License

[Apache-2.0](LICENSE)

## Acknowledgments

- Inspired by a need to create Kotlin/Compose Multiplatform projects without the need for a GUI.
- Thanks to the Kotlin and Compose Multiplatform communities for the support and for the resources.
