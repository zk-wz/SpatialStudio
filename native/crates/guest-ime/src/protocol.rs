use serde::Serialize;
use serde_json::{json, Value};

pub const LIMIT: usize = 65536;
pub const KEYBOARD: &str = "keyboard-us";

#[derive(Debug, PartialEq)]
pub enum Failure {
    Value,
    Key,
    Type,
    Json,
    Io,
    Bus(Option<String>),
}

impl Failure {
    pub fn reply(&self, method: &str) -> Value {
        // Only protocol labels, the method and the remote error name may leave the bridge.
        let kind = match self {
            Self::Value => "ValueError",
            Self::Key => "KeyError",
            Self::Type => "TypeError",
            Self::Json => "JSONDecodeError",
            Self::Io => "OSError",
            Self::Bus(_) => "Error",
        };
        let mut response =
            json!({"v": 1, "error": "engine_api_error", "method": method, "kind": kind});
        if let Self::Bus(name) = self {
            response["dbusError"] = json!(name);
        }
        response
    }
}

pub fn encode(out: &mut Vec<u8>, reply: &impl Serialize) -> Result<(), Failure> {
    out.clear();
    serde_json::to_writer(&mut *out, reply).map_err(|_| Failure::Value)?;
    out.push(b'\n');
    if out.len() > LIMIT {
        return Err(Failure::Value);
    }
    Ok(())
}

pub fn epoch(request: &Value) -> Result<i64, Failure> {
    if request["v"].as_u64() != Some(1) {
        return Err(Failure::Value);
    }
    request.get("epoch").map_or(Ok(0), integer)
}

pub fn window(request: &Value) -> Result<&str, Failure> {
    request["window"]
        .as_str()
        .filter(|id| id.starts_with("win-") && id.chars().count() <= 128)
        .ok_or(Failure::Value)
}

// Epoch, timestamp and candidate index used int(value); the key schema below is strict.
fn integer(value: &Value) -> Result<i64, Failure> {
    match value {
        Value::Bool(b) => Ok(i64::from(*b)),
        Value::Number(n) => n
            .as_i64()
            .or_else(|| n.as_u64().map(|n| n as i64))
            .or_else(|| n.as_f64().map(|n| n as i64))
            .ok_or(Failure::Value),
        Value::String(s) => s.trim().parse().map_err(|_| Failure::Value),
        _ => Err(Failure::Type),
    }
}

pub fn index(request: &Value) -> Result<i32, Failure> {
    integer(request.get("index").ok_or(Failure::Key)?)?
        .try_into()
        .map_err(|_| Failure::Value)
}

pub fn key(request: &Value) -> Result<(u32, u32, u32, bool, u32), Failure> {
    let pressed = request["pressed"].as_bool().ok_or(Failure::Value)?;
    let scan = request["scan"].as_u64().ok_or(Failure::Value)?;
    let sym = request["sym"].as_u64().ok_or(Failure::Value)?;
    let state = request["state"].as_u64().ok_or(Failure::Value)?;
    if !(1..=255).contains(&scan) || sym > 0x1fff_ffff || state > u64::from(u32::MAX) {
        return Err(Failure::Value);
    }
    let time = integer(request.get("time").ok_or(Failure::Key)?)?;
    Ok((
        sym as u32,
        scan as u32 + 8,
        state as u32,
        !pressed,
        time as u32,
    ))
}

pub type Group<'a> = Vec<(&'a str, &'a str)>;

pub fn default_group<'a>(items: &Group<'a>, engine: &'a str) -> Option<Group<'a>> {
    // A saved pinyin-only group lacks Fcitx's first-entry English fallback.
    let mut group = vec![(KEYBOARD, "")];
    group.extend(items.iter().copied().filter(|item| item.0 != KEYBOARD));
    if !group.iter().any(|item| item.0 == engine) {
        group.push((engine, ""));
    }
    (group != *items).then_some(group)
}

pub type Method<'a> = (&'a str, &'a str, &'a str, &'a str, &'a str, &'a str, bool);

