<p align="center">
  <img src="art/finbowl_logo.svg" width="120" height="120" alt="FinBowl Logo" />
</p>

<h1 align="center">FinBowl</h1>

<p align="center">
  <b>Lightweight, Low-RAM-Optimized Standalone Jellyfin Server 12.4.0 Host for Android ARM64</b><br>
  <i>Native POSIX execution on Android Bionic libc without containers, root, or companion media-stack bloat.</i>
</p>

<p align="center">
  <a href="https://github.com/Suz41/FinBowl/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/Suz41/FinBowl/build.yml?branch=main&style=flat-square&logo=githubactions&logoColor=white&label=CI" alt="Build Status" /></a>
  <a href="https://github.com/Suz41/FinBowl/releases"><img src="https://img.shields.io/badge/Version-v1.0.0--beta.1-00A4DC?style=flat-square" alt="Current Version" /></a>
  <a href="https://jellyfin.org"><img src="https://img.shields.io/badge/Jellyfin%20Core-12.4.0-9B59B6?style=flat-square&logo=jellyfin&logoColor=white" alt="Jellyfin" /></a>
  <a href="https://dotnet.microsoft.com"><img src="https://img.shields.io/badge/.NET-10.0%20ARM64-512BD4?style=flat-square&logo=dotnet&logoColor=white" alt=".NET" /></a>
  <a href="https://android.com"><img src="https://img.shields.io/badge/Platform-Android%20ARM64-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL%20v3.0-F1C40F?style=flat-square" alt="License" /></a>
</p>

---

## Overview

