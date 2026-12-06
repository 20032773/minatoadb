//! DNS messages: read the question of a query and build the blocked or redirected answers.
//!
//! The parsing never panics and never reads out of bounds: an unexpected message is a `None`.

/// The DNS header size.
const HEADER_LENGTH: usize = 12;
/// The maximum number of labels (and compression jumps) followed in a name.
const MAX_LABELS: usize = 128;
/// The TTL of the blocked and redirected answers, short enough to unblock a host quickly.
pub const ANSWER_TTL: u32 = 5;
/// The owner and server name of the negative caching SOA record, in an invalid top level domain.
const SOA_NAME: &[&[u8]] = &[b"minatoadb", b"vpn", b"invalid"];

const TYPE_A: u16 = 1;
const TYPE_SOA: u16 = 6;
const TYPE_AAAA: u16 = 28;
const CLASS_IN: u16 = 1;
const RCODE_SERVFAIL: u16 = 2;

/// The question of a DNS query.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Question {
    /// The queried name, dot separated without the root dot (`www.example.com`), with the
    /// characters other than letters, digits, `-` and `_` escaped as `\DDD`.
    pub name: String,
    pub record_type: u16,
    pub class: u16,
    /// The end offset of the question in the message.
    pub end: usize,
}

fn read_u16(data: &[u8], offset: usize) -> Option<u16> {
    let bytes = data.get(offset..offset.checked_add(2)?)?;
    Some(u16::from_be_bytes([bytes[0], bytes[1]]))
}

/// Read a name, following compression pointers, and get the offset right after it.
fn read_name(message: &[u8], start: usize) -> Option<(String, usize)> {
    let mut name = String::new();
    let mut offset = start;
    let mut end = None;
    for _ in 0..MAX_LABELS {
        let length = *message.get(offset)?;
        match length & 0xC0 {
            0x00 => {
                if length == 0 {
                    return Some((name, end.unwrap_or(offset + 1)));
                }
                let label = message.get(offset + 1..offset + 1 + usize::from(length))?;
                if !name.is_empty() {
                    name.push('.');
                }
                for &byte in label {
                    if byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_' {
                        name.push(char::from(byte));
                    } else {
                        name.push_str(&format!("\\{byte:03}"));
                    }
                }
                offset += 1 + usize::from(length);
            }
            0xC0 => {
                let pointer = usize::from(read_u16(message, offset)? & 0x3FFF);
                end.get_or_insert(offset + 2);
                offset = pointer;
            }
            // Extended label types are not supported
            _ => return None,
        }
    }
    None
}

/// Read the first question of a DNS query.
///
/// Returns `None` if the message is not a query with a valid question.
pub fn read_question(message: &[u8]) -> Option<Question> {
    if message.len() < HEADER_LENGTH {
        return None;
    }
    // A response is not a query
    if message[2] & 0x80 != 0 {
        return None;
    }
    if read_u16(message, 4)? == 0 {
        return None;
    }
    let (name, offset) = read_name(message, HEADER_LENGTH)?;
    Some(Question {
        name,
        record_type: read_u16(message, offset)?,
        class: read_u16(message, offset + 2)?,
        end: offset + 4,
    })
}

/// Write the header of an answer to a query.
fn answer_header(query: &[u8], flags: u16, answers: u16, authorities: u16) -> Vec<u8> {
    let mut message = Vec::with_capacity(128);
    message.extend_from_slice(&query[0..2]);
    message.extend_from_slice(&flags.to_be_bytes());
    message.extend_from_slice(&1u16.to_be_bytes());
    message.extend_from_slice(&answers.to_be_bytes());
    message.extend_from_slice(&authorities.to_be_bytes());
    message.extend_from_slice(&0u16.to_be_bytes());
    message
}

/// The query flags kept in an answer: the operation code and "recursion desired".
fn query_flags(query: &[u8]) -> u16 {
    u16::from_be_bytes([query[2], query[3]]) & 0x7900
}

