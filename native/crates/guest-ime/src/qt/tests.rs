use super::*;
use serde_json::json;
use std::io::BufRead;
use std::process::{Child, Command, Stdio};
use tokio::net::UnixStream;
use zbus::{connection::Builder, Message};

struct Daemon(Child);

impl Drop for Daemon {
    fn drop(&mut self) {
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}

async fn connection(address: &str) -> Connection {
    Builder::address(address).unwrap().build().await.unwrap()
}

async fn host_event(host: &mut BufReader<UnixStream>) -> Value {
    let mut line = Vec::new();
    assert!(peer::read_frame(host, &mut line).await.unwrap());
    serde_json::from_slice(&line).unwrap()
}

async fn next_signal(stream: &mut MessageStream, path: &str, member: &str) -> Message {
    let msg = stream.next().await.unwrap().unwrap();
    assert_eq!(msg.header().path().unwrap().as_str(), path);
    assert_eq!(msg.header().member().unwrap().as_str(), member);
    msg
}

#[tokio::test]
#[ignore = "requires Linux dbus-daemon; runs on an isolated abstract socket"]
async fn qt_portal_owner_focus_and_unicast_order() {
    // Never request a portal name on the developer's desktop session.
    let mut daemon = Daemon(
        Command::new("dbus-daemon")
            .args(["--session", "--nofork", "--print-address=1"])
            .arg(format!(
                "--address=unix:abstract=spatial-ime-{}",
                Uuid::new_v4()
            ))
            .stdout(Stdio::piped())
            .spawn()
            .unwrap(),
    );
    let mut address = String::new();
    std::io::BufReader::new(daemon.0.stdout.take().unwrap())
        .read_line(&mut address)
        .unwrap();
    timeout(Duration::from_secs(5), exercise(address.trim()))
        .await
        .unwrap();
}

async fn exercise(address: &str) {
    let caller = connection(address).await;
    let other = connection(address).await;
    let service = connection(address).await;
    let rule = MatchRule::builder()
        .msg_type(Type::Signal)
        .sender(DBUS)
        .unwrap()
        .interface(DBUS)
        .unwrap()
        .member("NameOwnerChanged")
        .unwrap()
        .add_arg(PORTAL)
        .unwrap()
        .build();
    let mut started = MessageStream::for_match_rule(rule, &other, None)
        .await
        .unwrap();
    let (host, peer) = UnixStream::pair().unwrap();
    let mut host = BufReader::new(host);
    let serving = tokio::spawn(serve(service, peer));
    started.next().await.unwrap().unwrap();
    let options = vec![("display", "x11::13.1")];
    let created = caller
        .call_method(
            Some(PORTAL),
            INPUT_METHOD,
            Some("org.fcitx.Fcitx.InputMethod1"),
            "CreateInputContext",
            &options,
        )
        .await
        .unwrap();
    let (path, identity): (OwnedObjectPath, Vec<u8>) = created.body().deserialize().unwrap();
    let path = path.as_str();
    assert_eq!(
        path,
        format!(
            "/inputcontext/{}",
            Uuid::from_slice(&identity).unwrap().simple()
        )
    );
    let denied = other
        .call_method(Some(PORTAL), path, Some(IC), "FocusIn", &())
        .await
        .unwrap_err();
    assert!(
        matches!(denied, zbus::Error::MethodError(name, _, _) if name.as_str() == "org.freedesktop.DBus.Error.AccessDenied")
    );
    let context = zbus::Proxy::new(&caller, PORTAL, path, IC).await.unwrap();
    context
        .call::<_, _, ()>("SetCapability", &8u64)
        .await
        .unwrap();
    context
        .call::<_, _, ()>("SetCursorRect", &(-1, 2, 3, 4))
        .await
        .unwrap();
    context.call::<_, _, ()>("FocusIn", &()).await.unwrap();
    assert_eq!(
        host_event(&mut host).await,
        json!({"v":1,"epoch":1,"active":true,"password":true,"display":"13","rect":[-1,2,3,4]})
    );
    context
        .call::<_, _, ()>("SetCapability", &0u64)
        .await
        .unwrap();
    let state = host_event(&mut host).await;
    assert_eq!(state["epoch"], 1);
    assert_eq!(state["password"], false);
    context
        .call::<_, _, ()>("SetSurroundingText", &("a𠀋b", 2u32, 2u32))
        .await
        .unwrap();
    let filtered: bool = context
        .call("ProcessKeyEvent", &(97u32, 38u32, 0u32, false, 0u32))
        .await
        .unwrap();
    assert!(!filtered);
    context.call::<_, _, ()>("Reset", &()).await.unwrap();
    assert_eq!(host_event(&mut host).await["epoch"], 2);
    let mut replies = MessageStream::from(&caller);
    for request in [
        json!({"epoch":1,"op":"commit","text":"stale"}),
        json!({"epoch":2,"op":"preedit","text":"ni","cursor":2}),
        json!({"epoch":2,"op":"commit","text":"你"}),
        json!({"epoch":2,"op":"delete","before":1,"after":0}),
        json!({"epoch":2,"op":"delete","before":2,"after":1}),
    ] {
        host.get_mut()
            .write_all(format!("{request}\n").as_bytes())
            .await
            .unwrap();
    }
    let preedit = next_signal(&mut replies, path, "UpdateFormattedPreedit").await;
    assert_eq!(
        preedit
            .body()
            .deserialize::<(Vec<(&str, i32)>, i32)>()
            .unwrap(),
        (vec![("ni", 8)], 2)
    );
    let commit = next_signal(&mut replies, path, "CommitString").await;
    assert_eq!(commit.body().deserialize::<&str>().unwrap(), "你");
    for release in [false, true] {
        let key = next_signal(&mut replies, path, "ForwardKey").await;
        assert_eq!(
            key.body().deserialize::<(u32, u32, bool)>().unwrap(),
            (0xff08, 0, release)
        );
    }
    let delete = next_signal(&mut replies, path, "DeleteSurroundingText").await;
    assert_eq!(delete.body().deserialize::<(i32, u32)>().unwrap(), (-1, 2));
    drop(replies);
    drop(context);
    caller.close().await.unwrap();
    assert_eq!(
        host_event(&mut host).await,
        json!({"v":1,"epoch":3,"active":false})
    );
    drop(host);
    serving.await.unwrap().unwrap();
}
