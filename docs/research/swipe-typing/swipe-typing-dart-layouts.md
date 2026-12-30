# Swipe typing on dart layouts

A **dart key** is a compound key: tap for one letter, flick in a direction for another. A dart layout puts the alphabet on few keys. Swipe typing draws a whole word in one stroke, making tap letters by passing through keys and flick letters by darting in the flick direction. Self-contained; built and measured in a phone tester (Dec 2026).

**Core insight:** a flick letter is a **direction from a key**, not a position. To swipe "w" (a down-left-ish dart on the e key) you move that way from e; gliding past that corner of e on the way elsewhere is not the same thing.

## 1. Test layout ("12 Keys", keyDiameter 10 mm)
mm, origin bottom-left, y up; screen 70×155; angles 0° right, 90° up.

| Tap (x, y) | Flicks letter:angle |
|---|---|
| a (33.14, 63.93) | m 24.9, f 329.8, x 262.6, u 82.6 |
| o (43.99, 68.08) | p 17, z 318.3 |
| s (53.97, 70.48) | q 270 |
| e (23.28, 58.53) | d 32.5, w 337.2, c 270.1 |
| i (15.1, 52.6) | g 39.4, j 336.7 |
| n (41.55, 58.2) | b 19.8, y 78.9 |
| t (23.93, 47.88) | v 40.9, k 96.9 |
| h (51.45, 60.77), r (40.02, 47.54), l (49.45, 50.96) | — |

File format: `{"format":"thumb-keyboard","version":1,"keyDiameter":10,"swipeThreshold":3,"screen":{…},"keys":[{"x","y","tap","swipes":[{"angle","label"}]}]}`. On screen the layout is anchored bottom-right (`px = W − (screen.width − x)*scale`, `py = H − (y − gap)*scale`).

## 2. Telling a single flick from a word stroke
Both start on a letter key. Classify on release (not by speed or distance alone). With points in mm, `a` first, `b` last:
- `far` = max distance from a; `chord` = |ab|; `path` = polyline length; `off` = max distance from line ab.
- `ms` = time, excluding final rest (trailing points within 1 mm of b) and capping each inter-sample gap at 40 ms.
- `straight` = chord ≥ 0.8·far AND off ≤ max(1.5, 0.2·chord) AND path ≤ 1.25·chord + 1.
- **stroke** = far ≥ 4 mm AND (not straight OR ms > 200). The 200 ms is user-adjustable (50–1000).

Otherwise it is a tap (moved < swipeThreshold, 3 mm) or a flick (nearest swipe angle). Space and backspace flick at any duration.

UI: no flick pie menu on dart layouts (you cannot know yet what the gesture is). Draw the trail; after a flick show a 350 ms preview bubble. After a word: auto space, 5 alternative chips; backspace deletes the word, holding it offers alternatives.

## 3. Shared pieces
- **Lexicon:** 40,000 English words (`wordfreq` ∩ Hunspell en_US) with Zipf frequency.
- **Path resampling:** N points equally spaced by arc length; heading `u[n]` = unit vector from point n−1 to n+1 (clamped at the ends).
- **DTW:** `D[i][j] = c(i,j) + min(D[i−1][j], D[i][j−1], D[i−1][j−1])`, result ÷ N.

