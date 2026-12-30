//! Thin FFI layer over `ergokey-core`. No logic lives here: it converts types
//! and forwards calls, so Kotlin and Swift shells share one implementation.

use ergokey_core::decoder::{decode, LetterMap, MAX_TRACE_POINTS};
use ergokey_core::gesture::{classify, Gesture as CoreGesture, GestureParams, Sample};
use ergokey_core::layout::{Action, Label, Layout, Page};
use ergokey_core::lexicon::Lexicon;
use std::collections::HashMap;
use std::sync::Arc;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum EngineError {
    #[error("{reason}")]
    BadLayout { reason: String },
}

/// What a touch produced, in terms a shell can act on.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum Output {
    Nothing,
    Text {
        text: String,
    },
    Accent {
        mark: String,
        text: String,
    },
    Backspace,
    Shift,
    /// Cursor movement: left, right, up, down, home, end, pageUp, pageDown.
    Cursor {
        name: String,
    },
    SwitchLayer {
        name: String,
    },
}

/// What a finished touch produced.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum Gesture {
    Nothing,
    /// A tap or flick.
    Key {
        output: Output,
    },
    /// A word stroke: candidate words, best first. Never empty.
    Word {
        candidates: Vec<String>,
    },
}

/// Settings that shape how a touch is classified.
#[derive(Debug, Clone, uniffi::Record)]
pub struct GestureOptions {
    /// Allow word strokes (off in password fields and when there is no word list).
    pub strokes: bool,
    /// A straight move slower than this many milliseconds is a stroke, not a flick.
    pub stroke_ms: f64,
    /// How many candidate words to return (1 to 8).
    pub max_words: u32,
}

/// The word list, loaded once and shared by every engine.
#[derive(uniffi::Object)]
pub struct Words {
    lexicon: Lexicon,
}

#[uniffi::export]
impl Words {
    #[uniffi::constructor]
    pub fn new(text: String) -> Arc<Words> {
        Arc::new(Words {
            lexicon: Lexicon::parse(&text),
        })
    }

