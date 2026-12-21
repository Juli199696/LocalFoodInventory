# LocalFoodInventory

Vorrats-Tracker für zuhause – Android-App fürs Tablet + kleiner Server (Docker).

**Funktionen**
- 🧊 Virtueller Kühlschrank & 📦 Lager – Artikel schön als Kacheln dargestellt
- ⏰ Ablauf-Warnungen (bald fällig / abgelaufen) mit farbigen Rahmen
- 🔎 Barcode-Scanner (OpenFoodFacts): Produkt erkennen, Foto + Name anzeigen, direkt zuordnen
- 🤖 KI-Fotoanalyse: Foto vom Kühlschrank/Lager machen → lokales LLM (Vision) erkennt die Artikel
  und ordnet sie dem Katalog zu (über den Server-Endpunkt `/api/scan`)
- 🖼️ Produktfotos aus OpenFoodFacts (werden serverseitig gecacht)
- Katalog mit ~180 typischen Lebensmitteln deutscher Haushalte (`server/foods.json`)

## Architektur

```
┌─────────────┐   HTTP    ┌──────────────────┐   Vision   ┌────────────┐
│ Android-App │ ────────▶ │ Server (FastAPI) │ ─────────▶ │ LLM (STrata│
│ (Tablet)    │ ◀──────── │ + SQLite + Cache │ ◀───────── │  lokal)    │
└─────────────┘           └────────┬─────────┘            └────────────┘
                                   │ Barcode-Lookup
                                   ▼
                          OpenFoodFacts (Fotos/Produkte)
```

## Server starten

### Mit Docker (empfohlen)
```bash
docker compose up -d --build
# oder mit Podman:
podman compose up -d --build   # bzw. podman-build + podman-run, siehe unten
```
Der Server lauscht auf **Port 8095**. Daten (Inventar + Foto-Cache) liegen im Volume `lfi-data` unter `/data`.

Ohne Docker direkt lokal:
```bash
cd server
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
LFI_DATA=./.local-data STRATA_URL=http://127.0.0.1:47831/v1 .venv/bin/uvicorn main:app --host 0.0.0.0 --port 8095
```

**Hinweis Docker + LLM nur auf localhost:** Lauscht das LLM nur auf `127.0.0.1`
(bei STrata der Fall), kann der Container es nicht direkt erreichen. Dann den
mitgelieferten Forwarder starten und die URL anpassen:
```bash
./server/strata-forward.sh            # 0.0.0.0:47832 -> 127.0.0.1:47831
STRATA_URL=http://host.docker.internal:47832/v1 podman compose up -d --build
```

### Konfiguration (Env-Variablen)
| Variable | Default | Bedeutung |
|---|---|---|
| `STRATA_URL` | `http://host.docker.internal:47831/v1` | OpenAI-kompatibles LLM für Fotoanalyse |
| `STRATA_MODEL` | `qwen4-35b-a3b-ud-q4_k_xl` | Modellname |
| `LFI_DATA` | `/data` | Datenverzeichnis (DB + Fotos) |
| `PORT` | `8095` | HTTP-Port |

## Android-App bauen

```bash
cd android
export ANDROID_HOME=~/Android   # oder sdk.dir in local.properties
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Auf dem Tablet installieren:
```bash
adb install app-debug.apk
```

**Wichtig:** In der App unter „Mehr“ die Server-URL eintragen. Im Waydroid-Emulator ist der
Host unter `http://192.168.240.1:8095` erreichbar, im WLAN z.B. `http://<PC-IP>:8095`.

## Waydroid-Test

```bash
adb connect 192.168.240.112:5555   # Waydroid-Container
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell monkey -p de.juli1.localfoodinventory 1   # App starten
```

## API-Überblick

| Methode | Pfad | Zweck |
|---|---|---|
| GET | `/api/health` | Health-Check |
| GET | `/api/foods?q=…` | Katalog (Suche) |
| GET/POST/PATCH/DELETE | `/api/items[/{id}]` | Inventar |
| GET | `/api/alerts?days=3` | bald ablaufend/abgelaufen |
| GET | `/api/barcode/{code}` | OpenFoodFacts-Lookup |
| GET | `/api/foods/{id}/photo` | Produktfoto (OFF-Cache) |
| POST | `/api/scan` | Bildupload → LLM-Vision-Analyse |

## Datenquellen & Lizenzen

- **Rezepte (`server/recipes.json`)**: enthält Rezepte aus [jibran137/rezepte](https://github.com/jibran137/rezepte) — **MIT License**, Copyright (c) 2026 rezepte contributors — sowie einen eigenen Hauskatalog mit Standardrezepten. Der Server gleicht deinen Vorrat offline gegen diese Sammlung ab (`/api/recipe_matches`).
- **Lebensmittel-Photos/Namen**: Open Food Facts (ODbL/Datenbank), [world.openfoodfacts.org](https://world.openfoodfacts.org).
- Optional als Online-Ergänzung geeignet: **TheMealDB** (frei nutzbare Rezept-API ohne Signup), öffentliche Kochbücher auf [Project Gutenberg](https://www.gutenberg.org/ebooks/63883) (Public Domain).