pub fn discovery<'a>(entries: &[Method<'a>]) -> (Group<'a>, Value) {
    let mut group = vec![(KEYBOARD, "")];
    let methods = entries
        .iter()
        .filter(|entry| !entry.0.starts_with("keyboard-"))
        .take(64)
        .map(|entry| {
            let engine = entry.0;
            group.push((engine, ""));
            let name = if entry.2.is_empty() { entry.1 } else { entry.2 };
            json!({"id": format!("fcitx5:{engine}"), "name": format!("Fcitx5 {name}"), "engine": engine})
        })
        .collect::<Vec<_>>();
    (group, json!({"v": 1, "methods": methods}))
}

#[derive(Serialize, PartialEq)]
struct Candidate {
    label: String,
    text: String,
}

#[derive(Serialize, PartialEq)]
struct Panel {
    display: String,
    candidates: Vec<Candidate>,
    index: i32,
    previous: bool,
    next: bool,
}

impl Default for Panel {
    fn default() -> Self {
        Self {
            display: String::new(),
            candidates: Vec::new(),
            index: -1,
            previous: false,
            next: false,
        }
    }
}

pub type Formatted<'a> = Vec<(&'a str, i32)>;
pub type ClientUi<'a> = (
    Formatted<'a>,
    i32,
    Formatted<'a>,
    Formatted<'a>,
    Vec<(&'a str, &'a str)>,
    i32,
    i32,
    bool,
    bool,
);

fn join(parts: Formatted<'_>) -> String {
    parts.into_iter().map(|(part, _)| part).collect()
}

#[derive(Default)]
pub struct Composition {
    preedit: (String, i32),
    panel: Panel,
    // Signals can update a field repeatedly before a single method finishes. Compare
    // only the final values with the last published UI, without cloning that UI.
    pending_preedit: Option<(String, i32)>,
    pending_panel: Option<Panel>,
    commits: Vec<String>,
    published: bool,
}

impl Composition {
    pub fn commit(&mut self, text: String) {
        self.commits.push(text);
    }

    pub fn preedit(&mut self, (parts, cursor): (Formatted<'_>, i32)) {
        self.pending_preedit = Some((join(parts), cursor));
    }

    pub fn panel(&mut self, ui: ClientUi<'_>) {
        let (parts, _, aux, _, candidates, index, _, previous, next) = ui;
        let mut display = join(parts);
        if display.is_empty() {
            display = join(aux);
        }
        self.pending_panel = Some(Panel {
            display,
            candidates: candidates
                .into_iter()
                .take(32)
                .map(|(label, text)| Candidate {
                    label: label.to_owned(),
                    text: text.to_owned(),
                })
                .collect(),
            index,
            previous,
            next,
        });
    }

    pub fn reply(
        &mut self,
        out: &mut Vec<u8>,
        chinese: bool,
        handled: bool,
        force: bool,
    ) -> Result<(), Failure> {
        #[derive(Serialize)]
        struct Reply<'a> {
            v: u8,
            chinese: bool,
            handled: bool,
            commits: &'a [String],
            #[serde(flatten)]
            ui: Ui<'a>,
        }
        #[derive(Serialize)]
        #[serde(untagged)]
        enum Ui<'a> {
            Same {
                #[serde(rename = "sameUI")]
                same_ui: bool,
            },
            Full {
                preedit: &'a str,
                cursor: i32,
                #[serde(flatten)]
                panel: &'a Panel,
            },
        }
        let mut full = force || !self.published || !self.commits.is_empty();
        if let Some(value) = self.pending_preedit.take() {
            full |= self.preedit != value;
            self.preedit = value;
        }
        if let Some(value) = self.pending_panel.take() {
            full |= self.panel != value;
            self.panel = value;
        }
        let ui = if full {
            Ui::Full {
                preedit: &self.preedit.0,
                cursor: self.preedit.1,
                panel: &self.panel,
            }
        } else {
            Ui::Same { same_ui: true }
        };
        encode(
            out,
            &Reply {
                v: 1,
                chinese,
                handled,
                commits: &self.commits,
                ui,
            },
        )?;
        self.published = true;
        self.commits.clear();
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strict_key_types_xkb_offset_release_and_timestamp_rollover() {
        let mut r = json!({"v":1,"window":"win-abc","epoch":"23","pressed":false,"scan":255,"sym":0x1fff_ffff,"state":4294967295u32,"time":4294967297i64});
        assert_eq!(epoch(&r), Ok(23));
        assert_eq!(key(&r), Ok((0x1fff_ffff, 263, u32::MAX, true, 1)));
        r["pressed"] = json!(true);
        r["time"] = json!(-1);
        assert_eq!(key(&r), Ok((0x1fff_ffff, 263, u32::MAX, false, u32::MAX)));
        for (field, invalid) in [
            ("scan", json!(true)),
            ("scan", json!(0)),
            ("scan", json!(256)),
            ("sym", json!(0x2000_0000)),
            ("sym", json!(-1)),
            ("state", json!(4294967296u64)),
            ("pressed", json!(1)),
            ("state", json!(1.0)),
        ] {
            let mut invalid_key = r.clone();
            invalid_key[field] = invalid;
            assert_eq!(key(&invalid_key), Err(Failure::Value));
        }
        assert_eq!(index(&json!({})), Err(Failure::Key));
        assert_eq!(index(&json!({"index":"-1"})), Ok(-1));
        assert_eq!(epoch(&json!({"v":true})), Err(Failure::Value));
        assert_eq!(epoch(&json!({"v":1.0})), Err(Failure::Value));
    }

