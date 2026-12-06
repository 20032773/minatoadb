//! MinatoADB DNS packet handling, called by the VPN worker through JNI
//! (`org.adaway.vpn.dns.NativeDns`).
//!
//! It reads the DNS queries the applications write into the tunnel and builds the packets written
//! back: blocked and redirected answers, and the upstream answers wrapped in IP / UDP packets.
//! Deciding what to block stays in Java.

pub mod dns;
pub mod hosts;
pub mod matcher;
pub mod packet;

use std::ffi::CStr;
use std::panic::{self, AssertUnwindSafe};
use std::ptr;

use jni_sys::{jboolean, jbyte, jbyteArray, jclass, jint, jsize, jstring, JNIEnv, JNI_FALSE, JNI_TRUE};

/// A UDP packet with a DNS query.
pub const KIND_QUERY: u8 = 1;
/// A UDP packet without payload (sent by some browsers to warm up the route).
pub const KIND_EMPTY: u8 = 2;

/// Single-call VPN packet decision actions.
pub const ACTION_EMPTY: u8 = 0;
pub const ACTION_FORWARD: u8 = 1;
pub const ACTION_BLOCKED: u8 = 2;
pub const ACTION_REDIRECTED: u8 = 3;

/// Read a DNS query from a packet written into the tunnel.
///
/// The result is encoded for Java (big endian): kind, IP version (4 or 6), source address and
/// port, destination address and port, then for a query: DNS payload offset and length in the
/// packet, queried name length and name (ASCII).
///
/// Returns `None` for anything else than a UDP packet with a DNS query or without payload.
pub fn parse_query(packet: &[u8]) -> Option<Vec<u8>> {
    let udp = packet::parse_udp(packet)?;
    let question = if udp.payload.is_empty() {
        None
    } else {
        Some(dns::read_question(udp.payload)?)
    };
    let mut info = Vec::with_capacity(64);
    info.push(if question.is_some() { KIND_QUERY } else { KIND_EMPTY });
    info.push(if udp.is_ipv6() { 6 } else { 4 });
    info.extend_from_slice(udp.source);
    info.extend_from_slice(&udp.source_port.to_be_bytes());
    info.extend_from_slice(udp.destination);
    info.extend_from_slice(&udp.destination_port.to_be_bytes());
    if let Some(question) = question {
        info.extend_from_slice(&u16::try_from(udp.payload_offset).ok()?.to_be_bytes());
        info.extend_from_slice(&u16::try_from(udp.payload.len()).ok()?.to_be_bytes());
        info.extend_from_slice(&u16::try_from(question.name.len()).ok()?.to_be_bytes());
        info.extend_from_slice(question.name.as_bytes());
    }
    Some(info)
}

/// Build the packet answering a blocked query.
pub fn blocked_response(request: &[u8]) -> Option<Vec<u8>> {
    let udp = packet::parse_udp(request)?;
    packet::build_response(&udp, &dns::blocked_answer(udp.payload)?)
}

/// Build the packet answering a redirected query with an address (4 or 16 bytes).
pub fn redirected_response(request: &[u8], address: &[u8]) -> Option<Vec<u8>> {
    let udp = packet::parse_udp(request)?;
    packet::build_response(&udp, &dns::redirected_answer(udp.payload, address)?)
}

/// Build the packet carrying an upstream DNS answer back to the application.
pub fn wrap_response(request: &[u8], answer: &[u8]) -> Option<Vec<u8>> {
    let udp = packet::parse_udp(request)?;
    packet::build_response(&udp, answer)
}

