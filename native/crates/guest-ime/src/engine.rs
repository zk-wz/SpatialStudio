use crate::peer;
use crate::protocol::{self, encode, Composition, Failure, Group, Method, KEYBOARD};
use crate::{DBUS, DBUS_PATH, IC, INPUT_METHOD};
use futures_util::StreamExt;
use rustix::process::{getppid, kill_process, set_parent_process_death_signal, Pid, Signal};
use serde::Serialize;
use serde_json::{json, Value};
use std::fs;
use std::io::{self, BufRead};
use std::os::unix::process::CommandExt;
use std::path::Path;
use std::process::{Child, Command, Stdio};
use std::time::Duration;
use tokio::io::{AsyncWriteExt, BufReader};
use tokio::net::UnixStream;
use tokio::signal::unix::{signal, SignalKind};
use tokio::time::{sleep, timeout};
use zbus::message::Type;
use zbus::zvariant::{DynamicType, OwnedObjectPath};
use zbus::{Connection, Message, MessageStream};

const SERVICE: &str = "org.fcitx.Fcitx5";
const CONTROLLER: &str = "org.fcitx.Fcitx.Controller1";
const IM: &str = "org.fcitx.Fcitx.InputMethod1";
const PREFIX: &str = "/run/spatialdesktop/chinese-ime-component";
// Preedit, FormattedPreedit, KeyEventOrderFix and ClientSideInputPanel.
const CAPABILITIES: u64 = (1 << 1) | (1 << 4) | (1 << 37) | (1 << 39);
const PROFILE: &str = "[Groups/0]\nName=Default\nDefault Layout=us\nDefaultIM=pinyin\n\n[Groups/0/Items/0]\nName=keyboard-us\nLayout=\n\n[Groups/0/Items/1]\nName=pinyin\nLayout=\n\n[GroupOrder]\n0=Default\n";

// Run in the child, then replace it in place. The parent can disappear before
// prctl takes effect, in which case there is no longer a session to serve.
pub fn exec_bus(parent: u32) -> Result<(), Failure> {
    set_parent_process_death_signal(Some(Signal::TERM)).map_err(io::Error::from)?;
    if Pid::as_raw(getppid()) as u32 != parent {
        return Err(Failure::Io);
    }
    Err(Command::new("/usr/bin/dbus-daemon")
        .args(["--nofork", "--session", "--print-address=1"])
        .exec()
        .into())
}

struct Service(Child);

impl Service {
    fn bus() -> io::Result<(Self, String)> {
        let mut daemon = Command::new("/proc/self/exe")
            .arg("--bus")
            .arg(std::process::id().to_string())
            .stdout(Stdio::piped())
            .spawn()
            .map(Self)?;
        let output = daemon.0.stdout.take().unwrap();
        let address = io::BufReader::new(output)
            .lines()
            .next()
            .ok_or(io::ErrorKind::UnexpectedEof)??;
        Ok((daemon, address))
    }

    fn engine(address: &str) -> io::Result<Self> {
        let home = std::env::home_dir().ok_or(io::ErrorKind::NotFound)?;
        let config = home.join(".config/spatialstudio/chinese-ime");
        fs::create_dir_all(config.join("fcitx5"))?;
        let profile = config.join("fcitx5/profile");
        if !profile.exists() {
            fs::write(profile, PROFILE)?;
        }
        let dirs = |dir: &str| format!("{PREFIX}/usr/{dir}:/usr/{dir}");
        Command::new(Path::new(PREFIX).join("usr/bin/fcitx5"))
            .arg("--disable=classicui,kimpanel,xcb,wayland,waylandim,ibusfrontend,fcitx4frontend,xim,notificationitem,notifications,clipboard,cloudpinyin")
            .arg("--enable=keyboard,dbus,dbusfrontend,pinyin,punctuation")
            .env("DBUS_SESSION_BUS_ADDRESS", address)
            .env("LD_LIBRARY_PATH", Path::new(PREFIX).join("usr/lib"))
            .env("FCITX_ADDON_DIRS", dirs("lib/fcitx5"))
            .env("FCITX_DATA_DIRS", dirs("share/fcitx5"))
            .env("XDG_DATA_DIRS", dirs("share"))
            .env("LIBIME_MODEL_DIRS", dirs("lib/libime"))
            .env("XDG_CONFIG_HOME", config)
            .env("XDG_CACHE_HOME", home.join(".cache/spatialstudio/chinese-ime"))
            .env("XDG_DATA_HOME", home.join(".local/share/spatialstudio/chinese-ime"))
            .env("DISPLAY", "")
            .env("WAYLAND_DISPLAY", "")
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
            .map(Self)
    }

