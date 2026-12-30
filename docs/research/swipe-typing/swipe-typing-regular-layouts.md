# Swipe typing on regular layouts (one letter per key)

Scope: how to build word-gesture typing for any arrangement of single-letter keys, as built in a phone thumb-keyboard tester (Dec 2026). Self-contained.

## 1. Pipeline
touch trace → candidate words from a dictionary → score (geometry + word frequency) → top 5 → type the best, offer the rest.

Two scorers were built: **shape match** (hand-written, SHARK2-style) and **FUTO Swipe** (pretrained neural encoder). Both read key positions at run time, so a new layout needs no training.

## 2. Layout and coordinates
```json
{"format":"thumb-keyboard","version":1,"name":"…","screen":{"width":70,"height":155},
 "keyDiameter":8,"swipeThreshold":3,
 "keys":[{"x":51.52,"y":76.79,"tap":"o"},
         {"x":32.52,"y":31.76,"tap":" ","swipes":[{"angle":42.8,"label":{"action":"right"}}]}]}
```
Millimetres, origin bottom-left, y up. Angles: 0° right, 90° up. A label is null, a string, `{"accent","text"}` or `{"action"}` (backspace, shift, left, right, up, down, home, end, pageUp, pageDown).

Screen mapping (anchored bottom-right, so keys sit where the thumb expects them): `scale = min(W/screenMm, H/(screen.height*screenMm/screen.width))`, `px = W − (screen.width − x)*scale`, `py = H − (y − gap)*scale`. `screenMm` is the phone's physical width, `gap` any space under the page. A key is hit if it is the nearest within 0.575 × keyDiameter.

## 3. Input capture
- Pointer events with `setPointerCapture` and `getCoalescedEvents()`; store (x, y, t).
- `preventDefault` on touchstart and contextmenu; handle `pointercancel`.
- A touch on a letter key becomes a word stroke once it has moved ≥ 0.75 × keyDiameter; otherwise it is a tap.
- Keys with punctuation flicks and no letter keep their flick behaviour (nearest swipe angle if moved ≥ swipeThreshold).

## 4. Lexicon
40,000 English words: the top 120,000 from `wordfreq`, filtered to `[a-z]+(['’][a-z]+)?`, kept only if present in Hunspell en_US with affix rules expanded (including prefix×suffix). Only "a" and "i" as single letters. Stored as `word:zipf×10`. Licences: wordfreq data CC BY-SA 4.0; Hunspell/SCOWL has its own notice.

