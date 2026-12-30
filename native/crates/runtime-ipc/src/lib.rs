//! Rust mirror of `SpatialStudio/runtime-supervisor-api`.
//!
//! Contract single source: `protocol/control-schema/v1.md`.
//! Rule: any ID format, error-code, or wire-field change MUST bump
//! `RUNTIME_IPC_VERSION` and update that document plus the Kotlin side.

use serde::{Deserialize, Serialize};

/// Mirror of Kotlin `IpcVersion.CURRENT`.
pub const RUNTIME_IPC_VERSION: u32 = 7;

/// This crate's version (reported by the JNI version query).
pub const CRATE_VERSION: &str = env!("CARGO_PKG_VERSION");

/// Business window identity. Format: "win-" + UUID.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct WindowId(pub String);

/// One guest (Linux app) launch attempt. Format: "launch-" + UUID.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct LaunchId(pub String);

/// One app-process session. Format: "s-" + UUID.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct SessionId(pub String);

/// Stable error code table (mirror of Kotlin `ErrorCode`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ErrorCode(pub i32);

impl ErrorCode {
    pub const OK: ErrorCode = ErrorCode(0);

    // Window host (1000)
    pub const CONTAINER_NOT_REGISTERED: ErrorCode = ErrorCode(1001);
    pub const CONTAINER_OPEN_FAILED: ErrorCode = ErrorCode(1002);
    pub const CONTAINER_CLOSE_FAILED: ErrorCode = ErrorCode(1003);
    pub const SURFACE_INVALID: ErrorCode = ErrorCode(1004);
    pub const DENSITY_MISMATCH: ErrorCode = ErrorCode(1005);

    // Diagnostics (2000)
    pub const LOG_WRITE_FAILED: ErrorCode = ErrorCode(2001);
    pub const LOG_OVERFLOW_DROPPED: ErrorCode = ErrorCode(2002);
    pub const EXPORT_FAILED: ErrorCode = ErrorCode(2003);

    // Native bridge (3000)
    pub const NATIVE_LOAD_FAILED: ErrorCode = ErrorCode(3001);
    pub const NATIVE_CALL_FAILED: ErrorCode = ErrorCode(3002);

    // Rootfs manager + runtime supervisor (4000)
    pub const ROOTFS_ABSENT: ErrorCode = ErrorCode(4001);
    pub const ROOTFS_INSTALL_FAILED: ErrorCode = ErrorCode(4002);
    pub const ROOTFS_VERIFY_FAILED: ErrorCode = ErrorCode(4003);
    pub const ROOTFS_SPACE_INSUFFICIENT: ErrorCode = ErrorCode(4004);
    pub const ROOTFS_MANIFEST_INVALID: ErrorCode = ErrorCode(4005);
    pub const SESSION_START_FAILED: ErrorCode = ErrorCode(4006);
    pub const SESSION_STOP_TIMEOUT: ErrorCode = ErrorCode(4007);
    pub const GUEST_CMD_LAUNCH_FAILED: ErrorCode = ErrorCode(4008);
    pub const GUEST_INIT_PROTOCOL_ERROR: ErrorCode = ErrorCode(4009);
    pub const SUPERVISOR_STALE_STATE_RECOVERED: ErrorCode = ErrorCode(4010);
    pub const GUEST_INIT_VERSION_MISMATCH: ErrorCode = ErrorCode(4011);
    pub const ROOTFS_INSTALL_IN_PROGRESS: ErrorCode = ErrorCode(4012);
    pub const WINE_INITIALIZATION_FAILED: ErrorCode = ErrorCode(4013);

    // Compositor host (5000)
    pub const COMPOSITOR_START_FAILED: ErrorCode = ErrorCode(5001);
    pub const COMPOSITOR_EGL_INIT_FAILED: ErrorCode = ErrorCode(5002);
    pub const COMPOSITOR_SURFACE_INVALID: ErrorCode = ErrorCode(5003);
    pub const COMPOSITOR_CLIENT_PROTOCOL_ERROR: ErrorCode = ErrorCode(5004);

    // Buffer bridge / GPU (6000)
    pub const DMABUF_IMPORT_FAILED: ErrorCode = ErrorCode(6001);
    pub const DMABUF_GLOBAL_UNAVAILABLE: ErrorCode = ErrorCode(6002);
    pub const GPU_PROBE_FAILED: ErrorCode = ErrorCode(6003);