/// Single-call VPN hot path: parse IP/UDP/DNS, match against the in-memory `RuleEngine` (unless
/// `paused` or rules are not loaded), and build the complete blocked/redirected response packet
/// in one crossing.
///
/// Binary layout (big endian):
/// `[action: u8][ip_version: 4|6][src_ip][src_port: u16][dst_ip][dst_port: u16]`
/// - For `ACTION_EMPTY`: ends here.
/// - For `ACTION_FORWARD`: `[payload_offset: u16][payload_len: u16][name_len: u16][name_bytes]`
/// - For `ACTION_BLOCKED` / `ACTION_REDIRECTED`: `[name_len: u16][name_bytes][resp_len: u16][resp_packet]`
pub fn process_vpn_packet(packet: &[u8], paused: bool) -> Option<Vec<u8>> {
    let udp = packet::parse_udp(packet)?;
    let mut out = Vec::with_capacity(128);
    if udp.payload.is_empty() {
        out.push(ACTION_EMPTY);
        out.push(if udp.is_ipv6() { 6 } else { 4 });
        out.extend_from_slice(udp.source);
        out.extend_from_slice(&udp.source_port.to_be_bytes());
        out.extend_from_slice(udp.destination);
        out.extend_from_slice(&udp.destination_port.to_be_bytes());
        return Some(out);
    }
    let question = dns::read_question(udp.payload)?;
    let decision = if paused {
        matcher::MatchDecision::Allowed
    } else {
        matcher::global_engine()
            .read()
            .ok()
            .filter(|engine| engine.is_loaded())
            .map(|engine| engine.match_host(&question.name))
            .unwrap_or(matcher::MatchDecision::Allowed)
    };

    let (action, response) = match decision {
        matcher::MatchDecision::Allowed => (ACTION_FORWARD, None),
        matcher::MatchDecision::Blocked => {
            let answer = dns::blocked_answer(udp.payload)?;
            let resp = packet::build_response(&udp, &answer)?;
            (ACTION_BLOCKED, Some(resp))
        }
        matcher::MatchDecision::Redirected(ip) => {
            let answer = dns::redirected_answer(udp.payload, &ip)?;
            let resp = packet::build_response(&udp, &answer)?;
            (ACTION_REDIRECTED, Some(resp))
        }
    };

    out.push(action);
    out.push(if udp.is_ipv6() { 6 } else { 4 });
    out.extend_from_slice(udp.source);
    out.extend_from_slice(&udp.source_port.to_be_bytes());
    out.extend_from_slice(udp.destination);
    out.extend_from_slice(&udp.destination_port.to_be_bytes());
    if let Some(resp) = response {
        out.extend_from_slice(&u16::try_from(question.name.len()).ok()?.to_be_bytes());
        out.extend_from_slice(question.name.as_bytes());
        out.extend_from_slice(&u16::try_from(resp.len()).ok()?.to_be_bytes());
        out.extend_from_slice(&resp);
    } else {
        out.extend_from_slice(&u16::try_from(udp.payload_offset).ok()?.to_be_bytes());
        out.extend_from_slice(&u16::try_from(udp.payload.len()).ok()?.to_be_bytes());
        out.extend_from_slice(&u16::try_from(question.name.len()).ok()?.to_be_bytes());
        out.extend_from_slice(question.name.as_bytes());
    }
    Some(out)
}

/*
 * JNI
 */

unsafe fn read_array(env: *mut JNIEnv, array: jbyteArray) -> Option<Vec<u8>> {
    if array.is_null() {
        return None;
    }
    // SAFETY: env is the JNI environment of the calling thread and array a live byte array
    unsafe {
        let functions = &(**env).v1_2;
        let length = (functions.GetArrayLength)(env, array);
        let length = usize::try_from(length).ok()?;
        let mut data = vec![0u8; length];
        (functions.GetByteArrayRegion)(env, array, 0, length as jsize, data.as_mut_ptr() as *mut jbyte);
        if (functions.ExceptionCheck)(env) {
            return None;
        }
        Some(data)
    }
}

unsafe fn new_array(env: *mut JNIEnv, data: &[u8]) -> jbyteArray {
    let Ok(length) = jsize::try_from(data.len()) else {
        return ptr::null_mut();
    };
    // SAFETY: env is the JNI environment of the calling thread
    unsafe {
        let functions = &(**env).v1_2;
        let array = (functions.NewByteArray)(env, length);
        if array.is_null() {
            return ptr::null_mut();
        }
        (functions.SetByteArrayRegion)(env, array, 0, length, data.as_ptr() as *const jbyte);
        if (functions.ExceptionCheck)(env) {
            return ptr::null_mut();
        }
        array
    }
}

