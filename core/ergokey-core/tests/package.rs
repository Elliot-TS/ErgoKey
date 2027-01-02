use ergokey_core::layout::*;
use ergokey_core::package::*;

fn bundled(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/../../layouts/{name}",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap()
}

const V2: &str = r#"{
  "format":"thumb-keyboard","version":2,"id":"mini","name":"Mini",
  "geometry":{"screen":{"width":60,"height":130},"keyDiameter":8,"swipeThreshold":3,
    "pages":{
      "base":{"keys":[{"id":"a1","x":10,"y":10,"darts":[90,270]},{"id":"a2","x":30,"y":10,"darts":[]}]},
      "num":{"name":"123","keys":[{"id":"n1","x":10,"y":10},{"id":"n2","x":30,"y":10}]}}},
  "mappings":{"default":"abc","items":{
    "abc":{"name":"ABC","pages":{"base":{"a1":{"tap":"a","darts":["A",null]},"a2":{"tap":"b"}},
                                  "num":{"n1":{"tap":"1"},"n2":{"tap":{"action":"layer","layer":"base"}}}}},
    "xyz":{"name":"XYZ","pages":{"base":{"a1":{"tap":"x"},"a2":{"tap":"y"}},
                                  "num":{"n1":{"tap":"7"},"n2":{"tap":{"action":"layer","layer":"base"}}}}}}}
}"#;

#[test]
fn every_v1_layout_converts_and_gives_the_same_layout_back() {
    for f in ["QWERTY.json", "12-key.json"] {
        let text = bundled(f);
        let l = Layout::parse(&text).unwrap();
        let pkg = Package::parse(&text).unwrap();
        assert_eq!(pkg.layout(None).unwrap(), l, "{f}");
        assert!(!pkg.validate().has_errors(), "{f}");
        // exporting and reading again keeps everything
        let again = Package::parse(&pkg.to_json()).unwrap();
        assert_eq!(again.layout(None).unwrap(), l, "{f} round trip");
        assert_eq!(again.fingerprint(), pkg.fingerprint());
    }
}

#[test]
fn v1_key_ids_are_unique_and_stable() {
    let pkg = Package::parse(&bundled("QWERTY.json")).unwrap();
    let mut seen = std::collections::BTreeSet::new();
    for (_, p) in
        std::iter::once(("base", &pkg.base)).chain(pkg.layers.iter().map(|(n, p)| (n.as_str(), p)))
    {
        for k in &p.keys {
            assert!(valid_id(&k.id));
            assert!(seen.insert(k.id.clone()), "duplicate {}", k.id);
        }
    }
    assert_eq!(
        Package::parse(&bundled("QWERTY.json"))
            .unwrap()
            .fingerprint(),
        pkg.fingerprint()
    );
}

#[test]
fn a_v2_package_reads_and_layout_parse_accepts_it() {
    let pkg = Package::parse(V2).unwrap();
    assert_eq!(pkg.mappings.len(), 2);
    let l = pkg.layout(None).unwrap();
    assert_eq!(l.base.keys[0].tap, Label::Text("a".into()));
    assert_eq!(l.base.keys[0].swipes[0].label, Label::Text("A".into()));
    assert_eq!(l.base.keys[0].swipes[1].label, Label::None);
    let x = pkg.layout(Some("xyz")).unwrap();
    assert_eq!(x.base.keys[0].tap, Label::Text("x".into()));
    // same geometry in both
    assert_eq!(l.base.keys[0].x, x.base.keys[0].x);
    assert_eq!(Layout::parse(V2).unwrap(), l);
    assert!(!pkg.validate().has_errors());
}

#[test]
fn mappings_travel_alone_only_to_the_same_keyboard() {
    let mut pkg = Package::parse(V2).unwrap();
    let file = pkg.mapping_json("xyz").unwrap();
    pkg.mappings.remove("xyz");
    assert_eq!(pkg.add_mapping(&file).unwrap(), "xyz");
    // twice is refused
    assert!(pkg.add_mapping(&file).is_err());
    // another keyboard is refused
    let mut other = Package::parse(&bundled("12-key.json")).unwrap();
    assert!(other.add_mapping(&file).is_err());
    // a changed fingerprint is refused
    let forged = file.replace(&pkg.fingerprint(), "0000000000000000");
    pkg.mappings.remove("xyz");
    assert!(pkg.add_mapping(&forged).is_err());
}

