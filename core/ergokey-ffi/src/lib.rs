//! Thin FFI layer over `ergokey-core`. No logic lives here: it converts types
//! and forwards calls, so Kotlin and Swift shells share one implementation.

use ergokey_core::layout::{Action, Label, Layout, Page};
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

#[derive(Debug, Clone, uniffi::Record)]
pub struct KeyView {
    pub x: f64,
    pub y: f64,
    /// Short text to draw on the key.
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

#[derive(uniffi::Object)]
pub struct Engine {
    layout: Layout,
}

#[uniffi::export]
impl Engine {
    /// Parse and validate a layout. Layouts with validation errors are refused.
    #[uniffi::constructor]
    pub fn new(layout_json: String) -> Result<Arc<Engine>, EngineError> {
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
        Ok(Arc::new(Engine { layout }))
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
        Engine::new(std::fs::read_to_string(p).unwrap()).unwrap()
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
        assert_eq!(e.screen_mm(), vec![52.5, 116.25]);
        let r = e.y_range_mm();
        assert!(r[0] < r[1] && r[0] > 0.0);
    }

    #[test]
    fn bad_layout_is_an_error_not_a_panic() {
        assert!(Engine::new("{}".into()).is_err());
        assert_eq!(
            qwerty().resolve("base".into(), -1, 0.0, 0.0),
            Output::Nothing
        );
    }
}
