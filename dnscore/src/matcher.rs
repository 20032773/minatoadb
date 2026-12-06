//! Compact in-memory DNS rule matching engine.
//!
//! Stores exact blocked hosts in a single contiguous byte arena + sorted span table
//! (binary search, ~14 MB for 460k hosts instead of 460k separate heap String allocations),
//! plus compact wildcard / redirect / allowlist lookup structures.

use std::collections::{HashMap, HashSet};
use std::sync::{OnceLock, RwLock};

use crate::hosts::{LIST_TYPE_ALLOWED, LIST_TYPE_BLOCKED, LIST_TYPE_REDIRECTED};

/// Result of matching a queried hostname against the active rule set.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum MatchDecision {
    Allowed,
    Blocked,
    Redirected(Vec<u8>),
}

#[derive(Default)]
pub struct RuleEngine {
    /// Single contiguous UTF-8 buffer for all exact blocked hostnames (lowercase).
    exact_arena: Vec<u8>,
    /// Sorted `(offset, len)` spans into `exact_arena` for O(log N) binary search with zero heap overhead per host.
    exact_spans: Vec<(u32, u16)>,
    /// Stores `example.com` for `*.example.com` rules.
    wildcard_blocked: HashSet<String>,
    /// Stores pre-parsed 4-byte (IPv4) or 16-byte (IPv6) address for redirected hosts.
    redirected: HashMap<String, Vec<u8>>,
    exact_allowed: HashSet<String>,
    /// Patterns containing `*` or `?` from enabled allowlists.
    wildcard_allowed: Vec<String>,
    loaded: bool,
}

static ENGINE: OnceLock<RwLock<RuleEngine>> = OnceLock::new();

pub fn global_engine() -> &'static RwLock<RuleEngine> {
    ENGINE.get_or_init(|| RwLock::new(RuleEngine::default()))
}

impl RuleEngine {
    /// Whether rules have been loaded into the in-memory engine.
    pub fn is_loaded(&self) -> bool {
        self.loaded
    }

    fn contains_exact_blocked(&self, host: &[u8]) -> bool {
        self.exact_spans
            .binary_search_by(|&(offset, len)| {
                let start = offset as usize;
                let end = start + usize::from(len);
                self.exact_arena[start..end].cmp(host)
            })
            .is_ok()
    }

    /// Decode a binary rule snapshot produced by the host app and build a compact `RuleEngine`.
    ///
    /// Binary format: repeated `[type: u8][host_len: u16 BE][host_bytes][ip_len: u8][ip_bytes]`
    pub fn from_encoded(data: &[u8]) -> Option<Self> {
        let mut exact_arena = Vec::with_capacity(data.len());
        let mut exact_spans: Vec<(u32, u16)> = Vec::new();
        let mut wildcard_blocked = HashSet::new();
        let mut redirected = HashMap::new();
        let mut exact_allowed = HashSet::new();
        let mut wildcard_allowed = Vec::new();

        let mut i = 0;
        while i < data.len() {
            let list_type = *data.get(i)?;
            let hlen = usize::from(u16::from_be_bytes([*data.get(i + 1)?, *data.get(i + 2)?]));
            i += 3;
            let host_bytes = data.get(i..i + hlen)?;
            i += hlen;
            let ip_len = usize::from(*data.get(i)?);
            i += 1;
            let ip_bytes = data.get(i..i + ip_len)?;
            i += ip_len;

            let host_str = std::str::from_utf8(host_bytes).ok()?;
            match list_type {
                LIST_TYPE_BLOCKED => {
                    if let Some(suffix) = host_str.strip_prefix("*.") {
                        wildcard_blocked.insert(suffix.to_ascii_lowercase());
                    } else if let (Ok(offset), Ok(len)) = (
                        u32::try_from(exact_arena.len()),
                        u16::try_from(host_bytes.len()),
                    ) {
                        exact_arena.extend(host_bytes.iter().map(u8::to_ascii_lowercase));
                        exact_spans.push((offset, len));
                    }
                }
                LIST_TYPE_REDIRECTED => {
                    if ip_bytes.len() == 4 || ip_bytes.len() == 16 {
                        redirected.insert(host_str.to_ascii_lowercase(), ip_bytes.to_vec());
                    }
                }
                LIST_TYPE_ALLOWED => {
                    let lower = host_str.to_ascii_lowercase();
                    if lower.contains('*') || lower.contains('?') {
                        wildcard_allowed.push(lower);
                    } else {
                        exact_allowed.insert(lower);
                    }
                }
                _ => {}
            }
        }

        // Sort spans lexicographically by their slice in `exact_arena` for binary search
        exact_spans.sort_unstable_by(|&(o1, l1), &(o2, l2)| {
            let s1 = &exact_arena[o1 as usize..o1 as usize + usize::from(l1)];
            let s2 = &exact_arena[o2 as usize..o2 as usize + usize::from(l2)];
            s1.cmp(s2)
        });
        exact_arena.shrink_to_fit();
        exact_spans.shrink_to_fit();

        Some(RuleEngine {
            exact_arena,
            exact_spans,
            wildcard_blocked,
            redirected,
            exact_allowed,
            wildcard_allowed,
            loaded: true,
        })
    }