    async fn owner(&mut self, bus: &Connection) -> Result<String, Failure> {
        for _ in 0..100 {
            let query =
                bus.call_method(Some(DBUS), DBUS_PATH, Some(DBUS), "GetNameOwner", &SERVICE);
            if let Ok(Ok(reply)) = timeout(Duration::from_millis(100), query).await {
                return Ok(reply.body().deserialize()?);
            }
            if self.0.try_wait()?.is_some() {
                break;
            }
            sleep(Duration::from_millis(50)).await;
        }
        Err(Failure::Bus(None))
    }
}

impl Drop for Service {
    fn drop(&mut self) {
        if let Ok(None) = self.0.try_wait() {
            let _ = kill_process(Pid::from_child(&self.0), Signal::TERM);
            let _ = self.0.wait();
        }
    }
}

impl From<io::Error> for Failure {
    fn from(_: io::Error) -> Self {
        Self::Io
    }
}

impl From<zbus::Error> for Failure {
    fn from(error: zbus::Error) -> Self {
        match error {
            zbus::Error::MethodError(name, _, _) => Self::Bus(Some(name.to_string())),
            _ => Self::Bus(None),
        }
    }
}

struct Context {
    window: String,
    epoch: i64,
    path: OwnedObjectPath,
    composition: Composition,
}

impl Context {
    fn signal(&mut self, owner: &str, msg: &Message) -> Result<(), Failure> {
        let header = msg.header();
        if header.sender().map(|n| n.as_str()) != Some(owner)
            || header.interface().map(|n| n.as_str()) != Some(IC)
            || header.path().map(|p| p.as_str()) != Some(self.path.as_str())
        {
            return Ok(());
        }
        let body = msg.body();
        match header.member().map(|n| n.as_str()) {
            Some("CommitString") => self.composition.commit(body.deserialize()?),
            Some("UpdateClientSideUI") => self.composition.panel(body.deserialize()?),
            Some("UpdateFormattedPreedit") => self.composition.preedit(body.deserialize()?),
            _ => {}
        }
        Ok(())
    }
}

struct Session {
    bus: Connection,
    messages: MessageStream,
    owner: String,
    current: Option<Context>,
    last_method: &'static str,
}

impl Session {
    async fn call(
        &mut self,
        interface: &str,
        method: &'static str,
        body: &(impl Serialize + DynamicType),
    ) -> Result<Message, Failure> {
        self.last_method = method;
        let path = match interface {
            CONTROLLER => "/controller",
            IM => INPUT_METHOD,
            _ => self.current.as_ref().ok_or(Failure::Value)?.path.as_str(),
        };
        let call = Message::method_call(path, method)?
            .destination(SERVICE)?
            .interface(interface)?
            .build(body)?;
        timeout(Duration::from_secs(3), self.exchange(call))
            .await
            .map_err(|_| Failure::Bus(None))?
    }

    // Fcitx unicasts all context signals to our unique bus name. Receive them
    // and replies on one ordered stream, not one independently scheduled task
    // per signal type. Serial matching also excludes timed-out calls.
    async fn exchange(&mut self, call: Message) -> Result<Message, Failure> {
        let serial = call.primary_header().serial_num();
        self.bus.send(&call).await?;
        while let Some(result) = self.messages.next().await {
            let msg = result?;
            if msg.message_type() == Type::Signal {
                if let Some(context) = self.current.as_mut() {
                    context.signal(&self.owner, &msg)?;
                }
            } else if msg.header().reply_serial() == Some(serial) {
                match msg.message_type() {
                    Type::MethodReturn => return Ok(msg),
                    Type::Error => return Err(zbus::Error::from(msg).into()),
                    _ => {}
                }
            }
        }
        Err(Failure::Bus(None))
    }

