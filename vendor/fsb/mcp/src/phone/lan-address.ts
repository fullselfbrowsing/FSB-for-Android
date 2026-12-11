function octets(address: string): number[] | null {
  if (typeof address !== 'string') return null;
  const parts = address.split('.');
  if (parts.length !== 4) return null;
  const values: number[] = [];
  for (const part of parts) {
    if (!/^(0|[1-9][0-9]{0,2})$/.test(part)) return null;
    const value = Number(part);
    if (value > 255) return null;
    values.push(value);
  }
  return values;
}

/**
 * True for the address ranges a home or office network hands out:
 * 10/8, 172.16/12, 192.168/16, and link-local 169.254/16.
 * Hostnames, loopback, and public addresses are false.
 */
export function isPrivateIpv4(address: string): boolean {
  const parts = octets(address);
  if (!parts) return false;
  const [first, second] = parts;
  if (first === 10) return true;
  if (first === 172 && second >= 16 && second <= 31) return true;
  if (first === 192 && second === 168) return true;
  if (first === 169 && second === 254) return true;
  return false;
}

export function isLoopbackAddress(address: string): boolean {
  if (address === '::1') return true;
  const parts = octets(address);
  return parts !== null && parts[0] === 127;
}

/** Strips the IPv4-mapped IPv6 prefix a dual-stack socket reports. */
export function normalizePeerAddress(address: string | undefined): string {
  if (typeof address !== 'string') return '';
  return address.startsWith('::ffff:') ? address.slice('::ffff:'.length) : address;
}

/** The Wi-Fi listener serves the local network only. */
export function isLocalPeer(address: string | undefined): boolean {
  const peer = normalizePeerAddress(address);
  return isLoopbackAddress(peer) || isPrivateIpv4(peer);
}
