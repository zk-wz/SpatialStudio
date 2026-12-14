//! A real desktop launcher for registered host applications; no shell or Android command strings.
use serde_json::{json, Value};
use std::io::{Read, Write};
use std::os::unix::net::UnixStream;
use std::path::Path;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

const MAX_FRAME: usize = 8192;
const SOCKET: &str = "/run/spatialdesktop/host-open.sock";

pub fn run() -> Result<(), &'static str> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.is_empty()
        || args.len() > 2
        || !matches!(
            args[0].as_str(),
            "com.zkwz.spatialstudio.player" | "com.zkwz.spatialstudio.files"
        )
    {
        return Err("usage: spatial-host-open <registered-application> [path]");
    }
    let file = args
        .get(1)
        .map(|value| normalize_path(value, args[0] == "com.zkwz.spatialstudio.files"))
        .transpose()?;
    let id = format!(
        "open-{}-{}",
        std::process::id(),
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_err(|_| "clock")?
            .as_nanos()
    );
    let body = json!({"v":1,"requestId":id,"application":args[0],"file":file}).to_string();
    let mut socket = UnixStream::connect(SOCKET).map_err(|_| "host unavailable")?;
    socket
        .set_read_timeout(Some(Duration::from_secs(10)))
        .map_err(|_| "socket timeout")?;
    socket
        .set_write_timeout(Some(Duration::from_secs(5)))
        .map_err(|_| "socket timeout")?;
    exchange(&mut socket, body.as_bytes(), &id)
}

fn normalize_path(value: &str, directory: bool) -> Result<String, &'static str> {
    if value.is_empty() || value.len() > 4096 || value.contains('\0') {
        return Err("invalid file");
    }
    let path = if let Some(uri) = value.strip_prefix("file://") {
        let local = uri
            .strip_prefix("localhost/")
            .map(|p| format!("/{p}"))
            .unwrap_or_else(|| uri.to_owned());
        if !local.starts_with('/') {
            return Err("nonlocal URI");
        }
        let mut bytes = Vec::new();
        let source = local.as_bytes();
        let mut i = 0;
        while i < source.len() {
            if source[i] == b'%' {
                let pair = source.get(i + 1..i + 3).ok_or("invalid URI")?;
                let text = std::str::from_utf8(pair).map_err(|_| "invalid URI")?;
                bytes.push(u8::from_str_radix(text, 16).map_err(|_| "invalid URI")?);
                i += 3;
            } else {
                bytes.push(source[i]);
                i += 1;
            }
        }
        String::from_utf8(bytes).map_err(|_| "invalid URI")?
    } else {
        value.to_owned()
    };
    let file = std::fs::canonicalize(Path::new(&path)).map_err(|_| "file unavailable")?;
    if (directory && !file.is_dir()) || (!directory && !file.is_file()) {
        return Err("unsupported path type");
    }
    let result = file.to_str().ok_or("invalid file encoding")?;
    if result.len() > 4096 {
        return Err("file path too long");
    }
    Ok(result.to_owned())
}

fn exchange(socket: &mut UnixStream, body: &[u8], id: &str) -> Result<(), &'static str> {
    if body.len() > MAX_FRAME {
        return Err("request too large");
    }
    socket
        .write_all(&(body.len() as u32).to_be_bytes())
        .and_then(|_| socket.write_all(body))
        .map_err(|_| "request failed")?;
    let mut header = [0; 4];
    socket
        .read_exact(&mut header)
        .map_err(|_| "response unavailable")?;
    let len = u32::from_be_bytes(header) as usize;
    if len == 0 || len > MAX_FRAME {
        return Err("invalid response length");
    }
    let mut response = vec![0; len];
    socket
        .read_exact(&mut response)
        .map_err(|_| "response incomplete")?;
    let response: Value = serde_json::from_slice(&response).map_err(|_| "invalid response")?;
    if response["v"] != 1 || response["requestId"] != id {
        return Err("invalid response identity");
    }
    if response["result"] != "accepted" {
        return Err("host rejected file or application");
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn local_paths_and_uri_preserve_unicode_spaces_and_shell_characters() {
        let dir = tempfile::tempdir().unwrap();
        let file = dir.path().join("中文 $x; %.mp4");
        std::fs::write(&file, b"fixture").unwrap();
        let path = file.to_str().unwrap();
        assert_eq!(normalize_path(path, false).unwrap(), path);
        let uri = format!("file://{}", path.replace('%', "%25").replace(' ', "%20"));
        assert_eq!(normalize_path(&uri, false).unwrap(), path);
        assert!(normalize_path("file://remote/path.mp4", false).is_err());
        assert!(normalize_path("file:///%zz", false).is_err());
        assert!(normalize_path(dir.path().to_str().unwrap(), false).is_err());
        assert_eq!(
            normalize_path(dir.path().to_str().unwrap(), true).unwrap(),
            dir.path().to_str().unwrap()
        );
        assert!(normalize_path(path, true).is_err());
    }
    #[test]
    fn framed_exchange_requires_matching_version_and_request() {
        for accepted in [true, false] {
            let (mut client, mut server) = UnixStream::pair().unwrap();
            let worker = std::thread::spawn(move || {
                let mut header = [0; 4];
                server.read_exact(&mut header).unwrap();
                let mut data = vec![0; u32::from_be_bytes(header) as usize];
                server.read_exact(&mut data).unwrap();
                assert_eq!(data, b"request");
                let body=json!({"v":1,"requestId":if accepted {"test"} else {"wrong"},"result":"accepted"}).to_string();
                server
                    .write_all(&(body.len() as u32).to_be_bytes())
                    .unwrap();
                server.write_all(body.as_bytes()).unwrap();
            });
            assert_eq!(exchange(&mut client, b"request", "test").is_ok(), accepted);
            worker.join().unwrap();
        }
    }
}
