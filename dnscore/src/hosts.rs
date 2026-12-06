//! High-speed streaming parser for hosts files, plain domain lists, AdBlock domain rules,
//! and allowlists, plus hostname and IP validation (replacing Java regex + Guava).

use std::net::IpAddr;

pub const LIST_TYPE_BLOCKED: u8 = 0;
pub const LIST_TYPE_ALLOWED: u8 = 1;
pub const LIST_TYPE_REDIRECTED: u8 = 2;

const MAX_DOMAIN_LENGTH: usize = 253;
const MAX_LABEL_LENGTH: usize = 63;
const MAX_LABEL_COUNT: usize = 127;

/// Parse an IPv4 or IPv6 literal into its raw 4-byte or 16-byte representation.
pub fn parse_ip(ip: &str) -> Option<Vec<u8>> {
    let trimmed = ip.trim();
    let addr: IpAddr = trimmed.parse().ok()?;
    match addr {
        IpAddr::V4(v4) => Some(v4.octets().to_vec()),
        IpAddr::V6(v6) => Some(v6.octets().to_vec()),
    }
}

/// Check if a string is a valid IPv4 or IPv6 address literal.
pub fn is_valid_ip(ip: &str) -> bool {
    ip.trim().parse::<IpAddr>().is_ok()
}

/// Validate a hostname using the same strict rules as Guava's `InternetDomainName.isValid`:
/// - Non-empty, ASCII, <= 253 characters, <= 127 labels
/// - No leading/trailing dot or empty labels (`..`)
/// - Each label is 1..=63 characters, starts and ends with alphanumeric, middle chars alphanumeric/`-`/`_`
/// - The final label (TLD) must not start with an ASCII digit (rejects numeric IPs like `127.0.0.1` and `abc.12c`)
pub fn is_valid_hostname(hostname: &str) -> bool {
    if hostname.is_empty() || hostname.len() > MAX_DOMAIN_LENGTH || !hostname.is_ascii() {
        return false;
    }
    let bytes = hostname.as_bytes();
    if bytes[0] == b'.' || bytes[bytes.len() - 1] == b'.' {
        return false;
    }
    let mut label_count = 0usize;
    let mut last_label: &[u8] = &[];
    for label in bytes.split(|&b| b == b'.') {
        label_count += 1;
        if label_count > MAX_LABEL_COUNT || label.is_empty() || label.len() > MAX_LABEL_LENGTH {
            return false;
        }
        if !label[0].is_ascii_alphanumeric() || !label[label.len() - 1].is_ascii_alphanumeric() {
            return false;
        }
        for &b in label {
            if !(b.is_ascii_alphanumeric() || b == b'-' || b == b'_') {
                return false;
            }
        }
        last_label = label;
    }
    // Final label (TLD) must not begin with a digit (matches Guava InternetDomainName)
    !last_label.is_empty() && !last_label[0].is_ascii_digit()
}

/// Validate a wildcard hostname (`*` and `?` allowed), matching `RegexUtils.isValidWildcardHostname`.
pub fn is_valid_wildcard_hostname(hostname: &str) -> bool {
    if hostname.is_empty() || !hostname.is_ascii() {
        return false;
    }
    let cleared: String = hostname.chars().filter(|&c| c != '*' && c != '?').collect();
    if is_valid_hostname(&cleared) {
        return true;
    }
    let replaced: String = hostname
        .chars()
        .map(|c| if c == '*' || c == '?' { 'a' } else { c })
        .collect();
    is_valid_hostname(&replaced)
}

fn push_record(out: &mut Vec<u8>, list_type: u8, host: &str, redirection: Option<&str>) {
    let host_bytes = host.as_bytes();
    let redir_bytes = redirection.map(str::as_bytes).unwrap_or(&[]);
    if let (Ok(hlen), Ok(rlen)) = (u16::try_from(host_bytes.len()), u16::try_from(redir_bytes.len())) {
        out.push(list_type);
        out.extend_from_slice(&hlen.to_be_bytes());
        out.extend_from_slice(host_bytes);
        out.extend_from_slice(&rlen.to_be_bytes());
        out.extend_from_slice(redir_bytes);
    }
}

