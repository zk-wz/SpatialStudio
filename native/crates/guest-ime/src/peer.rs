use crate::protocol::{Failure, LIMIT};
use std::fs;
use std::io;
use std::os::unix::fs::{FileTypeExt, PermissionsExt};
use tokio::io::{AsyncBufRead, AsyncBufReadExt, AsyncReadExt};
use tokio::net::{UnixListener, UnixSocket, UnixStream};

pub const ENGINE: &str = "/run/spatialdesktop/chinese-ime.sock";
pub const QT: &str = "/run/spatialdesktop/qt-ime.sock";

pub fn listen(path: &str) -> io::Result<UnixListener> {
    match fs::symlink_metadata(path) {
        Ok(meta) if path == ENGINE && !meta.file_type().is_socket() => {
            return Err(io::ErrorKind::AddrInUse.into());
        }
        Ok(_) => fs::remove_file(path)?,
        Err(e) if e.kind() == io::ErrorKind::NotFound => {}
        Err(e) => return Err(e),
    }
    let socket = UnixSocket::new_stream()?;
    socket.bind(path)?;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))?;
    socket.listen(1)
}

pub fn same_uid(client: &UnixStream, uid: u32) -> io::Result<bool> {
    Ok(client.peer_cred()?.uid() == uid)
}

// read_until retains partially consumed bytes in `line` if select! switches to
// the bus. The limit includes those bytes and the terminating newline.
pub async fn read_frame(
    input: &mut (impl AsyncBufRead + Unpin),
    line: &mut Vec<u8>,
) -> Result<bool, Failure> {
    input
        .take((LIMIT - line.len()) as u64)
        .read_until(b'\n', line)
        .await
        .map_err(|_| Failure::Io)?;
    match line.last() {
        None => Ok(false),
        Some(b'\n') => Ok(true),
        _ => Err(Failure::Value),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::BufReader;

    #[tokio::test]
    async fn partial_frame_cannot_evade_limit_or_consume_next_line() {
        let mut line = vec![b'x'; LIMIT - 2];
        let mut reader = BufReader::with_capacity(1, &b"a\n{}\n{}"[..]);
        assert_eq!(read_frame(&mut reader, &mut line).await, Ok(true));
        assert_eq!(line.len(), LIMIT);
        line.clear();
        assert_eq!(read_frame(&mut reader, &mut line).await, Ok(true));
        assert_eq!(line, b"{}\n");
        line.clear();
        assert_eq!(
            read_frame(&mut reader, &mut line).await,
            Err(Failure::Value)
        );
        line.resize(LIMIT - 1, b'x');
        assert_eq!(
            read_frame(&mut &b"a\n"[..], &mut line).await,
            Err(Failure::Value)
        );
        assert_eq!(line.len(), LIMIT);
    }

    #[tokio::test]
    async fn kernel_peer_credentials_are_required() {
        let (client, _peer) = UnixStream::pair().unwrap();
        let uid = rustix::process::getuid().as_raw();
        assert!(same_uid(&client, uid).unwrap());
        assert!(!same_uid(&client, uid.wrapping_add(1)).unwrap());
    }
}
