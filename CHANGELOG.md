# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- **Alpine and other musl systems are pointed to the Docker image instead of `gcompat`.** With
  `gcompat`, kmpli starts but can stop partway and never exit: the Kotlin/Native runtime's locks
  do nothing on musl, so its threads can miss a wakeup. In a loop of `--prefetch`, 58 of 60 runs
  hung on aarch64 and 49 of 54 on x86_64; a single `--template` run hung about once in 400 on
  aarch64. The README explains why kmpli cannot work around it, and CI no longer runs the Alpine
  smoke tests, which passed only because they made one download each. The arm64 Debian container
  now generates from `--template` as well, which only the Alpine container did before
- The README lists every request kmpli and its launcher make, and what each one carries
- The README says which templates use `com.jetbrains.kmpapp` and which use
  `io.github.kotlin.fibonacci`, and that `template-cleanup.yml` exists only in the Gradle app
  templates and runs on the first push to `main` in any repository but Kotlin's own
- The README's uninstall steps name where each install method puts kmpli, including a
  `KMPLI_INSTALL_DIR`, the Windows launcher and the Docker image
- The daily Upstream Check reports a generated JVM or Android build that Maven Central refused
  with HTTP 429 as a warning that the project went unchecked, instead of failing the run and
  filing an issue
- The macOS CI jobs no longer install Homebrew's openssl and curl, which kmpli never linked:
  ktor bundles libcurl, and the macOS binary links only system libraries

## [1.9.0] - 2026-12-03

The wizard's "Edit settings" goes straight to the setting picked instead of stepping back one
prompt at a time. Template pins cover a template's files rather than the zip GitHub serves, so
a change in how GitHub builds archives can no longer make every `--template` run fail. A damaged
archive is always reported as damaged, and a download stops at 64 MB. Worth upgrading if you use
the wizard or `--template`.

### Fixed

- A damaged zip archive could end a run with an error such as
  `toIndex (65315) is greater than size (591)` instead of saying the archive was damaged. Every
  damaged archive is now reported as not a usable zip archive, with the reason. The two cases
  that got through were an uncompressed entry whose two recorded sizes differ, and an offset
  close to 2 GB, which overflowed the check meant to catch it
- A download is limited to 64 MB, and a larger response stops the run with an error naming the
  host. The whole response was read into memory before, however large. Project archives are
  about 1 MB

### Changed

- In the wizard, "Edit settings" on the review screen lists the settings shown there and goes
  straight to the one picked, then returns to the review with every other answer kept. It used
  to go back one prompt, so changing the name meant stepping back through every prompt after it.
  A template or set of platforms that cannot use the project name asks for a new one first
- Each template is pinned to the SHA-256 of its files instead of the SHA-256 of the zip
  codeload.github.com serves, so a change in how GitHub builds archives no longer fails every
  `--template` run until a release with new pins. `scripts/template_pins.py hash` computes the
  same value, and the daily Upstream Check verifies it. Archives cached by earlier versions are
  the same files, so they still verify
- The daily Upstream Check builds each generated project for Android and the iOS simulator as
  well as the JVM, the iOS app through its generated Xcode project. It compiled only the JVM side
  before, so a template or generator change that broke only Android or iOS went unreported
- The README animation is redrawn in light and dark, in the style of the social preview. It now
  shows the current wizard, and a second session in which one command with `--platforms`
  creates a project. Both sessions are recorded from the release binary by
  `docs/demo/record.py` and drawn by `docs/demo/demo.html`, which together replace
  `scripts/record-demo.py` and the asciinema cast

## [1.8.2] - 2026-12-02

Fixes six small problems found in v1.8.1. Worth upgrading if you use the wizard,
`--git` or `--output`, or name a Compose project after a Java or Kotlin keyword.

### Fixed

- A project name that becomes a Java or Kotlin keyword as its Compose resource package, such as
  `Class` (package `class`) or `In`, generated an app template, or a Compose UI from `--platforms`,
  whose `import class.shared.generated.resources.Res` does not compile. Such a name is now refused
  for those projects with exit code 2 and the reason. The library template and server-only
  projects, which have no Compose resources, still accept it
- In the wizard, `q` or Esc at the iOS or Web UI choice picked Compose and turned the platform on,
  though the hint says `q` quits. It now quits, as at every other choice
- When a `--git` step failed, the message gave the raw status from `system()` as the exit code,
  such as 32768 for git's 128. It now gives the exit code
- A failed run removed its staging directory but left the `--output` directories it had created.
  Those are removed too now, so a failed run leaves nothing behind, as the README says
- `--output=~/dev` created a directory named `~`, since a shell expands `~` only at the start of a
  word. A leading `~` now means the home directory
- The wizard took `back` at the project name as "go back", so a project could not be named Back
  there. The way back is now `<`, which no project name or package ID can start with

