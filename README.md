# Visor YT Music

Hands-free YouTube Music companion for Meta smart glasses via [Visor](https://github.com/macedonga/visor) and the Visor Development Kit (VDK) — with personal library OAuth 2.0 PKCE, zero backend servers, and direct playback in YouTube Music or Metrolist.

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)
[![Visor VDK](https://img.shields.io/badge/Visor%20VDK-0.1.3-5CC8FF.svg)](https://github.com/macedonga/visor-kit)
[![Android API 31+](https://img.shields.io/badge/Android-API%2031%2B-3DDC84.svg)](https://developer.android.com/)

---

## What It Does

| Capability | Details |
| --- | --- |
| **Google OAuth 2.0 PKCE** | Pure on-device Authorization Code + PKCE (`S256`) flow with `youtube.readonly` scope — **no backend server required**. Accesses your private/personal playlists, **Liked Music (`LL`)**, and general music/podcast search, with automatic token refresh and one-tap revocation. |
| **API Key Fallback** | Optional YouTube Data API v3 key mode (`X-Goog-Api-Key`) for quick unauthenticated public track and public playlist search without signing into Google. |
| **4 Visor Assistant Tools** | Registers `ytm_play_track`, `ytm_list_playlists`, `ytm_play_playlist`, and `ytm_play_liked` on `visor.assistant.tools` (`Scope.ASSISTANT`) so your glasses' AI assistant can browse and play your library naturally. |
| **Direct Voice Triggers** | Subscribes to `visor.voice.requests` (`Scope.VOICE`) AND declares a cold-start `VoiceLaunchActivity` (`com.macedonga.visor.kit.action.VOICE`) for phrases such as `youtube music`, `yt music`, `mes playlists`, `titres likés`, `liked music`, and `my playlists`. |
| **Smart Playlist Resolution** | Fuzzy, accent-insensitive matching against your personal playlists (plus built-in English & French aliases for Liked Music → `LL`), falling back to public playlist search. Resolves the first track so playback starts immediately via `watch?v=<first>&list=<playlistId>`. |
| **Player Choice & Lockscreen Fallback** | Launches directly into **YouTube Music** (`com.google.android.apps.youtube.music`) or **Metrolist** (`com.metrolist.music`). When Android's Background Activity Launch restrictions or a locked screen prevent opening the player automatically, posts a high-importance clickable notification so playback starts in one tap. |

---

## Assistant Tools Reference

| Tool | Arguments | Behavior |
| --- | --- | --- |
| `ytm_play_track` | `query` (string, required) | Searches YouTube Music (preferring Music category `10`, with unfiltered fallback) and starts playing the top result. |
| `ytm_list_playlists` | *(none)* | Lists the wearer's personal YouTube Music playlists with track counts (requires Google OAuth). |
| `ytm_play_playlist` | `name` (string, required) | Matches a personal playlist (or Liked Music alias, or public playlist fallback) and starts playback immediately from its first track. |
| `ytm_play_liked` | `shuffle` (boolean, optional) | Starts playing the wearer's Liked Music (`LL`) playlist, optionally picking a random liked track in shuffle mode. |

---

## Architecture

```mermaid
flowchart LR
    Glasses["Meta Smart Glasses"] <-->|"Bluetooth / Assistant / Voice"| Visor["Visor App"]
    Visor <-->|"Visor VDK 0.1.3 (IPC)"| Bridge["Visor YT Music (Foreground Bridge Service)"]
    Bridge <-->|"OAuth 2.0 PKCE / API Key"| YTAPI["YouTube Data API v3"]
    Bridge -->|"watch / playlist Deep Link"| Player["YouTube Music or Metrolist"]
    Bridge -.->|"Locked Screen / BAL Fallback"| Notif["High-Priority Tap Notification"]
    Notif --> Player
```

### Module Layout

- `auth/` — `SecretStore` (Android Keystore AES-256-GCM), `GoogleOAuthManager` (PKCE S256, ephemeral `127.0.0.1` loopback `ServerSocket` & `com.visorapps.ytmusic:/oauth2redirect` custom URI), `OAuthCallbackActivity`.
- `api/` — `YouTubeMusicApi` (pure `HttpURLConnection` + `kotlinx.serialization`, Bearer OAuth with `X-Goog-Api-Key` fallback, fuzzy accent-insensitive playlist matching).
- `player/` — `YouTubeMusicLauncher` (YouTube Music / Metrolist selection, installed checks, background/lockscreen notification fallback).
- `domain/` — `MusicCommandHandler` (shared engine for Assistant tools, Voice requests, cold-start `VoiceLaunchActivity`, and phone UI quick tests), `ActivityLogStore`, `AppPreferences`.
- `service/` — `VisorBridgeService` (persistent `specialUse` foreground service with scope deduplication and exponential reconnect backoff).
- `ui/` — Compose Material 3 Visor-dark UI (`MainActivity`, `MainViewModel`, `VoiceLaunchActivity`, modular status/account/library/log cards).

---

## Setup Guide

### 1. Connect to Visor

1. Install **Visor** and **YouTube Music** (or **Metrolist**) on your Android phone (Android 12 / API 31+).
2. Install and open **Visor YT Music**.
3. Allow notifications when prompted (required for the persistent bridge service and lockscreen playback notifications).
4. Tap **Grant Visor Scopes** and approve **Assistant**, **Voice**, and **State** on Visor's consent screen.
5. Toggle **Background Bridge** on.

### 2. Google Cloud OAuth 2.0 Setup (Personal Library & Liked Music)

Because **Visor YT Music** runs 100% on-device with no third-party backend, you bring your own free Google Cloud OAuth client:

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create (or select) a project.
2. Go to **APIs & Services → Library**, search for **YouTube Data API v3**, and click **Enable**.
3. Go to **APIs & Services → OAuth consent screen**:
   - Choose **External** (or Internal if on Workspace) and fill in the required app name & contact email.
   - Under **Scopes**, add `https://www.googleapis.com/auth/youtube.readonly`.
   - Under **Test users**, add your own Google account email (required while the app stays in Testing mode — no Google verification needed for personal use).
4. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - Select **Desktop app** *(recommended — requires zero SHA-1 fingerprint setup; Google allows `http://127.0.0.1:<port>` loopback redirects out of the box)*.
   - Copy the generated **Client ID** and **Client Secret**.
5. Open **Visor YT Music → Account & Credentials**:
   - Select **Desktop Loopback (Recommended)**.
   - Paste your **Client ID** and **Client Secret**.
   - Tap **Sign in with Google** and approve read-only YouTube access in Chrome Custom Tabs. Your playlists will load automatically.

> [!TIP]
> **Alternative — Android Custom URI Client:** If you prefer an **Android** OAuth client (no Client Secret), create one with package name `com.visorapps.ytmusic` and your signing key's SHA-1 fingerprint, enable custom URI scheme redirects (`com.visorapps.ytmusic:/oauth2redirect`), and select **Android Custom URI** in the app.

### 3. Quick Alternative — Public API Key Only

If you only need public track and public playlist search (without personal playlists or Liked Music):

1. In Google Cloud Console (**Credentials → Create Credentials → API key**), create a key restricted to **YouTube Data API v3**.
2. Paste it under **Optional YouTube Data API v3 Key (Fallback)** in **Visor YT Music** and tap **Save Key**.

---

## Privacy & Security

- **On-device encryption:** OAuth access tokens, refresh tokens, client secrets, and fallback API keys are encrypted at rest with a hardware-backed **Android Keystore AES-256-GCM** key (`SecretStore.kt`).
- **No cloud backups of secrets:** `android:allowBackup="false"` and `res/xml/data_extraction_rules.xml` explicitly exclude encrypted credential preferences from cloud backup and device transfer.
- **Zero telemetry or third-party servers:** Network traffic goes directly between your phone, Google OAuth (`accounts.google.com` / `oauth2.googleapis.com`), and YouTube Data API v3 (`www.googleapis.com`).
- **Redacted logs:** OAuth tokens, refresh tokens, client secrets, API keys, and glasses serial numbers are never logged or displayed in the in-app activity log.

---

## Build from Source

### Prerequisites

- **JDK 21**
- **Android SDK** with **Compile SDK 37** (Android 17)
- `local.properties` at the repository root pointing to your Android SDK:
  ```properties
  sdk.dir=/path/to/your/android-sdk
  ```

### Compile Debug APK

```bash
./gradlew :app:assembleDebug
```

The APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Run Android Lint:

```bash
./gradlew :app:lintDebug
```

---

## Localization & Accessibility

- Fully localized in **English** (`values/strings.xml`) and **French** (`values-fr/strings.xml`), including bilingual voice command parsing.
- Built for **TalkBack / WCAG 2.2 AA**: semantic section headings, localized `contentDescription` labels on all interactive controls, clear scope state announcements, and ≥ 48 dp touch targets.

---

## Credits & Disclaimer

- Built on [**Visor**](https://github.com/macedonga/visor) and the [**Visor Development Kit (`visor-kit`)**](https://github.com/macedonga/visor-kit) by [@macedonga](https://github.com/macedonga).
- Licensed under the [Apache License 2.0](LICENSE).
- **Disclaimer:** Visor YT Music is an independent, open-source community companion app. It is not affiliated with, endorsed by, or sponsored by Meta Platforms, Inc. or Google LLC / YouTube.
