//! Bounded, byte-only XML inclusion before SVG interpretation. This is an
//! explicit subset: UTF-8 base64 XML data URIs, parse=xml, no XPointer/fallback.
//! Namespace-aware source ranges preserve CSS, IDs and nested SVG viewports.
use crate::{Error, MAX_INPUT};
use base64::{engine::general_purpose::STANDARD, Engine};
use roxmltree::{Document, ParsingOptions};

const XI: &str = "http://www.w3.org/2001/XInclude";
const MAX_NODES: u32 = 100_000;
const MAX_XML_DEPTH: usize = 128;
const MAX_INCLUDE_DEPTH: usize = 8;

struct Budget {
    bytes: usize,
    nodes: u32,
}

fn parse<'a>(text: &'a str, budget: &mut Budget) -> Result<Document<'a>, Error> {
    budget.bytes = budget
        .bytes
        .checked_add(text.len())
        .filter(|n| *n <= MAX_INPUT)
        .ok_or(Error::InputLimit)?;
    let doc = Document::parse_with_options(
        text,
        ParsingOptions {
            allow_dtd: false,
            nodes_limit: MAX_NODES.saturating_sub(budget.nodes),
            ..Default::default()
        },
    )
    .map_err(|_| Error::InvalidImage)?;
    for _ in doc.descendants() {
        budget.nodes = budget
            .nodes
            .checked_add(1)
            .filter(|n| *n <= MAX_NODES)
            .ok_or(Error::InputLimit)?;
    }
    check_depth(&doc)?;
    Ok(doc)
}

fn check_depth(doc: &Document<'_>) -> Result<(), Error> {
    for node in doc.descendants() {
        if node.ancestors().take(MAX_XML_DEPTH + 1).count() > MAX_XML_DEPTH {
            return Err(Error::InputLimit);
        }
    }
    Ok(())
}

fn append(out: &mut String, text: &str) -> Result<(), Error> {
    if out
        .len()
        .checked_add(text.len())
        .is_none_or(|n| n > MAX_INPUT)
    {
        return Err(Error::InputLimit);
    }
    out.push_str(text);
    Ok(())
}