    pub fn count(&self) -> u32 {
        self.lexicon.len() as u32
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct KeyView {
    pub x: f64,
    pub y: f64,
    /// Short text to draw on the key.
    pub label: String,
    /// What each dart of the key types, to draw near the edge on the side it points to.
    pub darts: Vec<DartHint>,
}

/// One dart of a key: the direction in degrees (counter-clockwise from the right, y up, as in the
/// layout file) and the short text it types.
#[derive(Debug, Clone, uniffi::Record)]
pub struct DartHint {
    pub angle: f64,
    pub label: String,
}

fn output(label: &Label) -> Output {
    match label {
        Label::None => Output::Nothing,
        Label::Text(t) => Output::Text { text: t.clone() },
        Label::Accent { mark, text } => Output::Accent {
            mark: mark.clone(),
            text: text.clone(),
        },
        Label::Action(a) => match a {
            Action::Backspace => Output::Backspace,
            Action::Shift => Output::Shift,
            Action::Layer(n) => Output::SwitchLayer { name: n.clone() },
            Action::Left => cursor("left"),
            Action::Right => cursor("right"),
            Action::Up => cursor("up"),
            Action::Down => cursor("down"),
            Action::Home => cursor("home"),
            Action::End => cursor("end"),
            Action::PageUp => cursor("pageUp"),
            Action::PageDown => cursor("pageDown"),
        },
    }
}

fn cursor(name: &str) -> Output {
    Output::Cursor { name: name.into() }
}

/// Text drawn on a key for a label.
fn caption(layout: &Layout, label: &Label) -> String {
    match label {
        Label::Text(t) if t == " " => "␣".into(),
        Label::Text(t) if t == "\n" => "⏎".into(),
        Label::Text(t) => t.clone(),
        Label::Accent { text, .. } => text.clone(),
        Label::None => String::new(),
        Label::Action(Action::Backspace) => "⌫".into(),
        Label::Action(Action::Shift) => "⇧".into(),
        Label::Action(Action::Layer(n)) if n == "base" => "abc".into(),
        Label::Action(Action::Layer(n)) => layout
            .layers
            .get(n)
            .and_then(|p| p.name.clone())
            .unwrap_or_else(|| n.clone()),
        Label::Action(_) => "·".into(),
    }
}

/// What a layout file is, for the import screen: whether it is usable, why not, and every text of
/// more than one character it can type (so the person sees what they are installing).
#[derive(Debug, Clone, uniffi::Record)]
pub struct LayoutReport {
    pub ok: bool,
    pub name: String,
    pub errors: Vec<String>,
    pub warnings: Vec<String>,
    pub entered_texts: Vec<String>,
}

/// Text taken from a file, made safe to show: no control or hidden characters, at most 120 characters.
fn shown(s: &str) -> String {
    let mut out: String = s
        .chars()
        .take(120)
        .map(|c| {
            if c.is_control() || ergokey_core::layout::unsafe_text(&c.to_string()).is_some() {
                '?'
            } else {
                c
            }
        })
        .collect();
    if s.chars().count() > 120 {
        out.push('\u{2026}');
    }
    out
}

/// Check a layout file without installing it. Never panics; oversize, malformed or unsafe files
/// come back with `ok = false` and the reasons.
#[uniffi::export]
pub fn inspect_layout(layout_json: String) -> LayoutReport {
    let layout = match Layout::parse(&layout_json) {
        Ok(l) => l,
        Err(e) => {
            return LayoutReport {
                ok: false,
                name: String::new(),
                errors: vec![shown(&e.to_string())],
                warnings: vec![],
                entered_texts: vec![],
            }
        }
    };
    let report = layout.validate();
    let mut errors = vec![];
    let mut warnings = vec![];
    for i in &report.issues {
        match i.severity {
            ergokey_core::layout::Severity::Error => errors.push(shown(&i.message)),
            ergokey_core::layout::Severity::Warning => warnings.push(shown(&i.message)),
        }
    }
    LayoutReport {
        ok: !report.has_errors(),
        name: layout.name.clone().unwrap_or_default(),
        errors,
        warnings,
        entered_texts: layout.entered_texts(),
    }
}

#[derive(uniffi::Object)]
pub struct Engine {
    layout: Layout,
    words: Option<Arc<Words>>,
    letters: HashMap<String, LetterMap>,
}

#[uniffi::export]
impl Engine {
    /// Parse and validate a layout. Layouts with validation errors are refused.
    #[uniffi::constructor]
    pub fn new(layout_json: String, words: Option<Arc<Words>>) -> Result<Arc<Engine>, EngineError> {
        let layout = Layout::parse(&layout_json).map_err(|e| EngineError::BadLayout {
            reason: e.to_string(),
        })?;
        let report = layout.validate();
        if let Some(issue) = report
            .issues
            .iter()
            .find(|i| i.severity == ergokey_core::layout::Severity::Error)
        {
            return Err(EngineError::BadLayout {
                reason: issue.message.clone(),
            });
        }
        let mut letters = HashMap::new();
        letters.insert("base".to_string(), LetterMap::new(&layout.base));
        for (name, page) in &layout.layers {
            letters.insert(name.clone(), LetterMap::new(page));
        }
        Ok(Arc::new(Engine {
            layout,
            words,
            letters,
        }))
    }

    /// Reference screen size in millimetres: width, height.
    pub fn screen_mm(&self) -> Vec<f64> {
        vec![self.layout.screen.width, self.layout.screen.height]
    }

    /// Lowest and highest key edge in millimetres over every layer, so the shell
    /// can size the keyboard once and not resize it when the layer changes.
    pub fn y_range_mm(&self) -> Vec<f64> {
        let pages = std::iter::once(&self.layout.base).chain(self.layout.layers.values());
        let (mut lo, mut hi) = (f64::MAX, f64::MIN);
        for p in pages {
            let r = p.key_diameter / 2.0;
            for k in &p.keys {
                lo = lo.min(k.y - r);
                hi = hi.max(k.y + r);
            }
        }
        if lo > hi {
            return vec![0.0, 0.0];
        }
        vec![lo, hi]
    }

    /// Whether the layout has a layer of this name (`base` always exists).
    pub fn has_layer(&self, layer: String) -> bool {
        layer == "base" || self.layout.layers.contains_key(&layer)
    }

    pub fn key_diameter(&self, layer: String) -> f64 {
        self.page(&layer).key_diameter
    }

    pub fn keys(&self, layer: String) -> Vec<KeyView> {
        self.page(&layer)
            .keys
            .iter()
            .map(|k| KeyView {
                x: k.x,
                y: k.y,
                label: caption(&self.layout, &k.tap),
                darts: k
                    .swipes
                    .iter()
                    .map(|d| DartHint {
                        angle: d.angle,
                        label: caption(&self.layout, &d.label),
                    })
                    .collect(),
            })
            .collect()
    }

    /// Index of the key under a point (layout millimetres), or -1.
    pub fn hit(&self, layer: String, x: f64, y: f64) -> i32 {
        self.page(&layer)
            .hit(x, y)
            .and_then(|i| i32::try_from(i).ok())
            .unwrap_or(-1)
    }

    /// Classify a finished touch (layout millimetres, milliseconds) as a tap, flick or word stroke.
    /// Word strokes need `strokes` true and a word list; otherwise they resolve as flicks.
    /// Malformed input (unequal or oversized arrays) gives `Nothing`.
    pub fn gesture(
        &self,
        layer: String,
        xs: Vec<f64>,
        ys: Vec<f64>,
        ts: Vec<f64>,
        options: GestureOptions,
    ) -> Gesture {
        if xs.len() != ys.len() || xs.len() != ts.len() || xs.len() > MAX_TRACE_POINTS {
            return Gesture::Nothing;
        }
        let trace: Vec<Sample> = xs
            .iter()
            .zip(&ys)
            .zip(&ts)
            .map(|((&x, &y), &t_ms)| Sample { x, y, t_ms })
            .collect();
        let page = self.page(&layer);
        let params = GestureParams {
            stroke_ms: if options.stroke_ms.is_finite() {
                options.stroke_ms.clamp(50.0, 1000.0)
            } else {
                200.0
            },
            strokes_enabled: options.strokes
                && self.words.as_ref().is_some_and(|w| !w.lexicon.is_empty()),
        };
        match classify(page, &trace, &params) {
            CoreGesture::None => Gesture::Nothing,
            CoreGesture::Key { key, dx, dy } => match page.resolve(key, dx, dy) {
                Some(l) => Gesture::Key { output: output(l) },
                None => Gesture::Nothing,
            },
            CoreGesture::Stroke => {
                let (Some(words), Some(map)) = (&self.words, self.letters.get(layer.as_str()))
                else {
                    return Gesture::Nothing;
                };
                let pts: Vec<(f64, f64)> = trace.iter().map(|s| (s.x, s.y)).collect();
                let found = decode(
                    page,
                    map,
                    &words.lexicon,
                    &pts,
                    options.max_words.clamp(1, 8) as usize,
                );
                if found.is_empty() {
                    // No word matches: treat it as the flick it may have been (a slow dart),
                    // so the touch is not simply lost.
                    let (Some(a), Some(b)) = (trace.first(), trace.last()) else {
                        return Gesture::Nothing;
                    };
                    let moved = (b.x - a.x).hypot(b.y - a.y);
                    if moved < page.swipe_threshold {
                        // A wandering touch that is neither a word nor a flick: do nothing.
                        return Gesture::Nothing;
                    }
                    match page
                        .hit(a.x, a.y)
                        .and_then(|k| page.resolve(k, b.x - a.x, b.y - a.y))
                    {
                        Some(l) => Gesture::Key { output: output(l) },
                        None => Gesture::Nothing,
                    }
                } else {
                    Gesture::Word {
                        candidates: found.into_iter().map(|c| c.word).collect(),
                    }
                }
            }
        }
    }

    /// Resolve a touch that began on `key` and moved by `(dx, dy)` millimetres.
    pub fn resolve(&self, layer: String, key: i32, dx: f64, dy: f64) -> Output {
        usize::try_from(key)
            .ok()
            .and_then(|k| self.page(&layer).resolve(k, dx, dy))
            .map(output)
            .unwrap_or(Output::Nothing)
    }
}

impl Engine {
    fn page(&self, layer: &str) -> &Page {
        self.layout.page(layer)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn qwerty() -> Arc<Engine> {
        let p = format!("{}/../../layouts/QWERTY.json", env!("CARGO_MANIFEST_DIR"));
        Engine::new(std::fs::read_to_string(p).unwrap(), None).unwrap()
    }

    #[test]
    fn tap_a_key_types_its_letter() {
        let e = qwerty();
        let keys = e.keys("base".into());
        let i = keys.iter().position(|k| k.label == "o").unwrap();
        let hit = e.hit("base".into(), keys[i].x, keys[i].y);
        assert_eq!(hit, i as i32);
        assert_eq!(
            e.resolve("base".into(), hit, 0.0, 0.0),
            Output::Text { text: "o".into() }
        );
    }

    #[test]
    fn layer_key_captions() {
        let e = qwerty();
        assert!(e.keys("numeric".into()).iter().any(|k| k.label == "abc"));
        assert_eq!(e.screen_mm(), vec![58.1, 128.65]);
        let r = e.y_range_mm();
        assert!(r[0] < r[1] && r[0] > 0.0);
    }

    #[test]
    fn bad_layout_is_an_error_not_a_panic() {
        assert!(Engine::new("{}".into(), None).is_err());
        assert_eq!(
            qwerty().resolve("base".into(), -1, 0.0, 0.0),
            Output::Nothing
        );
    }

    fn words() -> Arc<Words> {
        let p = format!("{}/../../lexicon/en.txt", env!("CARGO_MANIFEST_DIR"));
        Words::new(std::fs::read_to_string(p).unwrap())
    }

    fn opts(strokes: bool) -> GestureOptions {
        GestureOptions {
            strokes,
            stroke_ms: 200.0,
            max_words: 5,
        }
    }

    /// A trace through the centres of the named letters, 1 mm apart, 8 ms per sample.
    fn through(e: &Engine, word: &str) -> (Vec<f64>, Vec<f64>, Vec<f64>) {
        let keys = e.keys("base".into());
        let pts: Vec<(f64, f64)> = word
            .chars()
            .map(|c| {
                let k = keys.iter().find(|k| k.label == c.to_string()).unwrap();
                (k.x, k.y)
            })
            .collect();
        let (mut xs, mut ys, mut ts) = (vec![], vec![], vec![]);
        for w in pts.windows(2) {
            let n = ((w[1].0 - w[0].0).hypot(w[1].1 - w[0].1)).ceil().max(1.0) as usize;
            for i in 0..n {
                let t = i as f64 / n as f64;
                xs.push(w[0].0 + (w[1].0 - w[0].0) * t);
                ys.push(w[0].1 + (w[1].1 - w[0].1) * t);
                ts.push(ts.len() as f64 * 8.0);
            }
        }
        let last = pts[pts.len() - 1];
        xs.push(last.0);
        ys.push(last.1);
        ts.push(ts.len() as f64 * 8.0);
        (xs, ys, ts)
    }

    #[test]
    fn a_word_stroke_gives_candidates_and_a_tap_still_types() {
        let p = format!("{}/../../layouts/QWERTY.json", env!("CARGO_MANIFEST_DIR"));
        let e = Engine::new(std::fs::read_to_string(p).unwrap(), Some(words())).unwrap();
        let (xs, ys, ts) = through(&e, "hello");
        match e.gesture(
            "base".into(),
            xs.clone(),
            ys.clone(),
            ts.clone(),
            opts(true),
        ) {
            Gesture::Word { candidates } => assert_eq!(candidates[0], "hello"),
            g => panic!("{g:?}"),
        }
        // Strokes off (a password field): the same touch never becomes a word.
        assert!(!matches!(
            e.gesture("base".into(), xs, ys, ts, opts(false)),
            Gesture::Word { .. }
        ));
        let k = &e.keys("base".into())[0];
        let tap = e.gesture("base".into(), vec![k.x], vec![k.y], vec![0.0], opts(true));
        assert!(matches!(
            tap,
            Gesture::Key {
                output: Output::Text { .. }
            }
        ));
    }

    #[test]
    fn malformed_gesture_input_is_nothing() {
        let e = qwerty();
        let o = || opts(true);
        assert_eq!(
            e.gesture("base".into(), vec![1.0], vec![], vec![0.0], o()),
            Gesture::Nothing
        );
        assert_eq!(
            e.gesture("base".into(), vec![], vec![], vec![], o()),
            Gesture::Nothing
        );
        let big = vec![1.0; 100_000];
        assert_eq!(
            e.gesture("base".into(), big.clone(), big.clone(), big, o()),
            Gesture::Nothing
        );
        let g = e.gesture(
            "nope".into(),
            vec![f64::NAN],
            vec![0.0],
            vec![0.0],
            opts(true),
        );
        assert_eq!(g, Gesture::Nothing);
    }
}

#[cfg(test)]
mod fallback_tests {
    use super::*;

    #[test]
    fn a_slow_straight_dart_is_not_lost_when_no_word_matches() {
        let path = format!("{}/../../layouts/12-key.json", env!("CARGO_MANIFEST_DIR"));
        let json = std::fs::read_to_string(path).unwrap();
        let e = Engine::new(json.clone(), Some(Words::new("qqqq:10\n".into()))).unwrap();
        let layout = Layout::parse(&json).unwrap();
        let k = layout
            .base
            .keys
            .iter()
            .find(|k| k.tap == Label::Text("a".into()))
            .unwrap();
        let s = &k.swipes[0];
        let r = s.angle.to_radians();
        // A straight 8 mm drag in the dart's direction over 600 ms: too slow for a flick, so the
        // classifier says word swipe; the word list has nothing; the dart must still type.
        let n = 16;
        let xs: Vec<f64> = (0..n)
            .map(|i| k.x + 8.0 * r.cos() * i as f64 / 15.0)
            .collect();
        let ys: Vec<f64> = (0..n)
            .map(|i| k.y + 8.0 * r.sin() * i as f64 / 15.0)
            .collect();
        let ts: Vec<f64> = (0..n).map(|i| 40.0 * i as f64).collect();
        let g = e.gesture(
            "base".into(),
            xs,
            ys,
            ts,
            GestureOptions {
                strokes: true,
                stroke_ms: 200.0,
                max_words: 5,
            },
        );
        let want = match &s.label {
            Label::Text(t) => t.clone(),
            l => panic!("{l:?}"),
        };
        assert_eq!(
            g,
            Gesture::Key {
                output: Output::Text { text: want }
            }
        );
    }

    #[test]
    fn an_empty_word_list_turns_strokes_off() {
        let p = format!("{}/../../layouts/QWERTY.json", env!("CARGO_MANIFEST_DIR"));
        let e = Engine::new(
            std::fs::read_to_string(p).unwrap(),
            Some(Words::new(String::new())),
        )
        .unwrap();
        let k = &e.keys("base".into());
        let g = e.gesture(
            "base".into(),
            vec![k[0].x, k[5].x, k[9].x],
            vec![k[0].y, k[5].y, k[9].y],
            vec![0.0, 100.0, 200.0],
            GestureOptions {
                strokes: true,
                stroke_ms: 200.0,
                max_words: 5,
            },
        );
        assert!(matches!(g, Gesture::Key { .. }), "{g:?}");
    }

    #[test]
    fn a_wandering_touch_that_ends_where_it_began_types_nothing_when_no_word_matches() {
        let e = qwerty_with_words("qqqq:10\n");
        let k = e.keys("base".into());
        let (a, b, c) = (&k[0], &k[8], &k[0]);
        let g = e.gesture(
            "base".into(),
            vec![a.x, b.x, c.x],
            vec![a.y, b.y, c.y],
            vec![0.0, 150.0, 300.0],
            GestureOptions {
                strokes: true,
                stroke_ms: 200.0,
                max_words: 5,
            },
        );
        assert_eq!(g, Gesture::Nothing);
    }

    fn qwerty_with_words(list: &str) -> Arc<Engine> {
        let p = format!("{}/../../layouts/QWERTY.json", env!("CARGO_MANIFEST_DIR"));
        Engine::new(
            std::fs::read_to_string(p).unwrap(),
            Some(Words::new(list.into())),
        )
        .unwrap()
    }
}

#[cfg(test)]
mod inspect_tests {
    use super::*;

    fn bundled(name: &str) -> String {
        std::fs::read_to_string(format!(
            "{}/../../layouts/{name}",
            env!("CARGO_MANIFEST_DIR")
        ))
        .unwrap()
    }

    #[test]
    fn keys_carry_their_dart_hints() {
        let e = Engine::new(bundled("12-key.json"), None).unwrap();
        let keys = e.keys("base".into());
        assert!(
            keys.iter().any(|k| k.darts.len() >= 4),
            "12-key keys have several darts"
        );
        for k in &keys {
            for d in &k.darts {
                assert!(d.angle.is_finite());
                assert!(d.label.chars().count() <= 32);
            }
        }
    }

    #[test]
    fn has_layer_knows_the_numeric_layer() {
        let e = Engine::new(bundled("QWERTY.json"), None).unwrap();
        assert!(e.has_layer("base".into()));
        assert!(e.has_layer("numeric".into()));
        assert!(!e.has_layer("nope".into()));
    }

    #[test]
    fn bundled_layouts_inspect_clean() {
        for n in ["QWERTY.json", "12-key.json"] {
            let r = inspect_layout(bundled(n));
            assert!(r.ok, "{n}: {:?}", r.errors);
            assert!(r.errors.is_empty());
        }
    }

    #[test]
    fn junk_and_oversize_files_are_reported_not_crashed_on() {
        assert!(!inspect_layout("not json".into()).ok);
        assert!(!inspect_layout(String::new()).ok);
        assert!(!inspect_layout("x".repeat(300 * 1024)).ok);
        assert!(!inspect_layout("[".repeat(100_000)).ok);
    }

    #[test]
    fn a_layout_that_types_a_word_lists_it() {
        let json = bundled("QWERTY.json").replacen("\"tap\":\"q\"", "\"tap\":\"hello\"", 1);
        let r = inspect_layout(json);
        assert!(r.ok, "{:?}", r.errors);
        assert!(
            r.entered_texts.contains(&"hello".to_string()),
            "{:?}",
            r.entered_texts
        );
    }

    #[test]
    fn error_text_from_a_hostile_file_is_short_and_plain() {
        let json = bundled("QWERTY.json").replacen(
            "thumb-keyboard",
            &format!("fake\\nIMPORT SUCCEEDED \\u202e{}", "x".repeat(5000)),
            1,
        );
        let r = inspect_layout(json);
        assert!(!r.ok);
        for e in &r.errors {
            assert!(e.chars().count() <= 121, "{}", e.chars().count());
            assert!(
                !e.chars().any(|c| c.is_control() || c == '\u{202e}'),
                "{e:?}"
            );
        }
    }

    #[test]
    fn a_layout_that_tries_to_run_a_command_is_refused() {
        let json = bundled("QWERTY.json").replacen("\"tap\":\"q\"", "\"tap\":\"a\\nrm -rf\"", 1);
        let r = inspect_layout(json);
        assert!(!r.ok);
    }
}