    async fn reset(&mut self) -> Result<(), Failure> {
        if self.current.is_some() {
            for method in ["Reset", "FocusOut", "DestroyIC"] {
                self.call(IC, method, &()).await?;
            }
            self.current = None;
        }
        Ok(())
    }

    async fn methods(&mut self, out: &mut Vec<u8>) -> Result<(), Failure> {
        self.call(CONTROLLER, "Refresh", &()).await?;
        let body = self
            .call(CONTROLLER, "AvailableInputMethods", &())
            .await?
            .body();
        let (group, response) = protocol::discovery(&body.deserialize::<Vec<Method<'_>>>()?);
        self.call(
            CONTROLLER,
            "SetInputMethodGroupInfo",
            &("Default", "us", group),
        )
        .await?;
        encode(out, &response)
    }

    async fn prepare(&mut self, window: &str, epoch: i64, request: &Value) -> Result<(), Failure> {
        if self
            .current
            .as_ref()
            .is_some_and(|c| c.window == window && c.epoch == epoch)
        {
            return Ok(());
        }
        self.reset().await?;
        let engine = match request.get("engine") {
            None => "pinyin",
            Some(value) => value.as_str().ok_or(Failure::Value)?,
        };
        let available = self
            .call(CONTROLLER, "AvailableInputMethods", &())
            .await?
            .body();
        let entries: Vec<Method<'_>> = available.deserialize()?;
        if !entries.iter().any(|item| item.0 == engine)
            || !entries.iter().any(|item| item.0 == KEYBOARD)
        {
            return Err(Failure::Value);
        }
        let group = self
            .call(CONTROLLER, "InputMethodGroupInfo", &"Default")
            .await?
            .body();
        let (layout, items): (&str, Group<'_>) = group.deserialize()?;
        if let Some(updated) = protocol::default_group(&items, engine) {
            self.call(
                CONTROLLER,
                "SetInputMethodGroupInfo",
                &("Default", layout, updated),
            )
            .await?;
        }
        let options = [
            ("program", "SpatialStudio"),
            ("display", "wayland:spatialstudio"),
        ];
        let response = self.call(IM, "CreateInputContext", &&options[..]).await?;
        let (path, _): (OwnedObjectPath, Vec<u8>) = response.body().deserialize()?;
        self.current = Some(Context {
            window: window.to_owned(),
            epoch,
            path,
            composition: Composition::default(),
        });
        self.call(IC, "SetCapability", &CAPABILITIES).await?;
        self.call(IC, "FocusIn", &()).await?;
        self.call(CONTROLLER, "SetCurrentIM", &engine).await?;
        let activate = request["chinese"].as_bool().unwrap_or(true);
        self.call(
            CONTROLLER,
            if activate { "Activate" } else { "Deactivate" },
            &(),
        )
        .await?;
        Ok(())
    }

    async fn request(&mut self, r: &Value, out: &mut Vec<u8>) -> Result<(), Failure> {
        let epoch = protocol::epoch(r)?;
        let op = r["op"].as_str().unwrap_or_default();
        if op == "methods" {
            return self.methods(out).await;
        }
        if op == "reset" {
            self.reset().await?;
            return encode(
                out,
                &json!({"v":1,"handled":true,"preedit":"","cursor":0,"candidates":[],"index":-1,"previous":false,"next":false,"commits":[]}),
            );
        }
        self.prepare(protocol::window(r)?, epoch, r).await?;
        let handled = match op {
            "prepare" => return encode(out, &json!({"v":1,"prepared":true})),
            "key" => self
                .call(IC, "ProcessKeyEvent", &protocol::key(r)?)
                .await?
                .body()
                .deserialize()?,
            "select" => {
                self.call(IC, "SelectCandidate", &protocol::index(r)?)
                    .await?;
                true
            }
            "previous" | "next" => {
                self.call(
                    IC,
                    if op == "previous" {
                        "PrevPage"
                    } else {
                        "NextPage"
                    },
                    &(),
                )
                .await?;
                true
            }
            _ => return Err(Failure::Value),
        };
        // KeyEventOrderFix releases blocked signals *after* the key reply. A
        // subsequent State reply from the very same engine is a FIFO fence,
        // covering those commits as well as any CurrentIM transition. No timer.
        let state: i32 = self
            .call(CONTROLLER, "State", &())
            .await?
            .body()
            .deserialize()?;
        let force = r["fullUI"].as_bool().unwrap_or(false);
        self.current
            .as_mut()
            .ok_or(Failure::Value)?
            .composition
            .reply(out, state == 2, handled, force)
    }

    async fn client(&mut self, stream: &mut UnixStream) -> Result<(), Failure> {
        let (input, mut output) = stream.split();
        let mut input = BufReader::new(input);
        let mut line = Vec::new();
        let mut out = Vec::new();
        while peer::read_frame(&mut input, &mut line).await? {
            let request = serde_json::from_slice(&line).map_err(|_| Failure::Json)?;
            self.request(&request, &mut out).await?;
            output.write_all(&out).await?;
            line.clear();
        }
        Ok(())
    }
}

pub async fn run(uid: u32) -> Result<(), Failure> {
    let mut exits = signal(SignalKind::child())?;
    let (mut daemon, address) = Service::bus()?;
    let mut engine = Service::engine(&address)?;
    let bus = zbus::connection::Builder::address(address.as_str())?
        .build()
        .await?;
    let owner = engine.owner(&bus).await?;
    let serving = serve(uid, bus, owner);
    tokio::pin!(serving);
    loop {
        tokio::select! {
            result = &mut serving => return result,
            _ = exits.recv() => {
                if daemon.0.try_wait()?.is_some() || engine.0.try_wait()?.is_some() {
                    return Err(Failure::Bus(None));
                }
            }
        }
    }
}

async fn serve(uid: u32, bus: Connection, owner: String) -> Result<(), Failure> {
    let mut session = Session {
        messages: MessageStream::from(&bus),
        bus,
        owner,
        current: None,
        last_method: "",
    };
    let listener = peer::listen(peer::ENGINE)?;
    loop {
        let (mut client, _) = listener.accept().await?;
        if !peer::same_uid(&client, uid)? {
            continue;
        }
        if let Err(error) = session.client(&mut client).await {
            let mut out = Vec::new();
            encode(&mut out, &error.reply(session.last_method))?;
            let _ = client.write_all(&out).await;
        }
        let _ = session.reset().await;
        // A failed teardown must never make a new peer inherit the old editor.
        session.current = None;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unicast_signals_are_scoped_to_owner_and_context() {
        let mut context = Context {
            window: "win-a".to_owned(),
            epoch: 2,
            path: OwnedObjectPath::try_from("/inputcontext/2").unwrap(),
            composition: Composition::default(),
        };
        for (sender, path, text) in [
            (":1.7", "/inputcontext/1", "old"),
            (":1.9", "/inputcontext/2", "other"),
            (":1.7", "/inputcontext/2", "first"),
            (":1.7", "/inputcontext/2", "second"),
        ] {
            let message = Message::signal(path, IC, "CommitString")
                .unwrap()
                .sender(sender)
                .unwrap()
                .build(&text)
                .unwrap();
            context.signal(":1.7", &message).unwrap();
        }
        let mut out = Vec::new();
        context
            .composition
            .reply(&mut out, true, true, false)
            .unwrap();
        let response: Value = serde_json::from_slice(&out).unwrap();
        assert_eq!(response["commits"], json!(["first", "second"]));
    }
}