/// Run a JNI call: a panic must never cross the FFI boundary, it gives a `null` result.
fn call(env: *mut JNIEnv, body: impl FnOnce() -> Option<Vec<u8>>) -> jbyteArray {
    match panic::catch_unwind(AssertUnwindSafe(body)) {
        // SAFETY: env is the JNI environment of the calling thread
        Ok(Some(result)) => unsafe { new_array(env, &result) },
        _ => ptr::null_mut(),
    }
}

unsafe fn read_string(env: *mut JNIEnv, string: jstring) -> Option<String> {
    if string.is_null() {
        return None;
    }
    // SAFETY: env is the JNI environment of the calling thread and string is a live jstring
    unsafe {
        let functions = &(**env).v1_2;
        let chars = (functions.GetStringUTFChars)(env, string, ptr::null_mut());
        if chars.is_null() {
            return None;
        }
        let result = CStr::from_ptr(chars).to_str().ok().map(str::to_owned);
        (functions.ReleaseStringUTFChars)(env, string, chars);
        result
    }
}

/// `static native byte[] parseQuery(byte[] packet)`
///
/// # Safety
///
/// Only called by the JVM, with the JNI environment of the calling thread and live references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_parseQuery(
    env: *mut JNIEnv,
    _class: jclass,
    packet: jbyteArray,
) -> jbyteArray {
    // SAFETY: called by the JVM with valid references
    let packet = unsafe { read_array(env, packet) };
    call(env, || parse_query(&packet?))
}

/// `static native byte[] blockedResponse(byte[] request)`
///
/// # Safety
///
/// Only called by the JVM, with the JNI environment of the calling thread and live references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_blockedResponse(
    env: *mut JNIEnv,
    _class: jclass,
    request: jbyteArray,
) -> jbyteArray {
    // SAFETY: called by the JVM with valid references
    let request = unsafe { read_array(env, request) };
    call(env, || blocked_response(&request?))
}

/// `static native byte[] redirectedResponse(byte[] request, byte[] address)`
///
/// # Safety
///
/// Only called by the JVM, with the JNI environment of the calling thread and live references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_redirectedResponse(
    env: *mut JNIEnv,
    _class: jclass,
    request: jbyteArray,
    address: jbyteArray,
) -> jbyteArray {
    // SAFETY: called by the JVM with valid references
    let (request, address) = unsafe { (read_array(env, request), read_array(env, address)) };
    call(env, || redirected_response(&request?, &address?))
}

/// `static native byte[] wrapResponse(byte[] request, byte[] answer)`
///
/// # Safety
///
/// Only called by the JVM, with the JNI environment of the calling thread and live references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_wrapResponse(
    env: *mut JNIEnv,
    _class: jclass,
    request: jbyteArray,
    answer: jbyteArray,
) -> jbyteArray {
    // SAFETY: called by the JVM with valid references
    let (request, answer) = unsafe { (read_array(env, request), read_array(env, answer)) };
    call(env, || wrap_response(&request?, &answer?))
}

/// `static native byte[] servfailAnswer(byte[] query)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_servfailAnswer(
    env: *mut JNIEnv,
    _class: jclass,
    query: jbyteArray,
) -> jbyteArray {
    let query = unsafe { read_array(env, query) };
    call(env, || dns::servfail_answer(&query?))
}

/// `static native byte[] buildDnsQuery(int id, String name, int recordType)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_buildDnsQuery(
    env: *mut JNIEnv,
    _class: jclass,
    id: jint,
    name: jstring,
    record_type: jint,
) -> jbyteArray {
    let name = unsafe { read_string(env, name) };
    call(env, || {
        let id = u16::try_from(id).ok()?;
        let rtype = u16::try_from(record_type).ok()?;
        dns::build_query(id, &name?, rtype)
    })
}

