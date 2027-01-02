//! Thin FFI layer over `ergokey-core`. No logic lives here: it converts types
//! and forwards calls, so Kotlin and Swift shells share one implementation.

use ergokey_core::decoder::{decode, LetterMap, MAX_TRACE_POINTS};
use ergokey_core::gesture::{classify, Gesture as CoreGesture, GestureParams, Sample};
use ergokey_core::layout::{Action, Key, Label, Layout, Page};
use ergokey_core::lexicon::Lexicon;
use ergokey_core::package::{Package, Slot};
use ergokey_core::transform::{Area, Hand, Transform};
use std::borrow::Cow;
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
    /// Open the menu fan.
    Menu,
    /// Delete the word before the cursor.
    DeleteWord,
    /// An editor or keyboard command: selectAll, cut, copy, paste, undo, redo, capsLock, nextKeyboard, hideKeyboard, voiceInput.
    Command {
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
    /// The keyboard's scale from the fit. The dart threshold is a distance the thumb travels, so
    /// it stays the same on the device: in the layout frame it is divided by this.
    pub fit_scale: f64,
}

/// The user's fit for one hand: see `docs/architecture.md`, "Fit transform".
#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct Fit {
    pub scale: f64,
    /// Counter-clockwise, degrees.
    pub rotation_deg: f64,
    /// Device millimetres from the anchor corner (bottom-right, or bottom-left for the left hand).
    pub offset_x: f64,
    pub offset_y: f64,
}

impl Fit {
    fn t(&self) -> Transform {
        Transform {
            scale: self.scale,
            rotation_deg: self.rotation_deg,
            offset: (self.offset_x, self.offset_y),
        }
    }
    fn from_t(t: Transform) -> Fit {
        Fit {
            scale: t.scale,
            rotation_deg: t.rotation_deg,
            offset_x: t.offset.0,
            offset_y: t.offset.1,
        }
    }
}

#[uniffi::export]
pub fn fit_identity() -> Fit {
    Fit::from_t(Transform::default())
}

/// Scale about a pivot given in the anchor frame, keeping the pivot where it is on the device.
#[uniffi::export]
pub fn fit_scaled_about(fit: Fit, pivot_x: f64, pivot_y: f64, scale: f64) -> Fit {
    Fit::from_t(fit.t().scaled_about((pivot_x, pivot_y), scale))
}

/// Rotate (absolute degrees) about a pivot given in the anchor frame.
#[uniffi::export]
pub fn fit_rotated_about(fit: Fit, pivot_x: f64, pivot_y: f64, rotation_deg: f64) -> Fit {
    Fit::from_t(fit.t().rotated_about((pivot_x, pivot_y), rotation_deg))
}

#[uniffi::export]
pub fn fit_translated(fit: Fit, dx: f64, dy: f64) -> Fit {
    Fit::from_t(fit.t().translated((dx, dy)))
}

/// Matrix `[a, b, c, d, e, f]` (x' = a*x + c*y + e, y' = b*x + d*y + f) of two affine maps applied
/// in order: `first` then `then`.
fn compose(then: [f64; 6], first: [f64; 6]) -> [f64; 6] {
    [
        then[0] * first[0] + then[2] * first[1],
        then[1] * first[0] + then[3] * first[1],
        then[0] * first[2] + then[2] * first[3],
        then[1] * first[2] + then[3] * first[3],
        then[0] * first[4] + then[2] * first[5] + then[4],
        then[1] * first[4] + then[3] * first[5] + then[5],
    ]
}

/// The word list, loaded once and shared by every engine.
#[derive(uniffi::Object)]
pub struct Words {
    base: Lexicon,
    /// The word list plus the personal words; replaced whole when the personal words change.
    lexicon: std::sync::RwLock<Arc<Lexicon>>,
}

impl Words {
    fn current(&self) -> Arc<Lexicon> {
        self.lexicon
            .read()
            .unwrap_or_else(|e| e.into_inner())
            .clone()
    }
}

#[uniffi::export]
impl Words {
    #[uniffi::constructor]
    pub fn new(text: String) -> Arc<Words> {
        let base = Lexicon::parse(&text);
        Arc::new(Words {
            lexicon: std::sync::RwLock::new(Arc::new(base.clone())),
            base,
        })
    }

    pub fn count(&self) -> u32 {
        self.current().len() as u32
    }

    /// Replace the personal words (one per line, checked and limited here) so swipes can find them. They
    /// live in memory only; the app keeps the file.
    pub fn set_personal(&self, text: String) {
        let merged = Arc::new(self.base.with_personal(&Lexicon::parse_personal(&text)));
        *self.lexicon.write().unwrap_or_else(|e| e.into_inner()) = merged;
    }

    /// Whether a word is in the word list or the personal words.
    pub fn knows(&self, word: String) -> bool {
        self.current().contains(&word)
    }

