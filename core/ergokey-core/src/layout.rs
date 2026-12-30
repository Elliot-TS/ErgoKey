//! The `thumb-keyboard` layout format: parsing, validation and touch resolution.
//!
//! Coordinates are millimetres, origin bottom-left of the reference screen, y up.
//! Angles are degrees counter-clockwise from +x.

use serde::Deserialize;
use std::collections::BTreeMap;

/// A key is hit if it is the nearest within this multiple of the key diameter
/// from the touch-down point.
pub const HIT_RADIUS_FACTOR: f64 = 0.575;

/// Keys closer together than this fraction of the key diameter overlap. Slightly under 1 so
/// tightly packed keys that merely touch (or differ by rounding) are accepted.
const OVERLAP_FACTOR: f64 = 0.97;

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
}

#[derive(Deserialize)]
struct RawSwipe {
    angle: f64,
    label: Option<RawLabel>,
}

#[derive(Deserialize)]
#[serde(untagged)]
enum RawLabel {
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

fn convert_label(raw: Option<RawLabel>) -> Result<Label, LayoutError> {
    Ok(match raw {
        None => Label::None,
        Some(RawLabel::Text(s)) => Label::Text(s),
        Some(RawLabel::Accent { accent, text }) => Label::Accent { mark: accent, text },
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
            "layer" => Action::Layer(layer.ok_or_else(|| {
                LayoutError::Invalid("layer action without a \"layer\" name".into())
            })?),
            other => return Err(LayoutError::Invalid(format!("unknown action \"{other}\""))),
        }),
    })
}

fn convert_keys(raw: Vec<RawKey>) -> Result<Vec<Key>, LayoutError> {
    raw.into_iter()
        .map(|k| {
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
    if diameter.is_nan() || diameter <= 0.0 {
        return Err(LayoutError::Invalid("keyDiameter must be positive".into()));
    }
    if threshold.is_nan() || threshold < 0.0 {
        return Err(LayoutError::Invalid(
            "swipeThreshold must not be negative".into(),
        ));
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
        let raw: RawLayout =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        if raw.format != "thumb-keyboard" {
            return Err(LayoutError::WrongFormat(raw.format));
        }
        if raw.version != 1 {
            return Err(LayoutError::UnsupportedVersion(raw.version));
        }
        if raw.screen.width <= 0.0 || raw.screen.height <= 0.0 {
            return Err(LayoutError::Invalid("screen size must be positive".into()));
        }
        let base = make_page(None, raw.key_diameter, raw.swipe_threshold, raw.keys)?;
        let mut layers = BTreeMap::new();
        for (name, l) in raw.layers {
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
}

impl ValidationReport {
    pub fn has_errors(&self) -> bool {
        self.issues.iter().any(|i| i.severity == Severity::Error)
    }
    fn add(&mut self, severity: Severity, message: String) {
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

fn angle_gap(a: f64, b: f64) -> f64 {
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
        let k = self.keys.get(key)?;
        let moved = dx.hypot(dy);
        // Written so that NaN, zero movement and a zero threshold all give the tap.
        if k.swipes.is_empty() || !(moved >= self.swipe_threshold && moved > 0.0) {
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
