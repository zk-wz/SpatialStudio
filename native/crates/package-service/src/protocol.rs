//! v5: finish decoding and field selection before taking a database lock.
use serde::{de::Error as _, Deserialize, Deserializer, Serialize};
use serde_json::value::RawValue;
use std::borrow::Cow;

pub const BODY_LIMIT: usize = 65_534;
pub const PAGE: usize = 128;
pub const MAX_ITEMS: usize = 100_000;
const VERSION: i32 = 5;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Error(pub u16, pub Cow<'static, str>);
pub type Result<T, E = Error> = std::result::Result<T, E>;
pub type Reply = Result<Vec<u8>>;

impl Error {
    pub const fn new(code: u16, message: &'static str) -> Self {
        Self(code, Cow::Borrowed(message))
    }
    pub const BAD: Self = Self::new(7001, "invalid request schema");
    pub const BUSY: Self = Self::new(7002, "transaction busy");
    pub const STALE: Self = Self::new(7003, "plan snapshot changed");
    pub const DB: Self = Self::new(7007, "database snapshot unavailable");
    pub const POLICY: Self = Self::new(7007, "upgrade exclusions unavailable");
    pub const POST: Self = Self::new(
        7007,
        "packages installed but upgrade exclusions could not be saved",
    );
    pub const CANCEL: Self = Self::new(7008, "cancelled");
    pub const RECOVERY: Self = Self::new(7006, "interrupted_files_not_restored");
}

// A field can be absent, never JSON null. Keep raw integer lexemes: -0 is legal,
// 0.0 and 0e0 are not. Serde rejects duplicate keys after unescaping.
fn integer<'de, D: Deserializer<'de>>(d: D) -> std::result::Result<Option<i32>, D::Error> {
    <&RawValue>::deserialize(d)?
        .get()
        .parse()
        .map(Some)
        .map_err(D::Error::custom)
}
fn text<'de, D: Deserializer<'de>>(d: D) -> std::result::Result<Option<String>, D::Error> {
    let s = String::deserialize(d)?;
    if s.len() >= 96 || s.contains('\0') {
        return Err(D::Error::custom("invalid text"));
    }
    Ok(Some(s))
}
fn packages<'de, D: Deserializer<'de>>(d: D) -> std::result::Result<Vec<String>, D::Error> {
    let values = Vec::<String>::deserialize(d)?;
    if !(1..=16).contains(&values.len()) || values.iter().any(|s| s.len() >= 64 || s.contains('\0'))
    {
        return Err(D::Error::custom("invalid package array"));
    }
    Ok(values)
}

#[derive(Default, Deserialize)]
#[serde(default, deny_unknown_fields)]
struct Fields {
    #[serde(deserialize_with = "integer")]
    v: Option<i32>,
    #[serde(deserialize_with = "text")]
    id: Option<String>,
    #[serde(deserialize_with = "text")]
    op: Option<String>,
    #[serde(deserialize_with = "text")]
    query: Option<String>,
    #[serde(deserialize_with = "integer")]
    offset: Option<i32>,
    #[serde(deserialize_with = "integer")]
    generation: Option<i32>,
    #[serde(deserialize_with = "text")]
    epoch: Option<String>,
    #[serde(deserialize_with = "text")]
    name: Option<String>,
    #[serde(deserialize_with = "text")]
    tx: Option<String>,
    #[serde(rename = "planHash", deserialize_with = "text")]
    hash: Option<String>,
    #[serde(deserialize_with = "packages")]
    packages: Vec<String>,
}

#[derive(Debug)]
pub enum Query {
    Installed,
    Search(String),
    Details(String),
}
#[derive(Debug)]
pub enum Targets {
    Install(Vec<String>),
    Remove(Vec<String>),
    Upgrade,
}
impl Targets {
    pub fn explicit(&self, name: &str) -> bool {
        matches!(self, Self::Install(names) if names.iter().any(|n| n == name))
    }
}
#[derive(Debug)]
pub struct Identity {
    pub tx: String,
    pub generation: i32,
    pub hash: String,
}
#[derive(Debug)]
pub enum Op {
    Read(Query, usize, Option<(i32, String)>),
    Plan(Targets),
    Page(Identity, usize),
    Commit(Identity, bool),
    Cancel(String),
    Status,
    Recovery,
    RepairLock,
    RepairInstall,
    Retry(String),
}
#[derive(Debug)]
pub struct Request {
    pub id: String,
    pub op: Op,
}

fn name_byte(b: u8) -> bool {
    b.is_ascii_alphanumeric() || b"@._+-".contains(&b)
}
pub fn valid_name(s: &str) -> bool {
    (1..64).contains(&s.len()) && s.bytes().all(name_byte)
}

impl Fields {
    fn parse(line: &str) -> Option<Self> {
        if line.len() > BODY_LIMIT || !line.trim_ascii_start().starts_with('{') {
            return None;
        }
        serde_json::from_str(line).ok()
    }
    fn offset(&mut self) -> Option<usize> {
        let offset = usize::try_from(self.offset.take()?).ok()?;
        (offset <= MAX_ITEMS).then_some(offset)
    }
    fn identity(&mut self) -> Option<Identity> {
        Some(Identity {
            tx: self.tx.take()?,
            generation: self.generation.take()?,
            hash: self.hash.take()?,
        })
    }
    fn request(mut self) -> Option<Request> {
        let id = self.id.take()?;
        if self.v != Some(VERSION)
            || id.is_empty()
            || id.len() >= 80
            || id.bytes().any(|b| b < 32)
            || self.tx.as_ref().is_some_and(|s| s.len() >= 64)
            || self.epoch.as_ref().is_some_and(|s| s.len() >= 64)
        {
            return None;
        }
        let operation = self.op.take()?;
        let op = match operation.as_str() {
            "list_installed" | "search" | "get_details" => {
                let query = match operation.as_str() {
                    "search" => Query::Search(self.query.take().filter(|s| {
                        s.len() < 80 && s.bytes().all(|b| name_byte(b) || b == b'*')
                    })?),
                    "get_details" => Query::Details(self.name.take().filter(|s| valid_name(s))?),
                    _ => Query::Installed,
                };
                let offset = self.offset()?;
                let cursor = self.generation.take().zip(self.epoch.take());
                if offset != 0 && cursor.is_none() {
                    return None;
                }
                Op::Read(query, offset, cursor)
            }
            "plan_install" | "plan_remove" => {
                let names = std::mem::take(&mut self.packages);
                if names.is_empty() || !names.iter().all(|s| valid_name(s)) {
                    return None;
                }
                Op::Plan(if operation == "plan_install" {
                    Targets::Install(names)
                } else {
                    Targets::Remove(names)
                })
            }
            "plan_sysupgrade" => Op::Plan(Targets::Upgrade),
            "get_plan_page" => Op::Page(self.identity()?, self.offset()?),
            "commit" | "commit_repair" => {
                Op::Commit(self.identity()?, operation == "commit_repair")
            }
            "get_tx" => Op::Status,
            "get_recovery_state" => Op::Recovery,
            "cancel" => Op::Cancel(self.tx.take()?),
            "repair_lock" => Op::RepairLock,
            "repair_install" => Op::RepairInstall,
            "retry_postprocessing" => Op::Retry(self.tx.take()?),
            _ => return None,
        };
        if self.query.is_some()
            || self.offset.is_some()
            || self.generation.is_some()
            || self.epoch.is_some()
            || self.name.is_some()
            || self.tx.is_some()
            || self.hash.is_some()
            || !self.packages.is_empty()
        {
            return None;
        }
        Some(Request { id, op })
    }
}

impl Request {
    pub fn parse(line: &str) -> Option<Self> {
        Fields::parse(line)?.request()
    }
}

pub fn ok(id: &str, body: impl Serialize) -> Reply {
    #[derive(Serialize)]
    struct Success<'a, T> {
        v: i32,
        id: &'a str,
        ok: bool,
        #[serde(flatten)]
        body: T,
    }
    serde_json::to_vec(&Success {
        v: VERSION,
        id,
        ok: true,
        body,
    })
    .map_err(|_| Error::DB)
}
pub fn failure(id: &str, error: &Error) -> Vec<u8> {
    #[derive(Serialize)]
    struct Failure<'a> {
        v: i32,
        id: &'a str,
        ok: bool,
        #[serde(rename = "errorCode")]
        code: u16,
        detail: &'a str,
    }
    serde_json::to_vec(&Failure {
        v: VERSION,
        id,
        ok: false,
        code: error.0,
        detail: &error.1,
    })
    .unwrap()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn integer_lexemes_and_unicode() {
        let valid = Fields::parse(
            r#"{"v":-0,"offset":-2147483648,"generation":2147483647,"id":"中\u6587\ud83d\ude42"}"#,
        )
        .unwrap();
        assert_eq!(
            (valid.v, valid.offset, valid.generation),
            (Some(0), Some(i32::MIN), Some(i32::MAX))
        );
        assert_eq!(valid.id.unwrap(), "中文\u{1f642}");
        for bad in [
            "-01",
            "05",
            "0e0",
            "0.0",
            "-",
            "+1",
            "null",
            "\"5\"",
            "2147483648",
            "-2147483649",
        ] {
            assert!(Fields::parse(&format!("{{\"offset\":{bad}}}")).is_none());
        }
        for bad in [
            r#"[]"#,
            r#"{"op":"get_tx","\u006fp":"cancel"}"#,
            r#"{"id":"\u0000"}"#,
            r#"{"id":"\ud800"}"#,
            r#"{"id":"\udc00"}"#,
            r#"{"packages":[]}"#,
            r#"{"packages":[1]}"#,
            r#"{"other":1}"#,
        ] {
            assert!(Fields::parse(bad).is_none());
        }
        for (key, limit) in [("id", 95), ("packages", 63)] {
            for size in [limit, limit + 1] {
                let value = format!("\"{}\"", "a".repeat(size));
                let value = if key == "id" {
                    value
                } else {
                    format!("[{value}]")
                };
                assert_eq!(
                    Fields::parse(&format!("{{\"{key}\":{value}}}")).is_some(),
                    size == limit
                );
            }
        }
    }
    #[test]
    #[ignore = "scripts/test-package-pages-linux.sh supplies the independent reference corpus"]
    fn independent_corpus() {
        let file = std::fs::read_to_string(std::env::var_os("PACKAGE_CORPUS").unwrap()).unwrap();
        assert_eq!(file.lines().count(), 4000);
        for (i, line) in file.lines().enumerate() {
            let (expected, body) = line.split_once('\t').unwrap();
            assert_eq!(Fields::parse(body).is_some(), expected == "1", "case {i}");
        }
    }
}