/// Build the answer of a blocked query: no record (NOERROR) and a short negative caching SOA
/// record, so the applications try again soon after the host is allowed.
pub fn blocked_answer(query: &[u8]) -> Option<Vec<u8>> {
    let question = read_question(query)?;
    // QR, kept opcode and RD, RA
    let flags = 0x8000 | query_flags(query) | 0x0080;
    let mut message = answer_header(query, flags, 0, 1);
    message.extend_from_slice(&query[HEADER_LENGTH..question.end]);
    // SOA owner name
    let soa_name_offset = message.len();
    for label in SOA_NAME {
        message.push(label.len() as u8);
        message.extend_from_slice(label);
    }
    message.push(0);
    message.extend_from_slice(&TYPE_SOA.to_be_bytes());
    message.extend_from_slice(&CLASS_IN.to_be_bytes());
    message.extend_from_slice(&ANSWER_TTL.to_be_bytes());
    // RDATA: primary server and mailbox (both the owner name), serial, refresh, retry, expire, minimum
    let pointer = 0xC000 | u16::try_from(soa_name_offset).ok()?;
    let rdata_length: u16 = 2 + 2 + 5 * 4;
    message.extend_from_slice(&rdata_length.to_be_bytes());
    message.extend_from_slice(&pointer.to_be_bytes());
    message.extend_from_slice(&pointer.to_be_bytes());
    for value in [0, 0, 0, 0, ANSWER_TTL] {
        message.extend_from_slice(&value.to_be_bytes());
    }
    Some(message)
}

/// Build the answer of a redirected query: an authoritative A or AAAA record of the given
/// address (4 or 16 bytes). If the query asks for a different record type (e.g. AAAA when
/// redirecting to an IPv4 address), return NODATA (NOERROR with SOA) so strict resolvers do not
/// reject a type-mismatched answer.
pub fn redirected_answer(query: &[u8], address: &[u8]) -> Option<Vec<u8>> {
    let record_type = match address.len() {
        4 => TYPE_A,
        16 => TYPE_AAAA,
        _ => return None,
    };
    let question = read_question(query)?;
    if question.record_type != record_type {
        return blocked_answer(query);
    }
    // QR, kept opcode, AA (recursion desired is not kept for an authoritative answer)
    let flags = 0x8000 | (query_flags(query) & 0x7800) | 0x0400;
    let mut message = answer_header(query, flags, 1, 0);
    message.extend_from_slice(&query[HEADER_LENGTH..question.end]);
    // Answer named after the question
    message.extend_from_slice(&0xC00Cu16.to_be_bytes());
    message.extend_from_slice(&record_type.to_be_bytes());
    message.extend_from_slice(&CLASS_IN.to_be_bytes());
    message.extend_from_slice(&ANSWER_TTL.to_be_bytes());
    message.extend_from_slice(&(address.len() as u16).to_be_bytes());
    message.extend_from_slice(address);
    Some(message)
}

/// Build a SERVFAIL answer for a wire-format DNS query.
pub fn servfail_answer(query: &[u8]) -> Option<Vec<u8>> {
    let question = read_question(query)?;
    // QR, kept opcode and RD, RA, RCODE=SERVFAIL
    let flags = 0x8000 | query_flags(query) | 0x0080 | RCODE_SERVFAIL;
    let mut message = answer_header(query, flags, 0, 0);
    message.extend_from_slice(&query[HEADER_LENGTH..question.end]);
    Some(message)
}

