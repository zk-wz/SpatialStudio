//! Wire protocol for the session control socket (line-delimited JSON).
//!
//! Contract single source: `protocol/control-schema/v1.md` §会话控制协议 v7.
//! This module is self-contained (guest-init targets musl, not Android);
//! field names/values MUST stay identical to the Kotlin `SessionCtlCodec` and
//! the Rust `runtime-ipc::SessionCtl` mirror.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

pub const PROTOCOL_VERSION: u32 = 7;
pub const MAX_LINE_BYTES: usize = 64 * 1024;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum Message {
    #[serde(rename = "hello")]
    Hello { v: u32, pid: u32, version: String },
    #[serde(rename = "ack")]
    Ack { v: u32 },
    #[serde(rename = "launch")]
    Launch {
        v: u32,
        id: String,
        argv: Vec<String>,
        #[serde(default)]
        env: BTreeMap<String, String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        uid: Option<u32>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        gid: Option<u32>,
        #[serde(default)]
        protect_on_disconnect: bool,
    },
    #[serde(rename = "started")]
    Started { v: u32, id: String, pid: u32 },
    #[serde(rename = "exit")]
    Exit {
        v: u32,
        id: String,
        pid: u32,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        exit_code: Option<i32>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        signal: Option<i32>,
        #[serde(default)]
        tree_exited: bool,
    },
    #[serde(rename = "event")]
    Event {
        v: u32,
        level: String,
        event: String,
        #[serde(default)]
        fields: BTreeMap<String, String>,
    },
    #[serde(rename = "kill")]
    Kill { v: u32, id: String },
    #[serde(rename = "shutdown")]
    Shutdown { v: u32 },
    #[serde(rename = "err")]
    Err { v: u32, code: i32, detail: String },
}

impl Message {
    pub fn encode(&self) -> String {
        serde_json::to_string(self).expect("message serialize must not fail")
    }

    pub fn version(&self) -> u32 {
        match self {
            Message::Hello { v, .. } => *v,
            Message::Ack { v } => *v,
            Message::Launch { v, .. } => *v,
            Message::Started { v, .. } => *v,
            Message::Exit { v, .. } => *v,
            Message::Event { v, .. } => *v,
            Message::Kill { v, .. } => *v,
            Message::Shutdown { v } => *v,
            Message::Err { v, .. } => *v,
        }
    }
}

