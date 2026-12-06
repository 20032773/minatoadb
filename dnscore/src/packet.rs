//! IPv4 / IPv6 and UDP packets read from and written to the VPN tunnel.
//!
//! Every byte read from the tunnel was written by some application, so the parsing never panics
//! and never reads out of bounds: anything unexpected is a `None`.

/// The IP protocol number of UDP.
const UDP_PROTOCOL: u8 = 17;
/// The hop limit / TTL of the packets written back to the tunnel.
const RESPONSE_TTL: u8 = 64;

/// A UDP datagram read from the tunnel.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UdpPacket<'a> {
    /// The source address (4 bytes for IPv4, 16 bytes for IPv6).
    pub source: &'a [u8],
    pub source_port: u16,
    /// The destination address, of the same family as the source.
    pub destination: &'a [u8],
    pub destination_port: u16,
    /// The UDP payload.
    pub payload: &'a [u8],
    /// The payload offset in the packet.
    pub payload_offset: usize,
}

impl UdpPacket<'_> {
    /// Check whether this is an IPv6 packet.
    pub fn is_ipv6(&self) -> bool {
        self.source.len() == 16
    }
}

fn read_u16(data: &[u8], offset: usize) -> Option<u16> {
    let bytes = data.get(offset..offset.checked_add(2)?)?;
    Some(u16::from_be_bytes([bytes[0], bytes[1]]))
}

/// Parse an IP packet carrying a UDP datagram.
///
/// Returns `None` for anything else: other protocols, fragments, IPv6 extension headers,
/// truncated or inconsistent lengths.
pub fn parse_udp(packet: &[u8]) -> Option<UdpPacket<'_>> {
    let version = packet.first()? >> 4;
    let (source, destination, udp_offset, ip_end) = match version {
        4 => {
            let header_length = usize::from(packet[0] & 0x0F) * 4;
            if header_length < 20 || packet.len() < header_length {
                return None;
            }
            let total_length = usize::from(read_u16(packet, 2)?);
            if total_length < header_length || total_length > packet.len() {
                return None;
            }
            // Ignore fragments: a DNS query fits in one packet
            let fragment = read_u16(packet, 6)?;
            if fragment & 0x3FFF != 0 {
                return None;
            }
            if packet[9] != UDP_PROTOCOL {
                return None;
            }
            (&packet[12..16], &packet[16..20], header_length, total_length)
        }
        6 => {
            if packet.len() < 40 {
                return None;
            }
            // Only UDP right after the fixed header: no extension header for DNS queries
            if packet[6] != UDP_PROTOCOL {
                return None;
            }
            let payload_length = usize::from(read_u16(packet, 4)?);
            let end = 40usize.checked_add(payload_length)?;
            if end > packet.len() {
                return None;
            }
            (&packet[8..24], &packet[24..40], 40, end)
        }
        _ => return None,
    };
    let udp = packet.get(udp_offset..ip_end)?;
    if udp.len() < 8 {
        return None;
    }
    let udp_length = usize::from(read_u16(udp, 4)?);
    if udp_length < 8 || udp_length > udp.len() {
        return None;
    }
    Some(UdpPacket {
        source,
        source_port: read_u16(udp, 0)?,
        destination,
        destination_port: read_u16(udp, 2)?,
        payload: &udp[8..udp_length],
        payload_offset: udp_offset + 8,
    })
}

/// Compute the internet checksum (RFC 1071) of some data, starting from a partial sum.
fn checksum(mut sum: u32, data: &[u8]) -> u32 {
    let (pairs, remainder) = data.as_chunks::<2>();
    for pair in pairs {
        sum += u32::from(u16::from_be_bytes(*pair));
    }
    if let [last] = remainder {
        sum += u32::from(*last) << 8;
    }
    sum
}

fn fold(mut sum: u32) -> u16 {
    while sum > 0xFFFF {
        sum = (sum & 0xFFFF) + (sum >> 16);
    }
    !(sum as u16)
}