    // Package / catalog / IME / audio (7000+). Owned by package-schema/v5.md;
    // adding these does not bump RUNTIME_IPC_VERSION.
    pub const PKG_PROTOCOL_ERROR: ErrorCode = ErrorCode(7001);
    pub const PKG_LOCK_BUSY: ErrorCode = ErrorCode(7002);
    pub const PKG_PLAN_STALE: ErrorCode = ErrorCode(7003);
    pub const PKG_ARCHIVE_INVALID: ErrorCode = ErrorCode(7004);
    pub const PKG_SPACE_INSUFFICIENT: ErrorCode = ErrorCode(7005);
    pub const PKG_RECOVERY_REQUIRED: ErrorCode = ErrorCode(7006);
    pub const PKG_COMMIT_FAILED: ErrorCode = ErrorCode(7007);
    pub const PKG_CANCELLED: ErrorCode = ErrorCode(7008);
    pub const PKG_DEPENDENCY_CONFLICT: ErrorCode = ErrorCode(7009);
    pub const CATALOG_PARSE_FAILED: ErrorCode = ErrorCode(7101);
    pub const CATALOG_EXEC_REJECTED: ErrorCode = ErrorCode(7102);
    pub const IME_UNAVAILABLE: ErrorCode = ErrorCode(7201);
    pub const CLIPBOARD_DENIED: ErrorCode = ErrorCode(7202);
    pub const AUDIO_START_FAILED: ErrorCode = ErrorCode(7301);

    pub const UNKNOWN: ErrorCode = ErrorCode(9999);
}

/// Session-control wire messages (line-delimited JSON over the private Unix
/// socket; fields per `protocol/control-schema/v1.md` §会话控制协议 v7).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum SessionCtl {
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
        env: std::collections::BTreeMap<String, String>,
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
    #[serde(rename = "kill")]
    Kill { v: u32, id: String },
    #[serde(rename = "event")]
    Event {
        v: u32,
        level: String,
        event: String,
        #[serde(default)]
        fields: std::collections::BTreeMap<String, String>,
    },
    #[serde(rename = "shutdown")]
    Shutdown { v: u32 },
    #[serde(rename = "err")]
    Err { v: u32, code: i32, detail: String },
}

