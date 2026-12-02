# Skill: Ingest a YouTube Talk

> Sources: [talks] research agent, 2026-12-02 (procedure used to ingest the two seed talks)
> Raw: [Lee ICFP'26 transcript](../../raw/talks/2026-09-22-lee-deterministic-concurrency-icfp26.md); [Lohstroh dissertation talk transcript](../../raw/talks/2020-12-04-lohstroh-reactors-dissertation-talk.md)

## Overview

Repeatable procedure to turn a YouTube talk into a `raw/talks/` transcript with a metadata header
and then into wiki articles. It uses `yt-dlp` (tested with version 2026.10.21) and two small Python
scripts (given in full below). It needs no browser, no API key, and no video download. Total time
for two 1-hour talks: a few minutes of tool time.

## Procedure

Work in a scratch directory, not in the repo. Keep scripts in a separate directory from downloaded
files (downloads are untrusted data). Run Python with `-I`.

1. **Metadata** (title, channel, upload date, duration, description, chapters, caption languages):

   ```sh
   URL="https://www.youtube.com/watch?v=$ID"
   yt-dlp --dump-json --skip-download "$URL" > $ID.json
   python3 -I -c "import json;d=json.load(open('$ID.json'));
   print({k:d.get(k) for k in ['title','channel','upload_date','duration_string']});
   print(d['description']); print(d.get('chapters'));
   print(list(d.get('subtitles',{})), [k for k in d.get('automatic_captions',{}) if k.startswith('en')])"
   ```

   The speaker and event are usually only in the description. The talk date can differ from
   `upload_date`. Use the exact talk date for the raw file name if it is known. If only a range is
   known, use `upload_date` and record both in the Event bullet.

2. **Captions as json3** (word-level timing, no rolling duplicates):

   ```sh
   # Prefer human subtitles if `subtitles` lists English:
   yt-dlp --write-subs --sub-langs en --skip-download --sub-format json3 -o "$ID.%(ext)s" "$URL"
   # Otherwise the original-language auto-captions:
   yt-dlp --write-auto-subs --sub-langs en-orig --skip-download --sub-format json3 -o "$ID.%(ext)s" "$URL"
   ```

3. **Clean to text** with `json3_to_text.py` (below): `python3 -I <scripts-dir>/json3_to_text.py $ID.<lang>.json3 45 > $ID.txt`,
   where `<lang>` is `en` (human subtitles) or `en-orig` (auto-captions).
   This gives paragraphs of ~45 s, each starting with `[mm:ss]` or `[h:mm:ss]`.

4. **Build the raw file** with `make_raw.py` (below). It writes the raw-template header (`Source`,
   `Collected`, `Published` as plain `YYYY-MM-DD`), a bullet list with speaker, event, channel,
   duration and transcript provenance, the YouTube description, and the transcript with YouTube
   chapters as `###` headings:

   ```sh
   python3 -I <scripts-dir>/make_raw.py $ID.json $ID.txt <repo>/raw/talks/<YYYY-MM-DD>-<speaker>-<slug>.md \
     "<YYYY-MM-DD>" "<event text>" "<speaker (affiliation)>" "<track>"   # track: human en | automatic en-orig
   ```

5. **Read the whole transcript** (about 55–60 KB for a 1-hour talk; fits in context). Note
   timestamps for each claim, example, demo, definition and good quote.

6. **Fetch referenced material** (book, thesis, paper) into `raw/<topic>/`. For large PDFs:
   `pdftotext file.pdf out.txt` (no `-layout` for prose), find section boundaries with
   `grep -n "^7\.3$"`-style patterns, and keep only the sections that matter. State what you cut
   in the raw header.

7. **Compile articles** named after the talk's core concept (not "talk-1"). Cite timestamps as
   `[mm:ss]`. Then run `python3 scripts/wiki-lint.py`.

## Scripts

`json3_to_text.py`:

```python
"""Convert YouTube json3 captions to plain text paragraphs with [mm:ss] markers."""
import json, re, sys

src = sys.argv[1]
every = float(sys.argv[2]) if len(sys.argv) > 2 else 45.0
words = []  # (t_ms, token)
for e in json.load(open(src))["events"]:
    if "segs" not in e:
        continue
    t0 = e.get("tStartMs", 0)
    for s in e["segs"]:
        tok = s.get("utf8", "").strip()
        if tok:
            words.append((t0 + s.get("tOffsetMs", 0), tok))

def ts(ms):
    s = int(ms // 1000)
    h, m, sec = s // 3600, s % 3600 // 60, s % 60
    return f"[{h}:{m:02d}:{sec:02d}]" if h else f"[{m:02d}:{sec:02d}]"

out, para, start = [], [], None
for t, w in words:
    start = t if start is None else start
    para.append(w)
    long_enough = t - start >= every * 1000
    if (long_enough and re.search(r"[.?!]$", w)) or t - start >= (every + 30) * 1000:
        out.append(f"{ts(start)} " + " ".join(para))
        para, start = [], None
if para:
    out.append(f"{ts(start)} " + " ".join(para))
print(re.sub(r"\s+([,.?!])", r"\1", "\n\n".join(out)))
```

`make_raw.py`:

```python
import json, re, sys

meta_path, txt_path, out_path, published, event, speaker = sys.argv[1:7]
track = sys.argv[7] if len(sys.argv) > 7 else "automatic en-orig"
d = json.load(open(meta_path))
paras = open(txt_path).read().strip().split("\n\n")
chapters = d.get("chapters") or []

def sec(p):
    m = re.match(r"\[(?:(\d+):)?(\d+):(\d+)\]", p)
    return int(m.group(1) or 0) * 3600 + int(m.group(2)) * 60 + int(m.group(3))

def ts(s):
    return f"{s//3600}:{s%3600//60:02d}:{s%60:02d}" if s >= 3600 else f"{s//60:02d}:{s%60:02d}"

body, ci = [], 0
for p in paras:
    while ci < len(chapters) and chapters[ci]["start_time"] <= sec(p) + 20:
        body.append(f"### {chapters[ci]['title']} [{ts(int(chapters[ci]['start_time']))}]")
        ci += 1
    body.append(p)
hdr = f"""# {d['title']}

> Source: {d['webpage_url']}
> Collected: <today>
> Published: {published}

- Speaker: {speaker}
- Event: {event}
- Channel: {d['channel']}
- Duration: {d['duration_string']}
- Transcript: YouTube {track} captions (json3), cleaned by `json3_to_text.py`.

## Description (from YouTube)

{d['description'].strip()}

## Transcript

"""
open(out_path, "w").write(hdr + "\n\n".join(body) + "\n")
```

(Replace `<today>` with the collection date, or pass it as an argument.)

## Gotchas

- **VTT auto-captions repeat lines** (rolling two-line window). json3 does not; each `segs` token
  appears once with its own `tOffsetMs`. Use json3 and skip events without `segs` (they are
  line-break events, flagged `aAppend`).
- **`en` vs `en-orig`**: both appear under `automatic_captions`. `en-orig` is the original speech
  recognition track. Assumption (not verified): `en` can be a processed or translated variant. Use
  `en-orig` for English talks.
- **"No supported JavaScript runtime" warning**: yt-dlp 2026 warns when no JS runtime (deno) is
  installed. Metadata and captions still download; only some video formats may be missing.
- **No punctuation**: older auto-captions (2020 talk) have no punctuation and no capitals, so the
  sentence-end rule never fires; paragraphs are cut at `every + 30` s (75 s). Newer auto-captions
  (2026 talk) have punctuation.
- **ASR errors in names and terms**: "linga franka" = Lingua Franca, "Martin lra" = Marten
  Lohstroh, "Bach/Banak fixed point" = Banach, "matsudis" = Matsikoudis, "Kronos" = probably
  Xronos, "tides" = PTIDES, "sveno/Sabina" = Savina, "AKA" = Akka. Do not edit `raw/`; fix names
  in the wiki article and say when a reading is an assumption.
- **Chapters vs paragraphs**: chapter starts fall inside 45–75 s paragraphs, so a heading can lag
  its text by one paragraph, and two short chapters can stack with no text between them.
- **Dates**: `upload_date` is `YYYYMMDD` and is the upload, not the talk. Conference talks are
  often uploaded weeks later; dissertation talks days later.
- **Raw header rule** (heuristic lint, not checked by `wiki-lint.py`): `Published:` is a bare date; put event details in the bullet list.
- **Size**: a 1-hour transcript is ~55–60 KB; the json3 file is ~1 MB (do not commit it).
- **Q&A is valuable**: many precise claims (CAL theorem, Spanner, faults, mutations) came only in
  the Q&A section.

## See Also

- [Determinism as a Property of Models](../determinism/determinism-as-model-property.md)
- [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)
- [Research Plan](../project/research-plan.md)