/// Build a standard DNS query (A or AAAA, class IN, RD=1) for a hostname.
pub fn build_query(id: u16, hostname: &str, record_type: u16) -> Option<Vec<u8>> {
    let trimmed = hostname.trim().trim_end_matches('.');
    if trimmed.is_empty() || trimmed.len() > 253 {
        return None;
    }
    let mut message = Vec::with_capacity(HEADER_LENGTH + trimmed.len() + 6);
    message.extend_from_slice(&id.to_be_bytes());
    // Standard query, RD=1
    message.extend_from_slice(&[0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in trimmed.split('.') {
        if label.is_empty() || label.len() > 63 || !label.is_ascii() {
            return None;
        }
        message.push(label.len() as u8);
        message.extend_from_slice(label.to_ascii_lowercase().as_bytes());
    }
    message.push(0);
    message.extend_from_slice(&record_type.to_be_bytes());
    message.extend_from_slice(&CLASS_IN.to_be_bytes());
    Some(message)
}

/// Skip a DNS name (supporting compression pointers) and return the offset immediately after it.
fn skip_name(message: &[u8], start: usize) -> Option<usize> {
    let mut offset = start;
    for _ in 0..MAX_LABELS {
        let length = *message.get(offset)?;
        match length & 0xC0 {
            0x00 => {
                if length == 0 {
                    return Some(offset + 1);
                }
                let next = offset.checked_add(1)?.checked_add(usize::from(length))?;
                if next > message.len() {
                    return None;
                }
                offset = next;
            }
            0xC0 => {
                let next = offset.checked_add(2)?;
                if next > message.len() {
                    return None;
                }
                return Some(next);
            }
            _ => return None,
        }
    }
    None
}

/// Parse A (4-byte) and AAAA (16-byte) IP addresses from the ANSWER section of a DNS response.
pub fn parse_ip_answers(response: &[u8], expected_id: u16) -> Option<Vec<Vec<u8>>> {
    if response.len() < HEADER_LENGTH {
        return None;
    }
    if read_u16(response, 0)? != expected_id {
        return None;
    }
    // Must be a response (QR=1)
    if response[2] & 0x80 == 0 {
        return None;
    }
    let qdcount = usize::from(read_u16(response, 4)?);
    let ancount = usize::from(read_u16(response, 6)?);
    let mut offset = HEADER_LENGTH;
    for _ in 0..qdcount {
        offset = skip_name(response, offset)?;
        offset = offset.checked_add(4)?;
        if offset > response.len() {
            return None;
        }
    }
    let mut addresses = Vec::new();
    for _ in 0..ancount {
        offset = skip_name(response, offset)?;
        let rtype = read_u16(response, offset)?;
        let rclass = read_u16(response, offset + 2)?;
        let rdlength = usize::from(read_u16(response, offset + 8)?);
        let rdata_start = offset.checked_add(10)?;
        let rdata_end = rdata_start.checked_add(rdlength)?;
        let rdata = response.get(rdata_start..rdata_end)?;
        if rclass == CLASS_IN
            && ((rtype == TYPE_A && rdata.len() == 4) || (rtype == TYPE_AAAA && rdata.len() == 16))
        {
            addresses.push(rdata.to_vec());
        }
        offset = rdata_end;
    }
    Some(addresses)
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// Build a query of a name with an EDNS record.
    pub fn query(id: u16, name: &str, record_type: u16) -> Vec<u8> {
        let mut message = Vec::new();
        message.extend_from_slice(&id.to_be_bytes());
        message.extend_from_slice(&[0x01, 0x20, 0, 1, 0, 0, 0, 0, 0, 1]);
        for label in name.split('.') {
            message.push(label.len() as u8);
            message.extend_from_slice(label.as_bytes());
        }
        message.push(0);
        message.extend_from_slice(&record_type.to_be_bytes());
        message.extend_from_slice(&CLASS_IN.to_be_bytes());
        // EDNS OPT record
        message.extend_from_slice(&[0, 0, 41, 0x10, 0, 0, 0, 0, 0, 0, 0]);
        message
    }

    #[test]
    fn reads_the_question() {
        let message = query(0x1234, "www.Example.com", TYPE_AAAA);
        let question = read_question(&message).unwrap();
        assert_eq!(question.name, "www.Example.com");
        assert_eq!(question.record_type, TYPE_AAAA);
        assert_eq!(question.class, CLASS_IN);
        assert_eq!(question.end, 12 + 17 + 4);
    }

    #[test]
    fn escapes_unusual_characters() {
        let mut message = query(1, "a", TYPE_A);
        message[13] = b'.';
        assert_eq!(read_question(&message).unwrap().name, "\\046");
    }

    #[test]
    fn rejects_invalid_messages() {
        assert!(read_question(&[]).is_none());
        assert!(read_question(&[0; 11]).is_none());
        // No question
        let mut message = query(1, "example.com", TYPE_A);
        message[5] = 0;
        assert!(read_question(&message).is_none());
        // A response
        let mut message = query(1, "example.com", TYPE_A);
        message[2] |= 0x80;
        assert!(read_question(&message).is_none());
        // Label past the end
        let mut message = query(1, "example.com", TYPE_A);
        message[12] = 60;
        assert!(read_question(&message).is_none());
        // Compression loop
        let mut message = vec![0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
        message.extend_from_slice(&[0xC0, 12]);
        assert!(read_question(&message).is_none());
    }

    #[test]
    fn builds_blocked_answers() {
        let message = query(0xBEEF, "ads.example.com", TYPE_A);
        let answer = blocked_answer(&message).unwrap();
        assert_eq!(&answer[0..2], &[0xBE, 0xEF]);
        assert_eq!(answer[2] & 0x80, 0x80, "response");
        assert_eq!(answer[2] & 0x01, 0x01, "recursion desired kept");
        assert_eq!(answer[3] & 0x0F, 0, "NOERROR");
        assert_eq!(&answer[4..12], &[0, 1, 0, 0, 0, 1, 0, 0]);
        // The question is kept as is
        let question = read_question(&message).unwrap();
        assert_eq!(&answer[12..question.end], &message[12..question.end]);
        // The SOA record name is readable
        let (name, after) = read_name(&answer, question.end).unwrap();
        assert_eq!(name, "minatoadb.vpn.invalid");
        assert_eq!(read_u16(&answer, after), Some(TYPE_SOA));
        assert_eq!(answer.len(), after + 10 + 24);
    }

    #[test]
    fn builds_redirected_answers() {
        let message = query(7, "redirect.example.com", TYPE_A);
        let answer = redirected_answer(&message, &[10, 0, 0, 1]).unwrap();
        assert_eq!(answer[2] & 0x84, 0x84, "authoritative response");
        assert_eq!(answer[2] & 0x01, 0, "recursion desired not kept");
        assert_eq!(&answer[4..12], &[0, 1, 0, 1, 0, 0, 0, 0]);
        assert!(answer.ends_with(&[0, 4, 10, 0, 0, 1]));
        let ipv6_query = query(8, "redirect.example.com", TYPE_AAAA);
        let ipv6 = redirected_answer(&ipv6_query, &[0; 16]).unwrap();
        assert_eq!(ipv6.len(), answer.len() + 12);
        // Mismatched query type (AAAA query with IPv4 redirect) returns NODATA (0 answers, 1 SOA)
        let mismatch = redirected_answer(&ipv6_query, &[10, 0, 0, 1]).unwrap();
        assert_eq!(&mismatch[4..12], &[0, 1, 0, 0, 0, 1, 0, 0]);
        assert!(redirected_answer(&message, &[1, 2, 3]).is_none());
    }

    #[test]
    fn builds_servfail_and_parses_ip_answers() {
        let q = build_query(0x4321, "Cloudflare-DNS.com", TYPE_A).unwrap();
        let parsed = read_question(&q).unwrap();
        assert_eq!(parsed.name, "cloudflare-dns.com");
        assert_eq!(parsed.record_type, TYPE_A);

        let sf = servfail_answer(&q).unwrap();
        assert_eq!(&sf[0..2], &[0x43, 0x21]);
        assert_eq!(sf[2] & 0x80, 0x80);
        assert_eq!(sf[3] & 0x0F, RCODE_SERVFAIL as u8);
        assert!(servfail_answer(&[1, 2, 3]).is_none());

        let resp = redirected_answer(&q, &[1, 1, 1, 1]).unwrap();
        let ips = parse_ip_answers(&resp, 0x4321).unwrap();
        assert_eq!(ips, vec![vec![1, 1, 1, 1]]);
        assert!(parse_ip_answers(&resp, 0x9999).is_none());
    }
}