### Changed

- The README says `--git` needs git's `user.name` and `user.email`, and that the Docker image has
  no `git`, so `--git` is refused there
- The 1.8.0 notes say its command-line changes called for a major version

## [1.8.1] - 2026-12-01

Fixes four problems found in v1.8.0. Worth upgrading if you use `--force`, interrupt
kmpli, or read its output from a script.

### Fixed

- `--force` deleted whatever had the project's name without checking it was a project, so
  `--name=Notes --force` would erase an unrelated `Notes` directory and everything in it. It now
  replaces only an empty directory or a project, meaning one with a `settings.gradle.kts`,
  `settings.gradle` or `project.yaml` at its root. The last is what Kotlin Toolchain projects have
  instead of a settings file, so kmpli can still replace the toolchain projects it generates.
  Anything else, a file included, is refused with exit code 2 before anything is downloaded, with a
  message that names it and says why. The check runs again just before the old directory is
  replaced. A symbolic link is still replaced as a link, without touching what it points to
- An interrupted run left its `.kmpli-<pid>-<n>` staging directory in the output directory, though
  the README said it was removed. SIGINT, SIGTERM and SIGHUP, and on Windows Ctrl-C, Ctrl-Break and
  closing the console, are now held while a project is staged: kmpli stops at its next step,
  removes the staging directory, then ends as the interrupt asked, with exit code 130 for Ctrl-C,
  143 for SIGTERM and 129 for SIGHUP. A Ctrl-C while `--git` is committing counts as an interrupt
  too, rather than failing as a git error. An interrupt at any other time, such as during a
  download, still ends kmpli at once, and a signal ignored when kmpli started, as `nohup` ignores
  SIGHUP, stays ignored
- With `--git`, the last line of output was the git message rather than the project's path, which
  the README tells scripts to rely on. `Created <path>` is now always the last line
- `--name` accepted trailing whitespace, so `--name="Trail "` created a directory whose name ends in
  a space. A name that starts or ends with whitespace is now rejected with exit code 2 and a
  suggestion, as in "Did you mean 'Trail'?". Leading whitespace was already rejected, with a less
  helpful message. The wizard trims what is typed, so it is unaffected

### Added

- The smoke test interrupts real runs while a slow `git` holds them in staging: SIGINT sent to the
  whole process group, as a terminal sends Ctrl-C, then SIGTERM and SIGHUP sent to kmpli alone. It
  checks the exit status and that nothing is left behind. It also checks that `--force` refuses a
  directory that is not a project and replaces an empty one, and that the last line of output is
  the project's path. The unit tests raise real signals during staging on macOS and Linux. The
  suite is now 175 tests

### Changed

- The interrupt handlers are written in C and built with cinterop, because a signal handler may
  only make async-signal-safe calls and Kotlin/Native code is not one.
  `kotlin.mpp.enableCInteropCommonization` is now on, since `nativeMain` is shared by two targets on
  a Linux host

## [1.8.0] - 2026-11-30

Worth upgrading if you generate from templates, call kmpli from scripts, or installed it with the
install script. Templates are now pinned and verified, generated projects are renamed completely
and lose the template repository's scaffolding, nothing is written outside the new project, and
the launcher verifies what it downloads. The command line is stricter, so read Changed before
upgrading a script that calls kmpli. Those changes can break a script that worked with 1.7, which
under Semantic Versioning called for 2.0.0 rather than 1.8.0.

### Added

- `--output DIR` creates the project somewhere other than the current directory, creating `DIR`
  if needed. The last line of output is now the absolute path of the new project
- `--force` replaces an existing project directory. Without it, kmpli refuses to touch an existing
  file or directory of the same name, and says so before downloading anything
- `--git` initializes a git repository in the new project and commits everything in it. If the
  commit fails, usually for want of a `user.name` or `user.email`, nothing is left behind
