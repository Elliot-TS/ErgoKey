//! Direction match: turns a swipe trace into ranked words (decision 0002).
//!
//! Each word becomes an ideal path through its letters' keys. A letter that is a dart (flick)
//! on its key adds a short segment in the flick direction. The trace and the path are resampled
//! and compared on position, shape and heading; a frequency prior breaks ties.
//! All distances inside are in key diameters, so the constants do not depend on the layout.

use crate::layout::{Label, Page};
use crate::lexicon::Lexicon;

/// Points both paths are resampled to.
const N: usize = 64;
/// DTW band half-width, in samples.
const WINDOW: usize = 9;
/// Length of a flick segment, key diameters.
const FLICK_LEN: f64 = 0.5;
/// Heading weight on flick segments, and elsewhere.
const W_FLICK: f64 = 0.6;
const W_PLAIN: f64 = 0.6 * 0.25;
/// Longest trace decoded; longer ones are refused (callers keep traces below this).
pub const MAX_TRACE_POINTS: usize = 4096;

#[derive(Debug, Clone, Copy)]
struct Slot {
    x: f64,
    y: f64,
    /// Flick direction (unit), when the letter is a dart on its key.
    dir: Option<(f64, f64)>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Candidate {
    pub word: String,
    /// Lower is better.
    pub cost: f64,
}

/// Where each letter lives on one page, in key diameters.
pub struct LetterMap {
    slots: [Option<Slot>; 26],
}

fn single_letter(l: &Label) -> Option<u8> {
    match l {
        Label::Text(t) if t.len() == 1 && t.as_bytes()[0].is_ascii_lowercase() => {
            Some(t.as_bytes()[0])
        }
        _ => None,
    }
}

impl LetterMap {
    pub fn new(page: &Page) -> LetterMap {
        let d = page.key_diameter;
        let mut slots = [None; 26];
        for k in &page.keys {
            if let Some(c) = single_letter(&k.tap) {
                slots[(c - b'a') as usize].get_or_insert(Slot {
                    x: k.x / d,
                    y: k.y / d,
                    dir: None,
                });
            }
        }
        for k in &page.keys {
            for s in &k.swipes {
                if let Some(c) = single_letter(&s.label) {
                    let r = s.angle.to_radians();
                    slots[(c - b'a') as usize].get_or_insert(Slot {
                        x: k.x / d,
                        y: k.y / d,
                        dir: Some((r.cos(), r.sin())),
                    });
                }
            }
        }
        LetterMap { slots }
    }

    fn slot(&self, c: u8) -> Option<Slot> {
        c.is_ascii_lowercase()
            .then(|| self.slots[(c - b'a') as usize])
            .flatten()
    }