pub fn decode(line: &str) -> Result<Message, String> {
    if line.len() > MAX_LINE_BYTES {
        return Err(format!("line exceeds {MAX_LINE_BYTES} bytes"));
    }
    let msg: Message = serde_json::from_str(line).map_err(|e| format!("invalid message: {e}"))?;
    if msg.version() != PROTOCOL_VERSION {
        return Err(format!(
            "protocol version mismatch: got {} expected {PROTOCOL_VERSION}",
            msg.version()
        ));
    }
    Ok(msg)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn roundtrip_all_variants() {
        let msgs = vec![
            Message::Hello {
                v: 7,
                pid: 42,
                version: "0.1.0".into(),
            },
            Message::Ack { v: 7 },
            Message::Launch {
                v: 7,
                id: "launch-1".into(),
                argv: vec!["/usr/bin/true".into()],
                env: BTreeMap::new(),
                uid: Some(1000),
                gid: Some(1000),
                protect_on_disconnect: false,
            },
            Message::Launch {
                v: 7,
                id: "launch-2".into(),
                argv: vec!["/usr/bin/id".into()],
                env: BTreeMap::new(),
                uid: None,
                gid: None,
                protect_on_disconnect: false,
            },
            Message::Exit {
                v: 7,
                id: "launch-1".into(),
                pid: 43,
                exit_code: Some(0),
                signal: None,
                tree_exited: false,
            },
            Message::Kill {
                v: 7,
                id: "launch-1".into(),
            },
            Message::Shutdown { v: 7 },
        ];
        for m in msgs {
            let back = decode(&m.encode()).unwrap();
            let _ = format!("{back:?}");
        }
    }

    #[test]
    fn launch_identity_serialization_roundtrip() {
        let with = Message::Launch {
            v: 7,
            id: "l1".into(),
            argv: vec!["/usr/bin/id".into()],
            env: BTreeMap::new(),
            uid: Some(1000),
            gid: Some(1000),
            protect_on_disconnect: false,
        };
        let json = with.encode();
        assert!(json.contains("\"uid\":1000") && json.contains("\"gid\":1000"));
        assert!(matches!(
            decode(&json).unwrap(),
            Message::Launch {
                uid: Some(1000),
                gid: Some(1000),
                ..
            }
        ));

        let without = Message::Launch {
            v: 7,
            id: "l2".into(),
            argv: vec!["/usr/bin/id".into()],
            env: BTreeMap::new(),
            uid: None,
            gid: None,
            protect_on_disconnect: false,
        };
        let json = without.encode();
        assert!(!json.contains("uid") && !json.contains("gid"));
        assert!(matches!(
            decode(&json).unwrap(),
            Message::Launch {
                uid: None,
                gid: None,
                ..
            }
        ));
    }

    #[test]
    fn rejects_oversized_lines() {
        let big = format!("\"{}\"", "x".repeat(MAX_LINE_BYTES + 1));
        assert!(decode(&big).is_err());
    }

    #[test]
    fn rejects_garbage() {
        assert!(decode("{not json").is_err());
        assert!(decode(r#"{"type":"unknown"}"#).is_err());
    }

    #[test]
    fn rejects_missing_v_field() {
        let line = include_str!("../../../../protocol/golden/malformed.json");
        assert!(decode(line).is_err());
    }

    #[test]
    fn rejects_stale_version() {
        let line = include_str!("../../../../protocol/golden/stale-hello.json");
        let err = decode(line).unwrap_err();
        assert!(
            err.contains("protocol version mismatch"),
            "unexpected error: {err}"
        );
    }

    #[test]
    fn golden_fixtures_decode() {
        let hello = decode(include_str!("../../../../protocol/golden/hello.json")).unwrap();
        match &hello {
            Message::Hello { v, pid, version } => {
                assert_eq!(*v, 7);
                assert_eq!(*pid, 4242);
                assert_eq!(version, "0.2.0");
            }
            _ => panic!("wrong variant"),
        }
        // Semantic roundtrip through this crate's encode/decode.
        let back = decode(&hello.encode()).unwrap();
        assert!(matches!(back, Message::Hello { v: 7, .. }));

        let err_msg = decode(include_str!("../../../../protocol/golden/err.json")).unwrap();
        match err_msg {
            Message::Err { v, code, detail } => {
                assert_eq!(v, 7);
                assert_eq!(code, 4001);
                assert_eq!(detail, "rootfs absent");
            }
            _ => panic!("wrong variant"),
        }

        let kill = decode(include_str!("../../../../protocol/golden/kill.json")).unwrap();
        assert!(matches!(
            kill,
            Message::Kill {
                v: 7,
                id,
            } if id == "launch-fixture"
        ));
    }
    #[test]
    fn protection_flags_are_boolean_and_golden_covers_positive_evidence() {
        assert!(matches!(
            decode(include_str!("../../../../protocol/golden/launch.json")).unwrap(),
            Message::Launch {
                protect_on_disconnect: true,
                ..
            }
        ));
        assert!(matches!(
            decode(include_str!("../../../../protocol/golden/exit.json")).unwrap(),
            Message::Exit {
                tree_exited: true,
                ..
            }
        ));
        for bad in ["null", "1", "\"true\""] {
            let frame = format!(
                r#"{{"v":7,"type":"launch","id":"l","argv":["true"],"protect_on_disconnect":{bad}}}"#
            );
            assert!(decode(&frame).is_err());
        }
        assert!(matches!(
            decode(r#"{"v":7,"type":"exit","id":"l","pid":1}"#).unwrap(),
            Message::Exit {
                tree_exited: false,
                ..
            }
        ));
    }
}