#[test]
fn hostile_packages_are_refused() {
    let bad = |from: &str, to: &str| {
        let t = V2.replace(from, to);
        assert!(Package::parse(&t).is_err(), "accepted {to}");
        assert!(Layout::parse(&t).is_err(), "layout accepted {to}");
    };
    bad(r#""id":"a1""#, r#""id":"a2""#); // duplicate key id
    bad(r#""id":"a1""#, r#""id":"../x""#); // path-like id
    bad(r#""id":"a1""#, r#""id":"""#); // empty id
    bad(r#""tap":"a""#, r#""tap":"a\nrm -rf""#); // newline after characters
    bad(r#""tap":"a""#, r#""tap":"abcdefghi""#); // too long
    bad(r#""tap":"a""#, "\"tap\":\"\\u202e\""); // direction override
    bad(r#""default":"abc""#, r#""default":"nope""#);
    bad(r#""a1":{"tap":"x"}"#, r#""zz":{"tap":"x"}"#); // unknown key id in mapping
    bad(r#""keyDiameter":8"#, r#""keyDiameter":0.1"#);
    bad(
        r#""x":10,"y":10,"darts":[90,270]"#,
        r#""x":1e999,"y":10,"darts":[90,270]"#,
    );
    bad(r#""darts":["A",null]"#, r#""darts":["A",null,"B"]"#); // more labels than darts
    bad(r#""name":"ABC""#, "\"name\":\"A\\u200bBC\""); // hidden char in a name
    bad(r#""base":{"keys""#, r#""bse":{"keys""#); // no base page
}

#[test]
fn size_and_count_limits_hold() {
    let huge = format!("{}{}", &V2[..V2.len() - 1], " ".repeat(MAX_FILE_BYTES));
    assert!(Package::parse(&huge).is_err());
    // too many mappings
    let mut items = String::new();
    for i in 0..=MAX_MAPPINGS {
        if i > 0 {
            items.push(',');
        }
        items.push_str(&format!(r#""m{i}":{{"name":"M","pages":{{}}}}"#));
    }
    let t = format!(
        r#"{{"format":"thumb-keyboard","version":2,"id":"x","geometry":{{"screen":{{"width":60,"height":130}},"keyDiameter":8,"swipeThreshold":3,"pages":{{"base":{{"keys":[{{"id":"k","x":1,"y":1}}]}}}}}},"mappings":{{"default":"m0","items":{{{items}}}}}}}"#
    );
    assert!(Package::parse(&t).is_err());
    // too many keys on one page
    let keys: Vec<String> = (0..=MAX_KEYS_PER_PAGE)
        .map(|i| format!(r#"{{"id":"k{i}","x":{},"y":1}}"#, i * 10))
        .collect();
    let t = format!(
        r#"{{"format":"thumb-keyboard","version":2,"id":"x","geometry":{{"screen":{{"width":60,"height":130}},"keyDiameter":8,"swipeThreshold":3,"pages":{{"base":{{"keys":[{}]}}}}}},"mappings":{{"default":"m","items":{{"m":{{"name":"M","pages":{{}}}}}}}}}}"#,
        keys.join(",")
    );
    assert!(Package::parse(&t).is_err());
}

#[test]
fn validation_names_the_mapping_and_flags_untyped_keys() {
    let t = V2.replace(r#""a2":{"tap":"y"}"#, r#""a3":{"tap":"y"}"#);
    // a3 does not exist: refused at parse
    assert!(Package::parse(&t).is_err());
    let t = V2.replace(r#","a2":{"tap":"y"}"#, "");
    let pkg = Package::parse(&t).unwrap();
    let r = pkg.validate();
    assert!(r
        .issues
        .iter()
        .any(|i| i.message.contains("mapping \"xyz\"") && i.message.contains("nothing mapped")));
}

#[test]
fn entered_texts_cover_every_mapping() {
    let t = V2.replace(r#""tap":"y""#, r#""tap":"yes""#);
    let pkg = Package::parse(&t).unwrap();
    assert_eq!(pkg.entered_texts(), vec!["yes".to_string()]);
}

#[test]
fn messages_never_carry_hidden_text() {
    let mut pkg = Package::parse(V2).unwrap();
    let file = pkg.mapping_json("xyz").unwrap();
    pkg.mappings.remove("xyz");
    let evil = file.replace(r#""a1""#, "\"\\u202e\\u200bA1\"");
    let e = pkg.add_mapping(&evil).unwrap_err().to_string();
    assert!(e.is_ascii(), "{e}");
}

#[test]
fn fingerprint_notices_dart_changes_and_v1_keyboards_differ() {
    let a = Package::parse(V2).unwrap();
    let b = Package::parse(&V2.replace("[90,270]", "[270,90]")).unwrap();
    assert_ne!(a.fingerprint(), b.fingerprint());
    let q = Package::parse(&bundled("QWERTY.json")).unwrap();
    let k = Package::parse(&bundled("12-key.json")).unwrap();
    assert_ne!(q.id, k.id);
}

#[test]
fn a_package_with_several_mappings_and_layers_round_trips() {
    let pkg = Package::parse(V2).unwrap();
    let again = Package::parse(&pkg.to_json()).unwrap();
    assert_eq!(again, pkg);
}

#[test]
fn deeply_nested_json_is_refused_without_a_crash() {
    let t = format!("{}{}", "[".repeat(5000), "]".repeat(5000));
    assert!(Package::parse(&t).is_err());
}

#[test]
fn editing_a_copy_changes_only_the_copy() {
    let mut pkg = Package::parse(V2).unwrap();
    pkg.duplicate_mapping("abc", "mine", "Mine").unwrap();
    pkg.set_label("mine", "base", "a1", None, "q").unwrap();
    pkg.set_label("mine", "base", "a1", Some(1), "Z").unwrap();
    let mine = pkg.layout(Some("mine")).unwrap();
    assert_eq!(mine.base.keys[0].tap, Label::Text("q".into()));
    assert_eq!(mine.base.keys[0].swipes[1].label, Label::Text("Z".into()));
    assert_eq!(
        pkg.layout(Some("abc")).unwrap().base.keys[0].tap,
        Label::Text("a".into())
    );
    // shape untouched, fingerprint untouched, and the copy travels as a mapping file
    let fp = pkg.fingerprint();
    let file = pkg.mapping_json("mine").unwrap();
    let mut fresh = Package::parse(V2).unwrap();
    assert_eq!(fresh.fingerprint(), fp);
    assert_eq!(fresh.add_mapping(&file).unwrap(), "mine");
    assert_eq!(fresh.layout(Some("mine")).unwrap(), mine);
    assert!(!pkg.validate().has_errors());
}

#[test]
fn hostile_edits_are_refused() {
    let mut pkg = Package::parse(V2).unwrap();
    for bad in [
        "a\nrm -rf",
        "abcdefghi",
        "\u{202e}x",
        "\u{200b}",
        "a\u{0}b",
        "\u{1b}[2J",
    ] {
        assert!(
            pkg.set_label("abc", "base", "a1", None, bad).is_err(),
            "{bad:?}"
        );
    }
    // a lone newline is a plain Enter and is fine
    assert!(pkg.set_label("abc", "base", "a1", None, "\n").is_ok());
    assert!(pkg.set_label("abc", "base", "zz", None, "x").is_err());
    assert!(pkg.set_label("abc", "nope", "a1", None, "x").is_err());
    assert!(pkg.set_label("abc", "base", "a1", Some(5), "x").is_err());
    assert!(pkg.set_label("nope", "base", "a1", None, "x").is_err());
    // the way back from the numeric layer cannot be overwritten
    assert!(pkg.set_label("abc", "num", "n2", None, "x").is_err());
    // limits on copies and ids
    assert!(pkg.duplicate_mapping("abc", "../x", "X").is_err());
    assert!(pkg.duplicate_mapping("abc", "abc", "X").is_err());
    for i in 0..MAX_MAPPINGS {
        let _ = pkg.duplicate_mapping("abc", &format!("c{i}"), "C");
    }
    assert!(pkg.mappings.len() <= MAX_MAPPINGS);
    assert!(pkg.remove_mapping("abc").is_err()); // the default stays
}

#[test]
fn any_slot_can_be_given_text_an_action_or_nothing() {
    let mut pkg = Package::parse(V2).unwrap();
    pkg.duplicate_mapping("abc", "mine", "Mine").unwrap();
    let key = |pkg: &Package| pkg.layout(Some("mine")).unwrap().base.keys[0].clone();
    pkg.set_slot(
        "mine",
        "base",
        "a1",
        Slot::Tap,
        Label::Action(Action::Backspace),
    )
    .unwrap();
    assert_eq!(key(&pkg).tap, Label::Action(Action::Backspace));
    pkg.set_slot("mine", "base", "a1", Slot::Tap, Label::Action(Action::Menu))
        .unwrap();
    assert_eq!(key(&pkg).tap, Label::Action(Action::Menu));
    // the default long press of a plain key is nothing, and of a space key the menu
    assert_eq!(key(&pkg).hold_label(), Label::None);
    pkg.set_slot(
        "mine",
        "base",
        "a1",
        Slot::Hold,
        Label::Action(Action::Shift),
    )
    .unwrap();
    assert_eq!(key(&pkg).hold_label(), Label::Action(Action::Shift));
    pkg.set_slot("mine", "base", "a1", Slot::Hold, Label::None)
        .unwrap();
    assert_eq!(key(&pkg).hold, Some(Label::None));
    pkg.set_slot("mine", "base", "a1", Slot::HoldDefault, Label::None)
        .unwrap();
    assert_eq!(key(&pkg).hold, None);
    // a dead-key mark can be replaced like anything else
    pkg.set_slot("mine", "base", "a1", Slot::Tap, Label::Text("x".into()))
        .unwrap();
}

#[test]
fn actions_cannot_trap_or_point_nowhere() {
    let mut pkg = Package::parse(&bundled("QWERTY.json")).unwrap();
    pkg.duplicate_mapping(&pkg.default_mapping.clone(), "mine", "Mine")
        .unwrap();
    let layer = pkg.layers.keys().next().unwrap().clone();
    // a layer that does not exist
    assert!(pkg
        .set_slot(
            "mine",
            "base",
            "b01",
            Slot::Tap,
            Label::Action(Action::Layer("nope".into()))
        )
        .is_err());
    // overwrite every key that goes back to base: the last one is refused and nothing changes
    let before = pkg.layout(Some("mine")).unwrap();
    let back = Label::Action(Action::Layer("base".into()));
    let ids: Vec<String> = pkg.layers[&layer]
        .keys
        .iter()
        .map(|k| k.id.clone())
        .collect();
    let mut refused = false;
    for id in ids {
        let was = pkg.layout(Some("mine")).unwrap();
        let r = pkg.set_slot("mine", &layer, &id, Slot::Tap, Label::Text("x".into()));
        if r.is_err() {
            refused = true;
            assert_eq!(
                pkg.layout(Some("mine")).unwrap(),
                was,
                "a refused edit changes nothing"
            );
        }
    }
    assert!(refused, "the last way back must be protected");
    let _ = (before, back);
}

#[test]
fn hold_in_files_means_default_nothing_or_a_label() {
    let json = V2
        .replace(
            r#""a1":{"tap":"a","darts":["A",null]}"#,
            r#""a1":{"tap":"a","darts":["A",null],"hold":null}"#,
        )
        .replace(
            r#""a2":{"tap":"b"}"#,
            r#""a2":{"tap":"b","hold":{"action":"menu"}}"#,
        );
    let pkg = Package::parse(&json).unwrap();
    let keys = pkg.layout(None).unwrap().base.keys;
    assert_eq!(keys[0].hold, Some(Label::None));
    assert_eq!(keys[1].hold, Some(Label::Action(Action::Menu)));
    // and it survives a round trip
    let again = Package::parse(&pkg.to_json())
        .unwrap()
        .layout(None)
        .unwrap();
    assert_eq!(again.base.keys[0].hold, Some(Label::None));
    assert_eq!(again.base.keys[1].hold, Some(Label::Action(Action::Menu)));
    // hold text is checked like any other
    let bad = V2.replace(
        r#""a1":{"tap":"a","darts":["A",null]}"#,
        r#""a1":{"tap":"a","darts":["A",null],"hold":"abc\ndef"}"#,
    );
    assert!(Package::parse(&bad).is_err());
}

#[test]
fn a_held_backspace_deletes_a_word_by_default() {
    for file in ["QWERTY.json", "12-key.json"] {
        let layout = Package::parse(&bundled(file))
            .unwrap()
            .layout(None)
            .unwrap();
        let backs: Vec<_> = std::iter::once(&layout.base)
            .chain(layout.layers.values())
            .flat_map(|p| p.keys.iter())
            .filter(|k| k.tap == Label::Action(Action::Backspace))
            .collect();
        assert!(!backs.is_empty(), "{file}");
        for k in backs {
            assert_eq!(k.hold_label(), Label::Action(Action::DeleteWord), "{file}");
        }
    }
}

#[test]
fn every_action_id_round_trips_through_ids_and_files() {
    let ids = [
        "backspace",
        "shift",
        "left",
        "right",
        "up",
        "down",
        "home",
        "end",
        "pageUp",
        "pageDown",
        "menu",
        "deleteWord",
        "selectAll",
        "cut",
        "copy",
        "paste",
        "undo",
        "redo",
        "capsLock",
        "nextKeyboard",
        "hideKeyboard",
        "voiceInput",
        "layer:base",
    ];
    let mut pkg = Package::parse(V2).unwrap();
    pkg.duplicate_mapping("abc", "mine", "Mine").unwrap();
    for id in ids {
        let a = Action::from_id(id).unwrap_or_else(|| panic!("{id}"));
        assert_eq!(a.id(), id);
        pkg.set_slot("mine", "base", "a2", Slot::Hold, Label::Action(a.clone()))
            .unwrap();
        let again = Package::parse(&pkg.to_json()).unwrap();
        assert_eq!(
            again.layout(Some("mine")).unwrap().base.keys[1].hold,
            Some(Label::Action(a)),
            "{id}"
        );
    }
    assert!(Action::from_id("nonsense").is_none());
}

// ---- editing the shape (decision 0012) ----

fn page_keys(p: &Package, page: &str) -> Vec<String> {
    let g = if page == "base" {
        &p.base
    } else {
        &p.layers[page]
    };
    g.keys.iter().map(|k| k.id.clone()).collect()
}

#[test]
fn a_key_can_be_moved_added_and_deleted() {
    let mut p = Package::parse(V2).unwrap();
    p.move_key("base", "a1", 12.345, 20.0).unwrap();
    let k = p.base.keys.iter().find(|k| k.id == "a1").unwrap();
    assert_eq!(
        (k.x, k.y),
        (12.35, 20.0),
        "kept to a hundredth of a millimetre"
    );
    let id = p.add_key("base", 50.0, 10.0).unwrap();
    assert_eq!(id, "k1");
    assert_eq!(p.add_key("base", 70.0, 10.0).unwrap(), "k2");
    assert_eq!(page_keys(&p, "base"), ["a1", "a2", "k1", "k2"]);
    // a new key types nothing anywhere
    for m in ["abc", "xyz"] {
        assert_eq!(p.layout(Some(m)).unwrap().base.keys[2].tap, Label::None);
    }
    p.delete_key("base", "a1").unwrap();
    assert_eq!(page_keys(&p, "base"), ["a2", "k1", "k2"]);
    assert!(!p.mappings["abc"].pages["base"].contains_key("a1"));
    assert!(!p.mappings["xyz"].pages["base"].contains_key("a1"));
    // everything written out reads back the same
    let again = Package::parse(&p.to_json()).unwrap();
    assert_eq!(again, p);
}

#[test]
fn a_refused_edit_changes_nothing() {
    let mut p = Package::parse(V2).unwrap();
    let before = p.clone();
    // onto another key
    assert!(p.move_key("base", "a1", 30.0, 10.0).is_err());
    // unknown key and page
    assert!(p.move_key("base", "zz", 1.0, 1.0).is_err());
    assert!(p.move_key("nope", "a1", 1.0, 1.0).is_err());
    assert!(p.delete_key("base", "zz").is_err());
    // not numbers, and out of range
    for bad in [f64::NAN, f64::INFINITY, f64::NEG_INFINITY] {
        assert!(p.move_key("base", "a1", bad, 1.0).is_err());
        assert!(p.add_key("base", 1.0, bad).is_err());
        assert!(p.set_key_diameter("base", bad).is_err());
        assert!(p.set_swipe_threshold("base", bad).is_err());
        assert!(p.set_darts("base", "a1", &[bad]).is_err());
    }
    assert!(p.move_key("base", "a1", 501.0, 0.0).is_err());
    assert!(p.move_key("base", "a1", 0.0, -1.0e308).is_err());
    assert!(p.set_key_diameter("base", 1.0).is_err());
    assert!(p.set_key_diameter("base", 41.0).is_err());
    assert!(
        p.set_key_diameter("base", 25.0).is_err(),
        "would make the keys overlap"
    );
    assert!(p.set_swipe_threshold("base", -1.0).is_err());
    assert!(p.set_swipe_threshold("base", 41.0).is_err());
    assert!(p.set_darts("base", "a1", &[0.0; 9]).is_err());
    assert_eq!(p, before);
}

#[test]
fn a_page_keeps_its_keys_and_its_way_back() {
    let mut p = Package::parse(V2).unwrap();
    // the num page's n2 is the only key back to base
    assert!(p.delete_key("num", "n2").is_err());
    p.delete_key("num", "n1").unwrap();
    assert!(
        p.delete_key("num", "n2").is_err(),
        "a page cannot be left empty"
    );
    // the base page cannot be emptied either
    p.delete_key("base", "a1").unwrap();
    assert!(p.delete_key("base", "a2").is_err());
    assert_eq!(page_keys(&p, "base"), ["a2"]);
}

#[test]
fn key_size_and_threshold_follow_the_limits() {
    let mut p = Package::parse(V2).unwrap();
    p.set_key_diameter("base", 12.0).unwrap();
    assert_eq!(p.base.key_diameter, 12.0);
    p.set_swipe_threshold("base", 0.0).unwrap();
    p.set_swipe_threshold("base", 40.0).unwrap();
    p.set_key_diameter("num", 6.0).unwrap();
    assert_eq!(p.layers["num"].key_diameter, 6.0);
    assert_eq!(p.base.key_diameter, 12.0, "pages are separate");
}

#[test]
fn darts_change_direction_count_and_keep_labels_of_the_ones_that_stay() {
    let mut p = Package::parse(V2).unwrap();
    // a1 has darts 90 and 270 typing "A" and nothing
    p.set_darts("base", "a1", &[100.04, -90.0, 45.0]).unwrap();
    let k = p.base.keys.iter().find(|k| k.id == "a1").unwrap();
    assert_eq!(k.darts, vec![100.0, 270.0, 45.0]);
    let l = p.layout(Some("abc")).unwrap();
    assert_eq!(l.base.keys[0].swipes.len(), 3);
    assert_eq!(l.base.keys[0].swipes[0].label, Label::Text("A".into()));
    assert_eq!(l.base.keys[0].swipes[2].label, Label::None);
    // fewer darts: the labels beyond are dropped from every mapping
    p.set_darts("base", "a1", &[90.0]).unwrap();
    assert_eq!(p.mappings["abc"].pages["base"]["a1"].darts.len(), 1);
    assert_eq!(p.mappings["xyz"].pages["base"]["a1"].darts.len(), 1);
    // angles are wrapped into 0 to 360
    p.set_darts("base", "a1", &[360.0, 720.5, -0.04]).unwrap();
    assert_eq!(p.base.keys[0].darts, vec![0.0, 0.5, 0.0]);
    p.set_darts("base", "a1", &[]).unwrap();
    assert!(p.base.keys[0].darts.is_empty());
}

#[test]
fn a_copy_and_a_rename_keep_every_mapping_and_check_names() {
    let p = Package::parse(V2).unwrap();
    let c = p.copy_as("mine", "My board").unwrap();
    assert_eq!(c.id, "mine");
    assert_eq!(c.name.as_deref(), Some("My board"));
    assert_eq!(c.mappings, p.mappings);
    assert!(p.copy_as("bad id!", "x").is_err());
    assert!(p.copy_as("ok", "bad\u{202E}name").is_err());
    assert!(p.copy_as("ok", &"n".repeat(33)).is_err());
    let mut c = c;
    assert!(c.rename("bad\nname").is_err());
    c.rename("Renamed").unwrap();
    assert_eq!(c.name.as_deref(), Some("Renamed"));
}

#[test]
fn the_bundled_keyboards_can_be_edited_and_stay_valid() {
    for f in ["QWERTY.json", "12-key.json"] {
        let mut p = Package::parse(&bundled(f)).unwrap();
        let first = p.base.keys[0].id.clone();
        let (x, y) = (p.base.keys[0].x, p.base.keys[0].y);
        // keys are packed close: some direction always has room for a small step
        let moved = [(0.5, 0.0), (-0.5, 0.0), (0.0, 0.5), (0.0, -0.5)]
            .iter()
            .any(|(dx, dy)| p.move_key("base", &first, x + dx, y + dy).is_ok());
        assert!(moved, "{f}");
        let id = p.add_key("base", 400.0, 400.0).unwrap();
        p.delete_key("base", &id).unwrap();
        p.set_darts("base", &first, &[10.0, 100.0, 190.0]).unwrap();
        let again = Package::parse(&p.to_json()).unwrap();
        assert!(!again.validate().has_errors(), "{f}");
        assert_eq!(again, p, "{f}");
    }
}

#[test]
fn no_key_can_be_added_past_the_limits() {
    let mut p = Package::parse(V2).unwrap();
    let mut added = 0;
    for i in 0..200 {
        match p.add_key(
            "base",
            100.0 + (i % 20) as f64 * 9.0,
            100.0 + (i / 20) as f64 * 9.0,
        ) {
            Ok(_) => added += 1,
            Err(_) => break,
        }
    }
    assert_eq!(p.base.keys.len(), MAX_KEYS_PER_PAGE);
    assert_eq!(added, MAX_KEYS_PER_PAGE - 2);
}

#[test]
fn errors_hidden_behind_many_warnings_are_still_refused() {
    // Many keys with darts too close together make more than 100 warnings; an overlap after that must still be refused.
    let mut p = Package::parse(V2).unwrap();
    for i in 0..60 {
        let id = p
            .add_key(
                "base",
                100.0 + (i % 10) as f64 * 10.0,
                100.0 + (i / 10) as f64 * 10.0,
            )
            .unwrap();
        p.set_darts("base", &id, &[0.0, 5.0, 10.0]).unwrap();
    }
    let before = p.clone();
    assert!(p.move_key("base", "a1", 30.0, 10.0).is_err());
    assert_eq!(p, before);
}

#[test]
fn a_package_that_already_has_errors_can_be_repaired_but_not_made_worse() {
    let mut p = Package::parse(V2).unwrap();
    // make two keys overlap by editing the struct directly, as an imported file might
    p.base.keys[1].x = 12.0;
    assert!(p.validate().has_errors());
    // a change that leaves the overlap in place is allowed (nothing new is wrong)
    p.set_swipe_threshold("base", 2.0).unwrap();
    // a change that adds another error is refused
    assert!(p.delete_key("num", "n2").is_err());
    // moving the key apart repairs it
    p.move_key("base", "a2", 30.0, 10.0).unwrap();
    assert!(!p.validate().has_errors());
}

#[test]
fn unreachable_layers_are_a_warning_and_huge_numbers_are_refused() {
    let mut p = Package::parse(V2).unwrap();
    // in this sample no key switches to "num": a warning, not an error
    let report = p.validate();
    assert!(report
        .issues
        .iter()
        .any(|i| i.message.contains("cannot be reached")));
    assert!(!report.has_errors());
    // a key that leads there clears the warning
    for m in ["abc", "xyz"] {
        p.set_slot(
            m,
            "base",
            "a2",
            Slot::Tap,
            Label::Action(Action::Layer("num".into())),
        )
        .unwrap();
    }
    assert!(p
        .validate()
        .issues
        .iter()
        .all(|i| !i.message.contains("cannot be reached")));
    assert!(p.move_key("base", "a1", 1.0e307, 0.0).is_err());
    p.move_key("base", "a1", -0.004, 10.0).unwrap();
    assert!(p.base.keys[0].x.is_sign_positive(), "no negative zero");
}
