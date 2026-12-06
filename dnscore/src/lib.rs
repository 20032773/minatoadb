//! MinatoADB DNS packet handling, called by the VPN worker through JNI
//! (`org.adaway.vpn.dns.NativeDns`).
//!
//! It reads the DNS queries the applications write into the tunnel and builds the packets written
//! back: blocked and redirected answers, and the upstream answers wrapped in IP / UDP packets.
//! Deciding what to block stays in Java.

pub mod dns;
pub mod packet;

use std::panic::{self, AssertUnwindSafe};
use std::ptr;

use jni_sys::{jbyte, jbyteArray, jclass, jsize, JNIEnv};

/// A UDP packet with a DNS query.
pub const KIND_QUERY: u8 = 1;
/// A UDP packet without payload (sent by some browsers to warm up the route).
pub const KIND_EMPTY: u8 = 2;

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
