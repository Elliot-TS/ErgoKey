//! The `thumb-keyboard` layout format: parsing, validation and touch resolution.
//!
//! Coordinates are millimetres, origin bottom-left of the reference screen, y up.
//! Angles are degrees counter-clockwise from +x.

use serde::Deserialize;
use std::collections::{BTreeMap, BTreeSet};

/// A key is hit if it is the nearest within this multiple of the key diameter
/// from the touch-down point.
pub const HIT_RADIUS_FACTOR: f64 = 0.575;

/// Keys closer together than this fraction of the key diameter overlap. Slightly under 1 so
/// tightly packed keys that merely touch (or differ by rounding) are accepted.
const OVERLAP_FACTOR: f64 = 0.97;

// ---- hard limits on imported files (decision 0007) --------------------------
// A layout file is untrusted. Parsing refuses anything outside these bounds, so no layout can
// exhaust memory, cover the screen or type hidden commands. Changing one needs a decision update.

/// Largest layout file, in bytes.
pub const MAX_FILE_BYTES: usize = 256 * 1024;
/// Most keys on one page.
pub const MAX_KEYS_PER_PAGE: usize = 80;
/// Most keys over all pages.
pub const MAX_KEYS_TOTAL: usize = 400;
/// Most layers besides the base page.
pub const MAX_LAYERS: usize = 8;
/// Most dart directions on one key.
pub const MAX_SWIPES_PER_KEY: usize = 8;
/// The most characters one key action can enter.
pub const MAX_TEXT_CHARS: usize = 8;
/// Longest layout, layer or layer-action name, in characters.
pub const MAX_NAME_CHARS: usize = 32;
/// Positions must lie within this many millimetres of the origin (a tablet is under 300).
pub const MAX_COORD_MM: f64 = 500.0;
/// Key diameter bounds, millimetres.
pub const MIN_KEY_DIAMETER_MM: f64 = 2.0;
pub const MAX_KEY_DIAMETER_MM: f64 = 40.0;
/// Largest swipe threshold, millimetres.
pub const MAX_SWIPE_THRESHOLD_MM: f64 = 40.0;
/// Validation stops reporting after this many issues.
pub const MAX_ISSUES: usize = 100;

/// Characters that draw nothing or reorder what is drawn, so they could hide what a key types.
fn is_hidden(c: char) -> bool {
    // Spaces that look like a normal space, the Braille blank and the object replacement
    // character draw as blanks; private-use characters can draw as nothing.
    if (c != ' ' && c.is_whitespace())
        || matches!(c, '\u{2800}' | '\u{FFFC}' | '\u{E000}'..='\u{F8FF}' | '\u{F0000}'..='\u{10FFFF}')
    {
        return true;
    }
    matches!(c,
        '\u{0600}'..='\u{0605}' | '\u{06DD}' | '\u{070F}' | '\u{08E2}' | '\u{110BD}' | '\u{110CD}'
        | '\u{1BCA0}'..='\u{1BCA3}' | '\u{1D173}'..='\u{1D17A}' | '\u{13430}'..='\u{1343F}' |
            '\u{00AD}' | '\u{034F}' | '\u{061C}' | '\u{115F}' | '\u{1160}' | '\u{17B4}' | '\u{17B5}'
            | '\u{180B}'..='\u{180F}' | '\u{200B}'..='\u{200F}' | '\u{2028}'..='\u{202E}'
            | '\u{2060}'..='\u{206F}' | '\u{3164}' | '\u{FE00}'..='\u{FE0F}' | '\u{FEFF}'
            | '\u{FFA0}' | '\u{FFF9}'..='\u{FFFB}' | '\u{E0000}'..='\u{E0FFF}')
}

/// Why a piece of text is not allowed as key output or a name. `None` means it is fine.
///
/// Rules: at most [`MAX_TEXT_CHARS`] characters; no control characters, so no escape sequences;
/// a newline or tab only as the *whole* text (a plain Enter or Tab key), so a key can never type
/// a line and then run it; no invisible or direction-changing characters that would hide what a
/// key types.
pub fn unsafe_text(t: &str) -> Option<&'static str> {
    if t.chars().count() > MAX_TEXT_CHARS {
        return Some("is too long");
    }
    if t == "\n" || t == "\t" {
        return None;
    }
    for c in t.chars() {
        if c.is_control() {
            return Some("contains a control character or a newline mixed with other text");
        }
        if is_hidden(c) {
            return Some("contains an invisible or direction-changing character");
        }
    }
    None
}

