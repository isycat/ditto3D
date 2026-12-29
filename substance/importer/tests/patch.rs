//! Asks about `files/patch.sbsar`, which `files/make.py` writes, and about damaged copies of it.

use serde_json::{Value, json};

const PATCH: &[u8] = include_bytes!("files/patch.sbsar");

fn ask(question: Value, pixels: &[u8], file: &[u8]) -> (Value, Vec<u8>, Vec<(usize, usize)>) {
    let mut steps = vec![];
    let answer = ditto3d_substance::answer(&ditto3d_substance::message(&question, pixels), file, &mut |done, all| steps.push((done, all)));
    let (text, pixels) = ditto3d_substance::split(&answer).unwrap();
    (serde_json::from_slice(text).unwrap(), pixels.to_vec(), steps)
}

fn named<'a>(list: &'a Value, id: &str) -> &'a Value {
    list.as_array().unwrap().iter().find(|e| e["id"] == id).unwrap()
}

#[test]
fn describes_settings_presets_and_outputs() {
    let (answer, _, _) = ask(json!({ "do": "describe" }), &[], PATCH);
    let graph = &answer["graphs"][0];
    assert_eq!((&graph["label"], &graph["category"], &graph["mainInput"]), (&json!("Test patch"), &json!("Tests"), &json!("stamp")));
    let settings = &graph["settings"];
    let amount = named(settings, "amount");
    assert_eq!(amount["kind"], "float");
    assert_eq!(amount["group"], "Look", "the group's name, not its identifier");
    assert_eq!(amount["description"], "How steep & high it is");
    assert_eq!(amount["visibleIf"], "input[\"lit\"]==true");
    assert_eq!((&amount["min"], &amount["max"], &amount["step"], &amount["clamp"]), (&json!([0.0]), &json!([1.0]), &json!(0.01), &json!(true)));
    assert_eq!(named(settings, "tint")["kind"], "color");
    assert_eq!(named(settings, "lit")["kind"], "switch");
    assert_eq!(named(settings, "mode")["choices"], json!([{ "value": 0, "label": "Flat" }, { "value": 1, "label": "Round" }]));
    assert_eq!((&named(settings, "stamp")["kind"], &named(settings, "stamp")["gray"]), (&json!("picture"), &json!(true)));
    assert_eq!(
        graph["presets"],
        json!([{ "label": "Steep blue", "values": [["tint", [0.0, 0.0, 1.0, 1.0]], ["amount", [1.0]]] }]),
        "a preset finds its setting by number, also under an old name"
    );
    assert_eq!(named(&graph["outputs"], "basecolor")["usages"], json!(["baseColor"]));
    assert_eq!((&named(&graph["outputs"], "height")["channels"], &named(&graph["outputs"], "stamped")["usages"]), (&json!(1), &json!([])));
}

#[test]
fn renders_with_settings_and_a_picture() {
    let question = json!({
        "do": "render",
        "size": [3, 2],
        "values": [["tint", [0, 1, 0.2, 1]], ["amount", [1]], ["gone", [1]]],
        "pictures": [{ "id": "stamp", "width": 2, "height": 1, "channels": 1, "bits": 8, "offset": 0 }],
    });
    let (answer, pixels, steps) = ask(question, &[0, 255], PATCH);
    let picture = |id: &str| {
        let picture = named(&answer["pictures"], id);
        assert_eq!((&picture["width"], &picture["height"]), (&json!(8), &json!(4)));
        &pixels[picture["offset"].as_u64().unwrap() as usize..]
    };
    assert_eq!(picture("basecolor")[..4], [0, 255, 51, 255]);
    let height: Vec<u16> = picture("height").as_chunks().0.iter().take(8).map(|b| u16::from_le_bytes(*b)).collect();
    assert_eq!(height, [4096, 12288, 20480, 28672, 36863, 45055, 53247, 61439]);
    assert_eq!(picture("stamped")[..8], [0, 16, 48, 96, 159, 207, 239, 255]);
    assert_eq!(steps, [(0, 3), (1, 3), (2, 3)]);
}

#[test]
fn renders_only_the_asked_output() {
    let (answer, pixels, steps) = ask(json!({ "do": "render", "size": [2, 2], "outputs": ["height"] }), &[], PATCH);
    assert_eq!((answer["pictures"].as_array().unwrap().len(), pixels.len(), steps.len()), (1, 4 * 4 * 2, 1));
}

#[test]
fn says_why_there_is_no_answer() {
    let failed = |question: Value, file: &[u8]| ask(question, &[], file).0["failed"].as_str().unwrap().to_string();
    assert_eq!(failed(json!({ "do": "dance" }), PATCH), "question");
    assert_eq!(failed(json!({ "do": "render", "size": [2, 2], "graph": 9 }), PATCH), "question");
    let without_pixels = json!([{ "id": "stamp", "width": 9, "height": 9, "channels": 4, "bits": 16, "offset": 5 }]);
    assert_eq!(failed(json!({ "do": "render", "size": [2, 2], "pictures": without_pixels }), PATCH), "question");
    assert_eq!(failed(json!({ "do": "render", "size": [2, 2], "outputs": ["none"] }), PATCH), "render");
    assert_eq!(failed(json!({ "do": "describe" }), b"PK\x03\x04 not a Substance archive"), "unreadable");
    assert_eq!(failed(json!({ "do": "describe" }), &PATCH[..PATCH.len() / 2]), "unreadable");
}

/// Every byte of the compiled graph changed once. The archive is stored unpacked, but its checksum would give the
/// change away, so the graph is read from a copy whose checksums fit again.
#[test]
fn a_damaged_graph_never_ends_the_program() {
    let at = PATCH.windows(4).position(|w| w == b"SBAM").unwrap();
    let graph = &PATCH[at..at + u32::from_le_bytes(PATCH[at + 16..at + 20].try_into().unwrap()) as usize];
    let sum = crc32fast::hash(graph).to_le_bytes();
    std::panic::set_hook(Box::new(|_| {}));
    for byte in 0..graph.len() {
        let mut file = PATCH.to_vec();
        file[at + byte] ^= 0x41;
        let changed = crc32fast::hash(&file[at..at + graph.len()]).to_le_bytes();
        let header = 32 + u64::from_le_bytes(PATCH[12..20].try_into().unwrap()) as usize;
        let stored = header + file[header..].windows(4).position(|w| w == sum).expect("the header is stored unpacked");
        file[stored..stored + 4].copy_from_slice(&changed);
        let header_sum = crc32fast::hash(&file[header..]).to_le_bytes();
        file[28..32].copy_from_slice(&header_sum);
        let start_sum = crc32fast::hash(&file[12..32]).to_le_bytes();
        file[8..12].copy_from_slice(&start_sum);
        let (answer, _, _) = ask(json!({ "do": "render", "size": [4, 4] }), &[], &file);
        assert!(answer["pictures"].is_array() || answer["failed"].is_string());
    }
}