impl SessionCtl {
    /// The endpoint, not serde, decides how to reply to a different version.
    pub fn version(&self) -> u32 {
        match self {
            Self::Hello { v, .. }
            | Self::Ack { v }
            | Self::Launch { v, .. }
            | Self::Started { v, .. }
            | Self::Exit { v, .. }
            | Self::Kill { v, .. }
            | Self::Event { v, .. }
            | Self::Shutdown { v }
            | Self::Err { v, .. } => *v,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn session_ctl_roundtrip() {
        let msg = SessionCtl::Launch {
            v: 7,
            id: "launch-test".into(),
            argv: vec!["/usr/bin/bash".into(), "-c".into(), "true".into()],
            env: Default::default(),
            uid: Some(1000),
            gid: Some(1000),
            protect_on_disconnect: false,
        };
        let json = serde_json::to_string(&msg).unwrap();
        let back: SessionCtl = serde_json::from_str(&json).unwrap();
        match back {
            SessionCtl::Launch {
                v,
                id,
                argv,
                uid,
                gid,
                ..
            } => {
                assert_eq!(v, 7);
                assert_eq!(id, "launch-test");
                assert_eq!(argv.len(), 3);
                assert_eq!(uid, Some(1000));
                assert_eq!(gid, Some(1000));
            }
            _ => panic!("wrong variant"),
        }
    }

    #[test]
    fn launch_identity_optional() {
        let with: SessionCtl = SessionCtl::Launch {
            v: 7,
            id: "l1".into(),
            argv: vec!["/usr/bin/id".into()],
            env: Default::default(),
            uid: Some(1000),
            gid: Some(1000),
            protect_on_disconnect: false,
        };
        let json = serde_json::to_string(&with).unwrap();
        assert!(json.contains("\"uid\":1000") && json.contains("\"gid\":1000"));
        let back: SessionCtl = serde_json::from_str(&json).unwrap();
        assert!(matches!(
            back,
            SessionCtl::Launch {
                uid: Some(1000),
                gid: Some(1000),
                ..
            }
        ));

        let without = SessionCtl::Launch {
            v: 7,
            id: "l2".into(),
            argv: vec!["/usr/bin/id".into()],
            env: Default::default(),
            uid: None,
            gid: None,
            protect_on_disconnect: false,
        };
        let json = serde_json::to_string(&without).unwrap();
        assert!(!json.contains("uid") && !json.contains("gid"));
        let back: SessionCtl = serde_json::from_str(&json).unwrap();
        assert!(matches!(
            back,
            SessionCtl::Launch {
                uid: None,
                gid: None,
                ..
            }
        ));
    }

    #[test]
    fn exit_fields_optional() {
        let msg = SessionCtl::Exit {
            v: 7,
            id: "x".into(),
            pid: 7,
            exit_code: Some(0),
            signal: None,
            tree_exited: false,
        };
        let json = serde_json::to_value(&msg).unwrap();
        assert_eq!(json["exit_code"], 0);
        assert!(json.get("signal").is_none());
        assert_eq!(serde_json::from_value::<SessionCtl>(json).unwrap(), msg);
        let missing: SessionCtl =
            serde_json::from_str(r#"{"v":7,"type":"exit","id":"l","pid":1}"#).unwrap();
        assert!(matches!(
            missing,
            SessionCtl::Exit {
                tree_exited: false,
                exit_code: None,
                signal: None,
                ..
            }
        ));
    }

    #[test]
    fn preserves_stale_versions_for_the_endpoint() {
        let stale: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/stale-hello.json"))
                .unwrap();
        assert_eq!(stale.version(), 2);
    }

    #[test]
    fn golden_fixtures_semantic_roundtrip() {
        let (name, decode_result): (&str, Result<SessionCtl, serde_json::Error>) = (
            "hello.json",
            serde_json::from_str(include_str!("../../../../protocol/golden/hello.json")),
        );
        assert!(
            decode_result.is_ok(),
            "fixture {name} failed to decode: {decode_result:?}"
        );
        let hello = decode_result.unwrap();
        assert_eq!(
            hello,
            SessionCtl::Hello {
                v: 7,
                pid: 4242,
                version: "0.2.0".into()
            }
        );

        let ack: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/ack.json")).unwrap();
        assert_eq!(ack, SessionCtl::Ack { v: 7 });

        let launch: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/launch.json")).unwrap();
        let expected_env = [("HOME".to_string(), "/home/spatialdesktop".to_string())]
            .into_iter()
            .collect();
        assert_eq!(
            launch,
            SessionCtl::Launch {
                v: 7,
                id: "launch-fixture".into(),
                argv: vec!["/usr/bin/bash".into(), "-c".into(), "echo hi".into()],
                env: expected_env,
                uid: Some(1000),
                gid: Some(1000),
                protect_on_disconnect: true,
            }
        );

        let started: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/started.json")).unwrap();
        assert_eq!(
            started,
            SessionCtl::Started {
                v: 7,
                id: "launch-fixture".into(),
                pid: 1234
            }
        );

        let exit: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/exit.json")).unwrap();
        assert_eq!(
            exit,
            SessionCtl::Exit {
                v: 7,
                id: "launch-fixture".into(),
                pid: 1234,
                exit_code: Some(0),
                signal: None,
                tree_exited: true,
            }
        );

        let event: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/event.json")).unwrap();
        let expected_fields = [("launchId".to_string(), "launch-fixture".to_string())]
            .into_iter()
            .collect();
        assert_eq!(
            event,
            SessionCtl::Event {
                v: 7,
                level: "info".into(),
                event: "guest_cmd_launch".into(),
                fields: expected_fields,
            }
        );

        let shutdown: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/shutdown.json"))
                .unwrap();
        assert_eq!(shutdown, SessionCtl::Shutdown { v: 7 });

        let err: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/err.json")).unwrap();
        assert_eq!(
            err,
            SessionCtl::Err {
                v: 7,
                code: 4001,
                detail: "rootfs absent".into()
            }
        );

        let kill: SessionCtl =
            serde_json::from_str(include_str!("../../../../protocol/golden/kill.json")).unwrap();
        assert_eq!(
            kill,
            SessionCtl::Kill {
                v: 7,
                id: "launch-fixture".into()
            }
        );

        // Missing `v` is rejected by serde for struct variants that require it.
        let malformed: Result<SessionCtl, _> =
            serde_json::from_str(include_str!("../../../../protocol/golden/malformed.json"));
        assert!(malformed.is_err());
    }
}
