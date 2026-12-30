//! Guest endpoint for `protocol/control-schema/v1.md` §会话控制协议 v7.
//! The wire type is shared; only this endpoint enforces the incoming version.

use runtime_ipc::{ErrorCode, SessionCtl, RUNTIME_IPC_VERSION};
use serde::Deserialize;

pub const MAX_LINE_BYTES: usize = 64 * 1024;

#[cfg(unix)]
pub fn send_message(
    sock: &mut std::os::unix::net::UnixStream,
    msg: &SessionCtl,
) -> std::io::Result<()> {
    use std::io::Write;
    let mut frame = serde_json::to_vec(msg)?;
    frame.push(b'\n');
    sock.write_all(&frame)
}

#[derive(Debug, PartialEq, Eq)]
pub enum DecodeError {
    Oversized,
    VersionMismatch,
    Invalid { launch: Option<String> },
}

impl DecodeError {
    pub fn reply(&self) -> SessionCtl {
        let (code, detail) = match self {
            Self::Oversized => (ErrorCode::GUEST_INIT_PROTOCOL_ERROR, "line exceeds 64 KiB"),
            Self::VersionMismatch => (
                ErrorCode::GUEST_INIT_VERSION_MISMATCH,
                "protocol version mismatch",
            ),
            Self::Invalid { .. } => (ErrorCode::GUEST_INIT_PROTOCOL_ERROR, "invalid message"),
        };
        SessionCtl::Err {
            v: RUNTIME_IPC_VERSION,
            code: code.0,
            detail: detail.into(),
        }
    }
}

pub fn decode(line: &[u8]) -> Result<SessionCtl, DecodeError> {
    if line.len() > MAX_LINE_BYTES {
        return Err(DecodeError::Oversized);
    }
    let text = std::str::from_utf8(line).map_err(|_| DecodeError::Invalid { launch: None })?;
    match serde_json::from_str::<SessionCtl>(text) {
        Ok(msg) if msg.version() == RUNTIME_IPC_VERSION => Ok(msg),
        Ok(_) => Err(DecodeError::VersionMismatch),
        Err(_) => Err(rejected_frame(text)),
    }
}

/// Decode only the envelope on the error path. A syntactically complete current
/// launch with a bad payload still owns a pending request. Never extract an ID
/// from broken JSON, an ambiguous envelope or another version's message.
fn rejected_frame(text: &str) -> DecodeError {
    #[derive(Deserialize)]
    struct Envelope {
        v: u32,
        #[serde(rename = "type")]
        kind: String,
        id: Option<String>,
    }
    let launch = match serde_json::from_str::<Envelope>(text) {
        Ok(header) if header.v != RUNTIME_IPC_VERSION => return DecodeError::VersionMismatch,
        Ok(header) if header.kind == "launch" => header.id,
        _ => None,
    };
    DecodeError::Invalid { launch }
}

/// Split the socket stream without rescanning or copying whole frames. Only a
/// line crossing a read boundary needs storage. Stop before any oversized tail
/// can be interpreted as a new command, even if it includes a newline.
#[derive(Default)]
pub struct Frames {
    partial: Vec<u8>,
}