pub(crate) fn check_text(what: &str, t: &str) -> Result<(), LayoutError> {
    match unsafe_text(t) {
        Some(why) => Err(LayoutError::Invalid(format!("{what} {why}"))),
        None => Ok(()),
    }
}

pub(crate) fn check_name(what: &str, t: &str) -> Result<(), LayoutError> {
    if t.chars().count() > MAX_NAME_CHARS || t.chars().any(|c| c.is_control() || is_hidden(c)) {
        return Err(LayoutError::Invalid(format!(
            "{what} must be at most {MAX_NAME_CHARS} visible characters"
        )));
    }
    Ok(())
}

pub(crate) fn check_range(what: &str, v: f64, lo: f64, hi: f64) -> Result<(), LayoutError> {
    if v.is_finite() && v >= lo && v <= hi {
        Ok(())
    } else {
        Err(LayoutError::Invalid(format!(
            "{what} must be between {lo} and {hi}"
        )))
    }
}

/// Two dart directions closer than this many degrees are hard to tell apart.
const MIN_DART_SEPARATION_DEG: f64 = 30.0;

#[derive(Debug, Clone, PartialEq)]
pub enum Action {
    Backspace,
    Shift,
    Left,
    Right,
    Up,
    Down,
    Home,
    End,
    PageUp,
    PageDown,
    /// Open the menu fan (alternative words, Fit, Settings).
    Menu,
    /// Delete the word before the cursor.
    DeleteWord,
    /// Editing commands, the editor's own: select all, cut, copy, paste, undo, redo.
    SelectAll,
    Cut,
    Copy,
    Paste,
    Undo,
    Redo,
    /// Keep shift on until it is pressed again.
    CapsLock,
    /// Switch to the next input method.
    NextKeyboard,
    /// Hide the keyboard.
    HideKeyboard,
    /// Hand over to the system's voice input method. ErgoKey never handles audio itself.
    VoiceInput,
    /// Switch to the named layer; `"base"` is the top-level keys.
    Layer(String),
}

#[derive(Debug, Clone, PartialEq)]
pub enum Label {
    None,
    Text(String),
    Accent { mark: String, text: String },
    Action(Action),
}

#[derive(Debug, Clone, PartialEq)]
pub struct Swipe {
    pub angle: f64,
    pub label: Label,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Key {
    pub x: f64,
    pub y: f64,
    pub tap: Label,
    pub swipes: Vec<Swipe>,
    /// What holding the key does: `None` is the default (a space key opens the menu, a backspace key deletes
    /// the last word, every other key does nothing), `Some(Label::None)` is nothing at all.
    pub hold: Option<Label>,
}

impl Key {
    /// What a long press on this key does, with the default applied.
    pub fn hold_label(&self) -> Label {
        match &self.hold {
            Some(l) => l.clone(),
            None if self.tap == Label::Text(" ".into()) => Label::Action(Action::Menu),
            None if self.tap == Label::Action(Action::Backspace) => {
                Label::Action(Action::DeleteWord)
            }
            None if self.tap == Label::Action(Action::Shift) => Label::Action(Action::CapsLock),
            None => Label::None,
        }
    }
}

impl Action {
    /// The name used in files, with `layer:NAME` for a layer switch.
    pub fn id(&self) -> String {
        match self {
            Action::Backspace => "backspace".into(),
            Action::Shift => "shift".into(),
            Action::Left => "left".into(),
            Action::Right => "right".into(),
            Action::Up => "up".into(),
            Action::Down => "down".into(),
            Action::Home => "home".into(),
            Action::End => "end".into(),
            Action::PageUp => "pageUp".into(),
            Action::PageDown => "pageDown".into(),
            Action::Menu => "menu".into(),
            Action::DeleteWord => "deleteWord".into(),
            Action::SelectAll => "selectAll".into(),
            Action::Cut => "cut".into(),
            Action::Copy => "copy".into(),
            Action::Paste => "paste".into(),
            Action::Undo => "undo".into(),
            Action::Redo => "redo".into(),
            Action::CapsLock => "capsLock".into(),
            Action::NextKeyboard => "nextKeyboard".into(),
            Action::HideKeyboard => "hideKeyboard".into(),
            Action::VoiceInput => "voiceInput".into(),
            Action::Layer(n) => format!("layer:{n}"),
        }
    }

