//! Decoder accuracy on synthetic swipes: a path through each word's keys with aim noise.
//! Real recordings are personal data and stay out of git (decision 0007), so the evaluation
//! rules in docs/testing.md use these until a recording is approved.

use ergokey_core::decoder::*;
use ergokey_core::layout::*;
use ergokey_core::lexicon::Lexicon;

struct Rng(u64);
impl Rng {
    fn next(&mut self) -> f64 {
        self.0 = self
            .0
            .wrapping_mul(6364136223846793005)
            .wrapping_add(1442695040888963407);
        ((self.0 >> 33) as f64) / ((1u64 << 31) as f64)
    }
    fn gauss(&mut self) -> f64 {
        let (a, b) = (self.next().max(1e-12), self.next());
        (-2.0 * a.ln()).sqrt() * (std::f64::consts::TAU * b).cos()
    }
}

fn load(name: &str) -> Layout {
    let p = format!("{}/../../layouts/{name}", env!("CARGO_MANIFEST_DIR"));
    Layout::parse(&std::fs::read_to_string(p).unwrap()).unwrap()
}

fn lexicon() -> Lexicon {
    let p = format!("{}/../../lexicon/en.txt", env!("CARGO_MANIFEST_DIR"));
    Lexicon::parse(&std::fs::read_to_string(p).unwrap())
}

/// A noisy trace for a word: aim error `aim` (key diameters, sd) at every vertex, 1 mm spacing.
fn trace(page: &Page, map_pts: &[(f64, f64)], aim: f64, rng: &mut Rng) -> Vec<(f64, f64)> {
    let d = page.key_diameter;
    let v: Vec<(f64, f64)> = map_pts
        .iter()
        .map(|p| (p.0 + rng.gauss() * aim * d, p.1 + rng.gauss() * aim * d))
        .collect();
    let mut out = vec![v[0]];
    for w in v.windows(2) {
        let len = ((w[1].0 - w[0].0).powi(2) + (w[1].1 - w[0].1).powi(2)).sqrt();
        let steps = (len / 1.0).ceil().max(1.0) as usize;
        for s in 1..=steps {
            let t = s as f64 / steps as f64;
            out.push((
                w[0].0 + (w[1].0 - w[0].0) * t,
                w[0].1 + (w[1].1 - w[0].1) * t,
            ));
        }
    }
    out
}

/// Ideal vertices of a word in mm, as the decoder's template would put them.
fn vertices(page: &Page, word: &str) -> Option<Vec<(f64, f64)>> {
    let mut v = Vec::new();
    let mut last = 0u8;
    for b in word.bytes() {
        if b == b'\'' || b == last {
            continue;
        }
        last = b;
        let c = (b as char).to_string();
        if let Some(k) = page.keys.iter().find(|k| k.tap == Label::Text(c.clone())) {
            v.push((k.x, k.y));
        } else {
            let (k, s) = page.keys.iter().find_map(|k| {
                k.swipes
                    .iter()
                    .find(|s| s.label == Label::Text(c.clone()))
                    .map(|s| (k, s))
            })?;
            let r = s.angle.to_radians();
            v.push((k.x, k.y));
            v.push((
                k.x + 0.5 * page.key_diameter * r.cos(),
                k.y + 0.5 * page.key_diameter * r.sin(),
            ));
        }
    }
    (v.len() >= 2).then_some(v)
}

fn evaluate(file: &str, aim: f64, words: usize) -> (f64, f64, usize) {
    let layout = load(file);
    let page = &layout.base;
    let map = LetterMap::new(page);
    let lex = lexicon();
    let mut rng = Rng(7);
    let (mut top1, mut top5, mut n) = (0, 0, 0);
    for e in lex
        .entries
        .iter()
        .filter(|e| e.word.len() >= 3 && !e.word.contains('\''))
    {
        if n >= words {
            break;
        }
        let Some(v) = vertices(page, &e.word) else {
            continue;
        };
        n += 1;
        let t = trace(page, &v, aim, &mut rng);
        let c = decode(page, &map, &lex, &t, 5);
        if c.first().map(|c| c.word.as_str()) == Some(e.word.as_str()) {
            top1 += 1;
        }
        if c.iter().any(|c| c.word == e.word) {
            top5 += 1;
        }
    }
    (top1 as f64 / n as f64, top5 as f64 / n as f64, n)
}

