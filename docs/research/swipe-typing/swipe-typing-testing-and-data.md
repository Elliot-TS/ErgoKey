# Testing swipe decoders: recording, simulation, fitting, pitfalls

For evaluating word-gesture decoders on custom phone keyboards, including "dart" layouts (tap a key for one letter, flick from it for another). Self-contained.

## 1. Recording real swipes
- Show a corpus line by line and highlight one word; the user swipes each word once. Two texts were used: everyday sentences (~101 words) and pangram-style "all letters" (61 words); own text allowed. Skip one-letter words.
- Controls: Redo last, Skip, Pause/Resume, multiple runs. Ignore movements < 1.5 mm as taps.
- **Show no decoder output while recording**, so the typist does not adapt to it.
- Save locally first, then sync with a retry queue. Offer "Copy data" as a fallback.

```json
{"format":"thumb-keyboard-recordings","version":1,"runs":[
 {"id":"…","number":1,"started":"ISO time","text":"Everyday sentences","lines":["…"],
  "layout":"<layout JSON as a string>",
  "screen":{"pxPerMm":5.31,"widthPx":448,"heightPx":823,"dpr":2.25,"gapMm":0},
  "next":101,"redos":6,
  "strokes":{"0":{"i":0,"word":"the","points":[x,y,ms,x,y,ms],"at":"…"}}}]}
```
Points are flat triples (mm, y up, ms from start), avoiding nested arrays. Store the layout inside each run.

## 2. Simulator (before real data exists)
- Pick words by frequency (≥ 2 distinct letters).
- Tap letter: key centre + Gaussian noise. Flick letter: add a point 4–8 mm out at its angle, with angle noise.
- Each segment lasts 90 ms + 7 ms/mm, sampled every 16 ms, eased velocity, moving-average corner rounding.
- Conditions (noise mm, angle°, corner cut): tidy 0.5/7/2, normal 1/15/3, sloppy 2/25/4.
- Compare decoders on the **same** traces.

Use it to catch bugs and gross weaknesses only. It flattered one idea that then failed on real swipes (shifting each point along its heading: +6 points simulated top-1, −2.5 real).

## 3. Metrics and fitting
- Report top-1, top-5, misses beyond top-100, per run, and split by words with/without flicks and by length. Report paired wins/losses, not only totals (8 fixed vs 2 broken is p ≈ 0.11).
- To improve templates, first measure behaviour, then fit the template to the traces rather than to the decoder's score.
  - Objective: mean position error (mm) along the best DTW alignment (64 points, window 9); heading error reported too.
  - Optimiser: derivative-free pattern search.
  - **Leave-one-run-out**: fit on one run, score the other.
  - Ablate: remove one effect at a time from the full model.

### Template fit, mean position error (mm)
standard 1.46 · longer flick (≈7.4 mm vs 5) 1.38 · flick length by context 1.36 · affine aim drift 1.33 · per-key aim (20 parameters) 1.34 · corner overshoot 1.44 · bowed legs 1.43 · smoothing 1.46 (fitted to zero) · flick+aim 1.26 · +bow 1.25 · all 1.20.
Full model minus one: aim 1.325, flick 1.255, bow 1.245, overshoot 1.215, none removed 1.195. So aim drift matters most.

A better geometric fit is not automatically better decoding; check both.

## 4. Observed behaviour (one right-thumb user, 12 keys of 10 mm, consistent over two runs)
- Lands about 2 mm right on right-side keys, about 0 on the left; 0.3–1.2 mm low on the left.
- First letter about 1 mm low; last letter about 1.4 mm right.
- Flick excursion: median 8.4 mm (quartiles 7.0, 9.6; n=227); about 9 at word end, 5–6 when turning.
- Flick angle error: median 8°, signed −4°.
- Overshoot about 0.5 mm at tap corners; legs bow about 1 mm, direction depending on heading.
- Median word swipe 1.74 s. 645 of 648 letters were reached within 0.6 key diameter.

One person, one session: treat these as hypotheses.

## 5. Tester features that paid off
- Load any layout JSON and switch decoders.
- Overlay your trace on the chosen word's template; picking another candidate shows its template.
- "Test word" box reporting that word's rank.
- Side-by-side top 5 from two decoders.
- Adjustable screen width, gap and flick duration.

## 6. Hiccups
- Full-screen mode was not the fix for placement; bottom-right anchoring matched to the layout editor was.
- A "bad template" report was just the wrong decoder being selected: show the active decoder clearly.
- A flick pie menu popped up during word strokes: classify on release by duration and straightness.
- A corpus word ("vexingly") was missing from the dictionary: check every corpus word against the lexicon.
- Database sync was only stub-tested until the first real recording; keep the local copy.
- Browser tests (Playwright) covered features; they cannot judge thumb feel.

## 7. Speed (JavaScript in Node on a loaded machine; indicative only)
Median per swipe: Direction match ~745 ms, FUTO+flicks ~159, FUTO ~105, shape match ~386. A production version should use a trie or tighter pruning, typed arrays or WASM, and a worker.

## 8. Data collection later
A "Simon says" style game could prompt words and collect labelled swipes from many people and layouts; store layout, screen and raw timed points as above, and get consent.