fn is_valid_host_for_type(list_type: u8, host: &str) -> bool {
    if list_type == LIST_TYPE_BLOCKED {
        if host.contains('*') || host.contains('?') {
            return false;
        }
        is_valid_hostname(host)
    } else {
        is_valid_wildcard_hostname(host)
    }
}

fn parse_adblock_line(line: &str, out: &mut Vec<u8>) {
    let exception = line.starts_with("@@");
    let rule = &line[if exception { 4 } else { 2 }..];
    let Some(end) = rule.find('^') else {
        return;
    };
    if end == 0 {
        return;
    }
    let options = &rule[end + 1..];
    if !options.is_empty() && options != "|" && options != "$important" {
        return;
    }
    let domain = rule[..end].to_ascii_lowercase();
    if domain.contains('*') || domain.contains('/') || domain.contains(':') {
        return;
    }
    if !is_valid_hostname(&domain) {
        return;
    }
    let list_type = if exception {
        LIST_TYPE_ALLOWED
    } else {
        LIST_TYPE_BLOCKED
    };
    push_record(out, list_type, &domain, None);
    let wildcard = format!("*.{domain}");
    push_record(out, list_type, &wildcard, None);
}

fn parse_allow_line(line: &str, out: &mut Vec<u8>) {
    let stripped = match line.find('#') {
        Some(idx) => &line[..idx],
        None => line,
    };
    let host = stripped.trim();
    if !host.is_empty() && is_valid_wildcard_hostname(host) {
        push_record(out, LIST_TYPE_ALLOWED, host, None);
    }
}

fn parse_plain_domain(line: &str, out: &mut Vec<u8>) {
    let trimmed = line.trim();
    if trimmed.is_empty() {
        return;
    }
    let mut parts = trimmed.split_whitespace();
    let Some(hostname) = parts.next() else {
        return;
    };
    let only_comment = match parts.next() {
        None => true,
        Some(next) => next.starts_with('#'),
    };
    if !only_comment || hostname.contains('#') || hostname == "localhost" || is_valid_ip(hostname) {
        return;
    }
    let lower = hostname.to_ascii_lowercase();
    if is_valid_host_for_type(LIST_TYPE_BLOCKED, &lower) {
        push_record(out, LIST_TYPE_BLOCKED, &lower, None);
    }
}

fn parse_hosts_line(line: &str, redirect_enabled: bool, out: &mut Vec<u8>) {
    // Strip trailing comment first (only after checking leading comment)
    let uncommented = match line.find('#') {
        Some(idx) => &line[..idx],
        None => line,
    };
    let mut tokens = uncommented.split_whitespace();
    let Some(first) = tokens.next() else {
        return;
    };
    let Some(second) = tokens.next() else {
        // Single token on the line: try plain domain list format
        parse_plain_domain(line, out);
        return;
    };
    let ip = first;
    let list_type = if ip == "127.0.0.1" || ip == "0.0.0.0" || ip == "::1" {
        LIST_TYPE_BLOCKED
    } else if redirect_enabled {
        if !is_valid_ip(ip) {
            return;
        }
        LIST_TYPE_REDIRECTED
    } else {
        return;
    };
    let redir = if list_type == LIST_TYPE_REDIRECTED {
        Some(ip)
    } else {
        None
    };
    for hostname in std::iter::once(second).chain(tokens) {
        if hostname == "localhost" {
            continue;
        }
        if is_valid_host_for_type(list_type, hostname) {
            push_record(out, list_type, hostname, redir);
        }
    }
}

