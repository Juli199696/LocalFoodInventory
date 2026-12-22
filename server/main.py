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
RECIPES_FILE = Path(__file__).parent / "recipes.json"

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
            CREATE TABLE IF NOT EXISTS shopping (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                food_id TEXT DEFAULT '',
                emoji TEXT DEFAULT '🛒',
                quantity TEXT DEFAULT '',
                done INTEGER DEFAULT 0,
                added_at TEXT DEFAULT ''
            );
            CREATE TABLE IF NOT EXISTS saved_recipes (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                data TEXT NOT NULL,
                added_at TEXT DEFAULT ''
            );
            CREATE TABLE IF NOT EXISTS custom_recipes (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                portionen INTEGER DEFAULT 4,
                zeit_minuten INTEGER DEFAULT 0,
                zutaten TEXT NOT NULL,
                zubereitung TEXT DEFAULT '[]',
                source TEXT DEFAULT '📸 Foto-Scan',
                added_at TEXT DEFAULT ''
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


class ShoppingIn(BaseModel):
    name: str
    food_id: str = ""
    emoji: str = "🛒"
    quantity: str = ""


class ShoppingPatch(BaseModel):
    done: bool | None = None


def auto_shopping_for_item(row: sqlite3.Row) -> None:
    """Leere Artikel (Menge 0) automatisch auf die Einkaufsliste recommendation-puschen."""
    if row["quantity"] is not None and float(row["quantity"]) <= 0:
        with _db_lock, db() as conn:
            conn.execute(
                "INSERT INTO shopping (name, food_id, emoji, added_at) VALUES (?,?,?,?)",
                (row["name"], row["food_id"] or "", row["emoji"] or "🛒",
                 dt.datetime.now().isoformat(timespec="seconds")),
            )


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
    auto_shopping_for_item(row)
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
    if "quantity" in updates:
        auto_shopping_for_item(row)
    return item_row_to_dict(row)


@app.delete("/api/items/{item_id}", status_code=204)
def delete_item(item_id: int):
    with _db_lock, db() as conn:
        cur = conn.execute("DELETE FROM items WHERE id=?", (item_id,))
        if cur.rowcount == 0:
            raise HTTPException(404, "Artikel nicht gefunden")


# ---------- Einkaufsliste ----------
@app.get("/api/shopping")
def list_shopping():
    with _db_lock, db() as conn:
        rows = [dict(r) for r in conn.execute("SELECT * FROM shopping ORDER BY done, id DESC").fetchall()]
        cats = {r["id"]: r["category"] for r in conn.execute("SELECT id, category FROM catalog").fetchall()}
    for r in rows:
        cat = cats.get(r.get("food_id") or "", "")
        if not cat:
            m = match_food(r["name"])
            cat = (m or {}).get("category", "")
        r["category"] = cat or "Sonstiges"
    return rows


@app.post("/api/shopping", status_code=201)
def add_shopping(item: ShoppingIn):
    with _db_lock, db() as conn:
        cur = conn.execute(
            "INSERT INTO shopping (name, food_id, emoji, quantity, added_at) VALUES (?,?,?,?,?)",
            (item.name, item.food_id, item.emoji, item.quantity,
             dt.datetime.now().isoformat(timespec="seconds")),
        )
        row = conn.execute("SELECT * FROM shopping WHERE id=?", (cur.lastrowid,)).fetchone()
    return dict(row)


@app.delete("/api/shopping/done", status_code=204)
def clear_done_shopping():
    """Alle abgehakten Einträge auf einmal löschen (muss VOR /{shopping_id} deklariert sein)."""
    with _db_lock, db() as conn:
        conn.execute("DELETE FROM shopping WHERE done=1")


@app.patch("/api/shopping/{shopping_id}")
def patch_shopping(shopping_id: int, patch: ShoppingPatch):
    with _db_lock, db() as conn:
        row = conn.execute("SELECT * FROM shopping WHERE id=?", (shopping_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Eintrag nicht gefunden")
        if patch.done is not None:
            conn.execute("UPDATE shopping SET done=? WHERE id=?", (int(patch.done), shopping_id))
            row = conn.execute("SELECT * FROM shopping WHERE id=?", (shopping_id,)).fetchone()
    return dict(row)


@app.delete("/api/shopping/{shopping_id}", status_code=204)
def delete_shopping(shopping_id: int):
    with _db_lock, db() as conn:
        cur = conn.execute("DELETE FROM shopping WHERE id=?", (shopping_id,))
        if cur.rowcount == 0:
            raise HTTPException(404, "Eintrag nicht gefunden")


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
OFF_PRODUCT_FIELDS = (
    "product_name,product_name_de,generic_name,generic_name_de,"
    "brands,brands_de,quantity,image_front_small_url,image_front_url,"
    "categories_tags_de,categories_tags"
)


async def _off_lookup(client: httpx.AsyncClient, code: str) -> dict | None:
    """Sucht einen Barcode bei OpenFoodFacts (world + de Domain als Fallback)."""
    for base in ("https://world.openfoodfacts.org/api/v2", "https://de.openfoodfacts.org/api/v2"):
        try:
            r = await client.get(f"{base}/product/{code}.json", params={"fields": OFF_PRODUCT_FIELDS})
            if r.status_code != 200:
                continue
            data = r.json()
            if data.get("status") == 1 and data.get("product"):
                return data["product"]
        except (httpx.HTTPError, ValueError):
            continue
    return None


def _suggest_food(name: str, brand: str, categories: list[str]) -> dict | None:
    """Ordnet einen Discounter-Produktnamen (Aldi, Lidl, Rewe, Edeka, ...) dem eigenen Katalog zu."""
    if not name:
        return None
    food = match_food(name)
    if food:
        return food
    # Markennamen aus dem Produktnamen entfernen, erneut versuchen
    low = name.lower()
    for b in re.split(r"[,/;-]", brand or ""):
        b = b.strip().lower()
        if len(b) >= 3 and low.startswith(b):
            rest = name[len(b):].strip(" -–:")
            food = match_food(rest)
            if food:
                return food
    # Noch ein Versuch mit Kategorie-Kontext
    if categories:
        food = match_food(f"{name} {categories[0]}")
        if food:
            return food
    return None


@app.get("/api/barcode/{code}")
async def barcode(code: str):
    async with httpx.AsyncClient(timeout=15, headers=OFF_UA) as client:
        p = await _off_lookup(client, code)
    if not p:
        raise HTTPException(404, "Produkt nicht in OpenFoodFacts gefunden")
    name = (
        p.get("product_name_de") or p.get("product_name")
        or p.get("generic_name_de") or p.get("generic_name") or ""
    ).strip()
    brand = p.get("brands_de") or p.get("brands") or ""
    image = p.get("image_front_small_url") or p.get("image_front_url") or ""
    cats = p.get("categories_tags_de") or p.get("categories_tags") or []
    food = _suggest_food(name, brand, cats)
    return {
        "code": code,
        "name": name,
        "brand": brand,
        "quantity": p.get("quantity", ""),
        "image": image,
        "category": (cats[0] if cats else ""),
        "suggested": (
            {k: food[k] for k in ("id", "name", "category", "location", "unit", "emoji", "shelf_life_days")}
            if food else None
        ),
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


# Kleine Synonym-Landkarte für typische Lebensmittel-Begriffe (Deutschland)
SYNONYMS = {
    r"dunkle|dunkel|schwarze|schwarz": "zartbitter",
}


def match_food(name: str) -> dict | None:
    """Fuzzy-Match eines erkannten Namens gegen den Katalog."""
    n = re.sub(r"[^a-zäöüß0-9 ]", "", name.strip().lower())
    if not n:
        return None
    for pat, repl in SYNONYMS.items():
        n = re.sub(rf"\b({pat})\b", repl, n)
    n = re.sub(r"\s+", " ", n).strip()
    tokens = [t for t in n.split() if len(t) >= 4]
    with _db_lock, db() as conn:
        rows = [dict(r) for r in conn.execute("SELECT * FROM catalog").fetchall()]
    best, best_key = None, (0.0, 0.0)
    for f in rows:
        cand = f["name"].lower()
        # Klammern-Zusätze ("- (getrocknet)") nicht als Match-Grund nutzen
        cand_core = re.sub(r"\([^)]*\)", " ", cand)
        cand_core = re.sub(r"\s+", " ", cand_core).strip()
        ratio = difflib.SequenceMatcher(None, n, cand).ratio()
        score = ratio
        # Ganze-Wörter-Vergleich (nicht "zucker" in "gezuckert"!)
        if re.search(rf"(?<![a-zäöüß]){re.escape(cand_core)}(?![a-zäöüß])", n) or \
           re.search(rf"(?<![a-zäöüß]){re.escape(n)}(?![a-zäöüß])", cand_core):
            score = max(score, 0.9)
        # Token-Overlap: z.B. "dunkle schokolade" -> "zartbitterschokolade"
        for t in tokens:
            stem = t[:max(4, len(t) - 2)]
            if stem in cand_core:
                score = max(score, 0.75)
            # Katalogwort am Wortanfang: "butterschmalz" beginnt mit "butter"
            for w in cand_core.split():
                if len(w) >= 5 and t.startswith(w):
                    score = max(score, 0.8)
        # Gleichstand? Dann bevorzugt den ähnlichsten Namen (Ratio)
        key = (score, ratio)
        if key > best_key:
            best, best_key = f, key
    return best if best_key[0] >= 0.55 else None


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


# ---------- KI-Rezepte & Wochenplan ----------
RECIPE_PROMPT = """Du bist ein kreativer Küchenassistent. Ein Haushalt hat folgenden Vorrat:
{items}
Schlage genau 4 Gerichte vor, die mit diesem Vorrat (plus Grundzutaten wie Salz, Pfeffer, Öl, Wasser, Gewürzen) nachkochenbar sind. Variiere die Küche (z.B. Suppe, Pasta, Ofen-/Pfannengericht, Brot/Backen).
Antworte NUR mit validem JSON in genau dieser Form, ohne weiteren Text:
{{"rezepte": [{{"name": "...", "beschreibung": "ein Satz", "zeit_minuten": 30, "portionen": 2, "zutaten": ["..."]}}]}}"""

WEEK_PROMPT = """Du bist ein Essensplaner. Ein Haushalt hat folgenden Vorrat:
{items}
Erstelle einen Wochenplan für Montag bis Sonntag mit je einem realistischen Hauptgericht, bevorzugt mit den vorhandenen Zutaten.
Antworte NUR mit validem JSON in genau dieser Form, ohne weiteren Text:
{{"plan": [{{"tag": "Montag", "gericht": "...", "kurz": "ein Satz", "zutaten": ["..."]}}]}}"""


def _stock_summary() -> str:
    with _db_lock, db() as conn:
        rows = conn.execute(
            "SELECT name, quantity, unit, location FROM items ORDER BY location, name"
        ).fetchall()
    if not rows:
        return ""
    return "; ".join(
        f"{r['name']} ({r['quantity']:g} {r['unit']}, {'Kuehlschrank' if r['location'] == 'fridge' else 'Lager'})"
        for r in rows
    )


def _ingredient_in_stock(zut: str) -> bool:
    z = re.sub(r"[^a-zäöüß ]", "", zut.lower()).strip()
    if not z:
        return True
    with _db_lock, db() as conn:
        names = [r["name"].lower() for r in conn.execute("SELECT name FROM items").fetchall()]
    return any(len(n) >= 4 and (n in z or z in n) for n in names)


async def _llm_json(prompt: str) -> dict:
    payload = {
        "model": STRATA_MODEL,
        "max_tokens": 3000,
        "messages": [{"role": "user", "content": [{"type": "text", "text": prompt}]}],
    }
    last_err = "unbekannt"
    for _ in range(3):  # lokales LLM ist manchmal unzuverlässig -> bis zu 3 Versuche
        try:
            async with httpx.AsyncClient(timeout=STRATA_TIMEOUT) as client:
                r = await client.post(f"{STRATA_URL}/chat/completions", json=payload)
                r.raise_for_status()
                text = r.json()["choices"][0]["message"]["content"]
        except httpx.HTTPError as e:
            last_err = str(e)
            continue
        m = re.search(r"\{.*\}", text, re.S)
        if not m:
            last_err = "Antwort enthielt kein JSON"
            continue
        try:
            return json.loads(m.group(0))
        except json.JSONDecodeError as e:
            last_err = f"JSON ungültig: {e}"
    raise HTTPException(502, f"LLM nach 3 Versuchen nicht nutzbar: {last_err}")


@app.get("/api/recipes")
async def recipes():
    stock = _stock_summary()
    if not stock:
        raise HTTPException(400, "Kein Vorrat vorhanden – lege zuerst Artikel an.")
    result = await _llm_json(RECIPE_PROMPT.format(items=stock))
    for rec in result.get("rezepte", []):
        fehlend = [z for z in rec.get("zutaten", []) if not _ingredient_in_stock(z)]
        rec["fehlend"] = fehlend
        rec["vorhanden"] = len(rec.get("zutaten", [])) - len(fehlend)
    return result


@app.get("/api/weekly_plan")
async def weekly_plan():
    stock = _stock_summary()
    if not stock:
        raise HTTPException(400, "Kein Vorrat vorhanden – lege zuerst Artikel an.")
    result = await _llm_json(WEEK_PROMPT.format(items=stock))
    plan = [p for p in result.get("plan", []) if str(p.get("gericht", "")).strip()][:7]
    for tag in plan:
        tag["fehlend"] = [z for z in tag.get("zutaten", []) if not _ingredient_in_stock(z)]
    return {"plan": plan}


# ---------- Rezept-Basis-Matching (offene Rezept-Sammlung) ----------
_RECIPES_DATA = json.loads(RECIPES_FILE.read_text(encoding="utf-8"))
RECIPES: list[dict] = _RECIPES_DATA["recipes"]


def _ingredient_in_stock_names(ing: str, names: list[str]) -> bool:
    n0 = re.sub(r"[^a-zäöüß ]", "", ing.lower()).strip()
    if not n0:
        return True
    tokens = [t for t in n0.split() if len(t) >= 4]
    for name in names:
        if not name:
            continue
        # Ganze-Wörter in eine Richtung oder umgekehrt
        if re.search(rf"(?<![a-zäöüß]){re.escape(name)}(?![a-zäöüß])", n0) or \
           re.search(rf"(?<![a-zäöüß]){re.escape(n0)}(?![a-zäöüß])", name):
            return True
        # Stamm-Überlappung: "festkochende kartoffeln" ~ "kartoffeln"
        for t in tokens:
            stem = t[:max(4, len(t) - 2)]
            if stem in name:
                return True
    return False


@app.get("/api/recipe_matches")
def recipe_matches(limit: int = Query(12, ge=1, le=50), q: str = Query("", description="Suche in Name und Zutaten")):
    with _db_lock, db() as conn:
        names = [r["name"].lower() for r in conn.execute("SELECT name FROM items").fetchall()]
    if not names:
        raise HTTPException(400, "Kein Vorrat vorhanden – lege zuerst Artikel an.")
    ql = re.sub(r"[^a-zäöüß ]", "", q.lower()).strip()
    results = []
    for rec in RECIPES + _custom_recipe_rows():
        if ql:
            # Suchmodus: über alle Rezepte hinweg in Name + Zutaten suchen
            hay = rec["name"].lower() + " " + " ".join(rec["zutaten"]).lower()
            if not all(part in hay for part in ql.split()):
                continue
        have, missing = 0, []
        for z in rec["zutaten"]:
            if _ingredient_in_stock_names(z, names):
                have += 1
            else:
                missing.append(z)
        score = have / max(1, len(rec["zutaten"]))
        if ql or score >= 0.34:
            results.append({**rec, "vorhanden": have, "fehlend": missing, "score": round(score, 2)})
    if ql:
        results.sort(key=lambda r: (-r["score"], len(r["fehlend"])))
    return {"rezepte": results[:limit], "attribution": _RECIPES_DATA.get("attribution", "")}


# ---------- Rezept-Details: KI-Scan (strukturierte Zutaten) + Portionsrechner + Speichern ----------
PARSE_PROMPT = """Du bist ein Küchen-Assistent. Parse folgendes Rezept in strukturierte Daten.
Rezept: {name} (rechnen auf {portionen} Portionen)
Zutaten: {zutaten}
Antworte NUR mit validem JSON in genau dieser Form, ohne weiteren Text:
{{"zutaten": [{{"name": "Zutat auf Deutsch", "menge": 200, "einheit": "g"}}], "zubereitung": ["Schritt 1", "Schritt 2"], "zeit_minuten": 40}}
Regeln:
- "menge" ist eine Zahl passend zur Einheit; wenn keine Menge angegeben/typisch ist, nutze einen sinnvollen Schätzwert oder null.
- Einheit nur aus: g, ml, Stück, EL, TL, Prise, Bund, Dose, Packung, Scheibe, Handvoll
- "zubereitung": 3-6 kompakte Schritte auf Deutsch (Reihenfolge beachten).
- "zeit_minuten": Gesamtzeit in Minuten (Schätzen, falls nichts anderes angegeben)."""

PARSED_FILE = DATA_DIR / "recipes_parsed.json"


def _load_parsed() -> dict:
    if PARSED_FILE.exists():
        try:
            return json.loads(PARSED_FILE.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, OSError):
            return {}
    return {}


def _save_parsed(cache: dict) -> None:
    PARSED_FILE.write_text(json.dumps(cache, ensure_ascii=False, indent=1), encoding="utf-8")


def _stock_names() -> list[str]:
    with _db_lock, db() as conn:
        return [r["name"].lower() for r in conn.execute("SELECT name FROM items").fetchall()]


def _is_saved(recipe_id: str) -> bool:
    with _db_lock, db() as conn:
        r = conn.execute("SELECT 1 FROM saved_recipes WHERE id=?", (recipe_id,)).fetchone()
    return r is not None


@app.get("/api/recipe_detail/{recipe_id}")
async def recipe_detail(recipe_id: str):
    """KI scannt das Rezept erst (strukturierte Zutaten + Zubereitung), dann wird der
    Inventar-Check gemacht. Ergebnis wird gecacht. Eigene Rezepte (own:) sind bereits
    strukturiert und werden direkt geliefert."""
    names = _stock_names()

    def _build_zutaten(raw: list) -> list:
        out = []
        for ing in raw:
            if not isinstance(ing, dict):
                continue
            nm = str(ing.get("name", "")).strip()
            try:
                menge = float(ing.get("menge")) if ing.get("menge") is not None else None
            except (TypeError, ValueError):
                menge = None
            out.append({
                "name": nm,
                "menge": menge,
                "einheit": str(ing.get("einheit", "") or ""),
                "vorhanden": _ingredient_in_stock_names(nm, names),
            })
        return out

    if recipe_id.startswith("own:"):
        with _db_lock, db() as conn:
            r = conn.execute("SELECT * FROM custom_recipes WHERE id=?", (recipe_id,)).fetchone()
        if not r:
            raise HTTPException(404, "Rezept nicht gefunden")
        try:
            zut_raw = json.loads(r["zutaten"])
        except (json.JSONDecodeError, TypeError):
            zut_raw = []
        try:
            zub = json.loads(r["zubereitung"])
        except (json.JSONDecodeError, TypeError):
            zub = []
        return {
            "id": r["id"],
            "name": r["name"],
            "beschreibung": "",
            "zeit_minuten": r["zeit_minuten"],
            "portionen": r["portionen"] or 4,
            "zutaten": _build_zutaten(zut_raw),
            "zubereitung": [str(s) for s in zub if str(s).strip()],
            "source": r["source"],
            "saved": False,
            "custom": True,
        }
    rec = next((r for r in RECIPES if r["id"] == recipe_id), None)
    if not rec:
        raise HTTPException(404, "Rezept nicht gefunden")
    cache = _load_parsed()
    parsed = cache.get(recipe_id)
    if not parsed:
        parsed = await _llm_json(PARSE_PROMPT.format(
            name=rec["name"],
            portionen=rec.get("portionen", 4),
            zutaten=", ".join(rec["zutaten"]),
        ))
        cache[recipe_id] = parsed
        _save_parsed(cache)
    return {
        "id": rec["id"],
        "name": rec["name"],
        "beschreibung": rec.get("beschreibung", ""),
        "zeit_minuten": int(parsed.get("zeit_minuten") or rec.get("zeit_minuten", 0) or 0),
        "portionen": int(rec.get("portionen", 4) or 4),
        "zutaten": _build_zutaten(parsed.get("zutaten", [])),
        "zubereitung": [str(s) for s in parsed.get("zubereitung", []) if str(s).strip()],
        "source": rec.get("source", ""),
        "saved": _is_saved(rec["id"]),
        "custom": False,
    }


class SavedIn(BaseModel):
    id: str
    name: str
    data: dict


@app.get("/api/recipes_saved")
def list_saved_recipes():
    with _db_lock, db() as conn:
        rows = conn.execute("SELECT * FROM saved_recipes ORDER BY added_at DESC").fetchall()
    out = []
    for r in rows:
        try:
            data = json.loads(r["data"])
        except (json.JSONDecodeError, TypeError):
            data = {}
        out.append({"id": r["id"], "name": r["name"], "data": data, "added_at": r["added_at"]})
    return {"rezepte": out}


@app.post("/api/recipes_saved", status_code=201)
def save_recipe(s: SavedIn):
    with _db_lock, db() as conn:
        conn.execute(
            "INSERT OR REPLACE INTO saved_recipes (id, name, data, added_at) VALUES (?,?,?,?)",
            (s.id, s.name, json.dumps(s.data, ensure_ascii=False),
             dt.datetime.now().isoformat(timespec="seconds")),
        )
    return {"ok": True}


@app.delete("/api/recipes_saved/{recipe_id}", status_code=204)
def unsave_recipe(recipe_id: str):
    with _db_lock, db() as conn:
        cur = conn.execute("DELETE FROM saved_recipes WHERE id=?", (recipe_id,))
        if cur.rowcount == 0:
            raise HTTPException(404, "Rezept nicht gespeichert")


# ---------- Eigene Rezepte: Foto-Scan + CRUD ----------
RECIPE_SCAN_PROMPT = """Du bist ein Experte dafür, Rezepte von Fotos zu lesen (Zeitung, Kochbuch, Bildschirm, Zettel).
Extrahiere das Rezept aus dem Foto. Antworte NUR mit validem JSON in genau dieser Form, ohne weiteren Text:
{"name": "...", "portionen": 4, "zeit_minuten": 40, "zutaten": [{"name": "...", "menge": 200, "einheit": "g"}], "zubereitung": ["Schritt 1", "Schritt 2"]}
Regeln:
- "menge" ist eine Zahl oder null; "einheit" nur aus: g, ml, Stück, EL, TL, Prise, Bund, Dose, Packung, Scheibe, Handvoll
- 3-12 Zubereitungsschritte auf Deutsch, in Reihenfolge.
- Wenn auf dem Foto KEIN Rezept erkennbar ist: {"name": "", "portionen": 0, "zeit_minuten": 0, "zutaten": [], "zubereitung": []}"""


def _custom_recipe_rows() -> list[dict]:
    with _db_lock, db() as conn:
        rows = conn.execute("SELECT * FROM custom_recipes ORDER BY added_at DESC").fetchall()
    out = []
    for r in rows:
        try:
            zut = json.loads(r["zutaten"])
        except (json.JSONDecodeError, TypeError):
            zut = []
        try:
            zub = json.loads(r["zubereitung"])
        except (json.JSONDecodeError, TypeError):
            zub = []
        out.append({
            "id": r["id"],
            "name": r["name"],
            "beschreibung": "",
            "zeit_minuten": r["zeit_minuten"],
            "portionen": r["portionen"],
            "zutaten": [z.get("name", "") for z in zut if isinstance(z, dict) and z.get("name")],
            "source": r["source"],
        })
    return out


@app.post("/api/recipes_scan")
async def recipes_scan(file: UploadFile = File(...)):
    """Liest ein Rezeptfoto (Zeitung/Kochbuch) per Vision-LLM aus. Gibt geparste Daten zurück,
    ohne sie zu speichern — Speichern macht der Client über /api/custom_recipes."""
    data = await file.read()
    if not data:
        raise HTTPException(400, "Leere Datei")
    b64 = base64.b64encode(data).decode()
    mime = file.content_type or "image/jpeg"
    payload = {
        "model": STRATA_MODEL,
        "max_tokens": 3000,
        "messages": [
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": RECIPE_SCAN_PROMPT},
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
    m = re.search(r"\{.*\}", text, re.S)
    if not m:
        raise HTTPException(502, "LLM-Antwort kein JSON")
    try:
        result = json.loads(m.group(0))
    except json.JSONDecodeError:
        raise HTTPException(502, "LLM-JSON ungültig")
    if not str(result.get("name", "")).strip() or not result.get("zutaten"):
        raise HTTPException(422, "Auf dem Foto war kein Rezept erkennbar – versuch es mit einem besseren Foto.")
    import secrets
    result["id"] = "own:" + secrets.token_hex(6)
    result["source"] = "📸 Foto-Scan"
    result["saved"] = False
    result["custom"] = True
    # Direkt-Inventar-Check für die Vorschau
    names = _stock_names()
    for ing in result.get("zutaten", []):
        if isinstance(ing, dict):
            ing["vorhanden"] = _ingredient_in_stock_names(str(ing.get("name", "")), names)
    return result


class CustomRecipeIn(BaseModel):
    id: str = ""
    name: str
    portionen: int = 4
    zeit_minuten: int = 0
    zutaten: list = []
    zubereitung: list = []
    source: str = "📸 Foto-Scan"


@app.get("/api/custom_recipes")
def list_custom_recipes():
    return {"rezepte": _custom_recipe_rows()}


@app.post("/api/custom_recipes", status_code=201)
def save_custom_recipe(rec: CustomRecipeIn):
    import secrets
    rid = rec.id if rec.id.startswith("own:") else "own:" + secrets.token_hex(6)
    with _db_lock, db() as conn:
        conn.execute(
            """INSERT OR REPLACE INTO custom_recipes (id,name,portionen,zeit_minuten,zutaten,zubereitung,source,added_at)
               VALUES (?,?,?,?,?,?,?,?)""",
            (rid, rec.name, rec.portionen, rec.zeit_minuten,
             json.dumps(rec.zutaten, ensure_ascii=False), json.dumps(rec.zubereitung, ensure_ascii=False),
             rec.source, dt.datetime.now().isoformat(timespec="seconds")),
        )
    return {"ok": True, "id": rid}


@app.delete("/api/custom_recipes/{recipe_id}", status_code=204)
def delete_custom_recipe(recipe_id: str):
    with _db_lock, db() as conn:
        cur = conn.execute("DELETE FROM custom_recipes WHERE id=?", (recipe_id,))
        if cur.rowcount == 0:
            raise HTTPException(404, "Rezept nicht gefunden")


# ---------- „Bald ablaufen → verwerten“-Vorschläge ----------
@app.get("/api/use_up")
def use_up(limit: int = Query(6, ge=1, le=20), days: int = Query(3, ge=1, le=14)):
    """Rezepte (Rezeptbuch + eigene), die Zutaten verwenden, die bald ablaufen oder abgelaufen sind."""
    limit_date = (dt.date.today() + dt.timedelta(days=days)).isoformat()
    with _db_lock, db() as conn:
        soon_rows = conn.execute(
            "SELECT name, expires_at FROM items WHERE expires_at != '' AND expires_at <= ? ORDER BY expires_at",
            (limit_date,),
        ).fetchall()
        all_names = [r["name"].lower() for r in conn.execute("SELECT name FROM items").fetchall()]
    ablaufend = [
        {"name": r["name"], "expires_at": r["expires_at"]} for r in soon_rows
    ]
    soon_names = [r["name"].lower() for r in soon_rows]
    if not all_names:
        return {"rezepte": [], "ablaufend": ablaufend}
    results = []
    for rec in RECIPES + _custom_recipe_rows():
        used = [z for z in rec["zutaten"] if soon_names and _ingredient_in_stock_names(z, soon_names)]
        if not used:
            continue
        have, missing = 0, []
        for z in rec["zutaten"]:
            if _ingredient_in_stock_names(z, all_names):
                have += 1
            else:
                missing.append(z)
        score = have / max(1, len(rec["zutaten"]))
        results.append({
            **rec, "vorhanden": have, "fehlend": missing,
            "score": round(score, 2), "verwertet": used,
        })
    results.sort(key=lambda r: (-len(r["verwertet"]), -r["score"]))
    return {"rezepte": results[:limit], "ablaufend": ablaufend}


# ---------- Backup: Export / Import ----------
@app.get("/api/export")
def export_data():
    """Komplette Datenbank (Inventar, Einkaufsliste, gespeicherte Rezepte) als JSON."""
    with _db_lock, db() as conn:
        items = [dict(r) for r in conn.execute("SELECT * FROM items ORDER BY id").fetchall()]
        shopping = [dict(r) for r in conn.execute("SELECT * FROM shopping ORDER BY id").fetchall()]
        saved = [
            {"id": r["id"], "name": r["name"], "data": json.loads(r["data"]), "added_at": r["added_at"]}
            for r in conn.execute("SELECT * FROM saved_recipes ORDER BY id").fetchall()
        ]
        custom = [dict(r) for r in conn.execute("SELECT * FROM custom_recipes ORDER BY id").fetchall()]
    return {
        "exported_at": dt.datetime.now().isoformat(timespec="seconds"),
        "version": 1,
        "items": items,
        "shopping": shopping,
        "saved_recipes": saved,
        "custom_recipes": custom,
    }


@app.post("/api/import")
def import_data(payload: dict):
    """Importiert einen Export und ERSETZT Inventar, Einkaufsliste und gespeicherte Rezepte."""
    items = payload.get("items")
    if not isinstance(items, list):
        raise HTTPException(400, "Ungültiges Backup (Schlüssel 'items' fehlt)")
    shopping = payload.get("shopping") or []
    saved = payload.get("saved_recipes") or []
    custom = payload.get("custom_recipes") or []
    with _db_lock, db() as conn:
        conn.execute("DELETE FROM items")
        conn.execute("DELETE FROM shopping")
        conn.execute("DELETE FROM saved_recipes")
        conn.execute("DELETE FROM custom_recipes")
        for it in items:
            if not str(it.get("name", "")).strip():
                continue
            conn.execute(
                """INSERT INTO items (food_id,name,category,location,quantity,unit,barcode,emoji,photo,expires_at,added_at,note)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""",
                (it.get("food_id"), it.get("name", ""), it.get("category", ""),
                 it.get("location", "pantry") if it.get("location") in ("fridge", "pantry") else "pantry",
                 float(it.get("quantity", 1) or 1), it.get("unit", "Stück"), it.get("barcode", ""),
                 it.get("emoji", "📦"), it.get("photo", ""), it.get("expires_at", ""),
                 it.get("added_at", "") or dt.datetime.now().isoformat(timespec="seconds"),
                 it.get("note", "")),
            )
        for s in shopping:
            if not str(s.get("name", "")).strip():
                continue
            conn.execute(
                "INSERT INTO shopping (name, food_id, emoji, quantity, done, added_at) VALUES (?,?,?,?,?,?)",
                (s.get("name", ""), s.get("food_id", ""), s.get("emoji", "🛒"),
                 s.get("quantity", ""), int(s.get("done", 0) or 0),
                 s.get("added_at", "") or dt.datetime.now().isoformat(timespec="seconds")),
            )
        for sv in saved:
            rid = str(sv.get("id", "")).strip()
            if not rid:
                continue
            conn.execute(
                "INSERT OR REPLACE INTO saved_recipes (id, name, data, added_at) VALUES (?,?,?,?)",
                (rid, sv.get("name", rid), json.dumps(sv.get("data", {}), ensure_ascii=False),
                 sv.get("added_at", "") or dt.datetime.now().isoformat(timespec="seconds")),
            )
        for cr in custom:
            rid = str(cr.get("id", "")).strip()
            if not rid or not str(cr.get("name", "")).strip():
                continue
            conn.execute(
                """INSERT OR REPLACE INTO custom_recipes (id,name,portionen,zeit_minuten,zutaten,zubereitung,source,added_at)
                   VALUES (?,?,?,?,?,?,?,?)""",
                (rid, cr.get("name", ""), int(cr.get("portionen", 4) or 4), int(cr.get("zeit_minuten", 0) or 0),
                 cr.get("zutaten") if isinstance(cr.get("zutaten"), str) else json.dumps(cr.get("zutaten", []), ensure_ascii=False),
                 cr.get("zubereitung") if isinstance(cr.get("zubereitung"), str) else json.dumps(cr.get("zubereitung", []), ensure_ascii=False),
                 cr.get("source", "📸 Foto-Scan"),
                 cr.get("added_at", "") or dt.datetime.now().isoformat(timespec="seconds")),
            )
        counts = {
            "items": conn.execute("SELECT COUNT(*) FROM items").fetchone()[0],
            "shopping": conn.execute("SELECT COUNT(*) FROM shopping").fetchone()[0],
            "saved_recipes": conn.execute("SELECT COUNT(*) FROM saved_recipes").fetchone()[0],
            "custom_recipes": conn.execute("SELECT COUNT(*) FROM custom_recipes").fetchone()[0],
        }
    return {"ok": True, **counts}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("PORT", "8095")))