    /// Match a hostname (case-insensitive ASCII).
    pub fn match_host(&self, raw_host: &str) -> MatchDecision {
        let mut buf = [0u8; 256];
        let host: &str = if raw_host.len() <= buf.len() {
            for (dst, &src) in buf.iter_mut().zip(raw_host.as_bytes()) {
                *dst = src.to_ascii_lowercase();
            }
            // SAFETY: lowercasing ASCII bytes preserves valid UTF-8
            std::str::from_utf8(&buf[..raw_host.len()]).unwrap_or(raw_host)
        } else {
            return self.match_host_lower(&raw_host.to_ascii_lowercase());
        };
        self.match_host_lower(host)
    }

    fn match_host_lower(&self, host: &str) -> MatchDecision {
        if let Some(ip) = self.redirected.get(host) {
            return MatchDecision::Redirected(ip.clone());
        }
        if self.contains_exact_blocked(host.as_bytes()) {
            return MatchDecision::Blocked;
        }
        if !self.wildcard_blocked.is_empty() {
            let mut rest = host;
            while let Some(dot) = rest.find('.') {
                let parent = &rest[dot + 1..];
                if !parent.contains('.') {
                    // Never match a whole top-level domain
                    break;
                }
                if self.wildcard_blocked.contains(parent) {
                    if self.is_allowed(host) {
                        return MatchDecision::Allowed;
                    }
                    return MatchDecision::Blocked;
                }
                rest = parent;
            }
        }
        MatchDecision::Allowed
    }

    fn is_allowed(&self, host: &str) -> bool {
        if self.exact_allowed.contains(host) {
            return true;
        }
        self.wildcard_allowed
            .iter()
            .any(|pattern| wildcard_match(pattern.as_bytes(), host.as_bytes()))
    }
}

/// Iterative glob matcher supporting `*` (0+ chars) and `?` (1 char).
pub fn wildcard_match(pattern: &[u8], text: &[u8]) -> bool {
    let (mut pi, mut ti) = (0, 0);
    let mut star_pi: Option<usize> = None;
    let mut star_ti = 0;

    while ti < text.len() {
        if pi < pattern.len() && (pattern[pi] == b'?' || pattern[pi] == text[ti]) {
            pi += 1;
            ti += 1;
        } else if pi < pattern.len() && pattern[pi] == b'*' {
            star_pi = Some(pi);
            pi += 1;
            star_ti = ti;
        } else if let Some(sp) = star_pi {
            pi = sp + 1;
            star_ti += 1;
            ti = star_ti;
        } else {
            return false;
        }
    }
    while pi < pattern.len() && pattern[pi] == b'*' {
        pi += 1;
    }
    pi == pattern.len()
}

/// Replace the global rule engine atomically. Returns the number of loaded rules, or `None` on invalid input.
pub fn replace_global_rules(encoded: &[u8]) -> Option<usize> {
    let engine = RuleEngine::from_encoded(encoded)?;
    let total = engine.exact_spans.len()
        + engine.wildcard_blocked.len()
        + engine.redirected.len();
    if let Ok(mut guard) = global_engine().write() {
        *guard = engine;
        Some(total)
    } else {
        None
    }
}

/// Clear the global rule engine and immediately release all native heap memory.
pub fn clear_global_rules() {
    if let Ok(mut guard) = global_engine().write() {
        *guard = RuleEngine::default();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn encode_rules(rules: &[(u8, &str, &[u8])]) -> Vec<u8> {
        let mut out = Vec::new();
        for &(t, host, ip) in rules {
            out.push(t);
            out.extend_from_slice(&(host.len() as u16).to_be_bytes());
            out.extend_from_slice(host.as_bytes());
            out.push(ip.len() as u8);
            out.extend_from_slice(ip);
        }
        out
    }

    #[test]
    fn matches_exact_wildcard_allow_and_redirect() {
        let data = encode_rules(&[
            (LIST_TYPE_BLOCKED, "ads.example.com", &[]),
            (LIST_TYPE_BLOCKED, "*.tracker.org", &[]),
            (LIST_TYPE_REDIRECTED, "local.test", &[127, 0, 0, 1]),
            (LIST_TYPE_ALLOWED, "ok.tracker.org", &[]),
            (LIST_TYPE_ALLOWED, "good-*.tracker.org", &[]),
        ]);
        let engine = RuleEngine::from_encoded(&data).unwrap();
        assert_eq!(engine.match_host("ADS.Example.COM"), MatchDecision::Blocked);
        assert_eq!(engine.match_host("sub.tracker.org"), MatchDecision::Blocked);
        assert_eq!(engine.match_host("a.b.tracker.org"), MatchDecision::Blocked);
        assert_eq!(engine.match_host("ok.tracker.org"), MatchDecision::Allowed);
        assert_eq!(engine.match_host("good-123.tracker.org"), MatchDecision::Allowed);
        assert_eq!(
            engine.match_host("local.test"),
            MatchDecision::Redirected(vec![127, 0, 0, 1])
        );
        assert_eq!(engine.match_host("clean.example.com"), MatchDecision::Allowed);
    }

    #[test]
    fn wildcard_glob_matching() {
        assert!(wildcard_match(b"*.example.com", b"a.b.example.com"));
        assert!(wildcard_match(b"a?c.com", b"abc.com"));
        assert!(!wildcard_match(b"a?c.com", b"ac.com"));
        assert!(wildcard_match(b"*", b"anything.org"));
    }
}
