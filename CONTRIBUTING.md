# Contributing to FinBowl

Thank you for your interest in contributing to **FinBowl**. We welcome contributions from developers, testers, designers, and documentation contributors.

---

## Community & Upstream Notice

- **Unofficial Community Project:** FinBowl is an independent, unofficial community project (forked from [Fishbowl](https://github.com/Suz41/Fishbowl)) and is not affiliated with, maintained by, or endorsed by the official Jellyfin project or its core developers.
- **Do Not Contact Upstream Jellyfin:** Please do not submit bug reports, support tickets, or inquiries regarding FinBowl to official Jellyfin forums, issue trackers, or Discord servers. Direct all contributions, questions, and issues exclusively to this repository (`Suz41/FinBowl`).
- **Standalone Low-RAM Scope:** FinBowl focuses solely on lightweight, low-RAM Jellyfin Server hosting. Please do not submit PRs re-adding torrent clients, indexers, or `*arr` companion daemons.
- **Tone & Code Hygiene:** This project enforces a strict zero-emoji policy across all code, commit messages, documentation, UI strings, and issue templates.

---

## Ways to Contribute

### Report Bugs
Found a bug or runtime exception? Please open an issue on GitHub with:
- Clear description of the unexpected behavior
- Exact device model, total RAM, active `LowRamConfig` profile, Android OS version, and chipset architecture (ARM64)
- Step-by-step reproduction instructions
- Relevant log output (use the **Console** Live/Disk Serilog viewer, **Export Diagnostics**, or `adb logcat`)
- Screenshots or screen recordings for UI defects

### Suggest Enhancements
Have an architectural idea or low-RAM optimization? Open an issue detailing:
- Clear explanation of the proposed feature
- Motivation and practical utility for standalone low-memory self-hosted streaming
- Proposed implementation approach or API constraints (e.g., Android SELinux, Bionic libc compatibility, `.NET 10` GC limits)

### Improve Documentation
Contributions to project documentation, technical guides, and code comments are welcome:
- Fix factual inaccuracies, outdated instructions, or typos
- Improve setup and LMK-prevention guides for specific Android OEMs (Xiaomi, Vivo, Samsung, Android TV boxes, etc.)
- Expand hardware transcoding and local/Tailscale networking documentation

### Submit Code Changes
To contribute code to FinBowl:

1. **Fork the Repository:** Create your own fork on GitHub.
2. **Branch from `main`:** `git checkout -b feature/your-feature-name`
3. **Make Surgical Edits:** Keep changes targeted and modular. Avoid unnecessary formatting churn.
4. **Adhere to Code Style:**
   - Pure Dark Mode palette for UI components (`#121316` background, `#1E2025` card surface, `#272930` elevated/pressed, `#00A4DC` cyan accent).
   - Zero emojis in Java/Kotlin code, strings, log messages, and documentation.
   - Maintain compatibility across supported Android APIs (API 21 build floor; API 24–36 runtime).
5. **Verify Builds & Tests:**
   - Run `./gradlew :app:compileDebugKotlin :app:compileDebugJavaWithJavac :app:testDebugUnitTest` and confirm all tests pass.
   - Confirm `./gradlew assembleDebug` (and `./gradlew assembleRelease -PvalidateReleaseCompilation=true`) pass with zero errors.
6. **Submit a Pull Request:** Open a PR against `main` with a clear explanation of changes, test evidence, and related issue numbers.

---

## Development Environment Setup

### Prerequisites
- Linux, macOS, Windows 10/11, or Termux (`aarch64`)
- OpenJDK 17 or OpenJDK 21
- Android SDK Platform 36 & Build Tools (`compileSdk 36`)
- Android NDK (r25+ / Termux ARM64 NDK r30 via `JITPACK_NDK_VERSION`)
- Physical ARM64 Android device with USB debugging enabled (recommended)

### Build and Verification Commands
```bash
# Clone the repository
git clone https://github.com/Suz41/FinBowl.git
cd FinBowl

# Compile Kotlin, Java, and native C/C++ components
./gradlew :app:compileDebugKotlin :app:compileDebugJavaWithJavac

# Run unit tests
./gradlew testDebugUnitTest

# Run Android Lint analysis
./gradlew :app:lintDebug

# Compile debug APK
./gradlew assembleDebug

# Install directly to connected device
adb install -r -d app/build/outputs/apk/debug/FinBowl-*-debug-*.apk

# Compile production release APK
./gradlew assembleRelease
```

---

## Pull Request Checklist

Before submitting your pull request, verify:
- [ ] Code compiles cleanly with `./gradlew assembleDebug` and `./gradlew testDebugUnitTest` passes with zero failures.
- [ ] No emojis in code, commits, comments, or documentation.
- [ ] UI changes adhere to the Pure Dark Mode palette (`#121316`, `#1E2025`, `#272930`, `#00A4DC`).
- [ ] Storage paths respect Android SELinux constraints (test external drive handling if applicable).
- [ ] Commit message is descriptive, concise, and follows conventional commit formatting.
