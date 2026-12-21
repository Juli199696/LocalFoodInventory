"""LocalFoodInventory Server.

REST-API für die Android-App:
  - Inventar (Kühlschrank / Lager) verwalten
  - Lebensmittel-Katalog (foods.json)
  - Barcode-Lookup über OpenFoodFacts
  - LLM-Fotoanalyse (Vision) über ein OpenAI-kompatibles LLM (z.B. STrata)
  - Produktfotos (Cache, Quelle: OpenFoodFacts)
"""
from __future__ import annotations

import base64
import datetime as dt
import difflib
import json
import os
import re
import sqlite3
import threading
from pathlib import Path

import httpx
from fastapi import FastAPI, File, HTTPException, Query, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel

DATA_DIR = Path(os.environ.get("LFI_DATA", "/data"))
DATA_DIR.mkdir(parents=True, exist_ok=True)
PHOTO_DIR = DATA_DIR / "photos"
PHOTO_DIR.mkdir(exist_ok=True)
DB_PATH = DATA_DIR / "lfi.db"
FOODS_FILE = Path(__file__).parent / "foods.json"

STRATA_URL = os.environ.get("STRATA_URL", "http://host.docker.internal:47831/v1")
STRATA_MODEL = os.environ.get("STRATA_MODEL", "qwen4-35b-a3b-ud-q4_k_xl")
STRATA_TIMEOUT = float(os.environ.get("STRATA_TIMEOUT", "120"))
OFF_UA = {"User-Agent": "LocalFoodInventory/1.0 (private household use)"}
OFF_API = "https://world.openfoodfacts.org/api/v2"

app = FastAPI(title="LocalFoodInventory", version="1.0.0")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

_db_lock = threading.Lock()


def db() -> sqlite3.Connection:
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    return conn