- An offline template cache under `~/.kmpli/cache`, which `KMPLI_CACHE_DIR` moves. Every template
  archive kmpli downloads is kept there under its pinned commit and checked against its SHA-256 on
  every use, so a cached template is never downloaded twice. `kmpli --prefetch` fills it with every
  template, and `--offline` then generates without touching the network. `--platforms` projects are
  generated by kmp.jetbrains.com on request, so they cannot be cached (#5)
- `kmpli --update`. Through the install-script launcher it downloads, verifies and switches to the
  latest release; anywhere else it says whether one exists and how to install it with Homebrew,
  Scoop or Docker. The launcher also checks for a newer release once a day when run in a terminal,
  which `KMPLI_NO_UPDATE_CHECK=1` turns off, and `KMPLI_VERSION=vX.Y.Z` runs one specific release
- Every release publishes `SHA256SUMS` and a signed build provenance attestation for each binary,
  the source archive and the container image, verifiable with `gh attestation verify`. See
  Verifying downloads in the README
- Suggestions for misspelled options, as in "Unknown option: --nmae. Did you mean --name?"
- Unit tests run on macOS and Windows as well as Linux, and every binary CI builds goes through a
  shared smoke test covering the command-line contract, template generation, `--output`,
  `--force`, `--git` and the offline cache. A daily job builds a project generated from each
  template and from one `--platforms` spec, and fails if an upstream identifier survives outside a
  URL. The suite is now 160 tests

### Changed

- The command line is strict. An unknown option, a stray argument, an option given twice, a switch
  given a value, a missing value, or a combination that cannot work (`--template` with
  `--platforms`, `--include-tests` or `--build-system`, or `--offline` without `--template`) is an
  error. Before, unknown options were printed and ignored, and conflicting ones silently dropped.
  Errors go to stderr and normal output to stdout
- Exit code `2` now means the command line was invalid and nothing was downloaded, and `1` that
  generation failed. Invalid input used to exit `1`, so a script that checks for `1` specifically
  needs updating; one that checks for non-zero does not
- Names and package IDs are checked against kmp.jetbrains.com's own rules before any request, so
  they fail with the generator's reasoning up front instead of an HTTP 400 afterwards. A project
  name must start with a Latin letter, so `1App` is no longer accepted for templates either. A
  package ID needs at least two segments, so `--pid=app` is rejected, and no segment may be a Java
  or Kotlin keyword. Kotlin keywords are rejected even though the generator accepts them, because
  `package org.fun.app` does not compile
- The wizard now suggests the same default package ID as the command line, `org.cmp.<name>`, where
  it used to suggest `org.example.<name>`. A name that is itself a keyword, such as `Class`, falls
  back to `org.cmp.project`
- Templates download from a pinned commit instead of the moving `main` and `kotlin-toolchain`
  branches, and an archive that does not match its pinned SHA-256 is refused. The output names the
  commit used. When an upstream branch moves, the daily upstream check opens a pull request that
  repins it, after proving the new archive generates a project that builds
- Generation happens in a hidden staging directory inside the output directory, and the finished
  project is renamed into place only once it is complete, so a failed or interrupted run leaves
  nothing behind. kmpli no longer writes `<name>.zip` into the working directory, extracts into it,
  or searches the other folders there for the one it just unpacked
- Archives are unpacked in-process. `unzip` is no longer a runtime prerequisite on macOS and Linux,
  Windows no longer depends on `tar.exe` or PowerShell, and the container image drops `unzip`.
  Entries that would land outside the project are refused, and symbolic links are neither created
  nor followed
- When a server rejects a request, its own explanation is shown once, as in "kmp.jetbrains.com
  returned HTTP 400: Project ID must contain at least one '.' separator", instead of a bare
  "HTTP 400: Bad Request" printed twice
- The wizard asks about sample tests and the build system only for `--platforms` projects, since
  templates ignore both. It checks the name and package ID as they are typed, asking again without
  losing earlier answers, warns when a directory of that name already exists, and shows where the
  project will be created. It hands the generator a typed request instead of building a command
  line and parsing it again
- The launcher keeps each release in its own directory under `~/.kmpli/bin` and records which one
  it runs, in place of the single unversioned binary earlier launchers ran indefinitely

### Fixed

- Generated projects kept the template's identifiers. Only the package ID, `KotlinProject` and
  `KMP-App-Template` were replaced, so the iOS bundle ID, the app's display name, and the library
  template's Android namespace and Maven `group` kept upstream's values. In `shared-ui` and
  `native-ui`, renaming the root project also changed the package Compose generates its `Res` class
  into while the imports kept naming the template's. All of these are now rewritten together, and
  the bundle ID is reduced to the characters Apple allows, so names with spaces or underscores
  produce a valid one
- Replacing `KMP-App-Template` everywhere also rewrote URLs, including the one the app templates
  fetch their sample data from, so a freshly generated app pointed at a repository that does not
  exist. Links to the upstream repositories are now left alone
- Generated app projects shipped `.github/workflows/template-cleanup.yml`, which deletes `LICENSE`
  and `.github` and pushes the result on the first push to any repository with a different name.
  `.github` is now removed, since its other workflows only ever run in Kotlin's own repository, as
  is `list.json`, and the template's README is replaced by the one it provides for this purpose
- `--platforms` projects copied the package ID into the iOS bundle ID unchanged, so an underscore
  in it produced an invalid bundle ID. It is now sanitized like the templates'
- In the wizard, iOS or Web could not be deselected once a UI had been chosen for it, because its
  label carried color codes that defeated the parsing. Choices are now tracked by position
- In the wizard's numbered mode, any typo canceled the whole session and exited 0. A mistyped
  number is now asked for again, and `q` quits

### Security

- The install-script launcher verified nothing, and ran whichever binary it first downloaded
  forever. It now checks every binary against its release's `SHA256SUMS` before installing it, and
  refuses releases that publish none
- The launcher ran `./composeApp/build/.../kmpli.kexe` from the current directory whenever one
  existed, so typing `kmpli` inside an untrusted checkout executed that checkout's file. That
  lookup is gone; run a local build directly
- `install.sh` installed `./kmpli` from the current directory with `sudo` whenever one existed,
  even under `curl | bash`. It now always downloads the launcher, and uses `sudo` only when the
  install directory is not writable. `install.ps1` no longer copies `.\kmpli.ps1` from the current
  directory either
- `install.ps1` wrote the merged machine and user PATH back into the user PATH, copying every
  machine entry into it. It now reads and writes the user PATH alone
- GitHub Actions are pinned to commit SHAs, `softprops/action-gh-release@v1` is replaced by the
  `gh` CLI, workflows default to read-only permissions, and the release workflow smoke-tests the
  exact binaries it publishes

### Removed

- The unused Compose Multiplatform Gradle plugin declaration, `osName()`, and the wizard's unused
  `printSuccess` and `printError`
- Every entry in the detekt baseline. The code those entries excused has been rewritten, so any new
  finding fails the build with nothing grandfathered in

## [1.7.4] - 2026-10-28

### Fixed

- Every binary file in a generated project was corrupted, so no generated project could be built.
  Placeholder rewriting read each file with okio's `readUtf8()`, which decodes invalid byte
  sequences to U+FFFD rather than raising, then wrote the result back. The `catch` meant to skip
  binary files therefore never fired, and jars and images were rewritten as mangled text. The
  visible symptom was `./gradlew` failing immediately in a fresh project with "Invalid or corrupt
  jarfile", and PNG icons reporting as `data` rather than images. Files are now decoded strictly
  and skipped when they are not text, and are only rewritten when a placeholder actually changed.
  This affected both `--platforms` and `--template`, and every release up to v1.7.3

### Added

- The smoke tests now check that the generated project survived, rather than only that a directory
  appeared. They verify `gradle-wrapper.jar` is a readable archive, and fail on a U+FFFD anywhere
  in the tree, which catches any lossy decode regardless of file format. Checking only for the
  directory is why the corruption above shipped through every release
- Direct test coverage for the native platform, which previously had none: 13 tests over
  placeholder rewriting, the directory walk, package-directory renaming and the CA probe. They run
  against a real temporary directory rather than a fake filesystem, because the walk uses posix
  `opendir`/`readdir`/`stat` and okio would not intercept it. The suite is now 112 tests

### Changed

- The filesystem helpers in `PlatformNative.kt` moved from `private` members of the anonymous
  `Platform` object to `internal` top-level functions. Nothing about them changed, since each
  already took every value it needed as a parameter; they were simply unreachable from a test,
  because the only way into an anonymous object is through the interface, and those methods do
  network and process work. That is why the code which corrupted every generated binary had no
  direct coverage
- `linuxCaFile` takes its candidate list, environment lookup and Linux gate as parameters. The
  gate is the one that matters: the probe returns early off Linux, so on a macOS or Windows build
  host every test of it would otherwise pass without executing anything
- detekt's `TooManyFunctions.thresholdInFiles` raised to 15, matching `thresholdInClasses`.
  Hoisting took `PlatformNative.kt` from 5 top-level functions to 12, and the comment in
  `config/detekt.yml` already explains why decomposition should not be penalized by the default

## [1.7.3] - 2026-10-27

### Added

- Standard OCI labels on the container image: `source`, `url`, `title`, `description`, `licenses`,
  `version` and `revision`. `source` is the one that matters on GHCR, because it is what links the
  package to this repository rather than leaving the link inferred from whichever Actions run
  happened to push it. `version` and `revision` are passed in by the release workflow and default
  to `dev` and `unknown`, so a local `docker build` still produces a labeled image

## [1.7.2] - 2026-10-26

### Added

- A container image, `ghcr.io/chornge/kmpli`, for `linux/amd64` and `linux/arm64`. That covers
  Docker on macOS and Windows hosts as well, since those run Linux containers. It is Debian slim
  plus `ca-certificates` and `unzip`, the documented Linux runtime prerequisites and nothing else;
  curl is absent because the binary links it statically. Built from the release binaries rather
  than from source, so the image build compiles nothing
- The image's entrypoint is `kmpli`, so flags pass straight through. Running it with no arguments
  and no `-it` is now a clear failure rather than a prompt nobody can answer, and the wizard is
  still reachable with `docker run -it` and no arguments. There is deliberately no `CMD`: a
  default of `--help` would leave no way to ask for the wizard

### Fixed

- The wizard exited 0 when its input ran out, having generated nothing. `docker run` without
  `-it` hit this every time: it printed `? Choice:`, reached end of input, and reported success.
  Running out of input and canceling both end the wizard with no result, but they now mean
  different things. Cancelling is still a clean exit, because it is a choice; exhausted input
  exits 1 and says to pass flags or attach a terminal. This was never Docker-specific, and
  `kmpli < /dev/null` in any script had the same problem

## [1.7.1] - 2026-10-26

### Removed

- `copyBinariesToDist`, along with the `nativeTargets` list that existed only to feed it. Nothing
  referenced the task, and it was broken two ways: `into()` was called once per target inside the
  loop, but it sets a single destination, so the last call won and every target's binary landed in
  `build/dist/MingwX64`. The target names were also capitalized (`MacosX64`) while Kotlin writes
  `macosX64`, so it only resolved at all on a case-insensitive filesystem and would have silently
  copied nothing on a Linux runner. `release.yml` stages its own binaries, so nothing is lost
- The `tasks.matching { it.name == "linuxArm64Test" }.configureEach { enabled = false }` guard. It
  never did anything: Kotlin/Native creates no test-run task for a target it cannot execute on the
  host, so `linuxArm64Test` does not exist and `allTests` depends only on `linuxX64Test`, verified
  on a Linux x86_64 host both with and without the line. Its comment claimed `allTests` would
  otherwise try to run the aarch64 binary and fail, which cannot happen
- `LINUX-ARM64-CROSS-COMPILATION.md`. It documented the `pkg-config --libs --static libcurl`
  closure and the static-`libgcc.a` hack, both of which the ktor 3.3.3 upgrade deleted from the
  build in 1.7.0

### Changed

- Package manifest descriptions, which were still the original "CLI tool for generating Kotlin
  Multiplatform projects" in both. They are generated by `release.yml`, so the templates there are
  what changed; Homebrew gets a phrase under its 80-character `desc` convention, and Scoop drops
  the "containers" claim, since the binary Scoop installs is the Windows one and containers are
  Linux
- Host-to-source-set wiring in `composeApp/build.gradle.kts` is now driven by two name lists
  rather than a `getByName` pair per branch. Same wiring, including `linuxArm64` getting main
  sources but no test source set, because its test binary cannot run on the x86_64 build host

## [1.7.0] - 2026-10-24

### Fixed

- `--template` generation worked for no template at all. github.com answers the
  `archive/refs/heads/<branch>.zip` redirect with a `content-security-policy` header of roughly
  9 KB, past the curl engine's per-header line limit, so every run failed with "Header line length
  limit exceeded" while the URLs themselves still returned 200. All five templates now download
  from codeload.github.com, the host that redirect points at, which serves the same archive rooted
  at the same folder with headers under 100 bytes
- The `linux-arm64` binary could not start on Debian. ktor 3.0.1 bundled a static `libcurl.a` built
  with SSH support, so the binary referenced `libssh.so.4` directly, and Debian satisfies libcurl
  with libssh2 and ships no such library. The aarch64 binary wanted 24 shared libraries where
  x86_64 wanted 11, and 13 of those came from a linker closure it should never have carried
- Every HTTPS request failed on Linux with "SSL peer certificate or SSH remote key was not OK",
  once curl and TLS became statically linked. The bundled OpenSSL's `OPENSSLDIR` is `/etc/ssl`, so
  the CA file it looks for is `/etc/ssl/cert.pem`, which Debian and Ubuntu never create; they ship
  `/etc/ssl/certs/ca-certificates.crt` and a hashed `/etc/ssl/certs` directory. That curl is also
  built without a CA fallback, so it did not consult OpenSSL's default verify paths either, and
  verification failed even with `ca-certificates` installed. kmpli now locates the store itself,
  checking the five standard bundle paths and falling back to the hashed directory, with
  `CURL_CA_BUNDLE` and `SSL_CERT_FILE` taking precedence. Linux only: macOS and Windows read the
  OS trust store through `Security.framework` and Schannel
- The container recipe under Troubleshooting could not work as written. `install.sh` installs with
  `sudo`, which slim images do not ship, `unzip` was missing from the install list, and without
  `set -e` the trailing `chown` made the whole recipe exit 0 having generated nothing

### Changed

- ktor 3.0.1 to 3.3.3 on macOS and Linux. Its klib bundles libcurl, OpenSSL and their closure
  and declares its own `linkerOpts.linux=-lz`, which removes the `pkg-config --libs --static
  libcurl` closure, the static-`libgcc.a` outline-atomics hack, and eleven of the twelve arm64
  cross-compilation packages from both workflows. On macOS the binary no longer links Homebrew's
  libcurl at all, reaching the system trust store through `Security.framework` instead
- Windows stays on ktor 3.0.1, selected by host in `composeApp/build.gradle.kts`. ktor 3.1.0
  replaced the mingw curl build's Schannel backend with a bundled static OpenSSL, which looks for
  its CA store at a path compiled in at build time that does not exist on Windows, so every HTTPS
  request fails verification regardless of what is installed. ktor's Curl engine exposes only
  `sslVerify`, `caInfo` and `caPath`, with no way to reach `CURLSSLOPT_NATIVE_CA`, so the Windows
  certificate store cannot be selected from the build. One target is configured per host, so the
  two versions never meet in a single compilation
- `unzip` is now documented as a runtime dependency on macOS and Linux. kmpli has always shelled
  out to it to unpack the generated project, and this was never stated
- curl and OpenSSL are no longer runtime requirements. Both are linked statically, so the Linux
  binary's only non-glibc dependency is zlib and the macOS binary's is `Security.framework`. curl
  is still needed for the installer script, which downloads the binary with it. The prerequisites
  and the SSL/TLS troubleshooting section were rewritten accordingly, and building from source on
  Linux now wants `zlib1g-dev` rather than `libcurl4-openssl-dev` and `libssl-dev`
- The TLS error message no longer tells users to install OpenSSL and libcurl development packages,
  which cannot help when both are statically linked. It now points at `ca-certificates` on Linux
  and notes that a failure on macOS or Windows suggests TLS interception instead

### Added

- `Smoke Test (minimal container)` in `build.yml` for both Linux targets, running the binary in
  `debian:stable-slim` with only the documented prerequisites installed. Runner images carry a
  broad package set, so the other smoke tests can pass with a binary that would not start on a
  user's machine, which is how the `libssh.so.4` gap went unnoticed
- `Verify aarch64 Binary` now fails the build if libssh, LDAP, RTMP or GSSAPI reappear in the
  binary's `DT_NEEDED` entries
- Alpine is now a documented and tested target, on x86_64 and aarch64 alike. The README said the Linux binaries
  "cannot run on musl systems" and that Alpine's `gcompat` was "untested against kmpli"; both
  were wrong. `apk add gcompat libgcc ca-certificates` is enough to run kmpli directly, verified
  on `alpine:latest` x86_64 for `--template` and `--platforms` alike, and the container smoke
  test now covers it on every push so the claim cannot rot. Nothing else is needed, because zlib
  and a BusyBox `unzip` are already in the base image
- aarch64 musl now works, where it did not before. musl's loader rejected the v1.6.1 aarch64
  binary with "Not a valid dynamic program"; the current build loads and generates fine, the
  difference being that it needs nothing beyond zlib and glibc where that one carried libcurl's
  entire closure in `DT_NEEDED`. Both architectures are gated by a musl container step
- `Template generation still works` in the daily `Upstream Check`, covering every template in
  `Template.kt`. The existing check proved the archives were reachable, which is not the same as
  kmpli being able to consume them, and that gap is what hid the header-limit failure for a week

## [1.6.1] - 2026-10-15

### Added

- Scheduled `Upstream Check` workflow, run daily and on demand, covering the two things kmpli
  does not control: that every template URL in `Template.kt` still resolves, and that
  `--platforms` generation still works against kmp.jetbrains.com. It tests the latest released
  binary rather than a build of `main`, opens an issue on failure, and is deliberately not part
  of `build-gate` so an upstream outage cannot block a merge (#25)
- `kmpli-source.zip` is now listed under Manual Download in the generated release notes. It was
  already attached to every release but undocumented
- Tests that drive the TUI wizard end to end over its numbered-prompt path, covering template
  selection, defaults, declining tests, back navigation, canceling, and exhausted input (#27)
- `--build-system` for `--platforms` generation, accepting `gradle` (the default) or `kotlin` for
  the Kotlin Toolchain. The wizard offers the same choice when generating from platforms. It has
  no effect with `--template`, since each template id already names its build system (#35)

### Changed

- `TuiWizard` takes an optional `interactive` flag, defaulting to probing the terminal exactly as
  before. The numbered-prompt fallback is real behavior on terminals without raw mode and was
  otherwise unreachable in a test, because a recording terminal reports raw mode as supported and
  then never emits a key event

### Fixed

- README listed stale `make` targets: `lint` was missing, and the descriptions of `test` and
  `sanity` predated those targets changing
- README told users to install `-dev` packages to run kmpli. The binary needs the runtime
  libraries (`libcurl.so.4`), not the `.so` symlinks that `-dev` provides; on Debian and Ubuntu
  `libcurl` arrives with `curl`. The `-dev` packages remain listed under Building from Source,
  where they are required
- Quick Start sat above the prerequisites section with no pointer to it, so a reader following
  it top to bottom on a fresh machine could hit a TLS error with no explanation

## [1.6.0] - 2026-10-14

### Added

- CI smoke test covering `--platforms` generation against the live service. The existing smoke
  tests only exercised `--template`, which is why the regression below went unnoticed
- Animated demo of the interactive wizard at the top of the README, captured from the real
  binary by `scripts/record-demo.py`, which drives it through a pseudo-terminal so the demo
  can be regenerated whenever the wizard changes

### Fixed

- The `shared-ui-amper` and `native-ui-amper` templates returned `HTTP 404`. JetBrains replaced
  Amper with the Kotlin Toolchain in the Multiplatform Wizard and removed the upstream `amper`
  branches, so both had been failing for every user who selected them (#31)
- `--platforms` generation reported `Extraction produced no recognizable project folder` and exited
  `1` even though the project had been generated correctly. `kmp.jetbrains.com` returns an archive
  already rooted at the project name, so nothing needs renaming, whereas the template repositories
  return `<repo>-<branch>` and do. Treating a missing folder as an error in both cases broke the
  first. Introduced in 1.5.0

### Changed

- Those two templates are renamed to `shared-ui-toolchain` and `native-ui-toolchain` and point at
  the upstream `kotlin-toolchain` branches, matching what the Multiplatform Wizard now offers.
  **The old ids are no longer accepted**, so any script using `--template=shared-ui-amper` or
  `--template=native-ui-amper` needs updating (#31)
- `unzip` now runs quietly, matching the Windows extraction path. Unix users previously saw a full
  file listing that Windows users never did

## [1.5.0] - 2026-10-14

### Added

- Linux ARM64 (aarch64) binaries, cross-compiled from the x86_64 Linux runner because
  Kotlin/Native publishes no linux-aarch64 host compiler (#19)
- Homebrew formula now selects between Linux ARM64 and x64 builds
- CI smoke tests that run the built binary on every platform, covering `--version`, `--help`
  and a live template generation. This is the first coverage of the real network, TLS,
  unzip/tar and placeholder-rewriting path, which the unit tests mock out
- The aarch64 smoke test runs on real ARM hardware, since that binary is cross-compiled and
  cannot execute on its build host
- detekt static analysis, run by `make lint` and by CI. Existing findings are recorded in
  `config/detekt-baseline.xml` so they do not block the build, while new ones fail it (#24)

### Fixed

- The release workflow could publish a corrupted release when triggered by `workflow_dispatch`
  from a branch. The tag check was skipped rather than failed, so the job succeeded and the
  release was named after the branch ref, which then propagated into the Homebrew formula and
  Scoop manifest via the auto-merged manifest PR. It now fails closed on any non-tag ref
- Template extraction on Windows failed whenever Git for Windows was installed, because `tar`
  on PATH resolves to GNU tar, which cannot read zip archives. The Windows-bundled bsdtar is
  now invoked by absolute path, with a PowerShell `Expand-Archive` fallback
- A failed extraction reported `Project generation complete!` and exited `0`. Extraction
  failures, an unrecognized project folder and an empty result now report an error and exit `1`

### Changed

- Launcher resolves `aarch64`/`arm64` on Linux to `kmpli-linux-arm64` instead of reporting the
  architecture as unsupported
- Linux CI runners pinned to `ubuntu-24.04` rather than `ubuntu-latest`, ahead of the
  `ubuntu-latest` migration to Ubuntu 26
- Gradle and Kotlin/Native caches are keyed per build target, so the two Linux targets no
  longer share one cache entry
- `make sanity` now runs lint before tests and build
- `Kmpli.parse()` decomposed from 79 lines into `printHelp`, `resolveProject` and a handler per
  generation mode. Name defaulting, package ID derivation and validation were previously
  duplicated verbatim in the template and platform branches and now share one function (#26)
- Invalid user input raises `InvalidInputException` rather than `IllegalStateException`, so a
  user mistake can no longer be confused with a violated internal invariant. Input errors now
  also suggest `kmpli --help`, which environment and IO failures deliberately do not (#28)

## [1.4.0] - 2026-10-14

### Added

- `--version` / `-v` flag reporting the version declared by `appVersion` in `gradle/libs.versions.toml`
- Release job that refuses to publish a tag disagreeing with `appVersion`
- Unit tests for the TUI wizard's selection labels and the wizard-to-CLI argument contract (new `nativeTest` source set)

### Fixed

- Invalid input now prints the error and exits `1` instead of aborting with a Kotlin stack trace and `SIGABRT`
- Spurious `Unknown argument` when a value was passed as `--name Foo` rather than `--name=Foo`
- `--name` help text omitted spaces, which project names may contain
- `--pid` help text omitted the 100-character limit
- `--name` error message listed `-` as allowed without stating that the first character must be a letter or digit
- `--pid` error message described the rule as a valid Java package name, when lowercase segments are required
- `--platforms` error message rendered with no value when an entry was empty (e.g. `android,,ios`)
- Homebrew command in generated release notes omitted the tap URL, so `brew tap chornge/kmpli` resolved to a nonexistent repository
- Generated release notes included the previous release's `Update package manifests` commit
- Launcher on Linux ARM64 tried to download a binary that is never published, and now reports the architecture as unsupported (#19)
- Makefile `install` on Windows used cmd.exe syntax while every other target requires a POSIX shell
- Makefile `uninstall` left the launcher, batch wrapper and PATH entry created by `install.ps1` in place
- Makefile `sanity` prerequisites could run out of order under `make -j`

### Changed

- Flag names must match exactly, so a typo such as `--nameXYZ=Foo` is reported rather than accepted as `--name`
- `--platforms` entries must be fully formed, so `ios(swiftui` and `android!!!` are rejected rather than silently using the default UI
- TUI template selection resolves ids by exact match against the template list instead of splitting the label on a separator
- `make test` runs `./gradlew allTests`, matching the test job in CI
- Makefile rewritten with a shared Unix branch, self-documenting `help`, and a guard for unsupported hosts
- README documents supported platforms, uninstalling, the Makefile targets, exit codes and the flag constraints

## [1.3.0] - 2026-01-13

### Added

- Interactive TUI wizard when running `kmpli` with no arguments
- Arrow-key navigation on supported terminals, numbered prompts as fallback
- Circular navigation (wrap-around) for arrow keys in selection lists
- Back navigation throughout the wizard with state persistence
- Cursor position preservation in platform toggle selection
- Vim-style j/k keys for navigation
- Styled interface with color palette
- UI framework selection for iOS (Compose/SwiftUI) and Web (Compose/React) in TUI
- Default hints for project name (CMPProject) and package ID (org.example.app)

### Fixed

- Memory leaks in native platform operations (proper try-finally for nativeHeap allocations)
- Inconsistent default package ID generation between template and platform modes
- Invalid package ID generation when project name starts with a digit
- Overly broad exception catching in file operations (now catches only IOException)
- ZIP extraction failing when project name contains spaces

### Changed

- Default package ID now sanitizes special characters and handles edge cases

## [1.2.11] - 2026-01-02

### Changed

- Release workflow uses `--admin` merge to bypass required checks for manifest-only PRs

## [1.2.10] - 2026-01-02

### Changed

- Branch protection rules updated to allow automated PR auto-merge

## [1.2.9] - 2026-01-02

### Changed

- Release workflow now creates PR for package manifest updates (Homebrew/Scoop) with auto-merge enabled
- Package manifest PR branches auto-delete after merge
- Makefile `sanity` target (clean, test, build)

## [1.2.7] - 2026-01-02

### Added

- Package directory renaming to match `--pid` parameter (e.g., `com/jetbrains/kmpapp` → `io/example/myapp`)
- Support for library template folder detection during extraction

### Fixed

- Library template (`--template="library"`) now correctly renames extracted folder to project name
- Native UI templates now use correct package ID for replacements
- Each template now has its own `oldPackageId` for accurate placeholder replacement

### Changed

- Templates now store their default package ID for proper placeholder replacement
- CI/CD uses `macos-15-intel` runner for macOS x64 builds (replacing retired `macos-13`)

## [1.2.6] - 2025-12-16

### Added

- Homebrew formula for macOS/Linux installation (`brew tap chornge/kmpli`)
- Scoop manifest for Windows installation (`scoop bucket add kmpli`)
- Auto-update of package manifests on release
- Input validation for project names and package IDs
- Path traversal prevention in file operations
- HTTP response validation (status codes)
- Package ID length validation (max 100 chars)
- Tag format validation in PowerShell launcher

### Changed

- CI/CD workflow Tests (only runs on Linux)
- CI/CD workflow Builds (skipped for documentation-only changes)
- Windows ZIP extraction uses `tar -xf` instead of `unzip`

## [1.2.2] - 2025-11-15

### Changed

- Maintenance release with minor updates

## [1.2.1] - 2025-11-15

### Changed

- Version bump and stability improvements

## [1.2.0] - 2025-11-15

### Added

- Major feature release

### Changed

- Updated dependencies

## [1.1.3] - 2025-11-15

### Changed

- Cleaned up CI/CD workflows
- Optimized for smaller compressed file size

## [1.1.1] - 2025-11-15

### Changed

- Version bump

## [1.1.0] - 2025-11-15

### Added

- Initial stable release with core functionality

### Features

- Generate Kotlin Multiplatform projects from CLI
- Support for Android, iOS, Desktop, Web, and Server targets
- Template-based generation (shared-ui, native-ui, library)
- Amper build system templates
- Platform-based generation via JetBrains KMP API
- Cross-platform binaries (macOS, Linux, Windows)
- Smart launcher with auto-download of binaries

## [0.2.5] - 2025-11-15

### Changed

- Pre-release improvements

## [0.2.4] - 2025-11-15

### Added

- Initial pre-release
