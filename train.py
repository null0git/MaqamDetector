"""pip install librosa scikit-learn numpy requests
python train.py   (downloads, trains, writes the app's model.json)"""
import json, shutil, sys
from pathlib import Path
import librosa, numpy as np, requests
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedKFold, cross_val_score

ROOT = Path(__file__).parent
DATA = ROOT / "data"
SOURCES = {"maqam478": 13489359, "maqam3869": 23837865}
NAMES = {"Ajam": "ajam", "Bayati": "bayat", "Hijaz": "hijaz|hejaz", "Kurd": "kurd",
         "Nahawand": "nahaw|nahav", "Rast": "rast", "Saba": "saba", "Sikah": "seka|sika|segah"}
SR, W, HOP, TMIN, TMAX = 16000, 1024, 512, 26, 246

def download():
    for name, article in SOURCES.items():
        folder = DATA / name
        if (folder / ".done").exists():
            continue
        folder.mkdir(parents=True, exist_ok=True)
        info = requests.get(f"https://api.figshare.com/v2/articles/{article}", timeout=60)
        info.raise_for_status()
        info = info.json()
        print(name, "licence:", info.get("license", {}).get("name"))
        for f in info["files"]:
            path = folder / f["name"]
            with requests.get(f["download_url"], stream=True, timeout=120) as r:
                r.raise_for_status()
                with open(path, "wb") as out:
                    shutil.copyfileobj(r.raw, out)
            if path.suffix.lower() in (".zip", ".tar", ".gz"):
                shutil.unpack_archive(path, folder)
            elif path.suffix.lower() in (".rar", ".7z"):
                sys.exit(f"Extract {path} by hand into {folder}, create {folder}/.done, rerun")
        (folder / ".done").touch()

def label(path):
    import re
    for part in reversed(path.relative_to(DATA).parts[1:]):
        for name, pattern in NAMES.items():
            if re.search(pattern, part.lower()):
                return name

def pitch(frame):
    if np.sqrt(np.mean(frame[:W] ** 2)) < 0.01:
        return None
    lags = np.lib.stride_tricks.sliding_window_view(frame, W)[:TMAX + 1]
    d = ((lags - frame[:W]) ** 2).sum(axis=1)
    n = np.ones(TMAX + 1)
    n[1:] = d[1:] * np.arange(1, TMAX + 1) / np.maximum(np.cumsum(d[1:]), 1e-9)
    t = TMIN
    while t < TMAX and n[t] >= 0.15:
        t += 1
    if t >= TMAX:
        return None
    while t + 1 < TMAX and n[t + 1] < n[t]:
        t += 1
    a, b, c = n[t - 1], n[t], n[t + 1]
    den = a - 2 * b + c
    return SR / (t + (0.5 * (a - c) / den if den else 0))

def features(path):
    x = librosa.load(path, sr=SR, mono=True, duration=60)[0].astype(float)
    hist, moves, prev, count = np.zeros(120), np.zeros(41), None, 0
    for s in range(0, len(x) - W - TMAX, HOP):
        f = pitch(x[s:s + W + TMAX])
        c = None if f is None else 1200 * np.log2(f / 55)
        if c is not None:
            hist[int(np.floor(c / 10 + 0.5)) % 120] += 1
            count += 1
            if prev is not None and abs(c - prev) <= 1000:
                moves[int(np.floor((c - prev) / 50 + 0.5)) + 20] += 1
        prev = c
    if count < 30:
        return None
    hist = sum(w * np.roll(hist, s) for s, w in zip(range(-2, 3), [1, 2, 3, 2, 1]))
    hist, moves = np.sqrt(hist), np.sqrt(moves)
    hist = np.roll(hist, -int(np.argmax(hist))) / np.linalg.norm(hist)
    return np.concatenate([hist, moves / max(np.linalg.norm(moves), 1e-9)])

def main():
    download()
    X, y, src = [], [], []
    audio = [p for p in DATA.rglob("*") if p.suffix.lower() in (".wav", ".mp3", ".flac", ".ogg")]
    unknown = [p for p in audio if not label(p)]
    print(len(audio), "audio files,", len(unknown), "without a maqam name", unknown[:5])
    for i, p in enumerate(q for q in audio if label(q)):
        v = features(p)
        if v is not None:
            X.append(v); y.append(label(p)); src.append(p.relative_to(DATA).parts[0])
        if i % 100 == 0:
            print("processed", i)
    if len(set(y)) < 2:
        sys.exit("No usable labels. Send Claude the file list from data/.")
    X, y, src = np.array(X), np.array(y), np.array(src)
    model = LogisticRegression(C=10, max_iter=5000, class_weight="balanced")
    cv = StratifiedKFold(5, shuffle=True, random_state=1)
    print(f"Random-split accuracy (optimistic): {cross_val_score(model, X, y, cv=cv).mean():.1%}")
    for s in set(src):
        test = src == s
        if test.any() and len(set(y[~test])) > 1:
            acc = model.fit(X[~test], y[~test]).score(X[test], y[test])
            print(f"Tested on unseen dataset {s}: {acc:.1%}")
    model.fit(X, y)
    out = ROOT / "app/src/main/assets/model.json"
    out.write_text(json.dumps({"classes": model.classes_.tolist(),
        "w": model.coef_.tolist(), "b": model.intercept_.tolist()}))
    print("Saved", out)

if __name__ == "__main__":
    main()
