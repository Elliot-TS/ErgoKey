//! Telling a tap, a flick and a word stroke apart from one finished touch.
//!
//! Classified on release, from the whole trace (docs/research/swipe-typing, section 2).
//! Points are layout millimetres with a time in milliseconds.

use crate::layout::{Label, Page};

/// One sample of a touch.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Sample {
    pub x: f64,
    pub y: f64,
    pub t_ms: f64,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GestureParams {
    /// A straight movement slower than this is a stroke, not a flick.
    pub stroke_ms: f64,
    /// Whether word strokes are allowed at all (off in password fields).
    pub strokes_enabled: bool,
}

impl Default for GestureParams {
    fn default() -> Self {
        GestureParams {
            stroke_ms: 200.0,
            strokes_enabled: true,
        }
    }
}

/// What a finished touch means.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Gesture {
    /// Nothing: the touch missed every key or was malformed.
    None,
    /// A tap or flick on `key`: resolve with the movement from touch-down to release.
    Key { key: usize, dx: f64, dy: f64 },
    /// A word stroke.
    Stroke,
}

/// A stroke must travel at least this many key diameters from where it began.
const STROKE_MIN_DIAMETERS: f64 = 0.4;
/// Inter-sample gaps longer than this count as this long (a paused finger is not a slow stroke).
const GAP_CAP_MS: f64 = 40.0;

fn is_letter_key(l: &Label) -> bool {
    matches!(l, Label::Text(t) if t.len() == 1 && t.as_bytes()[0].is_ascii_lowercase())
}

fn d(a: (f64, f64), b: (f64, f64)) -> f64 {
    ((a.0 - b.0).powi(2) + (a.1 - b.1).powi(2)).sqrt()
}

pub fn classify(page: &Page, trace: &[Sample], params: &GestureParams) -> Gesture {
    if trace.is_empty()
        || trace
            .iter()
            .any(|s| !s.x.is_finite() || !s.y.is_finite() || !s.t_ms.is_finite())
    {
        return Gesture::None;
    }
    let a = (trace[0].x, trace[0].y);
    let b = (trace[trace.len() - 1].x, trace[trace.len() - 1].y);
    let Some(key) = page.hit(a.0, a.1) else {
        return Gesture::None;
    };
    let k = &page.keys[key];
    let moved = Gesture::Key {
        key,
        dx: b.0 - a.0,
        dy: b.1 - a.1,
    };
    let far = trace.iter().map(|s| d(a, (s.x, s.y))).fold(0.0, f64::max);
    if far < page.swipe_threshold {
        return Gesture::Key {
            key,
            dx: 0.0,
            dy: 0.0,
        };
    }
    if !params.strokes_enabled || !is_letter_key(&k.tap) {
        return moved;
    }
    // Straightness and duration, as in the research.
    let chord = d(a, b);
    let path: f64 = trace
        .windows(2)
        .map(|w| d((w[0].x, w[0].y), (w[1].x, w[1].y)))
        .sum();
    let off = trace
        .iter()
        .map(|s| {
            if chord < 1e-9 {
                d(a, (s.x, s.y))
            } else {
                ((s.x - a.0) * (b.1 - a.1) - (s.y - a.1) * (b.0 - a.0)).abs() / chord
            }
        })
        .fold(0.0, f64::max);
    let straight =
        chord >= 0.8 * far && off <= (0.2 * chord).max(1.5) && path <= 1.25 * chord + 1.0;
    // Time, leaving out the finger resting at the end.
    let last_moving = trace
        .iter()
        .rposition(|s| d((s.x, s.y), b) > 1.0)
        .map(|i| i + 1)
        .unwrap_or(0);
    let ms: f64 = trace[..=last_moving.min(trace.len() - 1)]
        .windows(2)
        .map(|w| (w[1].t_ms - w[0].t_ms).clamp(0.0, GAP_CAP_MS))
        .sum();
    let min_far = (STROKE_MIN_DIAMETERS * page.key_diameter).max(page.swipe_threshold);
    let flicks_here = !k.swipes.is_empty();
    if far >= min_far && (!flicks_here || !straight || ms > params.stroke_ms) {
        Gesture::Stroke
    } else {
        moved
    }
}
