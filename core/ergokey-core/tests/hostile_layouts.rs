//! Layout files are untrusted (decision 0007). Every test here is an attack or an accident that
//! the parser must stop, quickly, with an error and no panic.

use ergokey_core::layout::*;
use std::time::{Duration, Instant};

fn doc(keys: &str) -> String {
    format!(
        r#"{{"format":"thumb-keyboard","version":1,"screen":{{"width":60,"height":130}},
        "keyDiameter":6.6,"swipeThreshold":2.5,"keys":[{keys}]}}"#
    )
}

fn key(tap: &str) -> String {
    // `tap` is inserted as a JSON string, already escaped by the caller.
    format!(r#"{{"x":10,"y":10,"tap":"{tap}"}}"#)
}

/// A JSON `\\uXXXX` escape for a code point, built at run time so the source stays plain ASCII.
fn u(code: u32) -> String {
    format!("\\u{code:04x}")
}

fn rejected(json: &str) -> String {
    match Layout::parse(json) {
        Ok(_) => panic!("hostile layout was accepted"),
        Err(e) => e.to_string(),
    }
}

#[test]
fn a_key_cannot_type_text_that_runs_a_command() {
    // Text followed by a newline, a newline followed by text, and a newline in the middle.
    for t in [
        "ls\\n".to_string(),
        "\\nrm -rf".to_string(),
        "a\\nb".to_string(),
        "\\n\\n".to_string(),
        "\\r\\n".to_string(),
        "x\\r".to_string(),
        u(0x2028),
        u(0x0085),
    ] {
        let e = rejected(&doc(&key(&t)));
        assert!(e.contains("control") || e.contains("invisible"), "{t}: {e}");
    }
}

#[test]
fn a_plain_enter_or_tab_key_is_still_allowed() {
    assert!(Layout::parse(&doc(&key(r"\n"))).is_ok());
    assert!(Layout::parse(&doc(&key(r"\t"))).is_ok());
}

#[test]
fn escape_sequences_and_other_control_characters_are_refused() {
    for code in [0x1b, 0x07, 0x00, 0x7f, 0x08] {
        rejected(&doc(&key(&u(code))));
        rejected(&doc(&key(&format!("a{}", u(code)))));
    }
    rejected(&doc(&key(&format!("{}[2J", u(0x1b)))));
}

#[test]
fn hidden_and_direction_changing_characters_are_refused() {
    for code in [
        0x200b, 0x200d, 0x202e, 0x2066, 0xfeff, 0x00ad, 0x2060, 0xfe0f, 0x061c, 0x3164,
    ] {
        rejected(&doc(&key(&u(code))));
        rejected(&doc(&key(&format!("a{}", u(code)))));
    }
    // A tag character (invisible, used to smuggle text), as a surrogate pair.
    rejected(&doc(&key(&format!("{}{}", u(0xdb40), u(0xdc01)))));
}

#[test]
fn text_length_is_capped_in_characters() {
    assert!(Layout::parse(&doc(&key("12345678"))).is_ok());
    rejected(&doc(&key("123456789")));
    // Eight emoji are eight characters; the cap counts characters, not bytes.
    assert!(Layout::parse(&doc(&key(&"😀".repeat(8)))).is_ok());
    rejected(&doc(&key(&"😀".repeat(9))));
}

#[test]
fn accents_and_dart_labels_follow_the_same_rules() {
    let accent = |m: &str, t: &str| {
        doc(&format!(
            r#"{{"x":10,"y":10,"tap":{{"accent":"{m}","text":"{t}"}}}}"#
        ))
    };
    assert!(Layout::parse(&accent(&u(0x0301), "x")).is_ok());
    rejected(&accent(&u(0x0301), "a\\nb"));
    rejected(&accent(&format!("{}\\n", u(0x0301)), "x"));
    let dart = doc(r#"{"x":10,"y":10,"tap":"a","swipes":[{"angle":90,"label":"echo\n"}]}"#);
    rejected(&dart);
}

#[test]
fn names_cannot_hide_or_overflow() {
    let named = |n: &str| {
        format!(
            r#"{{"format":"thumb-keyboard","version":1,"name":"{n}","screen":{{"width":60,"height":130}},
            "keyDiameter":6.6,"swipeThreshold":2.5,"keys":[{}]}}"#,
            key("a")
        )
    };
    assert!(Layout::parse(&named("My layout")).is_ok());
    rejected(&named(&"x".repeat(33)));
    rejected(&named("line\\nbreak"));
    rejected(&named(&format!("rtl{}evil", u(0x202e))));
}

#[test]
fn files_over_the_size_limit_are_refused_before_parsing() {
    let big = format!("{}{}", doc(&key("a")), " ".repeat(MAX_FILE_BYTES));
    assert!(rejected(&big).contains("larger"));
}

