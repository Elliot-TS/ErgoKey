//! Platform-free core of the ErgoKey keyboard.
//!
//! No module here may depend on Android or iOS APIs; all input is passed in.

pub mod decoder;
pub mod gesture;
pub mod layout;
pub mod lexicon;
pub mod package;
pub mod transform;

/// Crate version, for diagnostics in the shells.
pub fn version() -> &'static str {
    env!("CARGO_PKG_VERSION")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_is_not_empty() {
        assert!(!version().is_empty());
    }
}
