//! Decode time per word on synthetic swipes, to find the slow ones. Run with
//! `cargo test --release -p ergokey-core --test decode_timing -- --ignored --nocapture`.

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

fn timing(file: &str) {
    let layout = load(file);
    let page = &layout.base;
    let map = LetterMap::new(page);
    let lex = lexicon();
    let mut rng = Rng(11);
    let mut times: Vec<(f64, String, usize)> = Vec::new();
    for e in lex
        .entries
        .iter()
        .filter(|e| e.word.len() >= 3 && !e.word.contains('\''))
        .take(3000)
    {
        let Some(v) = vertices(page, &e.word) else {
            continue;
        };
        let t = trace(page, &v, 0.25, &mut rng);
        let start = std::time::Instant::now();
        let _ = decode(page, &map, &lex, &t, 5);
        times.push((
            start.elapsed().as_secs_f64() * 1000.0,
            e.word.clone(),
            t.len(),
        ));
    }
    times.sort_by(|a, b| a.0.total_cmp(&b.0));
    let n = times.len();
    let mean = times.iter().map(|t| t.0).sum::<f64>() / n as f64;
    println!(
        "{file}: {n} words, mean {mean:.1} ms, median {:.1}, p95 {:.1}, max {:.1}",
        times[n / 2].0,
        times[n * 95 / 100].0,
        times[n - 1].0
    );
    for t in times.iter().rev().take(8) {
        println!("   {:6.1} ms  {} ({} points)", t.0, t.1, t.2);
    }
}

#[test]
#[ignore]
fn decode_time_12_key() {
    timing("12-key.json");
}

#[test]
#[ignore]
fn decode_time_qwerty() {
    timing("QWERTY.json");
}
