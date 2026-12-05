# Dota Companion

Personal non-commercial Android app for Dota 2: tournaments, teams/players stats, live matches, news (with source toggles), heroes/items/patch notes.

**Stack:** Kotlin, Jetpack Compose, Hilt, Retrofit/OkHttp, Room, DataStore, WorkManager  
**minSdk:** 35 (Android 15)

## Setup

1. Install [Android Studio](https://developer.android.com/studio) (or SDK + JDK 17).
2. Copy `local.properties.example` → `local.properties` and set:

```properties
sdk.dir=C\:\\Users\\YOUR_USER\\AppData\\Local\\Android\\Sdk
STEAM_API_KEY=
OPENDOTA_API_KEY=
LIQUIPEDIA_API_KEY=
```

3. Open the project in Android Studio and Run on a device/emulator with Android 15+.

### Free API keys

| Key | Required? | How to get |
|---|---|---|
| `STEAM_API_KEY` | Optional (Steam news works without it for public endpoint) | https://steamcommunity.com/dev/apikey |
| `OPENDOTA_API_KEY` | Optional (raises rate limits) | https://www.opendota.com/api-keys |
| `LIQUIPEDIA_API_KEY` | Optional; without it tournaments fall back to OpenDota leagues | Request free access at https://liquipedia.net/api (personal/educational; open-source required) |

## Features

- **Tournaments** — Past / Live / Upcoming (Liquipedia when keyed, else OpenDota leagues)
- **Teams & players** — Full OpenDota stats, roster, heroes, recent matches
- **Live** — Top live games with auto-refresh; local notifications for favorite teams
- **News** — Steam, Dota Blog, Dot Esports, JoinDota, GosuGamers; checkboxes in Settings; source badge on each article
- **Wiki** — Heroes, items, patch notes
- **Languages** — English / Russian

## Attribution

Tournament data may include Liquipedia content under **CC-BY-SA**. Match analytics via [OpenDota](https://www.opendota.com/).

## Build

Use **JDK 17** (or 21) for Gradle. Gradle 8.9 does not support JVM 25+.

In `local.properties` set (example):

```properties
org.gradle.java.home=C\:\\Program Files\\Axiom\\AxiomJDK-Pro-17-Full
```

In Android Studio / IntelliJ: **Settings → Build → Build Tools → Gradle → Gradle JDK → 17**.

```bash
./gradlew :app:assembleDebug
```

On Windows:

```bat
gradlew.bat :app:assembleDebug
```