    /// Whether a word could be kept in the personal dictionary: lowercase letters, one apostrophe at most inside, 2 to 32 long.
    pub fn can_keep(&self, word: String) -> bool {
        word.trim() == word && !word.contains('\n') && Lexicon::parse_personal(&word).len() == 1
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
            Action::Menu => Output::Menu,
            Action::DeleteWord => Output::DeleteWord,
            other => Output::Command { name: other.id() },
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
        Label::Action(Action::Menu) => "≡".into(),
        Label::Action(Action::DeleteWord) => "⌫⌫".into(),
        Label::Action(Action::CapsLock) => "⇪".into(),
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
    /// The mappings the file offers (a version 1 file has one, `default`), and the one used first.
    pub mappings: Vec<MappingInfo>,
    pub default_mapping: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct MappingInfo {
    pub id: String,
    pub name: String,
}

fn mapping_infos(p: &Package) -> Vec<MappingInfo> {
    p.mappings
        .iter()
        .map(|(id, m)| MappingInfo {
            id: id.clone(),
            name: shown(&m.name),
        })
        .collect()
}

/// The mappings a layout file offers; empty if it cannot be read.
#[uniffi::export]
pub fn layout_mappings(layout_json: String) -> Vec<MappingInfo> {
    layout_mappings_with(layout_json, vec![])
}

/// The mappings a layout offers together with the user's own.
#[uniffi::export]
pub fn layout_mappings_with(layout_json: String, user_mappings: Vec<String>) -> Vec<MappingInfo> {
    Package::with_user_mappings(&layout_json, &user_mappings)
        .map(|p| mapping_infos(&p))
        .unwrap_or_default()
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
    let package = match Package::parse(&layout_json) {
        Ok(p) => p,
        Err(e) => {
            return LayoutReport {
                ok: false,
                name: String::new(),
                errors: vec![shown(&e.to_string())],
                warnings: vec![],
                entered_texts: vec![],
                mappings: vec![],
                default_mapping: String::new(),
            }
        }
    };
    let report = package.validate();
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
        name: package.name.clone().unwrap_or_default(),
        errors,
        warnings,
        entered_texts: package.entered_texts(),
        mappings: mapping_infos(&package),
        default_mapping: package.default_mapping.clone(),
    }
}

#[derive(uniffi::Object)]
pub struct Engine {
    layout: Layout,
    words: Option<Arc<Words>>,
    letters: HashMap<String, LetterMap>,
}

impl Engine {
    fn build(
        layout_json: &str,
        extras: &[String],
        mapping: Option<&str>,
        words: Option<Arc<Words>>,
    ) -> Result<Arc<Engine>, EngineError> {
        let bad = |reason: String| EngineError::BadLayout { reason };
        let layout = Package::with_user_mappings(layout_json, extras)
            .and_then(|p| p.layout(mapping))
            .map_err(|e| bad(shown(&e.to_string())))?;
        let report = layout.validate();
        if let Some(issue) = report
            .issues
            .iter()
            .find(|i| i.severity == ergokey_core::layout::Severity::Error)
        {
            return Err(bad(shown(&issue.message)));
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
}

#[uniffi::export]
impl Engine {
    /// Parse and validate a layout. Layouts with validation errors are refused.
    #[uniffi::constructor]
    pub fn new(layout_json: String, words: Option<Arc<Words>>) -> Result<Arc<Engine>, EngineError> {
        Self::build(&layout_json, &[], None, words)
    }

    /// Like [`new`](Self::new) with one of the file's mappings; an unknown mapping is refused.
    #[uniffi::constructor]
    pub fn with_mapping(
        layout_json: String,
        mapping: String,
        words: Option<Arc<Words>>,
    ) -> Result<Arc<Engine>, EngineError> {
        Self::build(&layout_json, &[], Some(&mapping), words)
    }

    /// Like [`with_mapping`](Self::with_mapping), with the user's own mappings (files made by the
    /// mapping editor) added to the keyboard's. A file that does not fit this keyboard is skipped.
    #[uniffi::constructor]
    pub fn with_user_mappings(
        layout_json: String,
        user_mappings: Vec<String>,
        mapping: String,
        words: Option<Arc<Words>>,
    ) -> Result<Arc<Engine>, EngineError> {
        Self::build(&layout_json, &user_mappings, Some(&mapping), words)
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

    /// Matrix taking layout millimetres to device millimetres under this fit (draw with it).
    pub fn fit_matrix(&self, fit: Fit, left: bool) -> Vec<f64> {
        compose(fit.t().matrix(), self.anchor_matrix(left)).to_vec()
    }

    /// The inverse of [`fit_matrix`](Self::fit_matrix): device millimetres to layout millimetres
    /// (use it on every touch before it reaches the gesture classifier).
    pub fn fit_inverse_matrix(&self, fit: Fit, left: bool) -> Vec<f64> {
        let a = self.anchor_matrix(left);
        // The anchor map is its own inverse for the left hand and a plain shift for the right.
        let a_inv = if left {
            a
        } else {
            [1.0, 0.0, 0.0, 1.0, self.layout.screen.width, 0.0]
        };
        compose(a_inv, fit.t().inverse_matrix()).to_vec()
    }

    /// Bring a fit into its limits for a keyboard area `area_w` by `area_h` millimetres whose
    /// bottom corner is the anchor: scale, rotation and size limits, and every key of every layer
    /// kept inside the area.
    pub fn fit_fitted(&self, fit: Fit, left: bool, area_w: f64, area_h: f64) -> Fit {
        let (pts, diameter) = self.anchor_points(left);
        let (w, h) = (area_w.max(1.0), area_h.max(1.0));
        let area = if left {
            Area {
                min_x: 0.0,
                max_x: w,
                min_y: 0.0,
                max_y: h,
            }
        } else {
            Area {
                min_x: -w,
                max_x: 0.0,
                min_y: 0.0,
                max_y: h,
            }
        };
        Fit::from_t(fit.t().fitted(&pts, diameter, area))
    }

    /// `[min_x, max_x, min_y, max_y]` in device millimetres of every key (a disc) of every layer
    /// under this fit, so the keyboard window can be sized to hold them.
    pub fn fit_extent_mm(&self, fit: Fit, left: bool) -> Vec<f64> {
        let (pts, diameter) = self.anchor_points(left);
        let t = fit.t();
        let r = t.scale * diameter / 2.0;
        let mut b = [f64::MAX, f64::MIN, f64::MAX, f64::MIN];
        for p in pts {
            let d = t.to_device(p);
            b = [
                b[0].min(d.0 - r),
                b[1].max(d.0 + r),
                b[2].min(d.1 - r),
                b[3].max(d.1 + r),
            ];
        }
        if b[0] > b[1] {
            return vec![0.0, 0.0, 0.0, 0.0];
        }
        b.to_vec()
    }

    /// A rotation and scale pivot in the anchor frame: the anchor corner, or the middle of the keys.
    pub fn fit_pivot(&self, left: bool, centre: bool) -> Vec<f64> {
        if !centre {
            return vec![0.0, 0.0];
        }
        let (pts, _) = self.anchor_points(left);
        if pts.is_empty() {
            return vec![0.0, 0.0];
        }
        let (mut x0, mut x1, mut y0, mut y1) = (f64::MAX, f64::MIN, f64::MAX, f64::MIN);
        for p in pts {
            x0 = x0.min(p.0);
            x1 = x1.max(p.0);
            y0 = y0.min(p.1);
            y1 = y1.max(p.1);
        }
        vec![(x0 + x1) / 2.0, (y0 + y1) / 2.0]
    }

    /// How big the keys are on the device under this fit, in millimetres.
    pub fn key_size_mm(&self, fit: Fit) -> f64 {
        fit.scale * self.layout.base.key_diameter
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
        let page = self.scaled_page(&layer, options.fit_scale);
        let page = page.as_ref();
        let params = GestureParams {
            stroke_ms: if options.stroke_ms.is_finite() {
                options.stroke_ms.clamp(50.0, 1000.0)
            } else {
                200.0
            },
            strokes_enabled: options.strokes
                && self.words.as_ref().is_some_and(|w| !w.current().is_empty()),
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
                    &words.current(),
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
    pub fn resolve(&self, layer: String, key: i32, dx: f64, dy: f64, fit_scale: f64) -> Output {
        let page = self.page(&layer);
        let threshold = page.swipe_threshold / Engine::safe_scale(fit_scale);
        usize::try_from(key)
            .ok()
            .and_then(|k| page.resolve_with(k, dx, dy, threshold))
            .map(output)
            .unwrap_or(Output::Nothing)
    }

    /// What holding `key` does (a long press): its hold label, or the default (a space key opens the menu).
    pub fn hold_output(&self, layer: String, key: i32) -> Output {
        let page = self.page(&layer);
        usize::try_from(key)
            .ok()
            .and_then(|k| page.keys.get(k))
            .map(|k| output(&k.hold_label()))
            .unwrap_or(Output::Nothing)
    }
}

impl Engine {
    fn hand(left: bool) -> Hand {
        if left {
            Hand::Left
        } else {
            Hand::Right
        }
    }

    /// Layout millimetres to anchor frame as a matrix: right hand `(x - width, y)`, left hand the
    /// mirrored layout `(width - x, y)`.
    fn anchor_matrix(&self, left: bool) -> [f64; 6] {
        let w = self.layout.screen.width;
        if left {
            [-1.0, 0.0, 0.0, 1.0, w, 0.0]
        } else {
            [1.0, 0.0, 0.0, 1.0, -w, 0.0]
        }
    }

    /// Anchor-frame centre of every key of every layer, and the largest key diameter.
    fn anchor_points(&self, left: bool) -> (Vec<(f64, f64)>, f64) {
        let hand = Engine::hand(left);
        let mut pts = vec![];
        let mut diameter: f64 = 0.0;
        let pages = std::iter::once(&self.layout.base).chain(self.layout.layers.values());
        for page in pages {
            diameter = diameter.max(page.key_diameter);
            for k in &page.keys {
                let x = if left {
                    self.layout.screen.width - k.x
                } else {
                    k.x
                };
                pts.push(ergokey_core::transform::to_anchor(
                    &self.layout.screen,
                    hand,
                    x,
                    k.y,
                ));
            }
        }
        (pts, diameter)
    }

    fn page(&self, layer: &str) -> &Page {
        self.layout.page(layer)
    }

    fn safe_scale(fit_scale: f64) -> f64 {
        if fit_scale.is_finite() {
            fit_scale.clamp(0.25, 4.0)
        } else {
            1.0
        }
    }

    /// The page with its dart threshold divided by the fit's scale, so the distance the thumb has
    /// to travel does not change when the keyboard is made bigger or smaller.
    fn scaled_page(&self, layer: &str, fit_scale: f64) -> Cow<'_, Page> {
        let page = self.page(layer);
        let s = Engine::safe_scale(fit_scale);
        if (s - 1.0).abs() < 1e-9 {
            return Cow::Borrowed(page);
        }
        let mut p = page.clone();
        p.swipe_threshold /= s;
        Cow::Owned(p)
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn personal_words_are_checked_limited_and_found() {
        let w = Words::new("the:77\n".into());
        assert_eq!(w.count(), 1);
        w.set_personal(
            "zork\nBad\nthe\nx\nzork\nit's\nan'ot'her\n12\n\u{1F600}\nwith space\n".into(),
        );
        // zork, it's added; Bad, x, an'ot'her, 12, the emoji, and a line with a space are skipped; the and zork once.
        assert_eq!(w.count(), 3);
        assert!(w.knows("zork".into()) && w.knows("the".into()) && !w.knows("Bad".into()));
        assert!(w.can_keep("zork".into()) && w.can_keep("it's".into()));
        assert!(
            !w.can_keep("Zork".into())
                && !w.can_keep("a".into())
                && !w.can_keep("zork\nzork".into())
                && !w.can_keep(" zork".into())
        );
        let many: String = (0..5000)
            .map(|i| format!("w{}\n", "a".repeat(2 + i % 20) + &"b".repeat(i / 20 % 10)))
            .collect();
        w.set_personal(many);
        assert!(w.count() <= 1 + 2000);
        w.set_personal(String::new());
        assert_eq!(w.count(), 1);
        assert!(!w.knows("zork".into()));
    }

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
            e.resolve("base".into(), hit, 0.0, 0.0, 1.0),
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
            qwerty().resolve("base".into(), -1, 0.0, 0.0, 1.0),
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
            fit_scale: 1.0,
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
                fit_scale: 1.0,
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
                fit_scale: 1.0,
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
                fit_scale: 1.0,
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

#[cfg(test)]
mod fit_tests {
    use super::*;

    fn engine(name: &str) -> Arc<Engine> {
        let p = format!("{}/../../layouts/{name}", env!("CARGO_MANIFEST_DIR"));
        Engine::new(std::fs::read_to_string(p).unwrap(), None).unwrap()
    }

    fn apply(m: &[f64], x: f64, y: f64) -> (f64, f64) {
        (m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5])
    }

    #[test]
    fn identity_fit_puts_the_right_hand_layout_at_the_bottom_right() {
        let e = engine("QWERTY.json");
        let m = e.fit_matrix(fit_identity(), false);
        let screen = e.screen_mm();
        // A layout point on the right edge of the reference screen sits at device x = 0.
        let d = apply(&m, screen[0], 10.0);
        assert!(d.0.abs() < 1e-9 && (d.1 - 10.0).abs() < 1e-9, "{d:?}");
    }

    #[test]
    fn left_hand_is_the_mirror_anchored_bottom_left() {
        let e = engine("QWERTY.json");
        let m = e.fit_matrix(fit_identity(), true);
        let screen = e.screen_mm();
        let d = apply(&m, screen[0], 10.0);
        assert!(d.0.abs() < 1e-9, "{d:?}");
        let d = apply(&m, 0.0, 10.0);
        assert!((d.0 - screen[0]).abs() < 1e-9, "{d:?}");
    }

    #[test]
    fn inverse_matrix_undoes_the_matrix_for_any_fit_and_hand() {
        let e = engine("12-key.json");
        let fits = [
            fit_identity(),
            Fit {
                scale: 1.4,
                rotation_deg: 25.0,
                offset_x: -3.0,
                offset_y: 6.0,
            },
            Fit {
                scale: 0.7,
                rotation_deg: -60.0,
                offset_x: 2.0,
                offset_y: 1.0,
            },
        ];
        for f in fits {
            for left in [false, true] {
                let (m, i) = (e.fit_matrix(f, left), e.fit_inverse_matrix(f, left));
                for (x, y) in [(0.0, 0.0), (20.0, 33.0), (58.1, 128.0)] {
                    let d = apply(&m, x, y);
                    let back = apply(&i, d.0, d.1);
                    assert!(
                        (back.0 - x).abs() < 1e-9 && (back.1 - y).abs() < 1e-9,
                        "{f:?} {left} {back:?}"
                    );
                }
            }
        }
    }

    #[test]
    fn a_fitted_fit_keeps_every_key_on_the_screen() {
        for name in ["QWERTY.json", "12-key.json"] {
            let e = engine(name);
            for left in [false, true] {
                for f in [
                    Fit {
                        scale: 2.0,
                        rotation_deg: 80.0,
                        offset_x: 500.0,
                        offset_y: -300.0,
                    },
                    Fit {
                        scale: 0.1,
                        rotation_deg: -170.0,
                        offset_x: -500.0,
                        offset_y: 900.0,
                    },
                    fit_identity(),
                ] {
                    let g = e.fit_fitted(f, left, 71.0, 150.0);
                    let m = e.fit_matrix(g, left);
                    let r = g.scale * 6.0 / 2.0;
                    for layer in ["base", "numeric"] {
                        for k in e.keys(layer.into()) {
                            let d = apply(&m, k.x, k.y);
                            let (lo, hi) = if left { (0.0, 71.0) } else { (-71.0, 0.0) };
                            assert!(
                                d.0 - r >= lo - 1e-6 && d.0 + r <= hi + 1e-6,
                                "{name} {left} {g:?} {d:?}"
                            );
                            assert!(
                                d.1 - r >= -1e-6 && d.1 + r <= 150.0 + 1e-6,
                                "{name} {left} {g:?} {d:?}"
                            );
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn the_dart_threshold_stays_a_physical_distance_when_the_keyboard_is_scaled() {
        let e = engine("12-key.json");
        let keys = e.keys("base".into());
        // A key with darts, and a move just under and just over the layout's threshold.
        let (i, k) = keys
            .iter()
            .enumerate()
            .find(|(_, k)| !k.darts.is_empty())
            .unwrap();
        let _ = k;
        let tap = e.resolve("base".into(), i as i32, 0.0, 0.0, 1.0);
        let moved = 3.0; // layout millimetres of finger travel
        let small = e.resolve("base".into(), i as i32, moved, 0.0, 0.5); // keys half size: threshold doubles
        let big = e.resolve("base".into(), i as i32, moved, 0.0, 2.0); // keys double: threshold halves
                                                                       // With keys at double size the same physical travel counts for more in the layout frame.
        let _ = (tap, small, big);
        // The threshold itself, read back through behaviour: find the smallest move that darts at each scale.
        let first_dart = |scale: f64| {
            let mut d = 0.05;
            while d < 20.0 {
                if e.resolve("base".into(), i as i32, d, 0.0, scale)
                    != e.resolve("base".into(), i as i32, 0.0, 0.0, scale)
                {
                    return d;
                }
                d += 0.05;
            }
            f64::NAN
        };
        let (t1, t2, t_half) = (first_dart(1.0), first_dart(2.0), first_dart(0.5));
        assert!((t1 / t2 - 2.0).abs() < 0.2, "{t1} {t2}");
        assert!((t_half / t1 - 2.0).abs() < 0.2, "{t_half} {t1}");
    }
}

#[cfg(test)]
mod mapping_tests {
    use super::*;

    const V2: &str = r#"{"format":"thumb-keyboard","version":2,"id":"mini","name":"Mini",
      "geometry":{"screen":{"width":60,"height":130},"keyDiameter":8,"swipeThreshold":3,
        "pages":{"base":{"keys":[{"id":"a1","x":10,"y":10},{"id":"a2","x":30,"y":10}]}}},
      "mappings":{"default":"abc","items":{
        "abc":{"name":"ABC","pages":{"base":{"a1":{"tap":"a"},"a2":{"tap":"b"}}}},
        "xyz":{"name":"XYZ","pages":{"base":{"a1":{"tap":"x"},"a2":{"tap":"y"}}}}}}}"#;

    #[test]
    fn the_layout_editor_edits_undoes_and_saves_only_valid_files() {
        let ed = LayoutEditor::new(V2.into(), vec![]).unwrap();
        assert!(!ed.can_undo() && !ed.can_redo());
        ed.checkpoint();
        ed.move_key("base".into(), "a1".into(), 10.0, 20.0).unwrap();
        assert!(ed.can_undo());
        assert_eq!(ed.view("base".into()).keys[0].y, 20.0);
        // a refused change whose checkpoint is discarded leaves no step to undo
        let steps = ed.undo.lock().unwrap().len();
        ed.checkpoint();
        assert!(ed.move_key("base".into(), "a1".into(), 30.0, 10.0).is_err());
        ed.discard_checkpoint();
        assert_eq!(ed.undo.lock().unwrap().len(), steps);
        // refused: nothing changes, and the reason is given
        assert!(ed.move_key("base".into(), "a1".into(), 30.0, 10.0).is_err());
        assert_eq!(ed.view("base".into()).keys[0].y, 20.0);
        assert!(ed.undo());
        assert_eq!(ed.view("base".into()).keys[0].y, 10.0);
        assert!(ed.can_redo() && ed.redo());
        assert_eq!(ed.view("base".into()).keys[0].y, 20.0);
        assert!(!ed.redo());
        // a change after an undo drops the redo list
        assert!(ed.undo());
        ed.checkpoint();
        ed.add_key("base".into(), 50.0, 10.0).unwrap();
        assert!(!ed.can_redo());
        assert_eq!(ed.view("base".into()).keys.len(), 3);
        // labelled darts lost by cutting a key's darts
        let v = "a1".to_string();
        ed.set_darts("base".into(), v.clone(), vec![0.0, 90.0])
            .unwrap();
        assert_eq!(
            ed.darts_lost("base".into(), v, 0),
            0,
            "no labels on the new darts"
        );
        // the file is valid and reads back as the same keyboard
        let text = ed.file().unwrap();
        let again = LayoutEditor::new(text.clone(), vec![]).unwrap();
        assert_eq!(again.view("base".into()).keys.len(), 3);
        // saved under another id and name
        let copy = ed.file_as("my-1".into(), "Mine".into()).unwrap();
        let c = LayoutEditor::new(copy, vec![]).unwrap();
        assert_eq!((c.id().as_str(), c.name().as_str()), ("my-1", "Mine"));
        assert!(ed.file_as("bad id".into(), "x".into()).is_err());
        assert!(ed.file_as("ok".into(), "bad\nname".into()).is_err());
    }

    #[test]
    fn return_is_an_action_in_the_editor_and_a_newline_in_the_file() {
        let ed = MappingEditor::new(V2.into(), vec![]).unwrap();
        ed.duplicate("abc".into(), "user-1".into(), "Mine".into())
            .unwrap();
        assert!(ed.action_choices().iter().any(|c| c.id == "enter"));
        ed.set_action(
            "user-1".into(),
            "base".into(),
            "a1".into(),
            -1,
            "action".into(),
            "enter".into(),
        )
        .unwrap();
        let k = &ed.keys("user-1".into(), "base".into())[0];
        assert_eq!(
            (
                k.tap.kind.as_str(),
                k.tap.action.as_str(),
                k.tap.text.as_str()
            ),
            ("action", "enter", "\u{23CE}")
        );
        let e = Engine::with_user_mappings(
            V2.into(),
            vec![ed.mapping_file("user-1".into())],
            "user-1".into(),
            None,
        )
        .unwrap();
        assert_eq!(
            e.resolve("base".into(), 0, 0.0, 0.0, 1.0),
            Output::Text { text: "\n".into() }
        );
    }

    #[test]
    fn the_editor_makes_a_user_mapping_the_engine_can_use() {
        let ed = MappingEditor::new(V2.into(), vec![]).unwrap();
        ed.duplicate("abc".into(), "user-1".into(), "Mine".into())
            .unwrap();
        ed.set_text("user-1".into(), "base".into(), "a1".into(), -1, "q".into())
            .unwrap();
        assert!(ed
            .set_text(
                "user-1".into(),
                "base".into(),
                "a1".into(),
                -1,
                "a\nrm".into()
            )
            .is_err());
        let keys = ed.keys("user-1".into(), "base".into());
        assert_eq!(keys[0].tap.text, "q");
        let file = ed.mapping_file("user-1".into());
        assert!(!file.is_empty());
        let e = Engine::with_user_mappings(V2.into(), vec![file.clone()], "user-1".into(), None)
            .unwrap();
        assert_eq!(
            e.resolve("base".into(), 0, 0.0, 0.0, 1.0),
            Output::Text { text: "q".into() }
        );
        assert_eq!(layout_mappings_with(V2.into(), vec![file.clone()]).len(), 3);
        // a file for another keyboard is skipped, not applied
        assert_eq!(
            layout_mappings_with(
                std::fs::read_to_string(format!(
                    "{}/../../layouts/12-key.json",
                    env!("CARGO_MANIFEST_DIR")
                ))
                .unwrap(),
                vec![file]
            )
            .iter()
            .filter(|m| m.id == "user-1")
            .count(),
            0
        );
    }

    #[test]
    fn inspect_lists_mappings_and_engine_uses_the_chosen_one() {
        let r = inspect_layout(V2.into());
        assert!(r.ok, "{:?}", r.errors);
        assert_eq!(r.mappings.len(), 2);
        assert_eq!(r.default_mapping, "abc");
        let e = Engine::with_mapping(V2.into(), "xyz".into(), None).unwrap();
        let d = Engine::new(V2.into(), None).unwrap();
        assert_eq!(
            e.resolve("base".into(), 0, 0.0, 0.0, 1.0),
            Output::Text { text: "x".into() }
        );
        assert_eq!(
            d.resolve("base".into(), 0, 0.0, 0.0, 1.0),
            Output::Text { text: "a".into() }
        );
        assert!(Engine::with_mapping(V2.into(), "nope".into(), None).is_err());
        assert_eq!(layout_mappings("garbage".into()).len(), 0);
    }
}

// ---- the mapping editor ------------------------------------------------------

/// One key as the editor shows it: where it is and what it types in the chosen mapping.
#[derive(Debug, Clone, uniffi::Record)]
pub struct EditKey {
    pub id: String,
    pub x: f64,
    pub y: f64,
    pub tap: EditSlot,
    pub darts: Vec<EditSlot>,
    /// The long press.
    pub hold: EditSlot,
}

/// What one tap or dart types: the text to show and whether it can be changed (actions cannot).
#[derive(Debug, Clone, uniffi::Record)]
pub struct EditSlot {
    /// For a dart, its direction in degrees (counter-clockwise from the right); 0 for the tap.
    pub angle: f64,
    pub text: String,
    /// What the slot holds: `none`, `text`, `accent` (a dead-key mark), `action`, or for a long press `default`.
    pub kind: String,
    /// For an action, its id (`backspace`, `menu`, `layer:NAME`, ...); empty otherwise.
    pub action: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PageInfo {
    pub id: String,
    pub title: String,
}

/// Edits the mappings of one keyboard. Every change goes through the core's checks; the keys,
/// their places and the fit are never touched.
#[derive(uniffi::Object)]
pub struct MappingEditor {
    pkg: std::sync::Mutex<Package>,
}

/// One key of a page as the shape editor draws it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ShapeKey {
    pub id: String,
    pub x: f64,
    pub y: f64,
    /// What the key types (the default mapping's tap), to help tell keys apart.
    pub caption: String,
    /// Dart directions in degrees.
    pub darts: Vec<f64>,
}

/// A page's shape.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ShapeView {
    pub key_diameter: f64,
    pub swipe_threshold: f64,
    pub keys: Vec<ShapeKey>,
}

const UNDO_STEPS: usize = 50;

/// Edits the shape of a keyboard (decision 0012). Every change is checked by the core and refused, leaving
/// everything as it was, if it would make a file the import would refuse. Undo and redo keep snapshots of the
/// package text; `checkpoint` is called by the shell before a gesture (a drag is many moves and one undo step).
#[derive(uniffi::Object)]
pub struct LayoutEditor {
    pkg: std::sync::Mutex<Package>,
    undo: std::sync::Mutex<Vec<String>>,
    redo: std::sync::Mutex<Vec<String>>,
}

#[uniffi::export]
impl LayoutEditor {
    /// From a keyboard file and the person's own mapping files for it, which become mappings inside it.
    #[uniffi::constructor]
    pub fn new(
        layout_json: String,
        user_mappings: Vec<String>,
    ) -> Result<Arc<LayoutEditor>, EngineError> {
        let own = Package::parse(&layout_json)
            .map_err(edit_err)?
            .mappings
            .len();
        let pkg = Package::with_user_mappings(&layout_json, &user_mappings).map_err(edit_err)?;
        // Saving folds the person's own mappings into the file and removes their files, so none may be left out
        // (a file holds at most 8 mappings, and a file that does not fit or clashes is skipped when merging).
        if pkg.mappings.len() < own + user_mappings.len() {
            return Err(EngineError::BadLayout {
                reason: "this keyboard has more mappings than one file can hold: remove a mapping first (Keys)"
                    .into(),
            });
        }
        Ok(Arc::new(LayoutEditor {
            pkg: std::sync::Mutex::new(pkg),
            undo: std::sync::Mutex::new(vec![]),
            redo: std::sync::Mutex::new(vec![]),
        }))
    }

    pub fn name(&self) -> String {
        self.pkg.lock().unwrap().name.clone().unwrap_or_default()
    }

    pub fn id(&self) -> String {
        self.pkg.lock().unwrap().id.clone()
    }

    /// Reference screen size in millimetres: width, height.
    pub fn screen_mm(&self) -> Vec<f64> {
        let p = self.pkg.lock().unwrap();
        vec![p.screen.width, p.screen.height]
    }

    /// The pages, base first, with the text to show on their tab.
    pub fn pages(&self) -> Vec<PageInfo> {
        let p = self.pkg.lock().unwrap();
        let mut v = vec![PageInfo {
            id: "base".into(),
            title: "abc".into(),
        }];
        for (id, page) in &p.layers {
            v.push(PageInfo {
                id: id.clone(),
                title: shown(&page.name.clone().unwrap_or_else(|| id.clone())),
            });
        }
        v
    }

    pub fn view(&self, page: String) -> ShapeView {
        let p = self.pkg.lock().unwrap();
        let geo = if page == "base" {
            Some(&p.base)
        } else {
            p.layers.get(&page)
        };
        let Some(geo) = geo else {
            return ShapeView {
                key_diameter: 0.0,
                swipe_threshold: 0.0,
                keys: vec![],
            };
        };
        let layout = p.layout(None).ok();
        let captions: Vec<String> = layout
            .as_ref()
            .map(|l| {
                let page = if page == "base" {
                    Some(&l.base)
                } else {
                    l.layers.get(&page)
                };
                page.map(|pg| pg.keys.iter().map(|k| caption(l, &k.tap)).collect())
                    .unwrap_or_default()
            })
            .unwrap_or_default();
        ShapeView {
            key_diameter: geo.key_diameter,
            swipe_threshold: geo.swipe_threshold,
            keys: geo
                .keys
                .iter()
                .enumerate()
                .map(|(i, k)| ShapeKey {
                    id: k.id.clone(),
                    x: k.x,
                    y: k.y,
                    caption: captions.get(i).cloned().unwrap_or_default(),
                    darts: k.darts.clone(),
                })
                .collect(),
        }
    }

    /// What is wrong with the keyboard as it is now (errors only; an empty list means it can be saved).
    pub fn problems(&self) -> Vec<String> {
        self.pkg
            .lock()
            .unwrap()
            .validate()
            .issues
            .iter()
            .filter(|i| i.severity == ergokey_core::layout::Severity::Error)
            .map(|i| shown(&i.message))
            .collect()
    }

    /// Remember the keyboard as it is, so the next change can be undone. Call before a gesture.
    pub fn checkpoint(&self) {
        let now = self.pkg.lock().unwrap().to_json();
        let mut u = self.undo.lock().unwrap();
        if u.last() != Some(&now) {
            u.push(now);
            if u.len() > UNDO_STEPS {
                u.remove(0);
            }
            self.redo.lock().unwrap().clear();
        }
    }

    /// Take back the last `checkpoint` when the change it was for was refused, so no empty step is left to undo.
    pub fn discard_checkpoint(&self) {
        let now = self.pkg.lock().unwrap().to_json();
        let mut u = self.undo.lock().unwrap();
        if u.last() == Some(&now) {
            u.pop();
        }
    }

    pub fn can_undo(&self) -> bool {
        !self.undo.lock().unwrap().is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo.lock().unwrap().is_empty()
    }

    pub fn undo(&self) -> bool {
        self.step(true)
    }

    pub fn redo(&self) -> bool {
        self.step(false)
    }

    pub fn move_key(&self, page: String, key: String, x: f64, y: f64) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .move_key(&page, &key, x, y)
            .map_err(edit_err)
    }

    pub fn add_key(&self, page: String, x: f64, y: f64) -> Result<String, EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .add_key(&page, x, y)
            .map_err(edit_err)
    }

    pub fn delete_key(&self, page: String, key: String) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .delete_key(&page, &key)
            .map_err(edit_err)
    }

    pub fn set_key_diameter(&self, page: String, mm: f64) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .set_key_diameter(&page, mm)
            .map_err(edit_err)
    }

    pub fn set_swipe_threshold(&self, page: String, mm: f64) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .set_swipe_threshold(&page, mm)
            .map_err(edit_err)
    }

    pub fn set_darts(
        &self,
        page: String,
        key: String,
        angles: Vec<f64>,
    ) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .set_darts(&page, &key, &angles)
            .map_err(edit_err)
    }

    /// How many labelled darts of a key (in any mapping) would be lost by giving it only `count` darts.
    pub fn darts_lost(&self, page: String, key: String, count: u32) -> u32 {
        let p = self.pkg.lock().unwrap();
        let mut lost = 0;
        for m in p.mappings.values() {
            if let Some(e) = m.pages.get(&page).and_then(|e| e.get(&key)) {
                lost += e
                    .darts
                    .iter()
                    .skip(count as usize)
                    .filter(|l| **l != Label::None)
                    .count() as u32;
            }
        }
        lost
    }

    pub fn rename(&self, name: String) -> Result<(), EngineError> {
        self.pkg.lock().unwrap().rename(&name).map_err(edit_err)
    }

    /// The keyboard as a file, to save. Refused if it does not pass the import checks as it stands.
    pub fn file(&self) -> Result<String, EngineError> {
        let text = self.pkg.lock().unwrap().to_json();
        let again = Package::parse(&text).map_err(edit_err)?;
        if again.validate().has_errors() {
            return Err(EngineError::BadLayout {
                reason: "the keyboard has errors".into(),
            });
        }
        Ok(text)
    }

    /// The same keyboard under a new id and name (for saving an edited preset as one's own).
    pub fn file_as(&self, id: String, name: String) -> Result<String, EngineError> {
        let copy = self
            .pkg
            .lock()
            .unwrap()
            .copy_as(&id, &name)
            .map_err(edit_err)?;
        let text = copy.to_json();
        let again = Package::parse(&text).map_err(edit_err)?;
        if again.validate().has_errors() {
            return Err(EngineError::BadLayout {
                reason: "the keyboard has errors".into(),
            });
        }
        Ok(text)
    }
}

impl LayoutEditor {
    fn step(&self, back: bool) -> bool {
        let (from, to) = if back {
            (&self.undo, &self.redo)
        } else {
            (&self.redo, &self.undo)
        };
        let Some(text) = from.lock().unwrap().pop() else {
            return false;
        };
        let Ok(pkg) = Package::parse(&text) else {
            return false;
        };
        let mut cur = self.pkg.lock().unwrap();
        to.lock().unwrap().push(cur.to_json());
        *cur = pkg;
        true
    }
}

fn edit_err(e: ergokey_core::layout::LayoutError) -> EngineError {
    EngineError::BadLayout {
        reason: shown(&e.to_string()),
    }
}

fn slot(layout: &Layout, l: &Label, angle: f64) -> EditSlot {
    // Return is text (a newline as a whole key output) but the editor offers it as an action.
    if matches!(l, Label::Text(t) if t == "\n") {
        return EditSlot {
            angle,
            text: "\u{23CE}".into(),
            kind: "action".into(),
            action: "enter".into(),
        };
    }
    EditSlot {
        angle,
        text: match l {
            Label::Text(t) => shown(t),
            Label::Accent { text, .. } => shown(text),
            other => caption(layout, other),
        },
        kind: match l {
            Label::None => "none",
            Label::Text(_) => "text",
            Label::Accent { .. } => "accent",
            Label::Action(_) => "action",
        }
        .into(),
        action: match l {
            Label::Action(a) => a.id(),
            _ => String::new(),
        },
    }
}

fn hold_slot(layout: &Layout, k: &Key) -> EditSlot {
    let mut s = slot(layout, &k.hold_label(), 0.0);
    if k.hold.is_none() {
        s.kind = "default".into();
    }
    s
}

fn slot_of(slot: i32) -> Slot {
    match slot {
        -2 => Slot::Hold,
        s if s < 0 => Slot::Tap,
        s => Slot::Dart(s as usize),
    }
}

#[uniffi::export]
impl MappingEditor {
    #[uniffi::constructor]
    pub fn new(
        layout_json: String,
        user_mappings: Vec<String>,
    ) -> Result<Arc<MappingEditor>, EngineError> {
        let pkg = Package::with_user_mappings(&layout_json, &user_mappings).map_err(edit_err)?;
        Ok(Arc::new(MappingEditor {
            pkg: std::sync::Mutex::new(pkg),
        }))
    }

    pub fn mappings(&self) -> Vec<MappingInfo> {
        mapping_infos(&self.pkg.lock().unwrap())
    }

    pub fn default_mapping(&self) -> String {
        self.pkg.lock().unwrap().default_mapping.clone()
    }

    /// The pages (base first) with the text to show on their tab.
    pub fn pages(&self) -> Vec<PageInfo> {
        let p = self.pkg.lock().unwrap();
        let mut v = vec![PageInfo {
            id: "base".into(),
            title: "abc".into(),
        }];
        for (id, page) in &p.layers {
            v.push(PageInfo {
                id: id.clone(),
                title: shown(&page.name.clone().unwrap_or_else(|| id.clone())),
            });
        }
        v
    }

    pub fn key_diameter(&self, page: String) -> f64 {
        let p = self.pkg.lock().unwrap();
        if page == "base" {
            p.base.key_diameter
        } else {
            p.layers
                .get(&page)
                .map(|g| g.key_diameter)
                .unwrap_or(p.base.key_diameter)
        }
    }

    /// The keys of a page with what they type in a mapping.
    pub fn keys(&self, mapping: String, page: String) -> Vec<EditKey> {
        let p = self.pkg.lock().unwrap();
        let Ok(layout) = p.layout(Some(&mapping)) else {
            return vec![];
        };
        let geo = if page == "base" {
            Some(&p.base)
        } else {
            p.layers.get(&page)
        };
        let (Some(geo), Some(lp)) = (geo, Some(layout.page(&page))) else {
            return vec![];
        };
        geo.keys
            .iter()
            .zip(&lp.keys)
            .map(|(g, k)| EditKey {
                id: g.id.clone(),
                x: g.x,
                y: g.y,
                tap: slot(&layout, &k.tap, 0.0),
                hold: hold_slot(&layout, k),
                darts: k
                    .swipes
                    .iter()
                    .map(|d| slot(&layout, &d.label, d.angle))
                    .collect(),
            })
            .collect()
    }

    pub fn duplicate(&self, from: String, id: String, name: String) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .duplicate_mapping(&from, &id, &name)
            .map_err(edit_err)
    }

    pub fn rename(&self, id: String, name: String) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .rename_mapping(&id, &name)
            .map_err(edit_err)
    }

    pub fn remove(&self, id: String) -> Result<(), EngineError> {
        self.pkg
            .lock()
            .unwrap()
            .remove_mapping(&id)
            .map_err(edit_err)
    }

    /// Set what a key types: `slot` is -1 for the tap, -2 for the long press, otherwise the dart's index.
    pub fn set_text(
        &self,
        mapping: String,
        page: String,
        key: String,
        slot: i32,
        text: String,
    ) -> Result<(), EngineError> {
        let label = if text.is_empty() {
            Label::None
        } else {
            Label::Text(text)
        };
        self.pkg
            .lock()
            .unwrap()
            .set_slot(&mapping, &page, &key, slot_of(slot), label)
            .map_err(edit_err)
    }

    /// Make a slot do an action (`backspace`, `shift`, `left`, ..., `menu`, `layer:NAME`), nothing (`none`
    /// with an empty value), or, for a long press, the default (`default`).
    pub fn set_action(
        &self,
        mapping: String,
        page: String,
        key: String,
        slot: i32,
        kind: String,
        value: String,
    ) -> Result<(), EngineError> {
        let slot = slot_of(slot);
        let (slot, label) = match kind.as_str() {
            "none" => (slot, Label::None),
            "default" if slot == Slot::Hold => (Slot::HoldDefault, Label::None),
            "action" if value == "enter" => (slot, Label::Text("\n".into())),
            "action" => match Action::from_id(&value) {
                Some(a) => (slot, Label::Action(a)),
                None => {
                    return Err(EngineError::BadLayout {
                        reason: "unknown action".into(),
                    })
                }
            },
            "text" if value.is_empty() => (slot, Label::None),
            "text" => (slot, Label::Text(value)),
            _ => {
                return Err(EngineError::BadLayout {
                    reason: "unknown kind".into(),
                })
            }
        };
        self.pkg
            .lock()
            .unwrap()
            .set_slot(&mapping, &page, &key, slot, label)
            .map_err(edit_err)
    }

    /// Every action a slot can be given, with a name to show: `id` is what `set_action` takes.
    pub fn action_choices(&self) -> Vec<PageInfo> {
        let p = self.pkg.lock().unwrap();
        let mut v: Vec<PageInfo> = [
            ("enter", "Return"),
            ("backspace", "Backspace"),
            ("shift", "Shift"),
            ("menu", "Menu"),
            ("deleteWord", "Delete word"),
            ("selectAll", "Select all"),
            ("cut", "Cut"),
            ("copy", "Copy"),
            ("paste", "Paste"),
            ("undo", "Undo"),
            ("redo", "Redo"),
            ("capsLock", "Caps lock"),
            ("nextKeyboard", "Next keyboard"),
            ("hideKeyboard", "Hide keyboard"),
            ("voiceInput", "Voice input"),
            ("left", "Cursor left"),
            ("right", "Cursor right"),
            ("up", "Cursor up"),
            ("down", "Cursor down"),
            ("home", "Line start"),
            ("end", "Line end"),
            ("pageUp", "Page up"),
            ("pageDown", "Page down"),
        ]
        .iter()
        .map(|(id, title)| PageInfo {
            id: (*id).into(),
            title: (*title).into(),
        })
        .collect();
        v.push(PageInfo {
            id: "layer:base".into(),
            title: "Letters page".into(),
        });
        for (id, page) in &p.layers {
            v.push(PageInfo {
                id: format!("layer:{id}"),
                title: format!(
                    "{} page",
                    shown(&page.name.clone().unwrap_or_else(|| id.clone()))
                ),
            });
        }
        v
    }

    /// A mapping as a file for storing or sharing; empty if there is none by that id.
    pub fn mapping_file(&self, id: String) -> String {
        self.pkg
            .lock()
            .unwrap()
            .mapping_json(&id)
            .unwrap_or_default()
    }

    /// Every text of more than one character a mapping can type, for the person to see before saving.
    pub fn entered_texts(&self, mapping: String) -> Vec<String> {
        let p = self.pkg.lock().unwrap();
        p.layout(Some(&mapping))
            .map(|l| l.entered_texts())
            .unwrap_or_default()
    }
}