/// Build the response to a UDP request: the same addresses and ports, swapped, with a payload.
///
/// Returns `None` if the payload does not fit in an IP packet.
pub fn build_response(request: &UdpPacket<'_>, payload: &[u8]) -> Option<Vec<u8>> {
    let udp_length = u16::try_from(8 + payload.len()).ok()?;
    let mut udp = Vec::with_capacity(usize::from(udp_length));
    udp.extend_from_slice(&request.destination_port.to_be_bytes());
    udp.extend_from_slice(&request.source_port.to_be_bytes());
    udp.extend_from_slice(&udp_length.to_be_bytes());
    udp.extend_from_slice(&[0, 0]);
    udp.extend_from_slice(payload);
    // UDP checksum over the pseudo header (mandatory for IPv6, used for IPv4 too)
    let mut sum = checksum(0, request.destination);
    sum = checksum(sum, request.source);
    sum += u32::from(UDP_PROTOCOL);
    sum += u32::from(udp_length);
    sum = checksum(sum, &udp);
    let mut udp_checksum = fold(sum);
    if udp_checksum == 0 {
        udp_checksum = 0xFFFF;
    }
    udp[6..8].copy_from_slice(&udp_checksum.to_be_bytes());

    let mut packet;
    if request.is_ipv6() {
        packet = Vec::with_capacity(40 + udp.len());
        packet.extend_from_slice(&[0x60, 0, 0, 0]);
        packet.extend_from_slice(&udp_length.to_be_bytes());
        packet.push(UDP_PROTOCOL);
        packet.push(RESPONSE_TTL);
        packet.extend_from_slice(request.destination);
        packet.extend_from_slice(request.source);
    } else {
        let total_length = u16::try_from(20 + udp.len()).ok()?;
        packet = Vec::with_capacity(usize::from(total_length));
        packet.extend_from_slice(&[0x45, 0]);
        packet.extend_from_slice(&total_length.to_be_bytes());
        // Identification 0, "don't fragment"
        packet.extend_from_slice(&[0, 0, 0x40, 0]);
        packet.push(RESPONSE_TTL);
        packet.push(UDP_PROTOCOL);
        packet.extend_from_slice(&[0, 0]);
        packet.extend_from_slice(request.destination);
        packet.extend_from_slice(request.source);
        let header_checksum = fold(checksum(0, &packet));
        packet[10..12].copy_from_slice(&header_checksum.to_be_bytes());
    }
    packet.extend_from_slice(&udp);
    Some(packet)
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// Build an IPv4 UDP packet (without checksums).
    pub fn ipv4_udp(source: [u8; 4], source_port: u16, destination: [u8; 4], destination_port: u16, payload: &[u8]) -> Vec<u8> {
        let total = (28 + payload.len()) as u16;
        let mut packet = vec![0x45, 0];
        packet.extend_from_slice(&total.to_be_bytes());
        packet.extend_from_slice(&[0, 0, 0x40, 0, 64, UDP_PROTOCOL, 0, 0]);
        packet.extend_from_slice(&source);
        packet.extend_from_slice(&destination);
        packet.extend_from_slice(&source_port.to_be_bytes());
        packet.extend_from_slice(&destination_port.to_be_bytes());
        packet.extend_from_slice(&((8 + payload.len()) as u16).to_be_bytes());
        packet.extend_from_slice(&[0, 0]);
        packet.extend_from_slice(payload);
        packet
    }

    /// Build an IPv6 UDP packet (without checksum).
    pub fn ipv6_udp(source: [u8; 16], source_port: u16, destination: [u8; 16], destination_port: u16, payload: &[u8]) -> Vec<u8> {
        let length = (8 + payload.len()) as u16;
        let mut packet = vec![0x60, 0, 0, 0];
        packet.extend_from_slice(&length.to_be_bytes());
        packet.extend_from_slice(&[UDP_PROTOCOL, 64]);
        packet.extend_from_slice(&source);
        packet.extend_from_slice(&destination);
        packet.extend_from_slice(&source_port.to_be_bytes());
        packet.extend_from_slice(&destination_port.to_be_bytes());
        packet.extend_from_slice(&length.to_be_bytes());
        packet.extend_from_slice(&[0, 0]);
        packet.extend_from_slice(payload);
        packet
    }

    #[test]
    fn parses_ipv4_udp() {
        let packet = ipv4_udp([192, 0, 2, 1], 40000, [192, 0, 2, 2], 53, b"hello");
        let udp = parse_udp(&packet).unwrap();
        assert_eq!(udp.source, &[192, 0, 2, 1]);
        assert_eq!(udp.source_port, 40000);
        assert_eq!(udp.destination, &[192, 0, 2, 2]);
        assert_eq!(udp.destination_port, 53);
        assert_eq!(udp.payload, b"hello");
        assert_eq!(udp.payload_offset, 28);
        assert!(!udp.is_ipv6());
    }

    #[test]
    fn parses_ipv6_udp() {
        let mut source = [0u8; 16];
        source[15] = 1;
        let mut destination = [0u8; 16];
        destination[15] = 2;
        let packet = ipv6_udp(source, 1234, destination, 53, b"query");
        let udp = parse_udp(&packet).unwrap();
        assert!(udp.is_ipv6());
        assert_eq!(udp.payload, b"query");
        assert_eq!(udp.payload_offset, 48);
    }

    #[test]
    fn rejects_other_packets() {
        let mut tcp = ipv4_udp([10, 0, 0, 1], 1, [10, 0, 0, 2], 53, b"x");
        tcp[9] = 6;
        assert!(parse_udp(&tcp).is_none());
        let mut fragment = ipv4_udp([10, 0, 0, 1], 1, [10, 0, 0, 2], 53, b"x");
        fragment[6] = 0x20; // More fragments
        assert!(parse_udp(&fragment).is_none());
        let truncated = &ipv4_udp([10, 0, 0, 1], 1, [10, 0, 0, 2], 53, b"abcdef")[..30];
        assert!(parse_udp(truncated).is_none());
        assert!(parse_udp(&[]).is_none());
        assert!(parse_udp(&[0x45]).is_none());
    }

    fn verify_checksums(packet: &[u8]) {
        let udp = parse_udp(packet).unwrap();
        let udp_bytes = &packet[udp.payload_offset - 8..udp.payload_offset + udp.payload.len()];
        let mut sum = checksum(0, udp.source);
        sum = checksum(sum, udp.destination);
        sum += u32::from(UDP_PROTOCOL) + udp_bytes.len() as u32;
        sum = checksum(sum, udp_bytes);
        assert_eq!(fold(sum), 0, "UDP checksum");
        if !udp.is_ipv6() {
            assert_eq!(fold(checksum(0, &packet[..20])), 0, "IPv4 header checksum");
        }
    }

    #[test]
    fn builds_responses_with_valid_checksums() {
        let request = ipv4_udp([192, 0, 2, 1], 40000, [192, 0, 2, 2], 53, b"q");
        let response = build_response(&parse_udp(&request).unwrap(), b"answer!").unwrap();
        let udp = parse_udp(&response).unwrap();
        assert_eq!(udp.source, &[192, 0, 2, 2]);
        assert_eq!(udp.source_port, 53);
        assert_eq!(udp.destination, &[192, 0, 2, 1]);
        assert_eq!(udp.destination_port, 40000);
        assert_eq!(udp.payload, b"answer!");
        verify_checksums(&response);

        let mut source = [0u8; 16];
        source[0] = 0x20;
        source[15] = 7;
        let request = ipv6_udp(source, 5353, [0x20; 16], 53, b"q");
        let response = build_response(&parse_udp(&request).unwrap(), b"odd").unwrap();
        assert_eq!(parse_udp(&response).unwrap().payload, b"odd");
        verify_checksums(&response);
    }
}
