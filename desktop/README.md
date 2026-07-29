# NourTube Desktop (MVP proof-of-concept)

A **Compose Multiplatform (JVM)** desktop build of NourTube — a **separate project** from the Android
app. It shares no Gradle build with `../app`, so nothing here can affect the APK source.

Status: **MVP proof-of-concept.** App shell (Live TV / Library / Settings), personal + shared
flavors, portable + installer packaging, and a working **libVLC (VLCJ) player** on the Live TV screen
(paste a stream URL → Play). Channel list + bundled Xtream login, downloads, and the rest are next.

## Requirements
- JDK 17 (build). The packaged app bundles its own runtime — end users need **no Java**.
- **VLC installed** on the PC to play streams (NourTube uses VLC's libVLC engine). Free from videolan.org.

## Build & run (from this `desktop/` folder)
```
./gradlew.bat run                        # run personal (owner) build
./gradlew.bat run -Pflavor=shared        # run shared (handed-out) build
./gradlew.bat compileKotlin              # just compile
```

## Package
```
./gradlew.bat createDistributable                 # PORTABLE, no-install app image (personal)
./gradlew.bat createDistributable -Pflavor=shared # portable shared build
./gradlew.bat packageMsi                          # Windows .msi installer (personal)
```
Portable output: `build/compose/binaries/main/app/<name>/<name>.exe` — a self-contained folder
(~165 MB, bundled JRE). Zip it and run the `.exe` on any Windows PC; nothing to install.

Note: `createDistributable` overwrites the app-image folder each run, so build one flavor, copy the
folder aside, then build the other if you want both at once.

## Flavors
`-Pflavor=shared` selects the handed-out build; default is `personal` (owner). The choice is baked
into a generated `BuildFlavor` constant — the desktop equivalent of the Android product flavors.
