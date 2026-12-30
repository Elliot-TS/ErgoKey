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

fn centres() -> Vec<(f64, f64)> {
    // A rough QWERTY-like block in the anchor frame (bottom-right origin).
    (0..30)
        .map(|i| {
            (
                -(f64::from(i % 10) * 6.0 + 4.0),
                f64::from(i / 10) * 7.0 + 4.0,
            )
        })
        .collect()
}

fn area_right() -> Area {
    Area {
        min_x: -71.0,
        max_x: 0.0,
        min_y: 0.0,
        max_y: 150.0,
    }
}

#[test]
fn matrices_agree_with_the_point_functions() {
    let mut g = Lcg(11);
    for _ in 0..500 {
        let t = Transform {
            scale: g.range(MIN_SCALE, MAX_SCALE),
            rotation_deg: g.range(-90.0, 90.0),
            offset: (g.range(-30.0, 30.0), g.range(-30.0, 30.0)),
        };
        let p = (g.range(-70.0, 0.0), g.range(0.0, 155.0));
        let m = t.matrix();
        let d = (
            m[0] * p.0 + m[2] * p.1 + m[4],
            m[1] * p.0 + m[3] * p.1 + m[5],
        );
        assert!(close(d, t.to_device(p)));
        let i = t.inverse_matrix();
        let back = (
            i[0] * d.0 + i[2] * d.1 + i[4],
            i[1] * d.0 + i[3] * d.1 + i[5],
        );
        assert!(close(back, p), "{t:?}");
    }
}

#[test]
fn fitted_keeps_every_key_inside_and_is_idempotent() {
    let mut g = Lcg(5);
    let cs = centres();
    let area = area_right();
    for _ in 0..1000 {
        let t = Transform {
            scale: g.range(0.2, 3.0),
            rotation_deg: g.range(-400.0, 400.0),
            offset: (g.range(-200.0, 200.0), g.range(-200.0, 200.0)),
        };
        let f = t.fitted(&cs, 6.64, area);
        assert!(
            f.scale >= MIN_SCALE - 1e-9 && f.scale <= MAX_SCALE + 1e-9,
            "{f:?}"
        );
        assert!(f.rotation_deg.abs() <= MAX_ROTATION_DEG + 1e-9);
        assert!(f.scale * 6.64 >= MIN_KEY_MM - 1e-9, "keys too small {f:?}");
        let r = f.scale * 6.64 / 2.0;
        for &c in &cs {
            let d = f.to_device(c);
            assert!(
                d.0 - r >= area.min_x - 1e-6 && d.0 + r <= area.max_x + 1e-6,
                "{f:?} {d:?}"
            );
            assert!(
                d.1 - r >= area.min_y - 1e-6 && d.1 + r <= area.max_y + 1e-6,
                "{f:?} {d:?}"
            );
        }
        let again = f.fitted(&cs, 6.64, area);
        assert!(
            (again.scale - f.scale).abs() < 1e-9 && close(again.offset, f.offset),
            "{f:?} {again:?}"
        );
    }
}

#[test]
fn fitted_survives_non_finite_input_and_empty_layouts() {
    let cs = centres();
    for bad in [f64::NAN, f64::INFINITY, f64::NEG_INFINITY] {
        let t = Transform {
            scale: bad,
            rotation_deg: bad,
            offset: (bad, bad),
        };
        let f = t.fitted(&cs, 6.64, area_right());
        assert!(f.scale.is_finite() && f.rotation_deg.is_finite() && f.offset.0.is_finite());
    }
    let f = Transform::default().fitted(&[], 6.64, area_right());
    assert_eq!(f, Transform::default());
    let f = Transform::default().fitted(&cs, 0.0, area_right());
    assert!(f.scale.is_finite());
}

#[test]
fn an_untouched_fit_that_already_fits_is_unchanged() {
    let cs = centres();
    let t = Transform {
        scale: 1.0,
        rotation_deg: 0.0,
        offset: (-1.0, 1.0),
    };
    let f = t.fitted(&cs, 6.64, area_right());
    assert_eq!(f, t);
}

#[test]
fn translated_moves_every_point_by_the_same_amount() {
    let t = Transform {
        scale: 1.3,
        rotation_deg: 20.0,
        offset: (2.0, 3.0),
    };
    let m = t.translated((5.0, -4.0));
    let p = (-20.0, 40.0);
    let (a, b) = (t.to_device(p), m.to_device(p));
    assert!(close((b.0 - a.0, b.1 - a.1), (5.0, -4.0)));
}

#[test]
fn keys_wider_than_the_area_overflow_evenly_not_on_one_side() {
    let cs = centres();
    let narrow = Area {
        min_x: -20.0,
        max_x: 0.0,
        min_y: 0.0,
        max_y: 150.0,
    };
    let f = Transform::default().fitted(&cs, 6.64, narrow);
    let r = f.scale * 6.64 / 2.0;
    let (mut lo, mut hi) = (f64::MAX, f64::MIN);
    for &c in &cs {
        let d = f.to_device(c);
        lo = lo.min(d.0 - r);
        hi = hi.max(d.0 + r);
    }
    assert!(
        ((lo - narrow.min_x) - (narrow.max_x - hi)).abs() < 1e-6,
        "{lo} {hi}"
    );
}