    #[test]
    fn window_length_counts_scalars_and_frames_count_wire_bytes_including_lf() {
        let mut r = json!({"window": format!("win-{}", "中".repeat(124))});
        assert!(window(&r).is_ok());
        r["window"] = json!(format!("win-{}", "中".repeat(125)));
        assert_eq!(window(&r), Err(Failure::Value));
        assert_eq!(window(&json!({"window":"abc"})), Err(Failure::Value));
        let mut out = Vec::new();
        let mut text = "a".repeat(LIMIT - 6);
        text.push('中');
        encode(&mut out, &text).unwrap();
        assert_eq!(out.len(), LIMIT);
        text.push('b');
        assert_eq!(encode(&mut out, &text), Err(Failure::Value));
        let error = Failure::Bus(Some("org.example.Failed".to_owned())).reply("State");
        assert_eq!(
            error,
            json!({"v":1,"kind":"Error","error":"engine_api_error","method":"State","dbusError":"org.example.Failed"})
        );
    }

    #[test]
    fn discovery_and_group_preserve_layout_and_unique_english_fallback() {
        let old = vec![("pinyin", "us"), (KEYBOARD, "us"), (KEYBOARD, "")];
        let updated = default_group(&old, "rime").unwrap();
        assert_eq!(updated, [(KEYBOARD, ""), ("pinyin", "us"), ("rime", "")]);
        assert!(default_group(&updated, "rime").is_none());
        let mut entries = vec![
            ("keyboard-fr", "FR", "", "", "", "", false),
            ("pinyin", "Pinyin", "拼音", "", "", "", true),
        ];
        entries.extend([("rime", "Rime", "", "", "", "", true); 64]);
        let (group, result) = discovery(&entries);
        assert_eq!(group.len(), 65);
        assert_eq!(result["methods"].as_array().unwrap().len(), 64);
        assert_eq!(result["methods"][0]["name"], "Fcitx5 拼音");
        assert_eq!(result["methods"][1]["name"], "Fcitx5 Rime");
    }

    #[test]
    fn commits_are_ordered_once_and_final_panel_controls_delta() {
        let mut c = Composition::default();
        let mut out = Vec::new();
        let mut result = |c: &mut Composition, force| {
            c.reply(&mut out, true, false, force).unwrap();
            serde_json::from_slice::<Value>(&out).unwrap()
        };
        assert_eq!(result(&mut c, false)["index"], -1);
        c.preedit((vec![("n", 8), ("i", 8)], 2));
        c.panel((
            vec![],
            0,
            vec![("ni", 0)],
            vec![],
            vec![("1", "你"); 33],
            0,
            0,
            false,
            true,
        ));
        let first = result(&mut c, false);
        assert_eq!(first["display"], "ni");
        assert_eq!(first["candidates"].as_array().unwrap().len(), 32);
        c.preedit((vec![], 0));
        c.preedit((vec![("ni", 0)], 2));
        assert_eq!(result(&mut c, false)["sameUI"], true);
        c.commit("你".into());
        c.commit("好".into());
        let committed = result(&mut c, false);
        assert_eq!(committed["commits"], json!(["你", "好"]));
        assert_eq!(committed["cursor"], 2);
        assert_eq!(
            result(&mut c, false),
            json!({"v":1,"chinese":true,"handled":false,"commits":[],"sameUI":true})
        );
        assert_eq!(result(&mut c, true), first);
    }
}