## 5. Shape match
Idea from SHARK2: compare the trace with an ideal path through the letters, on both location and shape, plus a language prior ([Kristensson & Zhai 2004](https://pokristensson.com/pubs/KristenssonUIST2004.pdf); overview in [Zhai & Kristensson 2012](https://research.google.com/pubs/archive/39190.pdf)). The variant and constants below are ours, hand-set.

All distances are in key diameters.
1. **Template**: key centres of the word's letters; skip apostrophes; collapse consecutive duplicates; need ≥ 2 points. Cache per layout.
2. **Resample** trace and template to N = 48 points, equal arc length.
3. **Prune**: drop the word if start distance > 1.3, end distance > 1.6, `len_trace > 1.7*len_tmpl + 1.5`, or `len_trace < 0.6*len_tmpl − 1`.
4. `shape` = mean distance between same-index points after subtracting each path's centroid (no rescaling).
5. `loc` = DTW distance (window |i−j| ≤ 6, step cost = Euclidean) ÷ N.
6. `ends` = s² + e² (start and end distances).
7. `cost = 0.5(loc/0.28)² + 0.5(shape/0.45)² + 0.5·ends/0.5² − 0.3·zipf·ln10`. Lowest wins.

DTW: `D[i][j] = d(i,j) + min(D[i−1][j], D[i][j−1], D[i−1][j−1])`.

## 6. FUTO Swipe
Report: [arXiv 2606.25247](https://arxiv.org/abs/2606.25247). Weights: [futo-org/futo-swipe](https://huggingface.co/futo-org/futo-swipe). We used only the encoder `honorable_sturgeon` (`model_fp32.pte`, 2.65 MB, about 635K parameters; int8 is about 1 MB). It is a temporal conv net (128 channels, kernel 7, dilations 1,2,3,5,8, 2× downsample) with a spatial head evaluated at the key centres you pass in.

**Inputs**: `features[1,2,64]` (all x, then all y), `layout_keys[1,64,2]`, `mask[1,64]`.
**Output**: log-probabilities `[1,32,65]`: 32 time frames; 64 key slots + blank (index 64).

**Normalisation** (essential): the frame is the bounding box of the letter-key centres grown by half a key on every side. `nx = (x−x0)/w`, `ny = (y1−y)/h` (**y points down**). Apply to keys and trace.

**Resampling** (as the model card does): first to 60 Hz by time (`n = round(duration_ms/16.67) + 1`), then to 64 points by index, not arc length.

**Dictionary decoding** (CTC prefix beam search over a trie of key-id sequences):
- Skip apostrophes. File each word under its key sequence **and** under the sequence with doubled letters collapsed ("hello" also as h-e-l-o).
- Each beam node holds `pb` (ends in blank) and `pn` (ends in a letter). Per frame: stay+blank → `pb ← tot+blank`; stay+same letter → `pn ← pn+p[c]`; extend to child k → `pn(k) ← (pb if k==c else tot)+p[k]`, where `tot = logadd(pb,pn)`. All updates accumulate with logadd.
- Keep 150 beams, ranked by `logadd(pb,pn)/max(depth,1)^0.4234 + 1.0382·depth`.
- Final: `cost = −( lp/len^0.4056 + 0.0176·f + 0.9866·len )`, `lp` = the word's total CTC log-prob, `len` = key-sequence length, `f = zipf/8 × 255`.

Weights come from the release's `scoring.json`. **Mapping zipf to a 0–255 `f` is our interpretation**, not confirmed against FUTO's code.

FUTO also ships an optional QWERTY/English decoder and a context language model; neither was used.

**Running it in a browser.** We converted the `.pte` graph and weights (ExecuTorch + XNNPACK delegate) to JavaScript constants and wrote a small op interpreter; weights unchanged. It matched the ExecuTorch runtime to about 1e-5. FUTO's C++ swipe library is GPL, so none of it was used.

**Licence** (FUTO Model Weights License 1.0; read it, this is a summary): use, modification and distribution including commercial are allowed; a visible "powered by 'FUTO Swipe' technology" notice is required; distributing derivatives (a port counts as a modification worth declaring) needs the licence text plus notices of derivation and modification; publications cite "FUTO Swipe Model"; there is a patent-claim termination clause.

## 7. Behaviour around decoding
- Insert the best word plus a space; capitalise from shift; show 5 chips that replace it.
- Backspace after a swiped word: tap deletes word and space and restores shift. Holding 350 ms opens a pie of up to 4 alternatives (move ≥ 5 mm to pick; release without moving keeps the word).

## 8. Results, pros, cons
Simulated only for Qwerty-like geometry (200 words, noisy synthetic traces; top-1 %, shape / FUTO). No real-user data exists for a regular layout.

| Aim noise (radius mm) | exact path | 1 mm jitter | 2 mm jitter | +corner cutting |
|---|---|---|---|---|
| 3 | 87/96 | 86/93 | 85/73 | 85/84 |
| 4.5 | 92/98 | 92/98 | 86/78 | 90/90 |
| 6 | 93/99 | 92/97 | 89/77 | 91/87 |

With an added out-and-back jab (radius 4.5): shape 90–92, FUTO 55–73.

| | Shape match | FUTO |
|---|---|---|
| For | tiny, transparent, tolerant of jitter and odd excursions, easy to adapt | more accurate on clean swipes, learned from real human motion, layout passed at run time |
| Against | hand-tuned constants; weaker on clean input | licence duties, a few MB, needs timing, sensitive to jitter and unusual motion |

No context language model: similar paths are separated by unigram frequency only.

## 9. Hiccups
- A ReLU fused into a FullyConnected op (`output_min_max`) was dropped by our converter: outputs wrong until applied.
- Doubled letters failed until collapsed spellings were also filed.
- Model download needed Hugging Face network access to be enabled.
- On-screen keys had to use the same bottom-right anchoring as the layout editor; manual positioning was not accurate enough.

## 10. Prior work and extensions
- Neural CTC gesture decoders: [Gesture2Text](https://arxiv.org/pdf/2410.18099); [Grammarly's LSTM decoder](https://grammarly.com/blog/engineering/deep-learning-swipe-typing); [Indic languages](https://arxiv.org/pdf/2203.14049v1.pdf). A large public-study dataset, "How We Swipe", is described in [this paper](https://arxiv.org/pdf/2410.18100).
- Open keyboards: [HeliBoard](https://github.com/HeliBorg/HeliBoard) needs a closed-source library for glide typing; FlorisBoard has its own; FUTO Keyboard uses FUTO Swipe.
- Layered design for later: trace → key-sequence probabilities → dictionary → context language model. Each layer can be swapped independently.