/// `static native byte[] parseIpAnswers(byte[] response, int expectedId)`
///
/// Returns concatenated `[len: u8 (4 or 16)][ip_bytes]`.
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_parseIpAnswers(
    env: *mut JNIEnv,
    _class: jclass,
    response: jbyteArray,
    expected_id: jint,
) -> jbyteArray {
    let response = unsafe { read_array(env, response) };
    call(env, || {
        let expected_id = u16::try_from(expected_id).ok()?;
        let ips = dns::parse_ip_answers(&response?, expected_id)?;
        let mut out = Vec::new();
        for ip in ips {
            out.push(ip.len() as u8);
            out.extend_from_slice(&ip);
        }
        Some(out)
    })
}

/// `static native boolean isValidHostname(String hostname)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_isValidHostname(
    env: *mut JNIEnv,
    _class: jclass,
    hostname: jstring,
) -> jboolean {
    let hostname = unsafe { read_string(env, hostname) };
    match panic::catch_unwind(AssertUnwindSafe(|| {
        hostname.as_deref().is_some_and(hosts::is_valid_hostname)
    })) {
        Ok(true) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

/// `static native boolean isValidWildcardHostname(String hostname)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_isValidWildcardHostname(
    env: *mut JNIEnv,
    _class: jclass,
    hostname: jstring,
) -> jboolean {
    let hostname = unsafe { read_string(env, hostname) };
    match panic::catch_unwind(AssertUnwindSafe(|| {
        hostname
            .as_deref()
            .is_some_and(hosts::is_valid_wildcard_hostname)
    })) {
        Ok(true) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

/// `static native byte[] parseIpAddress(String ip)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_parseIpAddress(
    env: *mut JNIEnv,
    _class: jclass,
    ip: jstring,
) -> jbyteArray {
    let ip = unsafe { read_string(env, ip) };
    call(env, || hosts::parse_ip(&ip?))
}

/// `static native byte[] parseHostsChunk(byte[] chunk, boolean allowEnabled, boolean redirectEnabled)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_parseHostsChunk(
    env: *mut JNIEnv,
    _class: jclass,
    chunk: jbyteArray,
    allow_enabled: jboolean,
    redirect_enabled: jboolean,
) -> jbyteArray {
    let chunk = unsafe { read_array(env, chunk) };
    call(env, || {
        Some(hosts::parse_hosts_chunk(
            &chunk?,
            allow_enabled != JNI_FALSE,
            redirect_enabled != JNI_FALSE,
        ))
    })
}

/// `static native int loadRules(byte[] encodedRules)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_loadRules(
    env: *mut JNIEnv,
    _class: jclass,
    encoded: jbyteArray,
) -> jint {
    let encoded = unsafe { read_array(env, encoded) };
    panic::catch_unwind(AssertUnwindSafe(|| {
        encoded
            .as_deref()
            .and_then(matcher::replace_global_rules)
            .and_then(|n| jint::try_from(n).ok())
            .unwrap_or(-1)
    }))
    .unwrap_or(-1)
}

/// `static native void clearRules()`
///
/// # Safety
///
/// Only called by the JVM.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_clearRules(
    _env: *mut JNIEnv,
    _class: jclass,
) {
    let _ = panic::catch_unwind(AssertUnwindSafe(matcher::clear_global_rules));
}

/// `static native byte[] matchHost(String host)`
///
/// Returns `null` if allowed, empty `byte[0]` if blocked, or 4/16-byte IP if redirected.
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_matchHost(
    env: *mut JNIEnv,
    _class: jclass,
    host: jstring,
) -> jbyteArray {
    let host = unsafe { read_string(env, host) };
    call(env, || {
        let host = host?;
        let guard = matcher::global_engine().read().ok()?;
        if !guard.is_loaded() {
            return None;
        }
        match guard.match_host(&host) {
            matcher::MatchDecision::Allowed => None,
            matcher::MatchDecision::Blocked => Some(Vec::new()),
            matcher::MatchDecision::Redirected(ip) => Some(ip),
        }
    })
}

