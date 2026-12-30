#![forbid(unsafe_code)]
use crate::{
    alpm::{Handle, Package, Transaction},
    identity,
    protocol::{ok, Error, Identity, Query, Reply, Result, Targets, MAX_ITEMS, PAGE},
};
use serde::Serialize;
use std::{
    ffi::{CStr, CString},
    path::Path,
};

fn width(byte: u8) -> usize {
    match byte {
        0..=31 => 6,
        b'"' | b'\\' => 2,
        _ => 1,
    }
}
// Only display text can be shortened. Keep the UTF-8 boundary and account for
// escaped bytes, not character count. File paths are paged without truncation.
fn display(text: &CStr, budget: usize) -> &str {
    let bytes = text.to_bytes();
    let mut used = 0;
    let len = bytes
        .iter()
        .take_while(|&&b| {
            used += width(b);
            used <= budget
        })
        .count();
    std::str::from_utf8(&bytes[..len])
        .unwrap_or_else(|e| std::str::from_utf8(&bytes[..e.valid_up_to()]).unwrap())
}
#[derive(Serialize)]
struct Row<'a> {
    name: &'a str,
    version: &'a str,
    description: &'a str,
    installed: bool,
}
impl<'a> Row<'a> {
    fn new(p: Package<'a>, installed: bool) -> Self {
        Self {
            name: display(p.name(), 76),
            version: display(p.version(), 76),
            description: display(p.description(), 196),
            installed,
        }
    }
}
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Cursor<'a> {
    generation: i32,
    epoch: &'a str,
    offset: usize,
    next_offset: Option<usize>,
}

pub fn read(
    handle: &Handle,
    db: &Path,
    id: &str,
    query: &Query,
    offset: usize,
    generation: i32,
    epoch: &str,
) -> Reply {
    let mut cursor = Cursor {
        generation,
        epoch,
        offset,
        next_offset: None,
    };
    let packages = match query {
        Query::Details(name) => return details(handle, db, id, name, cursor),
        Query::Installed => handle.installed()?,
        Query::Search(text) => {
            handle.search(&CString::new(text.as_str()).map_err(|_| Error::BAD)?)?
        }
    };
    let mut remaining = packages.skip(offset);
    let packages = remaining
        .by_ref()
        .take(PAGE)
        .map(|p| {
            Row::new(
                p,
                matches!(query, Query::Installed) || handle.local(p.name()).is_some(),
            )
        })
        .collect::<Vec<_>>();
    if remaining.next().is_some() {
        cursor.next_offset = Some(offset + packages.len());
    }
    #[derive(Serialize)]
    struct List<'a> {
        #[serde(flatten)]
        cursor: Cursor<'a>,
        packages: Vec<Row<'a>>,
    }
    ok(id, List { cursor, packages })
}

fn details(handle: &Handle, db: &Path, id: &str, name: &str, mut cursor: Cursor<'_>) -> Reply {
    #[derive(Serialize)]
    #[serde(rename_all = "camelCase")]
    struct Detail<'a> {
        #[serde(flatten)]
        cursor: Cursor<'a>,
        #[serde(flatten)]
        row: Row<'a>,
        architecture: &'a str,
        repo: &'a str,
        download_size: i64,
        install_size: i64,
        total_files: usize,
        desktop_files: Vec<&'a str>,
    }
    const INVALID: Error = Error::new(7001, "invalid desktop file page");
    let key = CString::new(name).map_err(|_| Error::BAD)?;
    let local = handle.local(&key);
    let p = local
        .or_else(|| handle.sync(&key))
        .ok_or(Error::new(7001, "unknown package"))?;
    let (download_size, install_size) = p.sizes();
    let mut desktop_files = Vec::new();
    let mut total_files = 0;
    let mut bytes = 0;
    for file in p.files(db)? {
        let Some(base) = file.to_bytes().strip_prefix(b"usr/share/applications/") else {
            continue;
        };
        if !base.ends_with(b".desktop") || base.contains(&b'/') {
            continue;
        }
        total_files += 1;
        if total_files <= cursor.offset || cursor.next_offset.is_some() {
            continue;
        }
        if base.len() > 255 {
            return Err(INVALID);
        }
        let n = 2
            + usize::from(!desktop_files.is_empty())
            + file.to_bytes().iter().copied().map(width).sum::<usize>();
        if desktop_files.len() == PAGE || bytes + n >= 65536 - 1024 {
            cursor.next_offset = Some(cursor.offset + desktop_files.len());
        } else {
            desktop_files.push(file.to_str().map_err(|_| INVALID)?);
            bytes += n;
        }
    }
    if total_files > MAX_ITEMS || cursor.offset > total_files {
        return Err(INVALID);
    }
    ok(
        id,
        Detail {
            cursor,
            row: Row::new(p, local.is_some()),
            architecture: display(p.arch(), 36),
            repo: display(p.repo(), 36),
            download_size,
            install_size,
            total_files,
            desktop_files,
        },
    )
}