#[test]
fn qwerty_tidy_swipes_are_decoded() {
    let (t1, t5, n) = evaluate("QWERTY.json", 0.15, 150);
    println!("QWERTY tidy: top-1 {t1:.3} top-5 {t5:.3} over {n} words");
    assert!(t1 >= 0.80 && t5 >= 0.93, "{t1} {t5}");
}

#[test]
fn qwerty_sloppy_swipes_are_mostly_decoded() {
    let (t1, t5, n) = evaluate("QWERTY.json", 0.30, 150);
    println!("QWERTY sloppy: top-1 {t1:.3} top-5 {t5:.3} over {n} words");
    assert!(t1 >= 0.60 && t5 >= 0.80, "{t1} {t5}");
}

#[test]
fn twelve_key_tidy_swipes_are_decoded() {
    let (t1, t5, n) = evaluate("12-key.json", 0.15, 150);
    println!("12-key tidy: top-1 {t1:.3} top-5 {t5:.3} over {n} words");
    assert!(t1 >= 0.70 && t5 >= 0.88, "{t1} {t5}");
}

#[test]
fn decoding_is_fast_and_safe_on_odd_input() {
    let layout = load("QWERTY.json");
    let page = &layout.base;
    let map = LetterMap::new(page);
    let lex = lexicon();
    let t0 = std::time::Instant::now();
    let v = vertices(page, "keyboard").unwrap();
    let mut rng = Rng(1);
    let t = trace(page, &v, 0.15, &mut rng);
    assert!(!decode(page, &map, &lex, &t, 5).is_empty());
    // Only a runaway guard: debug builds on shared CI machines are slow. The real budget (50 ms)
    // is asserted on release builds by `decode_time_per_swipe_is_reported`.
    assert!(t0.elapsed().as_millis() < 5000, "{:?}", t0.elapsed());
    // Odd input: empty, one point, repeated points, NaN, infinity, huge, too many points.
    assert!(decode(page, &map, &lex, &[], 5).is_empty());
    assert!(decode(page, &map, &lex, &[(1.0, 1.0)], 5).is_empty());
    assert!(decode(page, &map, &lex, &[(1.0, 1.0); 50], 5).is_empty());
    assert!(decode(page, &map, &lex, &[(f64::NAN, 1.0), (2.0, 2.0)], 5).is_empty());
    assert!(decode(page, &map, &lex, &[(f64::INFINITY, 1.0), (2.0, 2.0)], 5).is_empty());
    let huge = [(0.0, 0.0), (1e300, 1e300)];
    let _ = decode(page, &map, &lex, &huge, 5);
    let many = vec![(1.0, 1.0); MAX_TRACE_POINTS + 1];
    assert!(decode(page, &map, &lex, &many, 5).is_empty());
    assert!(decode(page, &map, &lex, &t, 0).is_empty());
}

mod gestures {
    use ergokey_core::gesture::*;
    use ergokey_core::layout::*;

    fn page(file: &str) -> Layout {
        let p = format!("{}/../../layouts/{file}", env!("CARGO_MANIFEST_DIR"));
        Layout::parse(&std::fs::read_to_string(p).unwrap()).unwrap()
    }

    fn line(a: (f64, f64), b: (f64, f64), ms: f64, n: usize) -> Vec<Sample> {
        (0..=n)
            .map(|i| {
                let t = i as f64 / n as f64;
                Sample {
                    x: a.0 + (b.0 - a.0) * t,
                    y: a.1 + (b.1 - a.1) * t,
                    t_ms: ms * t,
                }
            })
            .collect()
    }

    fn key_pos(l: &Layout, tap: &str) -> (f64, f64) {
        let k = l
            .base
            .keys
            .iter()
            .find(|k| k.tap == Label::Text(tap.into()))
            .unwrap();
        (k.x, k.y)
    }

    #[test]
    fn a_touch_that_barely_moves_is_a_tap() {
        let l = page("QWERTY.json");
        let a = key_pos(&l, "g");
        let g = classify(
            &l.base,
            &line(a, (a.0 + 0.5, a.1), 80.0, 4),
            &GestureParams::default(),
        );
        assert!(matches!(g, Gesture::Key { dx, dy, .. } if dx == 0.0 && dy == 0.0));
    }