## 4. Direction match (template matcher; the default)
SHARK2-style matching ([Kristensson & Zhai 2004](https://pokristensson.com/pubs/KristenssonUIST2004.pdf)) extended with heading. Units: key diameters. N = 64, DTW window 9.

**Letter map:** tap letters = (key centre, no angle); then flick letters not already mapped = (key centre, angle).

**Template:** for each letter (skip apostrophes, collapse consecutive duplicates) add the key centre; for a flick letter also add `centre + 0.5·(cos θ, sin θ)` and mark that segment as a flick. Need ≥ 2 points. After resampling each sample carries position, heading and flick flag f.

**Step cost** between trace sample i and template sample j:
`|p_i − q_j| + w_j·(1 − u_i·v_j)`, with `w_j = 0.6` on flick segments, `0.6×0.25` elsewhere.

**Scoring:**
- Prune: start distance s > 1.3, end distance e > 1.6, `len_g > 1.7·len_t + 1.5`, or `len_g < 0.6·len_t − 1`.
- `shape` = mean same-index distance after removing centroids.
- `loc` = DTW ÷ N.
- `cost = 0.5(loc/0.34)² + 0.5(shape/0.5)² + 1·(s²+e²)/0.5²·0.5 − 0.3·zipf·ln10`.

## 5. Direction+ (templates fitted to real swipes)
Same scorer; only the template differs. Work in mm. Fitted (10 mm keys, one right thumb):
```
len=6.219 turn=-0.531 end=3.25 perp=0.225 over=1.239
affine q=[0.75,0.027,0.007,-0.45,0.069,-0.072]
bow    b=[0.05,1,0.1,0.4,-0.463]
```
1. **Aim drift:** for each visited key, `dx = x−(screen.width−35)`, `dy = y−57`, `x' = x+q0+q1·dx+q2·dy`, `y' = y+q3+q4·dx+q5·dy`.
2. **Flick:** length `L = len + turn·cos(angle between flick direction u and direction to next anchor)`; if it is the last letter, `L = len + end`. Tip = anchor + `L·u + perp·(−u_y, u_x)`.
3. **Corner overshoot:** each interior tap-letter vertex moves `over` mm directly away from the midpoint of its two neighbouring vertices.
4. **Bow:** for each leg (length l, direction θ) sagitta `σ = (b0 + b1 cosθ + b2 sinθ + b3 cos2θ + b4 sin2θ)·l/20` to the left; insert 5 points at t = j/6, offset `σ·4t(1−t)`.

len, turn, end, perp, over scale by keyDiameter/10; affine and bow were not designed to rescale.

## 6. Why plain swipe methods fail here
The simple adaptation gives each flick letter a **virtual point** 0.45·keyDiameter from the key centre in its flick direction, then runs ordinary shape matching or a neural decoder such as [FUTO Swipe](https://arxiv.org/abs/2606.25247) on those points. Both treat a dart as a position. On real swipes FUTO scored 49% top-1 on words with flick letters, against 97% on tap-only words.

## 7. FUTO + flicks (neural, no retraining)
Stage 1, FUTO reads **which keys** were visited. Stage 2, geometry decides **which letter** on each key.

**FUTO contract** (encoder `honorable_sturgeon` from [futo-org/futo-swipe](https://huggingface.co/futo-org/futo-swipe)):
- Inputs: features `[1,2,64]` (x row, y row), key coordinates `[1,64,2]`, mask `[1,64]`. Output: log-probs `[1,32,65]`, blank = 64.
- Frame: bounding box of key centres grown by half a key; x→0..1, y flipped (down).
- Trace: resample to 60 Hz by time, then 64 points by index.
- Licence (FUTO Model Weights License 1.0): commercial use allowed; show "powered by 'FUTO Swipe' technology"; modified distributions carry the licence and change notices.

**Stage 1.** Give the encoder one point per **real key**, shared by all its letters. Run a dictionary CTC beam search over a trie of key sequences (file each word also with consecutive repeated keys collapsed). Beam 150, prune score `lp/max(depth,1)^0.4234 + 1.0382·depth`; word cost `−(lp/len^0.4056 + 0.0176·(zipf/8·255) + 0.9866·len)`. Keep the top 200. The zipf-to-255 scaling is our assumption.

**Stage 2**, per candidate:
1. Turn the word into **visits**: runs of letters on the same key (drop apostrophes and repeated letters).
2. CTC Viterbi forced alignment of the visit key sequence on the 32 frames; each visit's frame is where its label probability peaks; `time = duration·(frame+0.5)/32`.
3. For visit i take the trace from visit i−1's time (or start) to visit i+1's time (or end).
4. Expected path: previous visit's path (with its known flick tips) → this key centre (+ tip `0.5·u` then on, for each flick letter) → next key centre.
5. `fit = −0.5·(dtw/0.12)²`, where dtw uses N = 24, no window, flick-segment heading weight 1.2, elsewhere 1.2×0.6 (distances in key diameters).
6. Repeat for every letter on that key (plus the word's own multi-letter run); `R += log softmax(fit of intended)`.
7. `cost = −(lp + 0.75·R + 1·zipf·ln10)`, with `lp` the un-normalised CTC log-prob. If alignment fails, R = −20 per visit.

## 8. Results
**Real swipes:** 162 words, one person, one session, two runs. Top-1 / top-5 %.

| Decoder | All | Words with flicks (127), top-1 | Tap-only (35), top-1 |
|---|---|---|---|
| Direction match | 83/94 | 79 | 100 |
| FUTO + flicks | 79/92 | 73 | 100 |
| Shape, virtual points | 72/86 | 64 | 100 |
| FUTO, virtual points | 59/78 | 49 | 97 |

- By run (top-1): Direction 88→75, FUTO+flicks 85→69. The second (pangram-heavy) run is harder.
- Direction and FUTO+flicks: 116 both right, 19 only Direction, 12 only FUTO+flicks, 15 neither. Any of the four decoders right: 151/162.
- **Direction+** (cross-fitted: fit one run, test the other): top-1 135→141 words (83.3→87.0%), top-5 94.4→98.1%. Fixed 8, broke 2; sign test p ≈ 0.11, so promising, not proven. Lengthening the flick alone gave 139.

**Simulated** (400 words, synthetic): Direction top-1 91/90/87 for tidy/normal/sloppy; FUTO+flicks 88/89/80. FUTO on virtual points: 82 normal, 57 sloppy. FUTO's correct key sequence was in the top 5 for 97% normal, 93% sloppy.

## 9. Pros, cons, limits
| | For | Against |
|---|---|---|
| Direction match | most accurate on real data; small; explicit; no licence terms | hand-tuned; slower in JS |
| Direction+ | models real habits | fitted to one person, one layout; unstable turn/perp values |
| FUTO+flicks | about 4× faster than Direction; no retraining | two stages; model licence; stage 2 cannot recover a key missed by stage 1 |

Inherent ambiguities: a flick pointing the same way as the travel to the next letter is nearly invisible; a dozen keys make many words share key sequences. Known miss: "swipe" → "size". In Direction match even the exact "swipe" template can yield "size" (likely the short w dart is averaged away and frequency decides). In FUTO+flicks, geometry favours "swipe" but "size" is far more frequent; lowering the frequency weight hurt overall accuracy.

## 10. Tried or considered and rejected
- **Trace transforms to make FUTO direction-aware** (h = heading):
  - `p' = p + k·h`: leaves straight stretches unchanged in shape and distorts corners.
  - "Snap": within 10 mm of a flick's key, pull the point toward `centre+4.5·u` by weight `exp(−((d−2)²)/16)·max(0,h·u)⁸`; "snap+bend" also requires an upcoming turn.

| FUTO virtual points | synthetic normal/sloppy top-1 | real top-1 / top-5 |
|---|---|---|
| none | 82 / 57 | 59.3 / 78.4 |
| shift 2 mm | 88 / 73 | 56.8 / 80.9 |
| shift 3.5 mm | 73 / 63 | 48.8 / 73.5 |
| snap | 78 / 63 | 62.3 / 82.7 |
| snap+bend | 87 / — | 53.1 / 74.1 |

  The synthetic gain from shifting did not carry over to real swipes. The best (snap) is still far below FUTO+flicks. Test on real data.
- **Position-only templates** (virtual points in shape match): the wrong model of a dart.
- **Speed cutoff** (60 mm/s) to separate flick from stroke: replaced by duration plus straightness. A quick out-and-back ("we") read as a flick until straightness was required.
- A change to curve templates was dropped before release as unnecessary.

## 11. Open ideas
Re-rank the union of both decoders; a fresh recording to validate Direction+; more users and layouts; a context language model; retrain an encoder with direction inputs on real or game-collected data.

No existing word-swipe system for dart layouts turned up in a brief look (not exhaustive). Flick-style keyboards such as [FlickBoard](https://github.com/nightkr/flickboard), MessagEase and Thumb-Key type letter by letter.
