//! The `thumb-keyboard` package, version 2 (decision 0009): one geometry (where the keys are, with
//! stable key ids) and one or more mappings (what each key and dart types), plus mapping-only files.
//!
//! Version 1 files are read and converted in memory to one geometry and a mapping called `default`.
//! Either version ends up as the same [`Layout`], so the gesture classifier and decoder do not
//! change. Everything here treats its input as untrusted: the limits of decision 0007 apply to both
//! parts, and a mapping can only be applied to a geometry whose key ids match.

use crate::layout::*;
use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::{BTreeMap, BTreeSet};

/// Most mappings in one package.
pub const MAX_MAPPINGS: usize = 8;
/// Longest key, mapping or package id, in characters.
pub const MAX_ID_CHARS: usize = 32;

/// Ids are short and plain: letters, digits, `_`, `-` and `.`.
pub fn valid_id(id: &str) -> bool {
    !id.is_empty()
        && id.chars().count() <= MAX_ID_CHARS
        && id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '_' | '-' | '.'))
}

/// Text from a file made safe to put in a message: at most 32 visible ASCII characters.
fn safe(s: &str) -> String {
    let mut out: String = s
        .chars()
        .take(MAX_ID_CHARS)
        .map(|c| {
            if c.is_ascii_graphic() || c == ' ' {
                c
            } else {
                '?'
            }
        })
        .collect();
    if s.chars().count() > MAX_ID_CHARS {
        out.push_str("...");
    }
    out
}

fn check_id(what: &str, id: &str) -> Result<(), LayoutError> {
    if valid_id(id) {
        Ok(())
    } else {
        Err(LayoutError::Invalid(format!(
            "{what} must be 1 to {MAX_ID_CHARS} letters, digits, '_', '-' or '.'"
        )))
    }
}

// ---- the model -------------------------------------------------------------

#[derive(Debug, Clone, PartialEq)]
pub struct GeoKey {
    pub id: String,
    pub x: f64,
    pub y: f64,
    /// Dart directions in degrees; a mapping gives one label per entry, in this order.
    pub darts: Vec<f64>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct GeoPage {
    /// Short label for a key that switches to this layer; `None` for the base page.
    pub name: Option<String>,
    pub key_diameter: f64,
    pub swipe_threshold: f64,
    pub keys: Vec<GeoKey>,
}

/// Which part of a key a change applies to.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Slot {
    Tap,
    Dart(usize),
    /// The long press.
    Hold,
    /// The long press, back to the default.
    HoldDefault,
}