    pub fn from_id(id: &str) -> Option<Action> {
        Some(match id {
            "backspace" => Action::Backspace,
            "shift" => Action::Shift,
            "left" => Action::Left,
            "right" => Action::Right,
            "up" => Action::Up,
            "down" => Action::Down,
            "home" => Action::Home,
            "end" => Action::End,
            "pageUp" => Action::PageUp,
            "pageDown" => Action::PageDown,
            "menu" => Action::Menu,
            "deleteWord" => Action::DeleteWord,
            "selectAll" => Action::SelectAll,
            "cut" => Action::Cut,
            "copy" => Action::Copy,
            "paste" => Action::Paste,
            "undo" => Action::Undo,
            "redo" => Action::Redo,
            "capsLock" => Action::CapsLock,
            "nextKeyboard" => Action::NextKeyboard,
            "hideKeyboard" => Action::HideKeyboard,
            "voiceInput" => Action::VoiceInput,
            other => Action::Layer(other.strip_prefix("layer:")?.to_string()),
        })
    }
}

/// One page of keys: the base page or a named layer.
#[derive(Debug, Clone, PartialEq)]
pub struct Page {
    /// Short label for a key that switches to this layer; `None` for the base page.
    pub name: Option<String>,
    pub key_diameter: f64,
    pub swipe_threshold: f64,
    pub keys: Vec<Key>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Screen {
    pub width: f64,
    pub height: f64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Layout {
    pub name: Option<String>,
    pub screen: Screen,
    pub base: Page,
    pub layers: BTreeMap<String, Page>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LayoutError {
    Json(String),
    WrongFormat(String),
    UnsupportedVersion(i64),
    Invalid(String),
}

impl std::fmt::Display for LayoutError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            LayoutError::Json(e) => write!(f, "not valid JSON: {e}"),
            LayoutError::WrongFormat(s) => write!(f, "not a thumb-keyboard file (format \"{s}\")"),
            LayoutError::UnsupportedVersion(v) => write!(f, "unsupported layout version {v}"),
            LayoutError::Invalid(m) => write!(f, "{m}"),
        }
    }
}

impl std::error::Error for LayoutError {}

// ---- raw serde shapes -------------------------------------------------

/// Just enough of a file to tell which version it is.
#[derive(Deserialize)]
struct Head {
    format: String,
    version: i64,
}

#[derive(Deserialize)]
struct RawLayout {
    format: String,
    version: i64,
    name: Option<String>,
    screen: RawScreen,
    #[serde(rename = "keyDiameter")]
    key_diameter: f64,
    #[serde(rename = "swipeThreshold")]
    swipe_threshold: f64,
    keys: Vec<RawKey>,
    #[serde(default)]
    layers: BTreeMap<String, RawLayer>,
}

#[derive(Deserialize)]
struct RawScreen {
    width: f64,
    height: f64,
}

#[derive(Deserialize)]
struct RawLayer {
    name: Option<String>,
    #[serde(rename = "keyDiameter")]
    key_diameter: f64,
    #[serde(rename = "swipeThreshold")]
    swipe_threshold: f64,
    keys: Vec<RawKey>,
}

#[derive(Deserialize)]
struct RawKey {
    x: f64,
    y: f64,
    tap: Option<RawLabel>,
    #[serde(default)]
    swipes: Vec<RawSwipe>,
    #[serde(default, deserialize_with = "de_hold")]
    hold: Option<Option<RawLabel>>,
}

/// Absent means the default; `null` means nothing; a label means that label.
pub(crate) fn de_hold<'de, D: serde::Deserializer<'de>>(
    d: D,
) -> Result<Option<Option<RawLabel>>, D::Error> {
    Ok(Some(Option::deserialize(d)?))
}

#[derive(Deserialize)]
struct RawSwipe {
    angle: f64,
    label: Option<RawLabel>,
}

#[derive(Deserialize)]
#[serde(untagged)]
pub(crate) enum RawLabel {
    Text(String),
    Accent {
        accent: String,
        text: String,
    },
    Action {
        action: String,
        layer: Option<String>,
    },
}

pub(crate) fn convert_label(raw: Option<RawLabel>) -> Result<Label, LayoutError> {
    Ok(match raw {
        None => Label::None,
        Some(RawLabel::Text(s)) => {
            check_text("a key's text", &s)?;
            Label::Text(s)
        }
        Some(RawLabel::Accent { accent, text }) => {
            check_text("an accent mark", &accent)?;
            check_text("an accent's text", &text)?;
            Label::Accent { mark: accent, text }
        }
        Some(RawLabel::Action { action, layer }) => Label::Action(match action.as_str() {
            "backspace" => Action::Backspace,
            "shift" => Action::Shift,
            "left" => Action::Left,
            "right" => Action::Right,
            "up" => Action::Up,
            "down" => Action::Down,
            "home" => Action::Home,
            "end" => Action::End,
            "pageUp" => Action::PageUp,
            "pageDown" => Action::PageDown,
            "menu" => Action::Menu,
            "deleteWord" => Action::DeleteWord,
            "selectAll" => Action::SelectAll,
            "cut" => Action::Cut,
            "copy" => Action::Copy,
            "paste" => Action::Paste,
            "undo" => Action::Undo,
            "redo" => Action::Redo,
            "capsLock" => Action::CapsLock,
            "nextKeyboard" => Action::NextKeyboard,
            "hideKeyboard" => Action::HideKeyboard,
            "voiceInput" => Action::VoiceInput,
            "layer" => {
                let name = layer.ok_or_else(|| {
                    LayoutError::Invalid("layer action without a \"layer\" name".into())
                })?;
                check_name("a layer name", &name)?;
                Action::Layer(name)
            }
            other => return Err(LayoutError::Invalid(format!("unknown action \"{other}\""))),
        }),
    })
}

fn convert_keys(raw: Vec<RawKey>) -> Result<Vec<Key>, LayoutError> {
    if raw.len() > MAX_KEYS_PER_PAGE {
        return Err(LayoutError::Invalid(format!(
            "a page may have at most {MAX_KEYS_PER_PAGE} keys"
        )));
    }
    raw.into_iter()
        .map(|k| {
            check_range("a key's x", k.x, -MAX_COORD_MM, MAX_COORD_MM)?;
            check_range("a key's y", k.y, -MAX_COORD_MM, MAX_COORD_MM)?;
            if k.swipes.len() > MAX_SWIPES_PER_KEY {
                return Err(LayoutError::Invalid(format!(
                    "a key may have at most {MAX_SWIPES_PER_KEY} darts"
                )));
            }
            for s in &k.swipes {
                if !s.angle.is_finite() {
                    return Err(LayoutError::Invalid("a dart angle must be a number".into()));
                }
            }
            let swipes = k
                .swipes
                .into_iter()
                .map(|s| {
                    Ok(Swipe {
                        angle: s.angle,
                        label: convert_label(s.label)?,
                    })
                })
                .collect::<Result<Vec<_>, LayoutError>>()?;
            Ok(Key {
                x: k.x,
                y: k.y,
                tap: convert_label(k.tap)?,
                swipes,
                hold: match k.hold {
                    None => None,
                    Some(h) => Some(convert_label(h)?),
                },
            })
        })
        .collect()
}

fn make_page(
    name: Option<String>,
    diameter: f64,
    threshold: f64,
    keys: Vec<RawKey>,
) -> Result<Page, LayoutError> {
    check_range(
        "keyDiameter",
        diameter,
        MIN_KEY_DIAMETER_MM,
        MAX_KEY_DIAMETER_MM,
    )?;
    check_range("swipeThreshold", threshold, 0.0, MAX_SWIPE_THRESHOLD_MM)?;
    if let Some(n) = &name {
        check_name("a layer's name", n)?;
    }
    Ok(Page {
        name,
        key_diameter: diameter,
        swipe_threshold: threshold,
        keys: convert_keys(keys)?,
    })
}

impl Layout {
    /// Parse a layout from JSON text. Fails on malformed or structurally invalid
    /// input; call [`Layout::validate`] for overlaps and usability warnings.
    pub fn parse(json: &str) -> Result<Layout, LayoutError> {
        if json.len() > MAX_FILE_BYTES {
            return Err(LayoutError::Invalid(format!(
                "layout file is larger than {} KiB",
                MAX_FILE_BYTES / 1024
            )));
        }
        // A version 2 package is read as a package and flattened with its default mapping.
        if let Ok(head) = serde_json::from_str::<Head>(json) {
            if head.format == "thumb-keyboard" && head.version == 2 {
                return crate::package::Package::parse(json)?.layout(None);
            }
        }
        let raw: RawLayout =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        if raw.format != "thumb-keyboard" {
            return Err(LayoutError::WrongFormat(raw.format));
        }
        if raw.version != 1 {
            return Err(LayoutError::UnsupportedVersion(raw.version));
        }
        check_range("screen width", raw.screen.width, 1.0, 2.0 * MAX_COORD_MM)?;
        check_range("screen height", raw.screen.height, 1.0, 2.0 * MAX_COORD_MM)?;
        if let Some(n) = &raw.name {
            check_name("the layout's name", n)?;
        }
        if raw.layers.len() > MAX_LAYERS {
            return Err(LayoutError::Invalid(format!(
                "a layout may have at most {MAX_LAYERS} layers"
            )));
        }
        let total = raw.keys.len() + raw.layers.values().map(|l| l.keys.len()).sum::<usize>();
        if total > MAX_KEYS_TOTAL {
            return Err(LayoutError::Invalid(format!(
                "a layout may have at most {MAX_KEYS_TOTAL} keys"
            )));
        }
        let base = make_page(None, raw.key_diameter, raw.swipe_threshold, raw.keys)?;
        let mut layers = BTreeMap::new();
        for (name, l) in raw.layers {
            check_name("a layer's key", &name)?;
            if name == "base" {
                return Err(LayoutError::Invalid(
                    "a layer may not be named \"base\"".into(),
                ));
            }
            let page = make_page(l.name, l.key_diameter, l.swipe_threshold, l.keys)?;
            layers.insert(name, page);
        }
        Ok(Layout {
            name: raw.name,
            screen: Screen {
                width: raw.screen.width,
                height: raw.screen.height,
            },
            base,
            layers,
        })
    }

