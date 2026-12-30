//! The user's fit: a similarity transform from the layout's anchor frame to the
//! device frame (see docs/architecture.md, "Fit transform").
//!
//! Anchor frame: layout millimetres relative to the bottom-right corner of the
//! reference screen, `r = (x - screen.width, y)`. Device frame: millimetres from
//! the bottom-right corner of the physical display, y up.
//!
//! `d = scale * R(rotation) * r + offset`

use crate::layout::Screen;

/// Scale limits keep keys usable and the editor sane.
pub const MIN_SCALE: f64 = 0.5;
pub const MAX_SCALE: f64 = 2.0;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Transform {
    pub scale: f64,
    /// Counter-clockwise, degrees.
    pub rotation_deg: f64,
    /// Device-frame offset in millimetres.
    pub offset: (f64, f64),
}

impl Default for Transform {
    fn default() -> Self {
        Transform {
            scale: 1.0,
            rotation_deg: 0.0,
            offset: (0.0, 0.0),
        }
    }
}

/// Which thumb the keyboard is set up for.
///
/// Right-handed layouts are anchored to the bottom-right corner. Left-handed use
/// mirrors the layout (`x -> screen.width - x`, angle `a -> 180 - a`, done by the
/// layout module) and anchors it to the bottom-left corner, with the device frame
/// origin there too. The transform maths is identical for both.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Hand {
    Right,
    Left,
}

/// Layout coordinates to anchor-frame coordinates. For the left hand, pass the
/// coordinates of the already mirrored layout.
pub fn to_anchor(screen: &Screen, hand: Hand, x: f64, y: f64) -> (f64, f64) {
    match hand {
        Hand::Right => (x - screen.width, y),
        Hand::Left => (x, y),
    }
}

/// Anchor-frame coordinates back to layout coordinates.
pub fn from_anchor(screen: &Screen, hand: Hand, r: (f64, f64)) -> (f64, f64) {
    match hand {
        Hand::Right => (r.0 + screen.width, r.1),
        Hand::Left => r,
    }
}

impl Transform {
    /// Anchor frame to device frame.
    pub fn to_device(&self, r: (f64, f64)) -> (f64, f64) {
        let (s, c) = self.rotation_deg.to_radians().sin_cos();
        (
            self.scale * (c * r.0 - s * r.1) + self.offset.0,
            self.scale * (s * r.0 + c * r.1) + self.offset.1,
        )
    }

    /// Device frame back to the anchor frame.
    pub fn to_anchor(&self, d: (f64, f64)) -> (f64, f64) {
        let (s, c) = self.rotation_deg.to_radians().sin_cos();
        let (px, py) = (
            (d.0 - self.offset.0) / self.scale,
            (d.1 - self.offset.1) / self.scale,
        );
        (c * px + s * py, -s * px + c * py)
    }

    /// A direction (degrees) in the layout frame as drawn on the device.
    pub fn angle_to_device(&self, deg: f64) -> f64 {
        let a = (deg + self.rotation_deg).rem_euclid(360.0);
        if a >= 360.0 {
            0.0
        } else {
            a
        }
    }

    /// Length in device millimetres converted to layout millimetres.
    pub fn length_to_layout(&self, mm: f64) -> f64 {
        mm / self.scale
    }

    /// Clamp scale to the allowed range; a non-finite or non-positive scale
    /// becomes 1. Offsets are not clamped here: that needs the screen and layout
    /// size, which the shell supplies. Returns the corrected transform.
    pub fn clamped(mut self) -> Transform {
        self.scale = if self.scale.is_finite() && self.scale > 0.0 {
            self.scale.clamp(MIN_SCALE, MAX_SCALE)
        } else {
            1.0
        };
        self
    }

    /// The transform that rotates by `rotation_deg` about the pivot `p` (given in
    /// the anchor frame) while leaving `p` where it currently appears on the device.
    ///
    /// The UI offers a corner pivot (the anchor origin) and a keyboard-centre pivot;
    /// only the resulting offset is stored.
    pub fn rotated_about(&self, p: (f64, f64), rotation_deg: f64) -> Transform {
        let before = self.to_device(p);
        let mut t = *self;
        t.rotation_deg = rotation_deg;
        let after = t.to_device(p);
        t.offset = (
            t.offset.0 + before.0 - after.0,
            t.offset.1 + before.1 - after.1,
        );
        t
    }

    /// Like [`rotated_about`](Self::rotated_about) for scale.
    pub fn scaled_about(&self, p: (f64, f64), scale: f64) -> Transform {
        let before = self.to_device(p);
        let mut t = *self;
        t.scale = scale;
        t = t.clamped();
        let after = t.to_device(p);
        t.offset = (
            t.offset.0 + before.0 - after.0,
            t.offset.1 + before.1 - after.1,
        );
        t
    }
}