#[derive(Serialize)]
struct Item {
    name: String,
    version: String,
    description: String,
}
impl From<Package<'_>> for Item {
    fn from(p: Package<'_>) -> Self {
        Self {
            name: display(p.name(), 76).into(),
            version: display(p.version(), 76).into(),
            description: display(p.description(), 92).into(),
        }
    }
}
enum Change {
    Add(Item),
    Upgrade(Item),
    Remove(Item),
}
#[derive(Default, Serialize)]
#[serde(rename_all = "camelCase")]
struct Totals {
    download_bytes: i64,
    install_bytes: i64,
    unknown_sizes: bool,
}

pub struct Plan {
    pub tx: String,
    pub targets: Targets,
    items: Vec<Change>,
    totals: Totals,
}
impl Plan {
    pub fn capture(transaction: &Transaction<'_>, targets: Targets) -> Result<Self> {
        const TOO_LARGE: Error = Error::new(7007, "plan snapshot unavailable");
        let mut items = Vec::new();
        let mut totals = Totals::default();
        for p in transaction.additions() {
            if items.len() == MAX_ITEMS {
                return Err(TOO_LARGE);
            }
            let (dl, installed) = p.sizes();
            if dl < 0 || installed < 0 {
                return Err(TOO_LARGE);
            }
            totals.download_bytes = totals.download_bytes.checked_add(dl).ok_or(TOO_LARGE)?;
            totals.install_bytes = totals
                .install_bytes
                .checked_add(installed)
                .ok_or(TOO_LARGE)?;
            totals.unknown_sizes |= dl == 0 && installed == 0;
            items.push(if transaction.local(p.name()).is_some() {
                Change::Upgrade(p.into())
            } else {
                Change::Add(p.into())
            });
        }
        for p in transaction.removals() {
            if items.len() == MAX_ITEMS {
                return Err(TOO_LARGE);
            }
            items.push(Change::Remove(p.into()));
        }
        Ok(Self {
            tx: identity::token()?,
            targets,
            items,
            totals,
        })
    }
    pub fn matches(&self, key: &Identity, generation: i32) -> bool {
        key.generation == generation && key.tx == self.tx && key.hash == self.tx
    }
    pub fn page(&self, id: &str, offset: usize, generation: i32) -> Reply {
        #[derive(Serialize)]
        #[serde(rename_all = "camelCase")]
        struct Page<'a> {
            tx: &'a str,
            plan_hash: &'a str,
            generation: i32,
            offset: usize,
            next_offset: Option<usize>,
            total_items: usize,
            adds: Vec<&'a Item>,
            upgrades: Vec<&'a Item>,
            removes: Vec<&'a Item>,
            #[serde(flatten)]
            totals: &'a Totals,
        }
        let total_items = self.items.len();
        if offset > total_items {
            return Err(Error::new(7001, "invalid plan page"));
        }
        let end = (offset + PAGE).min(total_items);
        let mut page = Page {
            tx: &self.tx,
            plan_hash: &self.tx,
            generation,
            offset,
            next_offset: (end < total_items).then_some(end),
            total_items,
            adds: Vec::new(),
            upgrades: Vec::new(),
            removes: Vec::new(),
            totals: &self.totals,
        };
        for item in &self.items[offset..end] {
            match item {
                Change::Add(p) => page.adds.push(p),
                Change::Upgrade(p) => page.upgrades.push(p),
                Change::Remove(p) => page.removes.push(p),
            }
        }
        ok(id, page)
    }
}