    /// Every text of more than one character that a key can enter, for the import report, so the
    /// user can see what a layout types. Sorted, without repeats.
    pub fn entered_texts(&self) -> Vec<String> {
        let mut out = std::collections::BTreeSet::new();
        let pages = std::iter::once(&self.base).chain(self.layers.values());
        for page in pages {
            for k in &page.keys {
                let labels = std::iter::once(&k.tap)
                    .chain(k.swipes.iter().map(|s| &s.label))
                    .chain(k.hold.iter());
                for l in labels {
                    let text = match l {
                        Label::Text(t) => t,
                        Label::Accent { text, .. } => text,
                        _ => continue,
                    };
                    if text.chars().count() > 1 {
                        out.insert(text.clone());
                    }
                }
            }
        }
        out.into_iter().collect()
    }

    /// The page for a layer name; `"base"` (or unknown names) give the base page.
    pub fn page(&self, layer: &str) -> &Page {
        self.layers.get(layer).unwrap_or(&self.base)
    }
}

// ---- validation ---------------------------------------------------------

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Severity {
    Error,
    Warning,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Issue {
    pub severity: Severity,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ValidationReport {
    pub issues: Vec<Issue>,
    had_error: bool,
}

impl ValidationReport {
    pub fn has_errors(&self) -> bool {
        self.had_error
    }
    pub(crate) fn add(&mut self, severity: Severity, message: String) {
        if severity == Severity::Error {
            self.had_error = true;
        }
        if self.issues.len() >= MAX_ISSUES {
            return;
        }
        if self.issues.len() + 1 == MAX_ISSUES {
            self.issues.push(Issue {
                severity: Severity::Warning,
                message: "more issues were found and are not listed".into(),
            });
            return;
        }
        self.issues.push(Issue { severity, message });
    }
}

fn describe(name: &str) -> String {
    if name == "base" {
        "the base layer".into()
    } else {
        format!("layer \"{name}\"")
    }
}

pub(crate) fn angle_gap(a: f64, b: f64) -> f64 {
    let d = (a - b).rem_euclid(360.0);
    d.min(360.0 - d)
}

impl Layout {
    /// Check a parsed layout for problems a user should hear about.
    ///
    /// Errors: no keys, overlapping keys, a `layer` action naming a layer that
    /// does not exist, a layer with no way back to base.
    /// Warnings: dart directions on one key closer than 30 degrees.
    pub fn validate(&self) -> ValidationReport {
        let mut r = ValidationReport::default();
        let mut pages: Vec<(String, &Page)> = vec![("base".into(), &self.base)];
        pages.extend(self.layers.iter().map(|(n, p)| (n.clone(), p)));
        for (name, page) in &pages {
            if page.keys.is_empty() {
                r.add(Severity::Error, format!("{} has no keys", describe(name)));
            }
            for (i, a) in page.keys.iter().enumerate() {
                for (j, b) in page.keys.iter().enumerate().skip(i + 1) {
                    let d = ((a.x - b.x).powi(2) + (a.y - b.y).powi(2)).sqrt();
                    if d < page.key_diameter * OVERLAP_FACTOR {
                        r.add(
                            Severity::Error,
                            format!("{}: keys {i} and {j} overlap", describe(name)),
                        );
                    }
                }
                for (si, s) in a.swipes.iter().enumerate() {
                    for t in a.swipes.iter().skip(si + 1) {
                        if angle_gap(s.angle, t.angle) < MIN_DART_SEPARATION_DEG {
                            r.add(
                                Severity::Warning,
                                format!(
                                    "{}: key {i} has darts only {:.0} degrees apart",
                                    describe(name),
                                    angle_gap(s.angle, t.angle)
                                ),
                            );
                        }
                    }
                }
            }
            let mut targets = Vec::new();
            for k in &page.keys {
                targets.push(&k.tap);
                targets.extend(k.swipes.iter().map(|s| &s.label));
                targets.extend(k.hold.iter());
            }
            let mut goes_to_base = false;
            for l in targets {
                if let Label::Action(Action::Layer(t)) = l {
                    if t == "base" {
                        goes_to_base = true;
                    } else if !self.layers.contains_key(t) {
                        r.add(
                            Severity::Error,
                            format!("layer \"{name}\" refers to missing layer \"{t}\""),
                        );
                    }
                }
            }
            if name != "base" && !goes_to_base {
                r.add(
                    Severity::Error,
                    format!("layer \"{name}\" has no way back to base"),
                );
            }
        }
        // A layer that no key leads to can never be shown: only a warning, since it harms nothing.
        let mut reached = BTreeSet::new();
        for (_, page) in &pages {
            for k in &page.keys {
                for l in std::iter::once(&k.tap)
                    .chain(k.swipes.iter().map(|s| &s.label))
                    .chain(k.hold.iter())
                {
                    if let Label::Action(Action::Layer(t)) = l {
                        reached.insert(t.clone());
                    }
                }
            }
        }
        for name in self.layers.keys() {
            if !reached.contains(name) {
                r.add(
                    Severity::Warning,
                    format!("layer \"{name}\" cannot be reached: no key switches to it"),
                );
            }
        }
        r
    }
}

// ---- touch resolution -----------------------------------------------------

impl Page {
    /// The key whose centre is nearest `(x, y)`, if within the hit radius.
    pub fn hit(&self, x: f64, y: f64) -> Option<usize> {
        let limit = HIT_RADIUS_FACTOR * self.key_diameter;
        self.keys
            .iter()
            .enumerate()
            .map(|(i, k)| (i, ((k.x - x).powi(2) + (k.y - y).powi(2)).sqrt()))
            .filter(|(_, d)| *d <= limit)
            .min_by(|a, b| a.1.total_cmp(&b.1))
            .map(|(i, _)| i)
    }

    /// What a touch that started on `key` and moved by `(dx, dy)` mm produces.
    ///
    /// Keys without swipes, and movement shorter than the threshold, give the tap.
    /// Otherwise the swipe whose angle is nearest the direction of movement wins,
    /// even if its label is empty.
    ///
    /// Returns `None` if `key` is out of range.
    pub fn resolve(&self, key: usize, dx: f64, dy: f64) -> Option<&Label> {
        self.resolve_with(key, dx, dy, self.swipe_threshold)
    }

    /// [`resolve`](Self::resolve) with a different dart distance (the fit scales it).
    pub fn resolve_with(&self, key: usize, dx: f64, dy: f64, threshold: f64) -> Option<&Label> {
        let k = self.keys.get(key)?;
        let moved = dx.hypot(dy);
        // Written so that NaN, zero movement and a zero threshold all give the tap.
        if k.swipes.is_empty() || !(moved >= threshold && moved > 0.0) {
            return Some(&k.tap);
        }
        let dir = dy.atan2(dx).to_degrees();
        let best = k
            .swipes
            .iter()
            .min_by(|a, b| angle_gap(a.angle, dir).total_cmp(&angle_gap(b.angle, dir)))
            .expect("swipes is not empty");
        Some(&best.label)
    }
}
