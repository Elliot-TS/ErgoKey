use ergokey_core::layout::Screen;
use ergokey_core::transform::*;

/// Small deterministic generator so tests need no extra crates.
struct Lcg(u64);
impl Lcg {
    fn next(&mut self) -> f64 {
        self.0 = self
            .0
            .wrapping_mul(6364136223846793005)
            .wrapping_add(1442695040888963407);
        ((self.0 >> 11) as f64) / ((1u64 << 53) as f64)
    }
    fn range(&mut self, a: f64, b: f64) -> f64 {
        a + (b - a) * self.next()
    }
}

fn close(a: (f64, f64), b: (f64, f64)) -> bool {
    (a.0 - b.0).abs() < 1e-9 && (a.1 - b.1).abs() < 1e-9
}

#[test]
fn identity_leaves_points_alone() {
    let t = Transform::default();
    assert!(close(t.to_device((-12.0, 30.0)), (-12.0, 30.0)));
}

#[test]
fn round_trip_for_random_transforms() {
    let mut g = Lcg(7);
    for _ in 0..1000 {
        let t = Transform {
            scale: g.range(MIN_SCALE, MAX_SCALE),
            rotation_deg: g.range(-180.0, 180.0),
            offset: (g.range(-30.0, 30.0), g.range(-30.0, 30.0)),
        };
        let p = (g.range(-70.0, 0.0), g.range(0.0, 155.0));
        assert!(close(t.to_anchor(t.to_device(p)), p), "{t:?} {p:?}");
    }
}

#[test]
fn anchor_conversion_round_trips() {
    let s = Screen {
        width: 70.0,
        height: 155.0,
    };
    let r = to_anchor(&s, Hand::Right, 59.32, 78.67);
    assert!(r.0 <= 0.0);
    assert!(close(from_anchor(&s, Hand::Right, r), (59.32, 78.67)));
    let l = to_anchor(&s, Hand::Left, 10.0, 20.0);
    assert!(close(from_anchor(&s, Hand::Left, l), (10.0, 20.0)));
}

#[test]
fn rotation_about_a_pivot_keeps_the_pivot_fixed() {
    let mut g = Lcg(11);
    for _ in 0..200 {
        let t = Transform {
            scale: g.range(MIN_SCALE, MAX_SCALE),
            rotation_deg: g.range(-90.0, 90.0),
            offset: (g.range(-20.0, 20.0), g.range(-20.0, 20.0)),
        };
        let pivot = (g.range(-60.0, 0.0), g.range(0.0, 150.0));
        let t2 = t.rotated_about(pivot, g.range(-90.0, 90.0));
        assert!(close(t.to_device(pivot), t2.to_device(pivot)));
        let t3 = t.scaled_about(pivot, g.range(MIN_SCALE, MAX_SCALE));
        assert!(close(t.to_device(pivot), t3.to_device(pivot)));
    }
}

#[test]
fn corner_pivot_rotation_changes_nothing_but_rotation() {
    let t = Transform {
        scale: 1.2,
        rotation_deg: 5.0,
        offset: (3.0, -2.0),
    };
    let t2 = t.rotated_about((0.0, 0.0), 40.0);
    assert!(close(t2.offset, t.offset));
}

#[test]
fn angles_rotate_with_the_keyboard_and_lengths_scale() {
    let t = Transform {
        scale: 2.0,
        rotation_deg: 30.0,
        offset: (0.0, 0.0),
    };
    assert!((t.angle_to_device(350.0) - 20.0).abs() < 1e-9);
    assert!((t.length_to_layout(6.0) - 3.0).abs() < 1e-9);
}

#[test]
fn clamping_limits_scale() {
    let t = Transform {
        scale: 9.0,
        ..Transform::default()
    }
    .clamped();
    assert_eq!(t.scale, MAX_SCALE);
}

#[test]
fn rotation_is_counter_clockwise_with_y_up() {
    let t = Transform {
        rotation_deg: 90.0,
        ..Transform::default()
    };
    assert!(close(t.to_device((1.0, 0.0)), (0.0, 1.0)));
}

#[test]
fn bad_scales_are_repaired() {
    for bad in [0.0, -1.0, f64::NAN, f64::INFINITY] {
        let t = Transform {
            scale: bad,
            ..Transform::default()
        }
        .clamped();
        assert_eq!(t.scale, 1.0);
    }
    let t = Transform::default().scaled_about((0.0, 0.0), 0.0);
    assert_eq!(t.scale, 1.0);
}

#[test]
fn angles_stay_in_range() {
    let t = Transform {
        rotation_deg: -1e-20,
        ..Transform::default()
    };
    let a = t.angle_to_device(0.0);
    assert!((0.0..360.0).contains(&a));
    let t = Transform {
        rotation_deg: 30.0,
        ..Transform::default()
    };
    assert!((t.angle_to_device(-100.0) - 290.0).abs() < 1e-9);
}