/// `static native byte[] processPacket(byte[] packet, boolean paused)`
///
/// # Safety
///
/// Only called by the JVM with valid references.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_adaway_vpn_dns_NativeDns_processPacket(
    env: *mut JNIEnv,
    _class: jclass,
    packet: jbyteArray,
    paused: jboolean,
) -> jbyteArray {
    let packet = unsafe { read_array(env, packet) };
    call(env, || process_vpn_packet(&packet?, paused != JNI_FALSE))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::dns::tests::query;
    use crate::packet::tests::{ipv4_udp, ipv6_udp};

    #[test]
    fn encodes_queries() {
        let packet = ipv4_udp([192, 0, 2, 1], 40000, [192, 0, 2, 2], 53, &query(9, "ads.example.com", 1));
        let info = parse_query(&packet).unwrap();
        assert_eq!(info[0], KIND_QUERY);
        assert_eq!(info[1], 4);
        assert_eq!(&info[2..6], &[192, 0, 2, 1]);
        assert_eq!(&info[6..8], &40000u16.to_be_bytes());
        assert_eq!(&info[8..12], &[192, 0, 2, 2]);
        assert_eq!(&info[12..14], &53u16.to_be_bytes());
        assert_eq!(&info[14..16], &28u16.to_be_bytes());
        let name_length = usize::from(u16::from_be_bytes([info[18], info[19]]));
        assert_eq!(&info[20..20 + name_length], b"ads.example.com");

        let empty = ipv6_udp([1; 16], 1, [2; 16], 53, &[]);
        let info = parse_query(&empty).unwrap();
        assert_eq!(info[0], KIND_EMPTY);
        assert_eq!(info.len(), 2 + 16 + 2 + 16 + 2);

        assert!(parse_query(&ipv4_udp([1, 1, 1, 1], 1, [2, 2, 2, 2], 53, b"not dns")).is_none());
    }

    #[test]
    fn answers_through_packets() {
        let packet = ipv4_udp([192, 0, 2, 1], 40000, [192, 0, 2, 2], 53, &query(9, "ads.example.com", 1));
        let blocked = blocked_response(&packet).unwrap();
        let udp = packet::parse_udp(&blocked).unwrap();
        assert_eq!(udp.destination_port, 40000);
        assert_eq!(&udp.payload[0..2], &[0, 9]);
        let redirected = redirected_response(&packet, &[127, 0, 0, 1]).unwrap();
        assert!(redirected.ends_with(&[127, 0, 0, 1]));
        let wrapped = wrap_response(&packet, b"upstream").unwrap();
        assert_eq!(packet::parse_udp(&wrapped).unwrap().payload, b"upstream");
    }

    /// A small deterministic generator for the fuzzing tests.
    struct Random(u64);

    impl Random {
        fn next(&mut self) -> u64 {
            self.0 ^= self.0 << 13;
            self.0 ^= self.0 >> 7;
            self.0 ^= self.0 << 17;
            self.0
        }
        fn bytes(&mut self, length: usize) -> Vec<u8> {
            (0..length).map(|_| self.next() as u8).collect()
        }
    }

    #[test]
    fn never_panics_on_random_input() {
        let mut random = Random(20261206);
        for _ in 0..50_000 {
            let length = (random.next() % 160) as usize;
            let mut packet = random.bytes(length);
            if let Some(first) = packet.first_mut() {
                *first = if random.next().is_multiple_of(2) { 0x45 } else { 0x60 };
            }
            let _ = parse_query(&packet);
            let _ = blocked_response(&packet);
            let _ = redirected_response(&packet, &[10, 0, 0, 1]);
            let _ = wrap_response(&packet, &packet);
        }
        // DNS shaped payloads in valid packets
        for _ in 0..50_000 {
            let length = (random.next() % 120) as usize;
            let mut payload = random.bytes(length);
            if payload.len() > 5 {
                payload[2] &= 0x7F;
                payload[4] = 0;
                payload[5] = 1;
            }
            let packet = ipv4_udp([192, 0, 2, 1], 40000, [192, 0, 2, 2], 53, &payload);
            let _ = parse_query(&packet);
            let _ = blocked_response(&packet);
            let _ = redirected_response(&packet, &[0; 16]);
        }
    }
}