/// Parse a UTF-8 (or lossy ASCII) chunk of complete lines from a hosts / AdBlock / allowlist source.
///
/// Output binary layout: repeated `[type: u8][host_len: u16 BE][host][redir_len: u16 BE][redir]`.
pub fn parse_hosts_chunk(data: &[u8], allow_enabled: bool, redirect_enabled: bool) -> Vec<u8> {
    let text = String::from_utf8_lossy(data);
    let mut out = Vec::with_capacity(data.len() / 2);
    for raw_line in text.lines() {
        let line = raw_line.trim_end_matches('\r');
        if line.is_empty() {
            continue;
        }
        let first_byte = line.as_bytes()[0];
        if first_byte == b'#' || first_byte == b'!' || first_byte == b'[' {
            continue;
        }
        if !allow_enabled && (line.starts_with("||") || line.starts_with("@@||")) {
            parse_adblock_line(line.trim(), &mut out);
        } else if allow_enabled {
            parse_allow_line(line, &mut out);
        } else {
            parse_hosts_line(line, redirect_enabled, &mut out);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn decode(encoded: &[u8]) -> Vec<(u8, String, String)> {
        let mut res = Vec::new();
        let mut i = 0;
        while i < encoded.len() {
            let t = encoded[i];
            let hlen = usize::from(u16::from_be_bytes([encoded[i + 1], encoded[i + 2]]));
            i += 3;
            let host = String::from_utf8(encoded[i..i + hlen].to_vec()).unwrap();
            i += hlen;
            let rlen = usize::from(u16::from_be_bytes([encoded[i], encoded[i + 1]]));
            i += 2;
            let redir = String::from_utf8(encoded[i..i + rlen].to_vec()).unwrap();
            i += rlen;
            res.push((t, host, redir));
        }
        res
    }

    #[test]
    fn validates_hostnames_and_wildcards() {
        assert!(is_valid_hostname("foo.com"));
        assert!(is_valid_hostname("f-_-o.cOM"));
        assert!(is_valid_hostname("x"));
        assert!(!is_valid_hostname(""));
        assert!(!is_valid_hostname("127.0.0.1"));
        assert!(!is_valid_hostname("::1"));
        assert!(!is_valid_hostname("abc.12c"));
        assert!(!is_valid_hostname("foo-.com"));
        assert!(!is_valid_hostname("_bar.quux"));
        assert!(!is_valid_hostname(".foo.com"));
        assert!(!is_valid_hostname("baz..com"));

        assert!(is_valid_wildcard_hostname("*.example.com"));
        assert!(is_valid_wildcard_hostname("example.*"));
        assert!(is_valid_wildcard_hostname("*"));
        assert!(!is_valid_wildcard_hostname("abc.12*"));
        assert!(!is_valid_wildcard_hostname("foo*-.com"));
        assert!(!is_valid_wildcard_hostname(".*foo.com"));
    }

    #[test]
    fn parses_hosts_plain_and_adblock() {
        let input = "\
# comment
0.0.0.0 first.example second.example # trailing
127.0.0.1 localhost ads.example
::1 v6.example
Ads.Plain.com
||tracker.org^$important
@@||good.org^
example.com##.banner
";
        let records = decode(&parse_hosts_chunk(input.as_bytes(), false, false));
        let hosts: Vec<(&str, u8)> = records.iter().map(|(t, h, _)| (h.as_str(), *t)).collect();
        assert_eq!(
            hosts,
            vec![
                ("first.example", LIST_TYPE_BLOCKED),
                ("second.example", LIST_TYPE_BLOCKED),
                ("ads.example", LIST_TYPE_BLOCKED),
                ("v6.example", LIST_TYPE_BLOCKED),
                ("ads.plain.com", LIST_TYPE_BLOCKED),
                ("tracker.org", LIST_TYPE_BLOCKED),
                ("*.tracker.org", LIST_TYPE_BLOCKED),
                ("good.org", LIST_TYPE_ALLOWED),
                ("*.good.org", LIST_TYPE_ALLOWED),
            ]
        );
    }

    #[test]
    fn parses_redirects_and_allowlists() {
        let redir = decode(&parse_hosts_chunk(
            b"192.0.2.1 a.example *.b.example\nnot-ip c.example\n",
            false,
            true,
        ));
        assert_eq!(
            redir,
            vec![
                (LIST_TYPE_REDIRECTED, "a.example".into(), "192.0.2.1".into()),
                (LIST_TYPE_REDIRECTED, "*.b.example".into(), "192.0.2.1".into()),
            ]
        );

        let allow = decode(&parse_hosts_chunk(
            b"# allow\nexample.com # bank\n*.sub.org\n",
            true,
            false,
        ));
        assert_eq!(
            allow,
            vec![
                (LIST_TYPE_ALLOWED, "example.com".into(), String::new()),
                (LIST_TYPE_ALLOWED, "*.sub.org".into(), String::new()),
            ]
        );
    }
}