#[test]
fn ten_thousand_keys_are_refused_fast() {
    let keys = vec![r#"{"x":1,"y":1,"tap":"a"}"#; 10_000].join(",");
    let json = doc(&keys);
    assert!(
        json.len() < MAX_FILE_BYTES,
        "the test must hit the key limit, not the size limit"
    );
    let t = Instant::now();
    let e = rejected(&json);
    assert!(e.contains("at most"), "{e}");
    assert!(t.elapsed() < Duration::from_millis(500));
}

#[test]
fn key_layer_and_dart_counts_are_capped() {
    let many = |n: usize| {
        (0..n)
            .map(|i| format!(r#"{{"x":{},"y":{},"tap":"a"}}"#, (i % 10) * 8, (i / 10) * 8))
            .collect::<Vec<_>>()
            .join(",")
    };
    assert!(Layout::parse(&doc(&many(MAX_KEYS_PER_PAGE))).is_ok());
    rejected(&doc(&many(MAX_KEYS_PER_PAGE + 1)));

    let layers = (0..=MAX_LAYERS)
        .map(|i| {
            format!(
                r#""l{i}":{{"keyDiameter":6.6,"swipeThreshold":2.5,"keys":[{}]}}"#,
                key("a")
            )
        })
        .collect::<Vec<_>>()
        .join(",");
    let json = format!(
        r#"{{"format":"thumb-keyboard","version":1,"screen":{{"width":60,"height":130}},
        "keyDiameter":6.6,"swipeThreshold":2.5,"keys":[{}],"layers":{{{layers}}}}}"#,
        key("a")
    );
    assert!(rejected(&json).contains("layers"));

    let darts = (0..=MAX_SWIPES_PER_KEY)
        .map(|i| format!(r#"{{"angle":{},"label":"a"}}"#, i * 40))
        .collect::<Vec<_>>()
        .join(",");
    rejected(&doc(&format!(
        r#"{{"x":10,"y":10,"tap":"a","swipes":[{darts}]}}"#
    )));
}

#[test]
fn positions_sizes_and_numbers_must_be_sane() {
    // Two keys a kilometre apart would make the keyboard cover the screen.
    rejected(&doc(
        r#"{"x":10,"y":10,"tap":"a"},{"x":1000000,"y":10,"tap":"b"}"#,
    ));
    rejected(&doc(r#"{"x":-1000000,"y":10,"tap":"a"}"#));
    let with = |extra: &str| {
        format!(
            r#"{{"format":"thumb-keyboard","version":1,"screen":{{"width":60,"height":130}},{extra},"keys":[{}]}}"#,
            key("a")
        )
    };
    rejected(&with(r#""keyDiameter":1000,"swipeThreshold":2.5"#));
    rejected(&with(r#""keyDiameter":0.01,"swipeThreshold":2.5"#));
    rejected(&with(r#""keyDiameter":6.6,"swipeThreshold":1000"#));
    rejected(&with(r#""keyDiameter":6.6,"swipeThreshold":-1"#));
    // Out-of-range literals fail in the JSON reader, never reaching the maths.
    rejected(&with(r#""keyDiameter":1e999,"swipeThreshold":2.5"#));
    rejected(&doc(r#"{"x":NaN,"y":10,"tap":"a"}"#));
    // A screen the size of a building.
    rejected(&doc(&key("a")).replace(r#""width":60"#, r#""width":100000"#));
    rejected(&doc(&key("a")).replace(r#""height":130"#, r#""height":0"#));
}

#[test]
fn deeply_nested_json_is_an_error_not_a_crash() {
    let nested = format!("{}{}", "[".repeat(100_000), "]".repeat(100_000));
    rejected(&nested);
    let in_field = format!(r#"{{"format":"thumb-keyboard","version":1,"name":{nested}}}"#);
    rejected(&in_field);
}

#[test]
fn validation_cost_and_report_size_are_bounded() {
    // The most keys a page allows, all on one spot: every pair overlaps.
    let keys = vec![r#"{"x":10,"y":10,"tap":"a"}"#; MAX_KEYS_PER_PAGE].join(",");
    let l = Layout::parse(&doc(&keys)).unwrap();
    let t = Instant::now();
    let report = l.validate();
    assert!(t.elapsed() < Duration::from_secs(1));
    assert!(report.has_errors());
    assert!(report.issues.len() <= MAX_ISSUES);
}

#[test]
fn the_import_report_can_list_what_a_layout_types() {
    let l = Layout::parse(&doc(&format!(
        "{},{}",
        key("hello"),
        r#"{"x":30,"y":10,"tap":"a"}"#
    )))
    .unwrap();
    assert_eq!(l.entered_texts(), vec!["hello".to_string()]);
}

#[test]
fn the_bundled_layouts_obey_the_limits() {
    // If a limit is tightened below what we ship, this fails instead of the app at startup.
    for f in ["QWERTY.json", "12-key.json"] {
        let path = format!("{}/../../layouts/{f}", env!("CARGO_MANIFEST_DIR"));
        let text = std::fs::read_to_string(path).unwrap();
        assert!(text.len() < MAX_FILE_BYTES / 4);
        Layout::parse(&text).unwrap();
    }
}