    /// Whether the word can be typed here at all.
    fn can_type(&self, word: &str) -> bool {
        word.bytes().all(|b| b == b'\'' || self.slot(b).is_some())
    }
}

type P = (f64, f64);

fn dist(a: P, b: P) -> f64 {
    ((a.0 - b.0).powi(2) + (a.1 - b.1).powi(2)).sqrt()
}

/// Resample to `n` points equally spaced along the path; also reports which segment each sample
/// falls in (index of the segment's end point), for the flick flags.
fn resample(pts: &[P], n: usize) -> (Vec<P>, Vec<usize>) {
    let mut cum = vec![0.0];
    for w in pts.windows(2) {
        cum.push(cum.last().unwrap() + dist(w[0], w[1]));
    }
    let total = *cum.last().unwrap();
    let mut out = Vec::with_capacity(n);
    let mut seg = Vec::with_capacity(n);
    let mut j = 1;
    for i in 0..n {
        let s = total * i as f64 / (n - 1) as f64;
        while j < pts.len() - 1 && cum[j] < s {
            j += 1;
        }
        let (a, b) = (pts[j - 1], pts[j]);
        let len = cum[j] - cum[j - 1];
        let t = if len > 1e-12 {
            ((s - cum[j - 1]) / len).clamp(0.0, 1.0)
        } else {
            0.0
        };
        out.push((a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t));
        seg.push(j);
    }
    (out, seg)
}

fn headings(p: &[P]) -> Vec<P> {
    let n = p.len();
    (0..n)
        .map(|i| {
            let a = p[i.saturating_sub(1)];
            let b = p[(i + 1).min(n - 1)];
            let (dx, dy) = (b.0 - a.0, b.1 - a.1);
            let l = (dx * dx + dy * dy).sqrt();
            if l > 1e-12 {
                (dx / l, dy / l)
            } else {
                (0.0, 0.0)
            }
        })
        .collect()
}

fn path_len(p: &[P]) -> f64 {
    p.windows(2).map(|w| dist(w[0], w[1])).sum()
}

/// A word's ideal path: points and, per point, whether the segment ending there is a flick.
fn template(map: &LetterMap, word: &str) -> Option<(Vec<P>, Vec<bool>)> {
    let mut pts: Vec<P> = Vec::new();
    let mut flick: Vec<bool> = Vec::new();
    let mut last = 0u8;
    for b in word.bytes() {
        if b == b'\'' || b == last {
            continue;
        }
        last = b;
        let s = map.slot(b)?;
        pts.push((s.x, s.y));
        flick.push(false);
        if let Some((ux, uy)) = s.dir {
            pts.push((s.x + FLICK_LEN * ux, s.y + FLICK_LEN * uy));
            flick.push(true);
        }
    }
    (pts.len() >= 2).then_some((pts, flick))
}

fn mean_shape(a: &[P], b: &[P]) -> f64 {
    let n = a.len() as f64;
    let ca = (
        a.iter().map(|p| p.0).sum::<f64>() / n,
        a.iter().map(|p| p.1).sum::<f64>() / n,
    );
    let cb = (
        b.iter().map(|p| p.0).sum::<f64>() / n,
        b.iter().map(|p| p.1).sum::<f64>() / n,
    );
    a.iter()
        .zip(b)
        .map(|(p, q)| dist((p.0 - ca.0, p.1 - ca.1), (q.0 - cb.0, q.1 - cb.1)))
        .sum::<f64>()
        / n
}

/// Mean DTW cost, or infinity as soon as it is certain to reach `limit` (costs only grow along a path, so the
/// smallest value in a row divided by the length is a lower bound on the final result).
fn dtw(tp: &[P], th: &[P], qp: &[P], qh: &[P], qw: &[f64], limit: f64) -> f64 {
    let n = tp.len();
    let mut prev = vec![f64::INFINITY; n];
    let mut cur = vec![f64::INFINITY; n];
    for i in 0..n {
        cur.iter_mut().for_each(|v| *v = f64::INFINITY);
        let lo = i.saturating_sub(WINDOW);
        let hi = (i + WINDOW).min(n - 1);
        let mut row_min = f64::INFINITY;
        for j in lo..=hi {
            let c = dist(tp[i], qp[j]) + qw[j] * (1.0 - (th[i].0 * qh[j].0 + th[i].1 * qh[j].1));
            let best = if i == 0 && j == 0 {
                0.0
            } else {
                let mut m = f64::INFINITY;
                if i > 0 {
                    m = m.min(prev[j]);
                    if j > 0 {
                        m = m.min(prev[j - 1]);
                    }
                }
                if j > 0 {
                    m = m.min(cur[j - 1]);
                }
                m
            };
            cur[j] = c + best;
            row_min = row_min.min(cur[j]);
        }
        if row_min / n as f64 >= limit {
            return f64::INFINITY;
        }
        std::mem::swap(&mut prev, &mut cur);
    }
    prev[n - 1] / n as f64
}

/// Rank the lexicon's words against a trace. `trace` is in the page's millimetres.
/// Returns at most `max` candidates, best first. Bad input (too short, too long, not finite)
/// gives an empty list.
pub fn decode(
    page: &Page,
    map: &LetterMap,
    lexicon: &Lexicon,
    trace: &[(f64, f64)],
    max: usize,
) -> Vec<Candidate> {
    if trace.len() < 2 || trace.len() > MAX_TRACE_POINTS || max == 0 || page.key_diameter <= 0.0 {
        return Vec::new();
    }
    if trace.iter().any(|p| !p.0.is_finite() || !p.1.is_finite()) {
        return Vec::new();
    }
    let d = page.key_diameter;
    let t: Vec<P> = trace.iter().map(|p| (p.0 / d, p.1 / d)).collect();
    let len_g = path_len(&t);
    if len_g < 1e-6 {
        return Vec::new();
    }
    let start = t[0];
    let end = t[t.len() - 1];
    let (gp, _) = resample(&t, N);
    let gh = headings(&gp);
    let mut best: Vec<Candidate> = Vec::new();

    for e in &lexicon.entries {
        let w = e.word.as_bytes();
        let first = match w.iter().find(|&&b| b != b'\'').and_then(|&b| map.slot(b)) {
            Some(s) => s,
            None => continue,
        };
        if dist(start, (first.x, first.y)) > 1.3 {
            continue;
        }
        let lastb = *w.iter().rev().find(|&&b| b != b'\'').unwrap();
        let Some(last) = map.slot(lastb) else {
            continue;
        };
        let last_pt = match last.dir {
            Some((ux, uy)) => (last.x + FLICK_LEN * ux, last.y + FLICK_LEN * uy),
            None => (last.x, last.y),
        };
        if dist(end, last_pt) > 1.6 || !map.can_type(&e.word) {
            continue;
        }
        let Some((pts, flick)) = template(map, &e.word) else {
            continue;
        };
        let len_t = path_len(&pts);
        if len_g > 1.7 * len_t + 1.5 || len_g < 0.6 * len_t - 1.0 {
            continue;
        }
        // The cost is a sum of terms that cannot be negative, minus the word's frequency bonus. Once `max`
        // candidates are held, a word whose cost cannot get below the worst of them is skipped without the
        // expensive steps, which leaves the result unchanged. The ends of the resampled template are the
        // template's own first and last points.
        let prior = 0.3 * e.zipf as f64 * std::f64::consts::LN_10;
        let limit = if best.len() >= max {
            best[max - 1].cost
        } else {
            f64::INFINITY
        };
        let s = dist(start, pts[0]);
        let en = dist(end, pts[pts.len() - 1]);
        let ends = 0.5 * (s * s + en * en) / 0.25;
        if ends - prior >= limit {
            continue;
        }
        let (qp, seg) = resample(&pts, N);
        let shape = 0.5 * (mean_shape(&gp, &qp) / 0.5).powi(2);
        let rest = shape + ends - prior;
        if rest >= limit {
            continue;
        }
        // loc must stay below this for the word to beat the worst held candidate.
        let loc_limit = if limit.is_finite() {
            0.34 * (2.0 * (limit - rest)).sqrt()
        } else {
            f64::INFINITY
        };
        let qh = headings(&qp);
        let qw: Vec<f64> = seg
            .iter()
            .map(|&j| if flick[j] { W_FLICK } else { W_PLAIN })
            .collect();
        let loc = dtw(&gp, &gh, &qp, &qh, &qw, loc_limit);
        if !loc.is_finite() {
            continue;
        }
        let cost = 0.5 * (loc / 0.34).powi(2) + rest;
        if cost >= limit {
            continue;
        }
        let at = best.partition_point(|c| c.cost <= cost);
        best.insert(
            at,
            Candidate {
                word: e.word.clone(),
                cost,
            },
        );
        best.truncate(max);
    }
    best.sort_by(|a, b| a.cost.total_cmp(&b.cost));
    best.truncate(max);
    best
}