FinBowl is a focused, lightweight fork of [Fishbowl](https://github.com/Suz41/Fishbowl) built specifically to host **Jellyfin Server 12.4.0** reliably on everyday and low-memory Android ARM64 devices (including 1–3 GB RAM phones and TV boxes) using Microsoft .NET 10.0 and Android Bionic libc. All companion automation daemons have been removed to keep storage footprint, memory pressure, and background CPU usage minimal.

- **Standalone Jellyfin Core:** Ships solely Jellyfin Server 12.4.0, .NET 10.0.12 Runtime, FFmpeg 7.1.4-Jellyfin, OpenSSL 3.x, and SQLite3 inside an XZ-compressed bootstrap (~149 MB bundled asset payload).
- **Low-RAM Optimization Engine (`LowRamConfig`):** Automatically detects device memory and configures deterministic .NET 10 GC caps and FFmpeg throttling profiles (`Auto`, `Ultra-Low` 1–2 GB RAM, `Low RAM` 3 GB RAM, `Balanced` 4 GB+ RAM) to prevent Android Low Memory Killer (LMK) terminations.
- **Unprivileged Execution:** Runs entirely in standard Android user space without requiring root, Docker, or unlocked bootloaders.
- **Focused 3-Tab Interface:** Streamlined **Home** (Server Health, Memory Profile, LAN/Tailscale URL), **Console** (Live & On-Disk Jellyfin Serilog viewer), and **Settings** (Low-RAM profile picker, storage breakdown, diagnostics, backup/restore, and About).
- **Hardware-Backed Protection:** Authenticated AES-256-GCM credential encryption via AndroidKeyStore (`FinBowlKeystoreCrypto`) and zombie process containment (`FinBowlSecurityManager`).
- **Crash-Resilient Storage & Migration:** Atomic media operations, non-destructive `.quarantine/` retention, SQLite PRAGMA integrity-validated backups, and backward-compatible restore support for legacy FishBowl archives and `/FishbowlMedia` folders.
- **Zero Telemetry:** 100% offline, local-network operational, with zero analytics or tracking SDKs.

---

## Service Endpoint & Low-RAM Profiles

### Network Endpoint
FinBowl exposes a single service on local loopback (`127.0.0.1`) and active LAN / Tailscale interfaces:

| Service | Port | Runtime | Primary Function |
| :--- | :--- | :--- | :--- |
| **Jellyfin Core** | `8096` | .NET 10.0.12 ARM64 | Media streaming server, web client & library management |

### Memory & Low-RAM Profiles (`LowRamConfig`)
Select **Memory & Low-RAM Profile** in **Home** or **Settings** to tune .NET 10 (`DOTNET_gcServer=0`) and FFmpeg behavior (`JellyfinEncodingConfig`):

| Profile Mode | Target Device RAM | .NET GC Heap Hard Limit | `DOTNET_GCConserveMemory` | FFmpeg Threads |
| :--- | :--- | :--- | :--- | :--- |
| **Auto (Recommended)** | Auto-detected | Scales per detected tier | `9` / `6` / `3` | Tier-based |
| **Ultra-Low** | 1–2 GB RAM | 224–384 MB (24% RAM) | `9` (aggressive) | `2` (throttled) |
| **Low RAM** | 3 GB RAM | 384–704 MB (28% RAM) | `6` (moderate) | `2` (throttled) |
| **Balanced** | 4 GB+ RAM | 768–1536 MB (38% RAM) | `3` (standard) | Auto (`-1`) |

---

## Quick Start

### Prerequisites
- 64-bit ARM device (`arm64-v8a` / `aarch64`)
- Android 7.0 (API 24) or newer recommended (Android 11–16 supported; project `minSdk` 21)
- **1–2 GB RAM minimum** (use **Ultra-Low** or **Auto** profile on 1–3 GB devices)
- ~750 MB free internal storage for unpacked runtime extraction

### Installation
1. Download the FinBowl APK from [Releases](https://github.com/Suz41/FinBowl/releases).
2. Install the APK and grant necessary permissions:
   - **All-Files Access (`MANAGE_EXTERNAL_STORAGE`):** Required for indexing external and shared media folders.
   - **Battery Optimization Exemption:** Set battery usage to **Unrestricted** to keep the Jellyfin foreground service running reliably.
3. Launch FinBowl and wait for the `.tar.xz` Jellyfin runtime extraction to finish.
4. Select your preferred **Memory & Low-RAM Profile** if needed, tap **Start Server**, and open Jellyfin at `http://localhost:8096` (or via the Home Screen Widget / Quick Settings tile).

---

## Storage & Backup Specifications

### Directory Architecture
FinBowl provisions a unified media repository on shared storage (while preserving compatibility with existing `/FishbowlMedia/` paths when detected):

```text
/storage/emulated/0/FinBowlMedia/
|-- Movies/       # Movie library collection
|-- TV/           # TV series library collection
|-- Music/        # Audio library collection
|-- Books/        # Books and audiobook collection
|-- Downloads/    # Media import staging folder
|-- Data/         # Mirrored Jellyfin database snapshots
|-- Password/     # Temporary password-reset PIN mirror (5-min expiry)
|-- Backups/      # Timestamped configuration and database backups
|-- Other/        # Uncategorized media storage
`-- .quarantine/  # 7-day retention safety quarantine for orphaned folders
```

### Automated Backup & Integrity Protection
- **PRAGMA Integrity Verification:** Pre-export and pre-restore SQLite integrity checks protect against database corruption.
- **WAL/SHM Journal Coordination:** Stale SQLite write-ahead journals are cleared during restore to prevent replay corruption.
- **Rollback Snapshots & Legacy Restore:** Automated safety snapshots protect active databases during restore, and FinBowl accepts both `FinBowl_Backup_*.zip` and legacy `FishBowl_Backup_*.zip` archives.

---

## Building from Source

```bash
# Clone the repository
git clone https://github.com/Suz41/FinBowl.git
cd FinBowl

# Run automated unit test suite
./gradlew testDebugUnitTest

# Assemble debug APK (ARM64)
./gradlew assembleDebug

# Assemble release APK (with ProGuard/R8 shrinking)
./gradlew assembleRelease
```

---

## Security & Privacy Summary

For vulnerability reporting and detailed security invariants, see [SECURITY.md](SECURITY.md).

- **Sandboxed Execution:** `.NET 10` (`dotnet jellyfin.dll`), FFmpeg, and SQLite run strictly inside the unprivileged `com.finbowl.app` UID sandbox.
- **Encrypted Credentials:** Sensitive credentials are encrypted using AES-256-GCM backed by AndroidKeyStore ([FinBowlKeystoreCrypto](app/src/main/java/com/finbowl/app/security/FinBowlKeystoreCrypto.java)).
- **Orphan Process Containment:** [FinBowlSecurityManager](app/src/main/java/com/finbowl/app/security/FinBowlSecurityManager.kt) detects and reclaims orphaned Jellyfin/FFmpeg processes occupying port `8096`.
- **Zero Telemetry:** Zero analytics SDKs, zero ad libraries, and zero background tracking connections.

---

## Compliance & Legal Disclosures

> [!IMPORTANT]
> **Lawful Media & Anti-Piracy Policy**
> FinBowl is strictly an open-source personal homelab media server utility. FinBowl does **not** include torrent clients, indexers, download automation daemons, or media scrapers, and does **not** host, stream, provide, index, download, or distribute any copyrighted media files or unlawful content. Users assume sole and exclusive legal responsibility for complying with all applicable copyright and intellectual property laws in their respective jurisdictions.

> [!IMPORTANT]
> **AI-Assisted Development Disclosure**
> Architectural refactoring, implementation routines, bug fixes, and technical documentation across this repository are developed with the assistance of artificial intelligence systems (including Google DeepMind Antigravity and Gemini CLI). All generated code, build configurations, and tests undergo human review and automated unit/build verification prior to release.

---

## Acknowledgements

FinBowl builds upon the work of these open-source projects:

- **[Fishbowl](https://github.com/Suz41/Fishbowl):** Upstream Android host architecture by **Sujal Achari** ([@Suz41](https://github.com/Suz41)) from which FinBowl was forked.
- **[Jellyfin Project](https://jellyfin.org):** Free software media system and streaming server.
- **[Microsoft .NET](https://dotnet.microsoft.com):** High-performance ARM64 Linux/Bionic runtime environment.
- **[FFmpeg Project](https://ffmpeg.org) / [jellyfin-ffmpeg](https://github.com/jellyfin/jellyfin-ffmpeg):** Hardware and software media transcoding engine.
- **[Termux Project](https://termux.dev):** Android terminal userland and POSIX execution tooling.

---

## License & Project Status

- **Project Status:** Independent community project. Not affiliated with, endorsed by, or sponsored by Jellyfin, Microsoft, Termux, or Google LLC.
- **License:** Licensed under the [GNU General Public License v3.0 (GPLv3)](LICENSE). See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for complete upstream license notices and source attributions.
- **Author & Maintainer:** Created and maintained by **Sujal Achari** ([@Suz41](https://github.com/Suz41)).