def init_db() -> None:
    with _db_lock, db() as conn:
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                food_id TEXT,
                name TEXT NOT NULL,
                category TEXT DEFAULT '',
                location TEXT NOT NULL DEFAULT 'pantry',  -- fridge | pantry
                quantity REAL DEFAULT 1,
                unit TEXT DEFAULT 'Stück',
                barcode TEXT DEFAULT '',
                emoji TEXT DEFAULT '📦',
                photo TEXT DEFAULT '',
                expires_at TEXT DEFAULT '',               -- ISO date
                added_at TEXT NOT NULL,
                note TEXT DEFAULT ''
            );
            CREATE TABLE IF NOT EXISTS catalog (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                category TEXT DEFAULT '',
                location TEXT DEFAULT 'pantry',
                unit TEXT DEFAULT 'Stück',
                shelf_life_days INTEGER DEFAULT 30,
                emoji TEXT DEFAULT '📦',
                off_query TEXT DEFAULT ''
            );
            """
        )
        # Katalog aus foods.json einspielen (neuere wins)
        foods = json.loads(FOODS_FILE.read_text(encoding="utf-8"))["foods"]
        for f in foods:
            conn.execute(
                """INSERT INTO catalog (id,name,category,location,unit,shelf_life_days,emoji,off_query)
                   VALUES (?,?,?,?,?,?,?,?)
                   ON CONFLICT(id) DO UPDATE SET name=excluded.name, category=excluded.category,
                     location=excluded.location, unit=excluded.unit,
                     shelf_life_days=excluded.shelf_life_days, emoji=excluded.emoji,
                     off_query=excluded.off_query""",
                (f["id"], f["name"], f.get("category", ""), f.get("location", "pantry"),
                 f.get("unit", "Stück"), f.get("shelf_life_days", 30), f.get("emoji", "📦"),
                 f.get("off_query", f["name"])),
            )


init_db()


# ---------- Modelle ----------
class ItemIn(BaseModel):
    food_id: str | None = None
    name: str
    category: str = ""
    location: str = "pantry"
    quantity: float = 1
    unit: str = "Stück"
    barcode: str = ""
    emoji: str = "📦"
    photo: str = ""
    expires_at: str = ""
    note: str = ""


class ItemPatch(BaseModel):
    quantity: float | None = None
    location: str | None = None
    expires_at: str | None = None
    note: str | None = None
    name: str | None = None


def item_row_to_dict(r: sqlite3.Row) -> dict:
    d = dict(r)
    d["status"] = expiry_status(d.get("expires_at", ""))
    return d


def expiry_status(expires_at: str) -> str:
    """ok | soon (<=3 Tage) | expired"""
    if not expires_at:
        return "ok"
    try:
        exp = dt.date.fromisoformat(expires_at[:10])
    except ValueError:
        return "ok"
    today = dt.date.today()
    if exp < today:
        return "expired"
    if (exp - today).days <= 3:
        return "soon"
    return "ok"


# ---------- Basis ----------
@app.get("/api/health")
def health():
    return {"ok": True, "strata": STRATA_URL}


@app.get("/api/foods")
def list_foods(q: str = Query("", description="Suchbegriff")):
    with _db_lock, db() as conn:
        if q:
            rows = conn.execute(
                "SELECT * FROM catalog WHERE name LIKE ? OR category LIKE ? ORDER BY name",
                (f"%{q}%", f"%{q}%"),
            ).fetchall()
        else:
            rows = conn.execute("SELECT * FROM catalog ORDER BY category, name").fetchall()
        out = [dict(r) for r in rows]
    for o in out:
        o["photo"] = f"/api/foods/{o['id']}/photo" if photo_path(o["id"]).exists() else ""
    return out


@app.get("/api/foods/{food_id}")
def get_food(food_id: str):
    with _db_lock, db() as conn:
        r = conn.execute("SELECT * FROM catalog WHERE id=?", (food_id,)).fetchone()
    if not r:
        raise HTTPException(404, "Lebensmittel nicht gefunden")
    return dict(r)


# ---------- Inventar ----------
@app.get("/api/items")
def list_items(location: str = Query("", description="fridge|pantry (leer = alle)")):
    with _db_lock, db() as conn:
        if location:
            rows = conn.execute(
                "SELECT * FROM items WHERE location=? ORDER BY name", (location,)
            ).fetchall()
        else:
            rows = conn.execute("SELECT * FROM items ORDER BY location, name").fetchall()
    return [item_row_to_dict(r) for r in rows]


@app.post("/api/items", status_code=201)
def add_item(item: ItemIn):
    if item.location not in ("fridge", "pantry"):
        raise HTTPException(400, "location muss fridge oder pantry sein")
    with _db_lock, db() as conn:
        cur = conn.execute(
            """INSERT INTO items (food_id,name,category,location,quantity,unit,barcode,emoji,photo,expires_at,added_at,note)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""",
            (item.food_id, item.name, item.category, item.location, item.quantity, item.unit,
             item.barcode, item.emoji, item.photo, item.expires_at,
             dt.datetime.now().isoformat(timespec="seconds"), item.note),
        )
        row = conn.execute("SELECT * FROM items WHERE id=?", (cur.lastrowid,)).fetchone()
    return item_row_to_dict(row)


@app.patch("/api/items/{item_id}")
def patch_item(item_id: int, patch: ItemPatch):
    with _db_lock, db() as conn:
        row = conn.execute("SELECT * FROM items WHERE id=?", (item_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Artikel nicht gefunden")
        updates = {k: v for k, v in patch.dict().items() if v is not None}
        if updates:
            sets = ", ".join(f"{k}=?" for k in updates)
            conn.execute(f"UPDATE items SET {sets} WHERE id=?", (*updates.values(), item_id))
        row = conn.execute("SELECT * FROM items WHERE id=?", (item_id,)).fetchone()
    return item_row_to_dict(row)


@app.delete("/api/items/{item_id}", status_code=204)
def delete_item(item_id: int):
    with _db_lock, db() as conn:
        cur = conn.execute("DELETE FROM items WHERE id=?", (item_id,))
        if cur.rowcount == 0:
            raise HTTPException(404, "Artikel nicht gefunden")


@app.get("/api/alerts")
def alerts(days: int = Query(3, ge=1, le=30)):
    """Artikel, die bald ablaufen oder schon abgelaufen sind."""
    limit = (dt.date.today() + dt.timedelta(days=days)).isoformat()
    with _db_lock, db() as conn:
        rows = conn.execute(
            "SELECT * FROM items WHERE expires_at != '' AND expires_at <= ? ORDER BY expires_at",
            (limit,),
        ).fetchall()
    return [item_row_to_dict(r) for r in rows]


# ---------- Barcode ----------
@app.get("/api/barcode/{code}")
async def barcode(code: str):
    url = f"{OFF_API}/product/{code}.json"
    params = {"fields": "product_name,product_name_de,generic_name_de,brands,quantity,image_front_small_url,categories_tags_de"}
    async with httpx.AsyncClient(timeout=15, headers=OFF_UA) as client:
        r = await client.get(url, params=params)
    data = r.json()
    if data.get("status") != 1:
        raise HTTPException(404, "Produkt nicht in OpenFoodFacts gefunden")
    p = data["product"]
    return {
        "code": code,
        "name": p.get("product_name_de") or p.get("product_name") or p.get("generic_name_de") or "",
        "brand": p.get("brands", ""),
        "quantity": p.get("quantity", ""),
        "image": p.get("image_front_small_url", ""),
        "category": (p.get("categories_tags_de") or [""])[0],
    }


# ---------- Fotos (OpenFoodFacts-Cache) ----------
def photo_path(food_id: str) -> Path:
    return PHOTO_DIR / f"{food_id}.jpg"


@app.get("/api/foods/{food_id}/photo")
async def food_photo(food_id: str):
    path = photo_path(food_id)
    if not path.exists():
        with _db_lock, db() as conn:
            r = conn.execute("SELECT off_query FROM catalog WHERE id=?", (food_id,)).fetchone()
        if not r:
            raise HTTPException(404, "Lebensmittel nicht gefunden")
        query = r["off_query"] or food_id
        try:
            async with httpx.AsyncClient(timeout=20, headers=OFF_UA) as client:
                s = await client.get(
                    f"{OFF_API}/search",
                    params={"search_terms": query, "fields": "image_front_small_url", "page_size": 3},
                )
                img_url = ""
                if s.status_code == 200 and s.headers.get("content-type", "").startswith("application/json"):
                    for prod in s.json().get("products", []):
                        if prod.get("image_front_small_url"):
                            img_url = prod["image_front_small_url"]
                            break
                if img_url:
                    img = await client.get(img_url)
                    if img.status_code == 200 and img.headers.get("content-type", "").startswith("image"):
                        path.write_bytes(img.content)
        except (httpx.HTTPError, ValueError):
            pass
    if not path.exists():
        raise HTTPException(404, "Kein Foto verfügbar")
    return FileResponse(path, media_type="image/jpeg")


# ---------- LLM-Fotoanalyse ----------
ANALYZE_PROMPT = """Du bist ein Experte für Lebensmittelerkennung auf Fotos eines Kühlschranks oder einer Vorratskammer.
Analysiere das Foto und liste ALLE erkennbaren Lebensmittel- und Getränke-Artikel auf.
Antworte NUR mit validem JSON in genau dieser Form, ohne weiteren Text:
{"location": "fridge" oder "pantry", "items": [{"name": "Name auf Deutsch", "menge_schaetzung": "z.B. 1 Packung / ca. 500g", "sicherheit": "hoch|mittel|niedrig"}]}
"location" ist deine Einschätzung, wo diese Artikel eher gelagert werden (Kühlschrank oder Vorratslager).
Erfinde nichts. Wenn nichts erkennbar ist: {"location":"pantry","items":[]}"""


def match_food(name: str) -> dict | None:
    """Fuzzy-Match eines erkannten Namens gegen den Katalog."""
    n = re.sub(r"[^a-zäöüß0-9 ]", "", name.strip().lower())
    if not n:
        return None
    tokens = [t for t in n.split() if len(t) >= 4]
    with _db_lock, db() as conn:
        rows = [dict(r) for r in conn.execute("SELECT * FROM catalog").fetchall()]
    best, best_score = None, 0.0
    for f in rows:
        cand = f["name"].lower()
        score = difflib.SequenceMatcher(None, n, cand).ratio()
        if n in cand or cand in n:
            score = max(score, 0.9)
        # Token-Overlap: z.B. "dunkle schokolade" -> "zartbitterschokolade"
        for t in tokens:
            stem = t[:max(4, len(t) - 2)]
            if stem in cand:
                score = max(score, 0.75)
        if score > best_score:
            best, best_score = f, score
    return best if best_score >= 0.55 else None


@app.post("/api/scan")
async def scan_image(file: UploadFile = File(...), location: str = Query("", description="Optional: fridge|pantry")):
    data = await file.read()
    if not data:
        raise HTTPException(400, "Leere Datei")
    b64 = base64.b64encode(data).decode()
    mime = file.content_type or "image/jpeg"
    payload = {
        "model": STRATA_MODEL,
        "max_tokens": 2048,
        "messages": [
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": ANALYZE_PROMPT},
                    {"type": "image_url", "image_url": {"url": f"data:{mime};base64,{b64}"}},
                ],
            }
        ],
    }
    try:
        async with httpx.AsyncClient(timeout=STRATA_TIMEOUT) as client:
            r = await client.post(f"{STRATA_URL}/chat/completions", json=payload)
            r.raise_for_status()
            text = r.json()["choices"][0]["message"]["content"]
    except httpx.HTTPError as e:
        raise HTTPException(502, f"LLM nicht erreichbar: {e}")

    # JSON aus der Antwort holen (das LLM liefert manchmal Markdown-Fences)
    m = re.search(r"\{.*\}", text, re.S)
    if not m:
        raise HTTPException(502, "LLM-Antwort kein JSON")
    try:
        result = json.loads(m.group(0))
    except json.JSONDecodeError:
        raise HTTPException(502, "LLM-JSON ungültig")

    items = []
    for it in result.get("items", []):
        name = it.get("name", "")
        food = match_food(name)
        items.append({
            "name": name,
            "menge": it.get("menge_schaetzung", ""),
            "sicherheit": it.get("sicherheit", ""),
            "matched": bool(food),
            "food": ({k: food[k] for k in ("id", "name", "category", "location", "unit", "emoji", "shelf_life_days")} if food else None),
        })
    return {
        "location": location or result.get("location", "pantry"),
        "raw": text,
        "items": items,
    }


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("PORT", "8095")))