    #[test]
    fn a_long_wandering_touch_on_a_letter_is_a_stroke() {
        let l = page("QWERTY.json");
        let (a, b) = (key_pos(&l, "g"), key_pos(&l, "p"));
        let mut t = line(a, b, 400.0, 20);
        t.extend(
            line(b, key_pos(&l, "z"), 400.0, 20)
                .into_iter()
                .map(|mut s| {
                    s.t_ms += 400.0;
                    s
                }),
        );
        assert_eq!(
            classify(&l.base, &t, &GestureParams::default()),
            Gesture::Stroke
        );
    }

    #[test]
    fn strokes_are_ignored_when_disabled() {
        let l = page("QWERTY.json");
        let (a, b) = (key_pos(&l, "g"), key_pos(&l, "p"));
        let p = GestureParams {
            strokes_enabled: false,
            ..Default::default()
        };
        assert!(matches!(
            classify(&l.base, &line(a, b, 400.0, 20), &p),
            Gesture::Key { .. }
        ));
    }

    #[test]
    fn a_quick_straight_flick_on_a_dart_key_stays_a_flick() {
        let l = page("12-key.json");
        let k = l
            .base
            .keys
            .iter()
            .find(|k| k.tap == Label::Text("a".into()))
            .unwrap();
        let s = &k.swipes[0];
        let r = s.angle.to_radians();
        let end = (k.x + 5.0 * r.cos(), k.y + 5.0 * r.sin());
        let g = classify(
            &l.base,
            &line((k.x, k.y), end, 90.0, 6),
            &GestureParams::default(),
        );
        assert!(
            matches!(g, Gesture::Key { dx, dy, .. } if dx.abs() + dy.abs() > 3.0),
            "{g:?}"
        );
        // The same movement made slowly is a stroke (a deliberate word path).
        let slow = classify(
            &l.base,
            &line((k.x, k.y), end, 900.0, 30),
            &GestureParams::default(),
        );
        assert_eq!(slow, Gesture::Stroke);
    }

    #[test]
    fn non_letter_keys_never_start_strokes_and_bad_input_is_safe() {
        let l = page("QWERTY.json");
        let sp = key_pos(&l, " ");
        let t = line(sp, (sp.0 + 20.0, sp.1 + 10.0), 600.0, 30);
        assert!(matches!(
            classify(&l.base, &t, &GestureParams::default()),
            Gesture::Key { .. }
        ));
        let nan = [Sample {
            x: f64::NAN,
            y: 0.0,
            t_ms: 0.0,
        }];
        assert_eq!(
            classify(&l.base, &nan, &GestureParams::default()),
            Gesture::None
        );
        assert_eq!(
            classify(&l.base, &[], &GestureParams::default()),
            Gesture::None
        );
        let off = [Sample {
            x: 9999.0,
            y: 9999.0,
            t_ms: 0.0,
        }];
        assert_eq!(
            classify(&l.base, &off, &GestureParams::default()),
            Gesture::None
        );
    }
}

#[test]
fn decode_time_per_swipe_is_reported() {
    // Not an assertion on speed in debug builds; run with `cargo test --release -- --nocapture`
    // to see the real figure (the budget is 50 ms on a phone, decision log M4-4).
    let layout = load("QWERTY.json");
    let page = &layout.base;
    let map = LetterMap::new(page);
    let lex = lexicon();
    let mut rng = Rng(3);
    let words = [
        "keyboard", "swipe", "typing", "thumbs", "elephant", "quick", "jumps", "over",
    ];
    let t0 = std::time::Instant::now();
    for w in words {
        let v = vertices(page, w).unwrap();
        let t = trace(page, &v, 0.15, &mut rng);
        let _ = decode(page, &map, &lex, &t, 5);
    }
    let per = t0.elapsed().as_secs_f64() * 1000.0 / words.len() as f64;
    println!(
        "decode: {per:.1} ms per swipe over {} words in the list",
        lex.len()
    );
    if !cfg!(debug_assertions) {
        assert!(per < 50.0, "{per} ms per swipe");
    }
}
