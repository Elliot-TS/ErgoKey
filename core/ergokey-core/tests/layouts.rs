use ergokey_core::layout::*;

fn load(name: &str) -> Layout {
    let path = format!("{}/../../layouts/{name}", env!("CARGO_MANIFEST_DIR"));
    let text = std::fs::read_to_string(path).unwrap();
    Layout::parse(&text).unwrap()
}

#[test]
fn bundled_layouts_parse_and_have_no_errors() {
    for f in ["QWERTY.json", "12-key.json"] {
        let l = load(f);
        let report = l.validate();
        assert!(!report.has_errors(), "{f}: {:?}", report.issues);
    }
}

#[test]
fn qwerty_has_a_numeric_layer_with_all_digits() {
    let l = load("QWERTY.json");
    let num = l.layers.get("numeric").expect("numeric layer");
    for d in '0'..='9' {
        assert!(
            num.keys.iter().any(|k| k.tap == Label::Text(d.to_string())),
            "digit {d} missing"
        );
    }
}

#[test]
fn tapping_a_key_centre_hits_it() {
    let l = load("QWERTY.json");
    let k = &l.base.keys[0];
    assert_eq!(l.base.hit(k.x, k.y), Some(0));
    assert_eq!(l.base.hit(k.x + 100.0, k.y), None);
}

#[test]
fn hit_picks_the_nearest_key() {
    let l = load("QWERTY.json");
    let a = &l.base.keys[0];
    let i = l.base.hit(a.x + 0.5, a.y).unwrap();
    assert_eq!(i, 0);
}

#[test]
fn dart_resolves_by_nearest_angle_and_empty_slot_types_nothing() {
    let l = load("12-key.json");
    let a = l
        .base
        .keys
        .iter()
        .position(|k| k.tap == Label::Text("a".into()))
        .unwrap();
    // a's first flick is m at 24.9 degrees.
    let (dx, dy) = (
        8.0 * 24.9f64.to_radians().cos(),
        8.0 * 24.9f64.to_radians().sin(),
    );
    assert_eq!(l.base.resolve(a, dx, dy), Some(&Label::Text("m".into())));
    // A short move is still a tap.
    assert_eq!(l.base.resolve(a, 1.0, 0.5), Some(&Label::Text("a".into())));
    // s's flick at 253.9 degrees is empty.
    let s = l
        .base
        .keys
        .iter()
        .position(|k| k.tap == Label::Text("s".into()))
        .unwrap();
    let (dx, dy) = (
        8.0 * 253.9f64.to_radians().cos(),
        8.0 * 253.9f64.to_radians().sin(),
    );
    assert_eq!(l.base.resolve(s, dx, dy), Some(&Label::None));
}

#[test]
fn shift_flicks_up_into_numeric_layer() {
    let l = load("QWERTY.json");
    let shift = l
        .base
        .keys
        .iter()
        .position(|k| k.tap == Label::Action(Action::Shift))
        .unwrap();
    assert_eq!(
        l.base.resolve(shift, 0.0, 6.0),
        Some(&Label::Action(Action::Layer("numeric".into())))
    );
    assert_eq!(
        l.base.resolve(shift, 0.0, 0.0),
        Some(&Label::Action(Action::Shift))
    );
}

#[test]
fn rejects_bad_input_with_a_reason() {
    assert!(matches!(Layout::parse("nope"), Err(LayoutError::Json(_))));
    assert!(matches!(
        Layout::parse(
            r#"{"format":"x","version":1,"screen":{"width":1,"height":1},"keyDiameter":8,"swipeThreshold":3,"keys":[]}"#
        ),
        Err(LayoutError::WrongFormat(_))
    ));
    assert!(matches!(
        Layout::parse(
            r#"{"format":"thumb-keyboard","version":2,"screen":{"width":1,"height":1},"keyDiameter":8,"swipeThreshold":3,"keys":[]}"#
        ),
        Err(LayoutError::UnsupportedVersion(2))
    ));
    let bad_action = r#"{"format":"thumb-keyboard","version":1,"screen":{"width":70,"height":155},"keyDiameter":8,"swipeThreshold":3,"keys":[{"x":1,"y":1,"tap":{"action":"explode"}}]}"#;
    assert!(matches!(
        Layout::parse(bad_action),
        Err(LayoutError::Invalid(_))
    ));
}

#[test]
fn validation_flags_overlap_and_dead_end_layers() {
    let json = r#"{"format":"thumb-keyboard","version":1,"screen":{"width":70,"height":155},"keyDiameter":8,"swipeThreshold":3,
      "keys":[{"x":10,"y":10,"tap":"a"},{"x":12,"y":10,"tap":"b"}],
      "layers":{"n":{"keyDiameter":8,"swipeThreshold":3,"keys":[{"x":10,"y":10,"tap":"1"}]}}}"#;
    let r = Layout::parse(json).unwrap().validate();
    assert!(r.has_errors());
    assert!(r.issues.iter().any(|i| i.message.contains("overlap")));
    assert!(r.issues.iter().any(|i| i.message.contains("no way back")));
}

#[test]
fn resolve_is_safe_on_odd_input() {
    let l = load("12-key.json");
    assert_eq!(l.base.resolve(999, 5.0, 5.0), None);
    let tap = &l.base.keys[0].tap;
    assert_eq!(l.base.resolve(0, f64::NAN, 5.0), Some(tap));
    assert_eq!(l.base.resolve(0, 0.0, 0.0), Some(tap));
}

#[test]
fn layer_names_are_kept_and_odd_versions_report_cleanly() {
    let l = load("QWERTY.json");
    assert_eq!(l.layers["numeric"].name.as_deref(), Some("123"));
    assert!(matches!(
        Layout::parse(
            r#"{"format":"thumb-keyboard","version":-1,"screen":{"width":1,"height":1},"keyDiameter":8,"swipeThreshold":3,"keys":[]}"#
        ),
        Err(LayoutError::UnsupportedVersion(-1))
    ));
}