impl Frames {
    pub fn feed(
        &mut self,
        bytes: &[u8],
        mut receive: impl FnMut(Result<SessionCtl, DecodeError>) -> bool,
    ) -> bool {
        for part in bytes.split_inclusive(|&byte| byte == b'\n') {
            let complete = part.strip_suffix(b"\n");
            let chunk = complete.unwrap_or(part);
            if self.partial.len() + chunk.len() > MAX_LINE_BYTES {
                receive(Err(DecodeError::Oversized));
                return false;
            }
            if complete.is_none() {
                self.partial.extend_from_slice(chunk);
                continue;
            }
            let result = if self.partial.is_empty() {
                decode(chunk)
            } else {
                self.partial.extend_from_slice(chunk);
                let message = decode(&self.partial);
                self.partial.clear();
                message
            };
            if !receive(result) {
                break;
            }
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn all_current_fixtures_roundtrip_through_the_guest_endpoint() {
        for line in [
            include_bytes!("../../../../protocol/golden/hello.json").as_slice(),
            include_bytes!("../../../../protocol/golden/ack.json"),
            include_bytes!("../../../../protocol/golden/launch.json"),
            include_bytes!("../../../../protocol/golden/started.json"),
            include_bytes!("../../../../protocol/golden/exit.json"),
            include_bytes!("../../../../protocol/golden/kill.json"),
            include_bytes!("../../../../protocol/golden/event.json"),
            include_bytes!("../../../../protocol/golden/shutdown.json"),
            include_bytes!("../../../../protocol/golden/err.json"),
        ] {
            let message = decode(line).unwrap();
            assert_eq!(decode(&serde_json::to_vec(&message).unwrap()), Ok(message));
        }
    }

    #[test]
    fn only_current_unambiguous_launch_failures_have_a_terminal_id() {
        for bad in ["null", "1", "\"true\""] {
            let frame = format!(
                r#"{{"v":7,"type":"launch","id":"l","argv":["true"],"protect_on_disconnect":{bad}}}"#
            );
            assert_eq!(
                decode(frame.as_bytes()),
                Err(DecodeError::Invalid {
                    launch: Some("l".into())
                })
            );
        }
        for frame in [
            include_bytes!("../../../../protocol/golden/malformed.json").as_slice(),
            br#"{"v":7,"type":"launch","id":"l","id":"other"}"#,
            br#"{"v":7,"type":"launch","id":"l","argv":["true"]"#,
            br#"{"v":"7","type":"launch","id":"l"}"#,
            br#"{"v":7.0,"type":"launch","id":"l"}"#,
            br#"{"v":7,"type":"exit","id":"l","pid":2,"tree_exited":1}"#,
            b"{\"v\":7,\"type\":\"ack\",\"unused\":\"\xff\"}",
        ] {
            assert_eq!(decode(frame), Err(DecodeError::Invalid { launch: None }));
        }
    }

    #[test]
    fn wrong_version_precedes_payload_policy_and_never_consumes_a_launch() {
        for frame in [
            include_bytes!("../../../../protocol/golden/stale-hello.json").as_slice(),
            br#"{"type":"launch","v":8,"id":"l","argv":1}"#,
            br#"{"type":"future","v":8}"#,
        ] {
            let error = decode(frame).unwrap_err();
            assert_eq!(error, DecodeError::VersionMismatch);
            assert!(matches!(error.reply(), SessionCtl::Err { code: 4011, .. }));
        }
    }

    #[test]
    fn byte_limit_survives_split_utf8_syntax_errors_and_combined_reads() {
        let mut frames = Frames::default();
        let mut line = r#"{"type":"kill","v":7,"id":"界"}"#.as_bytes().to_vec();
        line.resize(MAX_LINE_BYTES, b' ');
        let split = line.iter().position(|b| !b.is_ascii()).unwrap() + 1;
        let mut messages = Vec::new();
        let mut receive = |message| {
            messages.push(message);
            true
        };
        assert!(frames.feed(&line[..split], &mut receive));
        assert!(frames.feed(&line[split..], &mut receive));
        assert!(frames.feed(b"\n{\n{\"v\":7,\"type\":\"ack\"}\n", &mut receive));
        assert_eq!(
            messages,
            [
                Ok(SessionCtl::Kill {
                    v: 7,
                    id: "界".into()
                }),
                Err(DecodeError::Invalid { launch: None }),
                Ok(SessionCtl::Ack { v: 7 }),
            ]
        );
    }

    #[test]
    fn oversized_frame_closes_once_with_or_without_newline_and_ignores_tail() {
        for tail in [b" ".as_slice(), b" \n{\"v\":7,\"type\":\"shutdown\"}\n"] {
            let mut frames = Frames::default();
            assert!(frames.feed(&vec![b' '; MAX_LINE_BYTES], |_| panic!()));
            let mut replies = Vec::new();
            assert!(!frames.feed(tail, |result| {
                replies.push(result.unwrap_err().reply());
                true
            }));
            assert!(matches!(replies[..], [SessionCtl::Err { code: 4009, .. }]));
        }
    }
}