/// What one key does in one mapping.
#[derive(Debug, Clone, PartialEq)]
pub struct Entry {
    pub tap: Label,
    /// One label per dart of the key, in the geometry's order (a missing tail means nothing).
    pub darts: Vec<Label>,
    /// `None` is the default long-press (see `Key::hold_label`).
    pub hold: Option<Label>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Mapping {
    pub name: String,
    /// Page name, then key id.
    pub pages: BTreeMap<String, BTreeMap<String, Entry>>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Package {
    pub id: String,
    pub name: Option<String>,
    pub screen: Screen,
    pub base: GeoPage,
    pub layers: BTreeMap<String, GeoPage>,
    pub mappings: BTreeMap<String, Mapping>,
    pub default_mapping: String,
}

// ---- raw shapes ------------------------------------------------------------

#[derive(Deserialize)]
struct Head {
    format: String,
    version: i64,
}

#[derive(Deserialize)]
struct RawPackage {
    id: String,
    name: Option<String>,
    geometry: RawGeometry,
    mappings: RawMappings,
}

#[derive(Deserialize)]
struct RawScreen {
    width: f64,
    height: f64,
}

#[derive(Deserialize)]
struct RawGeometry {
    screen: RawScreen,
    #[serde(rename = "keyDiameter")]
    key_diameter: f64,
    #[serde(rename = "swipeThreshold")]
    swipe_threshold: f64,
    pages: BTreeMap<String, RawGeoPage>,
}

#[derive(Deserialize)]
struct RawGeoPage {
    name: Option<String>,
    #[serde(rename = "keyDiameter")]
    key_diameter: Option<f64>,
    #[serde(rename = "swipeThreshold")]
    swipe_threshold: Option<f64>,
    keys: Vec<RawGeoKey>,
}

#[derive(Deserialize)]
struct RawGeoKey {
    id: String,
    x: f64,
    y: f64,
    #[serde(default)]
    darts: Vec<f64>,
}

#[derive(Deserialize)]
struct RawMappings {
    default: String,
    items: BTreeMap<String, RawMapping>,
}

#[derive(Deserialize)]
struct RawMapping {
    name: String,
    pages: BTreeMap<String, BTreeMap<String, RawEntry>>,
}

#[derive(Deserialize)]
struct RawEntry {
    tap: Option<RawLabel>,
    #[serde(default)]
    darts: Vec<Option<RawLabel>>,
    #[serde(default, deserialize_with = "crate::layout::de_hold")]
    hold: Option<Option<RawLabel>>,
}

#[derive(Deserialize)]
struct RawMappingFile {
    id: String,
    name: String,
    geometry: String,
    fingerprint: String,
    pages: BTreeMap<String, BTreeMap<String, RawEntry>>,
}

fn too_big(json: &str) -> Result<(), LayoutError> {
    if json.len() > MAX_FILE_BYTES {
        return Err(LayoutError::Invalid(format!(
            "file is larger than {} KiB",
            MAX_FILE_BYTES / 1024
        )));
    }
    Ok(())
}

fn convert_pages(
    raw: BTreeMap<String, BTreeMap<String, RawEntry>>,
    geometry: &Package,
) -> Result<BTreeMap<String, BTreeMap<String, Entry>>, LayoutError> {
    let mut pages = BTreeMap::new();
    for (page, entries) in raw {
        let Some(geo) = geometry.page_named(&page) else {
            return Err(LayoutError::Invalid(format!(
                "a mapping names the page \"{}\", which the keyboard does not have",
                safe(&page)
            )));
        };
        let mut out = BTreeMap::new();
        for (id, e) in entries {
            let Some(key) = geo.keys.iter().find(|k| k.id == id) else {
                return Err(LayoutError::Invalid(format!(
                    "a mapping names the key \"{}\", which page \"{}\" does not have",
                    safe(&id),
                    safe(&page)
                )));
            };
            if e.darts.len() > key.darts.len() {
                return Err(LayoutError::Invalid(format!(
                    "key \"{}\" has {} darts but the mapping gives {} labels",
                    safe(&id),
                    key.darts.len(),
                    e.darts.len()
                )));
            }
            let darts = e
                .darts
                .into_iter()
                .map(convert_label)
                .collect::<Result<Vec<_>, _>>()?;
            out.insert(
                id,
                Entry {
                    tap: convert_label(e.tap)?,
                    darts,
                    hold: match e.hold {
                        None => None,
                        Some(h) => Some(convert_label(h)?),
                    },
                },
            );
        }
        pages.insert(page, out);
    }
    Ok(pages)
}

fn label_json(l: &Label) -> Value {
    match l {
        Label::None => Value::Null,
        Label::Text(t) => json!(t),
        Label::Accent { mark, text } => json!({ "accent": mark, "text": text }),
        Label::Action(a) => match a {
            Action::Backspace => json!({ "action": "backspace" }),
            Action::Shift => json!({ "action": "shift" }),
            Action::Left => json!({ "action": "left" }),
            Action::Right => json!({ "action": "right" }),
            Action::Up => json!({ "action": "up" }),
            Action::Down => json!({ "action": "down" }),
            Action::Home => json!({ "action": "home" }),
            Action::End => json!({ "action": "end" }),
            Action::PageUp => json!({ "action": "pageUp" }),
            Action::PageDown => json!({ "action": "pageDown" }),
            Action::Menu => json!({ "action": "menu" }),
            Action::DeleteWord => json!({ "action": "deleteWord" }),
            Action::SelectAll => json!({ "action": "selectAll" }),
            Action::Cut => json!({ "action": "cut" }),
            Action::Copy => json!({ "action": "copy" }),
            Action::Paste => json!({ "action": "paste" }),
            Action::Undo => json!({ "action": "undo" }),
            Action::Redo => json!({ "action": "redo" }),
            Action::CapsLock => json!({ "action": "capsLock" }),
            Action::NextKeyboard => json!({ "action": "nextKeyboard" }),
            Action::HideKeyboard => json!({ "action": "hideKeyboard" }),
            Action::VoiceInput => json!({ "action": "voiceInput" }),
            Action::Layer(n) => json!({ "action": "layer", "layer": n }),
        },
    }
}

fn entries_json(pages: &BTreeMap<String, BTreeMap<String, Entry>>) -> Value {
    let mut out = serde_json::Map::new();
    for (page, entries) in pages {
        let mut p = serde_json::Map::new();
        for (id, e) in entries {
            let mut o = json!({ "tap": label_json(&e.tap), "darts": e.darts.iter().map(label_json).collect::<Vec<_>>() });
            if let Some(h) = &e.hold {
                o["hold"] = label_json(h);
            }
            p.insert(id.clone(), o);
        }
        out.insert(page.clone(), Value::Object(p));
    }
    Value::Object(out)
}

impl Package {
    fn page_named(&self, name: &str) -> Option<&GeoPage> {
        if name == "base" {
            Some(&self.base)
        } else {
            self.layers.get(name)
        }
    }

    fn pages(&self) -> Vec<(&str, &GeoPage)> {
        let mut v: Vec<(&str, &GeoPage)> = vec![("base", &self.base)];
        v.extend(self.layers.iter().map(|(n, p)| (n.as_str(), p)));
        v
    }

    /// Read a package: a version 1 layout (converted) or a version 2 package.
    pub fn parse(json: &str) -> Result<Package, LayoutError> {
        too_big(json)?;
        let head: Head =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        if head.format != "thumb-keyboard" {
            return Err(LayoutError::WrongFormat(safe(&head.format)));
        }
        match head.version {
            1 => Ok(Package::from_layout(&Layout::parse(json)?)),
            2 => Package::parse_v2(json),
            v => Err(LayoutError::UnsupportedVersion(v)),
        }
    }

    /// A version 1 layout as one geometry and a mapping called `default`. Key ids are made from
    /// the position (`b01`, then `l1k01` for the first layer, and so on), so the same file always
    /// gives the same ids.
    pub fn from_layout(l: &Layout) -> Package {
        let mut mapping = Mapping {
            name: "Default".into(),
            pages: BTreeMap::new(),
        };
        let mut convert = |prefix: String, page: &Page, page_name: &str| -> GeoPage {
            let mut entries = BTreeMap::new();
            let keys = page
                .keys
                .iter()
                .enumerate()
                .map(|(i, k)| {
                    let id = format!("{prefix}{:02}", i + 1);
                    entries.insert(
                        id.clone(),
                        Entry {
                            tap: k.tap.clone(),
                            darts: k.swipes.iter().map(|s| s.label.clone()).collect(),
                            hold: k.hold.clone(),
                        },
                    );
                    GeoKey {
                        id,
                        x: k.x,
                        y: k.y,
                        darts: k.swipes.iter().map(|s| s.angle).collect(),
                    }
                })
                .collect();
            mapping.pages.insert(page_name.to_string(), entries);
            GeoPage {
                name: page.name.clone(),
                key_diameter: page.key_diameter,
                swipe_threshold: page.swipe_threshold,
                keys,
            }
        };
        let base = convert("b".into(), &l.base, "base");
        let layers = l
            .layers
            .iter()
            .enumerate()
            .map(|(n, (name, page))| (name.clone(), convert(format!("l{}k", n + 1), page, name)))
            .collect();
        let mut pkg = Package {
            id: "layout".into(),
            name: l.name.clone(),
            screen: l.screen.clone(),
            base,
            layers,
            mappings: BTreeMap::from([("default".to_string(), mapping)]),
            default_mapping: "default".into(),
        };
        // The id comes from the content, so two different v1 keyboards never share one.
        pkg.id = format!("v1-{}", &pkg.fingerprint()[..12]);
        pkg
    }

    fn parse_v2(json: &str) -> Result<Package, LayoutError> {
        let raw: RawPackage =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        check_id("the package id", &raw.id)?;
        if let Some(n) = &raw.name {
            check_name("the keyboard's name", n)?;
        }
        let g = raw.geometry;
        check_range(
            "keyDiameter",
            g.key_diameter,
            MIN_KEY_DIAMETER_MM,
            MAX_KEY_DIAMETER_MM,
        )?;
        check_range(
            "swipeThreshold",
            g.swipe_threshold,
            0.0,
            MAX_SWIPE_THRESHOLD_MM,
        )?;
        check_range("screen width", g.screen.width, 1.0, 2.0 * MAX_COORD_MM)?;
        check_range("screen height", g.screen.height, 1.0, 2.0 * MAX_COORD_MM)?;
        if g.pages.len() > MAX_LAYERS + 1 {
            return Err(LayoutError::Invalid(format!(
                "a keyboard may have at most {MAX_LAYERS} layers"
            )));
        }
        let total: usize = g.pages.values().map(|p| p.keys.len()).sum();
        if total > MAX_KEYS_TOTAL {
            return Err(LayoutError::Invalid(format!(
                "a keyboard may have at most {MAX_KEYS_TOTAL} keys"
            )));
        }
        let mut seen = BTreeSet::new();
        let mut base = None;
        let mut layers = BTreeMap::new();
        for (name, p) in g.pages {
            let diameter = p.key_diameter.unwrap_or(g.key_diameter);
            let threshold = p.swipe_threshold.unwrap_or(g.swipe_threshold);
            check_range(
                "keyDiameter",
                diameter,
                MIN_KEY_DIAMETER_MM,
                MAX_KEY_DIAMETER_MM,
            )?;
            check_range("swipeThreshold", threshold, 0.0, MAX_SWIPE_THRESHOLD_MM)?;
            if let Some(n) = &p.name {
                check_name("a layer's name", n)?;
            }
            if p.keys.len() > MAX_KEYS_PER_PAGE {
                return Err(LayoutError::Invalid(format!(
                    "a page may have at most {MAX_KEYS_PER_PAGE} keys"
                )));
            }
            let mut keys = Vec::new();
            for k in p.keys {
                check_id("a key id", &k.id)?;
                if !seen.insert(k.id.clone()) {
                    return Err(LayoutError::Invalid(format!(
                        "the key id \"{}\" is used twice",
                        k.id
                    )));
                }
                check_range("a key's x", k.x, -MAX_COORD_MM, MAX_COORD_MM)?;
                check_range("a key's y", k.y, -MAX_COORD_MM, MAX_COORD_MM)?;
                if k.darts.len() > MAX_SWIPES_PER_KEY {
                    return Err(LayoutError::Invalid(format!(
                        "a key may have at most {MAX_SWIPES_PER_KEY} darts"
                    )));
                }
                if k.darts.iter().any(|a| !a.is_finite()) {
                    return Err(LayoutError::Invalid("a dart angle must be a number".into()));
                }
                keys.push(GeoKey {
                    id: k.id,
                    x: k.x,
                    y: k.y,
                    darts: k.darts,
                });
            }
            let page = GeoPage {
                name: p.name,
                key_diameter: diameter,
                swipe_threshold: threshold,
                keys,
            };
            if name == "base" {
                base = Some(page);
            } else {
                check_name("a layer's key", &name)?;
                layers.insert(name, page);
            }
        }
        let base =
            base.ok_or_else(|| LayoutError::Invalid("the keyboard has no \"base\" page".into()))?;
        let mut pkg = Package {
            id: raw.id,
            name: raw.name,
            screen: Screen {
                width: g.screen.width,
                height: g.screen.height,
            },
            base,
            layers,
            mappings: BTreeMap::new(),
            default_mapping: raw.mappings.default.clone(),
        };
        if raw.mappings.items.is_empty() || raw.mappings.items.len() > MAX_MAPPINGS {
            return Err(LayoutError::Invalid(format!(
                "a keyboard needs 1 to {MAX_MAPPINGS} mappings"
            )));
        }
        for (id, m) in raw.mappings.items {
            check_id("a mapping id", &id)?;
            check_name("a mapping's name", &m.name)?;
            let pages = convert_pages(m.pages, &pkg)?;
            pkg.mappings.insert(
                id,
                Mapping {
                    name: m.name,
                    pages,
                },
            );
        }
        if !pkg.mappings.contains_key(&pkg.default_mapping) {
            return Err(LayoutError::Invalid(
                "the default mapping is not one of the mappings".into(),
            ));
        }
        Ok(pkg)
    }

    /// The same keyboard as the engine uses: the geometry with one mapping applied. `None` is the
    /// default mapping.
    pub fn layout(&self, mapping: Option<&str>) -> Result<Layout, LayoutError> {
        let id = mapping.unwrap_or(&self.default_mapping);
        let m = self
            .mappings
            .get(id)
            .ok_or_else(|| LayoutError::Invalid(format!("no mapping \"{}\"", safe(id))))?;
        let build = |name: &str, p: &GeoPage| -> Page {
            let entries = m.pages.get(name);
            Page {
                name: p.name.clone(),
                key_diameter: p.key_diameter,
                swipe_threshold: p.swipe_threshold,
                keys: p
                    .keys
                    .iter()
                    .map(|k| {
                        let e = entries.and_then(|e| e.get(&k.id));
                        Key {
                            x: k.x,
                            y: k.y,
                            tap: e.map(|e| e.tap.clone()).unwrap_or(Label::None),
                            hold: e.and_then(|e| e.hold.clone()),
                            swipes: k
                                .darts
                                .iter()
                                .enumerate()
                                .map(|(i, a)| Swipe {
                                    angle: *a,
                                    label: e
                                        .and_then(|e| e.darts.get(i).cloned())
                                        .unwrap_or(Label::None),
                                })
                                .collect(),
                        }
                    })
                    .collect(),
            }
        };
        Ok(Layout {
            name: self.name.clone(),
            screen: self.screen.clone(),
            base: build("base", &self.base),
            layers: self
                .layers
                .iter()
                .map(|(n, p)| (n.clone(), build(n, p)))
                .collect(),
        })
    }

    /// A fingerprint of what a mapping's labels refer to: every page, key id and dart angle (to
    /// 0.1 degree), length-prefixed so names cannot run into each other. A mapping file carries it
    /// and is refused for a keyboard whose fingerprint differs. It guards against mistakes (the
    /// wrong keyboard, reordered darts), not against a deliberate forgery; the mapping is checked
    /// by the same limits either way.
    pub fn fingerprint(&self) -> String {
        let mut h: u64 = 0xcbf29ce484222325;
        let mut feed = |bytes: &[u8]| {
            for b in (bytes.len() as u32).to_le_bytes().iter().chain(bytes) {
                h ^= *b as u64;
                h = h.wrapping_mul(0x100000001b3);
            }
        };
        for (page, p) in self.pages() {
            feed(page.as_bytes());
            for k in &p.keys {
                feed(k.id.as_bytes());
                for a in &k.darts {
                    feed(&((a * 10.0).round() as i64).to_le_bytes());
                }
                feed(b";");
            }
        }
        format!("{h:016x}")
    }

    /// Add a mapping from a `thumb-keyboard-mapping` file. It must name this keyboard and carry its
    /// fingerprint; anything else is refused, not guessed. Returns the new mapping's id.
    pub fn add_mapping(&mut self, json: &str) -> Result<String, LayoutError> {
        too_big(json)?;
        let head: Head =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        if head.format != "thumb-keyboard-mapping" {
            return Err(LayoutError::WrongFormat(safe(&head.format)));
        }
        if head.version != 1 {
            return Err(LayoutError::UnsupportedVersion(head.version));
        }
        let raw: RawMappingFile =
            serde_json::from_str(json).map_err(|e| LayoutError::Json(e.to_string()))?;
        check_id("a mapping id", &raw.id)?;
        check_name("a mapping's name", &raw.name)?;
        if raw.geometry != self.id || raw.fingerprint != self.fingerprint() {
            return Err(LayoutError::Invalid(
                "this mapping is for a different keyboard".into(),
            ));
        }
        if self.mappings.contains_key(&raw.id) {
            return Err(LayoutError::Invalid(format!(
                "there is already a mapping \"{}\"",
                safe(&raw.id)
            )));
        }
        if self.mappings.len() >= MAX_MAPPINGS {
            return Err(LayoutError::Invalid(format!(
                "a keyboard may have at most {MAX_MAPPINGS} mappings"
            )));
        }
        let pages = convert_pages(raw.pages, self)?;
        self.mappings.insert(
            raw.id.clone(),
            Mapping {
                name: raw.name,
                pages,
            },
        );
        Ok(raw.id)
    }

    /// A keyboard with the user's own mapping files added; a file that does not fit it is skipped.
    pub fn with_user_mappings(json: &str, user: &[String]) -> Result<Package, LayoutError> {
        let mut p = Package::parse(json)?;
        for f in user.iter().take(MAX_MAPPINGS) {
            let _ = p.add_mapping(f);
        }
        Ok(p)
    }

    /// Copy a mapping under a new id and name (the way to edit a preset: edit the copy).
    pub fn duplicate_mapping(
        &mut self,
        from: &str,
        id: &str,
        name: &str,
    ) -> Result<(), LayoutError> {
        check_id("a mapping id", id)?;
        check_name("a mapping's name", name)?;
        if self.mappings.contains_key(id) {
            return Err(LayoutError::Invalid(format!(
                "there is already a mapping \"{}\"",
                safe(id)
            )));
        }
        if self.mappings.len() >= MAX_MAPPINGS {
            return Err(LayoutError::Invalid(format!(
                "a keyboard may have at most {MAX_MAPPINGS} mappings"
            )));
        }
        let mut m = self
            .mappings
            .get(from)
            .ok_or_else(|| LayoutError::Invalid(format!("no mapping \"{}\"", safe(from))))?
            .clone();
        m.name = name.to_string();
        self.mappings.insert(id.to_string(), m);
        Ok(())
    }

    pub fn rename_mapping(&mut self, id: &str, name: &str) -> Result<(), LayoutError> {
        check_name("a mapping's name", name)?;
        let m = self
            .mappings
            .get_mut(id)
            .ok_or_else(|| LayoutError::Invalid(format!("no mapping \"{}\"", safe(id))))?;
        m.name = name.to_string();
        Ok(())
    }

    /// Remove a mapping; the default one and the last one stay.
    pub fn remove_mapping(&mut self, id: &str) -> Result<(), LayoutError> {
        if id == self.default_mapping || self.mappings.len() <= 1 {
            return Err(LayoutError::Invalid(
                "the default mapping cannot be removed".into(),
            ));
        }
        self.mappings.remove(id);
        Ok(())
    }

    /// Change what one tap, dart or long press does in a mapping. Texts get the same checks as a
    /// file (length, no control or hidden characters, a newline or tab only on its own). An action
    /// may replace anything, but a change is refused if it would leave a layer with no way back to
    /// the base page, or switch to a layer the keyboard does not have, so a mapping can never trap
    /// the person on a page.
    pub fn set_slot(
        &mut self,
        mapping: &str,
        page: &str,
        key: &str,
        slot: Slot,
        label: Label,
    ) -> Result<(), LayoutError> {
        let geo = self
            .page_named(page)
            .ok_or_else(|| LayoutError::Invalid("no such page".into()))?;
        let k = geo
            .keys
            .iter()
            .find(|k| k.id == key)
            .ok_or_else(|| LayoutError::Invalid("no such key".into()))?;
        if let Slot::Dart(i) = slot {
            if i >= k.darts.len() {
                return Err(LayoutError::Invalid("the key has no such dart".into()));
            }
        }
        match &label {
            Label::Text(t) => check_text("the text", t)?,
            Label::Accent { mark, text } => {
                check_text("an accent mark", mark)?;
                check_text("an accent's text", text)?;
            }
            Label::Action(Action::Layer(n)) if n != "base" && !self.layers.contains_key(n) => {
                return Err(LayoutError::Invalid(
                    "the keyboard has no such layer".into(),
                ));
            }
            _ => {}
        }
        let darts = k.darts.len();
        let m = self
            .mappings
            .get_mut(mapping)
            .ok_or_else(|| LayoutError::Invalid(format!("no mapping \"{}\"", safe(mapping))))?;
        let before = m.pages.clone();
        let e = m
            .pages
            .entry(page.to_string())
            .or_default()
            .entry(key.to_string())
            .or_insert_with(|| Entry {
                tap: Label::None,
                darts: vec![],
                hold: None,
            });
        e.darts.resize(darts, Label::None);
        match slot {
            Slot::Tap => e.tap = label,
            Slot::Dart(i) => e.darts[i] = label,
            Slot::Hold => e.hold = Some(label),
            Slot::HoldDefault => e.hold = None,
        }
        // Every layer must still lead back to base.
        let back_to_base = Label::Action(Action::Layer("base".into()));
        let trapped = match self.layout(Some(mapping)) {
            Err(_) => Some("?".to_string()),
            Ok(l) => l.layers.iter().find_map(|(name, p)| {
                let back = p.keys.iter().any(|k| {
                    k.tap == back_to_base
                        || k.swipes.iter().any(|s| s.label == back_to_base)
                        || k.hold.as_ref() == Some(&back_to_base)
                });
                (!back).then(|| name.clone())
            }),
        };
        if let Some(name) = trapped {
            if let Some(m) = self.mappings.get_mut(mapping) {
                m.pages = before;
            }
            return Err(LayoutError::Invalid(format!(
                "that would leave the \"{}\" layer with no key back to the base keys",
                safe(&name)
            )));
        }
        Ok(())
    }

    // ---- editing the shape (decision 0012) ----------------------------------------------

    /// Runs a change to the geometry, then checks the whole package the way an import would (limits, ranges,
    /// ids, overlaps, a way back to base on every layer, in every mapping). If anything fails the package is
    /// left exactly as it was.
    fn edit_geometry(
        &mut self,
        change: impl FnOnce(&mut Package) -> Result<(), LayoutError>,
    ) -> Result<(), LayoutError> {
        let before = self.clone();
        let old = before.validate();
        let result = change(self).and_then(|_| {
            let checked = Package::parse(&self.to_json())?;
            let report = checked.validate();
            if !report.has_errors() {
                return Ok(());
            }
            // A package that already had errors (an imported one with overlapping keys, say) may still be
            // repaired: refuse only what adds an error that was not there.
            let known: BTreeSet<&str> = old
                .issues
                .iter()
                .filter(|i| i.severity == Severity::Error)
                .map(|i| i.message.as_str())
                .collect();
            let fresh = report
                .issues
                .iter()
                .find(|i| i.severity == Severity::Error && !known.contains(i.message.as_str()));
            match fresh {
                Some(i) => Err(LayoutError::Invalid(i.message.clone())),
                None if !old.has_errors() => Err(LayoutError::Invalid(
                    "that would make the keyboard invalid".into(),
                )),
                None => Ok(()),
            }
        });
        if result.is_err() {
            *self = before;
        }
        result
    }

    fn geo_page_mut(&mut self, page: &str) -> Result<&mut GeoPage, LayoutError> {
        if page == "base" {
            Ok(&mut self.base)
        } else {
            self.layers
                .get_mut(page)
                .ok_or_else(|| LayoutError::Invalid("no such page".into()))
        }
    }

    fn finite(what: &str, v: f64) -> Result<f64, LayoutError> {
        if v.is_finite() && v.abs() <= 1.0e6 {
            Ok(v)
        } else {
            Err(LayoutError::Invalid(format!(
                "{what} is not a usable number"
            )))
        }
    }

    /// Rounded to a hundredth, never negative zero.
    fn hundredth(v: f64) -> f64 {
        (v * 100.0).round() / 100.0 + 0.0
    }

    /// Move a key's centre (millimetres).
    pub fn move_key(&mut self, page: &str, key: &str, x: f64, y: f64) -> Result<(), LayoutError> {
        let (x, y) = (Self::finite("x", x)?, Self::finite("y", y)?);
        self.edit_geometry(|p| {
            let k = p
                .geo_page_mut(page)?
                .keys
                .iter_mut()
                .find(|k| k.id == key)
                .ok_or_else(|| LayoutError::Invalid("no such key".into()))?;
            k.x = Self::hundredth(x);
            k.y = Self::hundredth(y);
            Ok(())
        })
    }

    /// Add a key with no darts, typing nothing in every mapping; returns its new id.
    pub fn add_key(&mut self, page: &str, x: f64, y: f64) -> Result<String, LayoutError> {
        let (x, y) = (Self::finite("x", x)?, Self::finite("y", y)?);
        let used: BTreeSet<String> = self
            .pages()
            .iter()
            .flat_map(|(_, p)| p.keys.iter().map(|k| k.id.clone()))
            .collect();
        let id = (1..)
            .map(|n| format!("k{n}"))
            .find(|id| !used.contains(id))
            .unwrap_or_default();
        let new_id = id.clone();
        self.edit_geometry(move |p| {
            p.geo_page_mut(page)?.keys.push(GeoKey {
                id,
                x: Self::hundredth(x),
                y: Self::hundredth(y),
                darts: vec![],
            });
            Ok(())
        })?;
        Ok(new_id)
    }

    /// Remove a key and what every mapping gave it. Refused if the page would be empty or a layer would lose its
    /// way back to base.
    pub fn delete_key(&mut self, page: &str, key: &str) -> Result<(), LayoutError> {
        self.edit_geometry(|p| {
            let keys = &mut p.geo_page_mut(page)?.keys;
            let n = keys.len();
            keys.retain(|k| k.id != key);
            if keys.len() == n {
                return Err(LayoutError::Invalid("no such key".into()));
            }
            for m in p.mappings.values_mut() {
                if let Some(e) = m.pages.get_mut(page) {
                    e.remove(key);
                }
            }
            Ok(())
        })
    }

    /// The key diameter of a page, millimetres.
    pub fn set_key_diameter(&mut self, page: &str, d: f64) -> Result<(), LayoutError> {
        let d = Self::finite("the key diameter", d)?;
        self.edit_geometry(|p| {
            p.geo_page_mut(page)?.key_diameter = Self::hundredth(d);
            Ok(())
        })
    }

    /// How far a finger must travel before a touch counts as a flick or swipe, millimetres.
    pub fn set_swipe_threshold(&mut self, page: &str, t: f64) -> Result<(), LayoutError> {
        let t = Self::finite("the swipe threshold", t)?;
        self.edit_geometry(|p| {
            p.geo_page_mut(page)?.swipe_threshold = Self::hundredth(t);
            Ok(())
        })
    }

    /// Give a key these dart directions (degrees, any real number; kept in 0 to 360 to a tenth). Mappings keep the
    /// labels of darts that stay (by position in the list); labels of darts cut off the end are dropped and new
    /// darts type nothing.
    pub fn set_darts(&mut self, page: &str, key: &str, angles: &[f64]) -> Result<(), LayoutError> {
        if angles.len() > MAX_SWIPES_PER_KEY {
            return Err(LayoutError::Invalid(format!(
                "a key can have at most {MAX_SWIPES_PER_KEY} darts"
            )));
        }
        let mut list = Vec::new();
        for a in angles {
            let a = Self::finite("a dart direction", *a)?;
            list.push((a.rem_euclid(360.0) * 10.0).round() / 10.0 % 360.0 + 0.0);
        }
        self.edit_geometry(|p| {
            let k = p
                .geo_page_mut(page)?
                .keys
                .iter_mut()
                .find(|k| k.id == key)
                .ok_or_else(|| LayoutError::Invalid("no such key".into()))?;
            k.darts = list.clone();
            for m in p.mappings.values_mut() {
                if let Some(e) = m.pages.get_mut(page).and_then(|e| e.get_mut(key)) {
                    e.darts.resize(list.len(), Label::None);
                }
            }
            Ok(())
        })
    }

    /// A copy under a new id and name, with every mapping (for making a keyboard of one's own from another).
    pub fn copy_as(&self, id: &str, name: &str) -> Result<Package, LayoutError> {
        check_id("the keyboard id", id)?;
        check_name("the keyboard's name", name)?;
        let mut p = self.clone();
        p.id = id.to_string();
        p.name = Some(name.to_string());
        Ok(p)
    }

    /// Rename the keyboard.
    pub fn rename(&mut self, name: &str) -> Result<(), LayoutError> {
        check_name("the keyboard's name", name)?;
        self.name = Some(name.to_string());
        Ok(())
    }

    /// Change what a key types (empty text clears it): `slot` is `None` for the tap, otherwise the
    /// dart's index. See [`Package::set_slot`].
    pub fn set_label(
        &mut self,
        mapping: &str,
        page: &str,
        key: &str,
        slot: Option<usize>,
        text: &str,
    ) -> Result<(), LayoutError> {
        let label = if text.is_empty() {
            Label::None
        } else {
            Label::Text(text.to_string())
        };
        let slot = match slot {
            None => Slot::Tap,
            Some(i) => Slot::Dart(i),
        };
        self.set_slot(mapping, page, key, slot, label)
    }

    /// One mapping as a `thumb-keyboard-mapping` file, to share on its own.
    pub fn mapping_json(&self, id: &str) -> Option<String> {
        let m = self.mappings.get(id)?;
        Some(
            json!({
                "format": "thumb-keyboard-mapping", "version": 1,
                "id": id, "name": m.name,
                "geometry": self.id, "fingerprint": self.fingerprint(),
                "pages": entries_json(&m.pages),
            })
            .to_string(),
        )
    }

    /// The whole package as version 2 JSON, so it can be exported again.
    pub fn to_json(&self) -> String {
        let page = |p: &GeoPage| {
            let mut o = serde_json::Map::new();
            if let Some(n) = &p.name {
                o.insert("name".into(), json!(n));
            }
            o.insert("keyDiameter".into(), json!(p.key_diameter));
            o.insert("swipeThreshold".into(), json!(p.swipe_threshold));
            o.insert(
                "keys".into(),
                Value::Array(
                    p.keys
                        .iter()
                        .map(|k| json!({ "id": k.id, "x": k.x, "y": k.y, "darts": k.darts }))
                        .collect(),
                ),
            );
            Value::Object(o)
        };
        let mut pages = serde_json::Map::new();
        for (n, p) in self.pages() {
            pages.insert(n.to_string(), page(p));
        }
        let mut items = serde_json::Map::new();
        for (id, m) in &self.mappings {
            items.insert(
                id.clone(),
                json!({ "name": m.name, "pages": entries_json(&m.pages) }),
            );
        }
        let mut o = serde_json::Map::new();
        o.insert("format".into(), json!("thumb-keyboard"));
        o.insert("version".into(), json!(2));
        o.insert("id".into(), json!(self.id));
        if let Some(n) = &self.name {
            o.insert("name".into(), json!(n));
        }
        o.insert(
            "geometry".into(),
            json!({
                "screen": { "width": self.screen.width, "height": self.screen.height },
                "keyDiameter": self.base.key_diameter, "swipeThreshold": self.base.swipe_threshold,
                "pages": Value::Object(pages),
            }),
        );
        o.insert(
            "mappings".into(),
            json!({ "default": self.default_mapping, "items": Value::Object(items) }),
        );
        Value::Object(o).to_string()
    }

    /// Check the geometry and every mapping, for the import report. Mapping problems are named
    /// with the mapping they are in.
    pub fn validate(&self) -> ValidationReport {
        let mut r = ValidationReport::default();
        // Problems of the geometry alone repeat for every mapping: report them once, with the default.
        let mut geometry_issues = BTreeSet::new();
        let order: Vec<_> = std::iter::once(&self.default_mapping)
            .chain(self.mappings.keys().filter(|k| **k != self.default_mapping))
            .collect();
        for id in order {
            let m = &self.mappings[id];
            let Ok(layout) = self.layout(Some(id)) else {
                continue;
            };
            let tag = if *id == self.default_mapping {
                String::new()
            } else {
                format!("mapping \"{id}\": ")
            };
            for i in layout.validate().issues {
                if tag.is_empty() {
                    geometry_issues.insert(i.message.clone());
                }
                if tag.is_empty() || !geometry_issues.contains(&i.message) {
                    r.add(i.severity, format!("{tag}{}", i.message));
                }
            }
            let untyped: usize = self
                .pages()
                .iter()
                .map(|(n, p)| {
                    p.keys
                        .iter()
                        .filter(|k| !m.pages.get(*n).is_some_and(|e| e.contains_key(&k.id)))
                        .count()
                })
                .sum();
            if untyped > 0 {
                r.add(
                    Severity::Warning,
                    format!("{tag}{untyped} keys have nothing mapped"),
                );
            }
        }
        r
    }

    /// Every text of more than one character that any mapping enters, sorted, without repeats.
    pub fn entered_texts(&self) -> Vec<String> {
        let mut out = BTreeSet::new();
        for id in self.mappings.keys() {
            if let Ok(l) = self.layout(Some(id)) {
                out.extend(l.entered_texts());
            }
        }
        out.into_iter().collect()
    }
}