/// Suppress xml:base/lang fixup: no external resources are ever resolved and
/// callers supply fonts explicitly. Keep namespace scope exact, including an
/// absent default namespace, rather than inheriting the wrapper's SVG namespace.
pub(super) fn with_document<T>(
    text: &str,
    consume: impl FnOnce(&Document<'_>) -> Result<T, Error>,
) -> Result<T, Error> {
    let mut budget = Budget { bytes: 0, nodes: 0 };
    let doc = parse(text, &mut budget)?;
    if !doc
        .descendants()
        .any(|n| n.tag_name().namespace() == Some(XI))
    {
        return consume(&doc);
    }
    let expanded = expand_document(text, &doc, &mut budget, 0, false)?;
    drop(doc);
    let doc = Document::parse_with_options(
        &expanded,
        ParsingOptions {
            allow_dtd: false,
            nodes_limit: MAX_NODES,
            ..Default::default()
        },
    )
    .map_err(|_| Error::InvalidImage)?;
    check_depth(&doc)?;
    consume(&doc)
}

fn expand_document(
    text: &str,
    doc: &Document<'_>,
    budget: &mut Budget,
    depth: usize,
    included: bool,
) -> Result<String, Error> {
    let root = doc.root_element();
    // A source image/document root must be actual content; replacing a root
    // include itself is outside this subset, never silently dropped.
    if root.tag_name().namespace() == Some(XI) {
        return Err(Error::Unsupported);
    }
    let range = if included {
        root.range()
    } else {
        0..text.len()
    };
    let mut out = String::new();
    let mut cursor = range.start;
    if included && root.lookup_namespace_uri(None).is_none() {
        let start = range.start + 1;
        let end = text[start..]
            .find(|c: char| c.is_ascii_whitespace() || c == '/' || c == '>')
            .map(|n| start + n)
            .ok_or(Error::InvalidImage)?;
        append(&mut out, &text[cursor..end])?;
        append(&mut out, " xmlns=\"\"")?;
        cursor = end;
    }
    for node in root
        .descendants()
        .filter(|n| n.tag_name().namespace() == Some(XI))
    {
        if node.range().start < cursor {
            continue;
        }
        if node.tag_name().name() != "include" {
            return Err(Error::Unsupported);
        }
        if depth >= MAX_INCLUDE_DEPTH {
            return Err(Error::InputLimit);
        }
        if node
            .attributes()
            .any(|a| a.namespace().is_some() || !matches!(a.name(), "href" | "parse"))
            || node.attribute("parse").is_some_and(|s| s != "xml")
            || node
                .children()
                .any(|n| n.is_element() || n.is_text() && !n.text().unwrap_or("").trim().is_empty())
        {
            return Err(Error::Unsupported);
        }
        let href = node.attribute("href").ok_or(Error::InvalidImage)?;
        if !href.starts_with("data:") {
            return Err(Error::ExternalResource);
        }
        let (meta, encoded) = href[5..].split_once(',').ok_or(Error::InvalidImage)?;
        if !matches!(
            meta,
            "text/xml;base64"
                | "application/xml;base64"
                | "image/svg+xml;base64"
                | "text/xml;charset=utf-8;base64"
                | "application/xml;charset=utf-8;base64"
                | "image/svg+xml;charset=utf-8;base64"
        ) {
            return Err(Error::Unsupported);
        }
        // Check a conservative upper bound before allocating decoded bytes.
        let upper = encoded
            .len()
            .checked_add(3)
            .and_then(|n| n.checked_div(4))
            .and_then(|n| n.checked_mul(3))
            .ok_or(Error::InputLimit)?;
        if upper > MAX_INPUT.saturating_sub(budget.bytes) {
            return Err(Error::InputLimit);
        }
        let bytes = STANDARD.decode(encoded).map_err(|_| Error::InvalidImage)?;
        let inner = std::str::from_utf8(&bytes).map_err(|_| Error::InvalidImage)?;
        let inner_doc = parse(inner, budget)?;
        let expanded = expand_document(inner, &inner_doc, budget, depth + 1, true)?;
        append(&mut out, &text[cursor..node.range().start])?;
        append(&mut out, &expanded)?;
        cursor = node.range().end;
    }
    append(&mut out, &text[cursor..range.end])?;
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    fn expand(text: &str) -> Result<String, Error> {
        with_document(text, |doc| Ok(doc.input_text().to_owned()))
    }

    fn wrap(content: &str) -> String {
        format!(
            r#"<svg xmlns="http://www.w3.org/2000/svg" xmlns:i="{XI}" width="1" height="1"><i:include href="data:application/xml;base64,{}"/></svg>"#,
            STANDARD.encode(content)
        )
    }
    #[test]
    fn namespace_scope_and_nested_inclusions_survive() {
        let inner = wrap(
            r#"<s:g xmlns:s="http://www.w3.org/2000/svg"><metadata/><s:rect width="1" height="1"/></s:g>"#,
        );
        let outer = wrap(&inner);
        let expanded = expand(&outer).unwrap();
        let doc = Document::parse(&expanded).unwrap();
        assert!(!doc
            .descendants()
            .any(|n| n.tag_name().namespace() == Some(XI)));
        assert!(doc
            .descendants()
            .any(|n| n.has_tag_name(("http://www.w3.org/2000/svg", "rect"))));
        assert!(doc.descendants().any(|n| n.has_tag_name("metadata")));
        assert!(!doc
            .descendants()
            .any(|n| n.has_tag_name(("http://www.w3.org/2000/svg", "metadata"))));
    }
    #[test]
    fn external_unsupported_and_malformed_inputs_fail_closed() {
        for href in [
            "file:///private/icon",
            "https://example.invalid/icon",
            "relative.svg",
        ] {
            let svg = format!(r#"<svg xmlns:i="{XI}"><i:include href="{href}"/></svg>"#);
            assert_eq!(expand(&svg).unwrap_err(), Error::ExternalResource);
        }
        let svg = wrap("<svg/>");
        for attr in ["parse=\"text\"", "xpointer=\"x\"", "encoding=\"UTF-16\""] {
            assert_eq!(
                expand(&svg.replace("<i:include", &format!("<i:include {attr}"))).unwrap_err(),
                Error::Unsupported
            );
        }
        for content in [
            "not xml",
            "<!DOCTYPE svg [<!ENTITY x 'x'>]><svg>&x;</svg>",
            "<svg>",
        ] {
            assert_eq!(expand(&wrap(content)).unwrap_err(), Error::InvalidImage);
        }
        let bad = svg.replace(&STANDARD.encode("<svg/>"), "%%%");
        assert_eq!(expand(&bad).unwrap_err(), Error::InvalidImage);
        assert_eq!(
            expand(&svg.replace("base64", "charset=bogus;base64")).unwrap_err(),
            Error::Unsupported
        );
        let fallback = format!(
            r#"<svg xmlns:i="{XI}"><i:include href="data:text/xml;base64,eA=="><i:fallback/></i:include></svg>"#
        );
        assert_eq!(expand(&fallback).unwrap_err(), Error::Unsupported);
        let external = wrap(
            r#"<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"><image href="file:///private/icon" width="1" height="1"/></svg>"#,
        );
        assert!(matches!(
            crate::decode(external.as_bytes(), 2, None, &[]),
            Err(Error::ExternalResource)
        ));
    }
    #[test]
    fn aggregate_budgets_bound_recursive_expansion() {
        let mut xml = "<svg/>".to_owned();
        for _ in 0..=MAX_INCLUDE_DEPTH {
            xml = wrap(&xml);
        }
        assert_eq!(expand(&xml).unwrap_err(), Error::InputLimit);
        let deep = format!(
            "{}{}",
            "<g>".repeat(MAX_XML_DEPTH),
            "</g>".repeat(MAX_XML_DEPTH)
        );
        assert_eq!(expand(&wrap(&deep)).unwrap_err(), Error::InputLimit);
        let inner = format!("{}<svg/>{}", "<g>".repeat(70), "</g>".repeat(70));
        let combined = format!("{}{}{}", "<g>".repeat(70), wrap(&inner), "</g>".repeat(70));
        assert!(matches!(
            crate::decode(combined.as_bytes(), 2, None, &[]),
            Err(Error::InputLimit)
        ));
        let inner = format!("<g>{}</g>", "<g/>".repeat(60_000));
        let twice = wrap(&inner).replace(
            "</svg>",
            &format!(
                "<i:include href=\"data:text/xml;base64,{}\"/></svg>",
                STANDARD.encode(&inner)
            ),
        );
        assert!(expand(&twice).is_err());
        let mut budget = Budget {
            bytes: MAX_INPUT - 1,
            nodes: 0,
        };
        assert_eq!(parse("<svg/>", &mut budget).unwrap_err(), Error::InputLimit);
        let mut out = "x".repeat(MAX_INPUT);
        assert_eq!(append(&mut out, "x"), Err(Error::InputLimit));
    }
}
