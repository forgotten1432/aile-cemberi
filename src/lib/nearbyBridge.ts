import type { MemberLocation } from '../types';

/**
 * Compact, human-readable offline location packet format (works via QR, SMS, or Bluetooth/Wi-Fi Direct):
 * AC1|<name>|<lat>,<lng>|b:<battery>|s:<0|1>|t:<unixSeconds>|<optionalNote>
 */
export function encodeOfflineBeacon(params: {
  displayName: string;
  lat: number;
  lng: number;
  batteryLevel: number;
  sosActive: boolean;
  sosMessage?: string;
  timestampMs?: number;
}): string {
  const safeName =
    params.displayName
      .replace(/[|\r\n]/g, ' ')
      .trim()
      .slice(0, 32) || 'ئائىلە ئەزاسى';
  const safeNote = (params.sosMessage ?? '')
    .replace(/[|\r\n]/g, ' ')
    .trim()
    .slice(0, 80);
  const ts = Math.floor((params.timestampMs ?? Date.now()) / 1000);
  const bat = Number.isFinite(params.batteryLevel) ? Math.round(params.batteryLevel) : -1;
  const parts = [
    'AC1',
    safeName,
    `${params.lat.toFixed(5)},${params.lng.toFixed(5)}`,
    `b:${bat}`,
    `s:${params.sosActive ? 1 : 0}`,
    `t:${ts}`,
  ];
  if (safeNote) parts.push(safeNote);
  return parts.join('|');
}

const NEARBY_COLORS = ['#0f766e', '#2563eb', '#7c3aed', '#b45309', '#be123c', '#047857'];

function hashString(str: string): number {
  let hash = 0;
  for (let i = 0; i < str.length; i++) {
    hash = (hash * 31 + str.charCodeAt(i)) | 0;
  }
  return Math.abs(hash);
}

function pickColorForName(name: string): string {
  return NEARBY_COLORS[hashString(name) % NEARBY_COLORS.length];
}

export function decodeOfflineBeacon(rawInput: string): MemberLocation | null {
  const trimmed = rawInput.trim();
  if (!trimmed) return null;

  const acMatch = trimmed.match(/AC1\|[^\n\r]+/);
  if (acMatch) {
    const parts = acMatch[0].split('|');
    if (parts.length < 6) return null;
    const displayName = parts[1].trim().slice(0, 60) || 'يېقىن ئەزا';
    const [latStr, lngStr] = parts[2].split(',');
    const lat = Number(latStr);
    const lng = Number(lngStr);
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
      return null;
    }
    const batMatch = parts[3].match(/^b:(-?\d+)$/);
    const sosMatch = parts[4].match(/^s:([01])$/);
    const tsMatch = parts[5].match(/^t:(\d+)$/);
    const batteryLevel = batMatch ? Math.min(100, Math.max(-1, Number(batMatch[1]))) : -1;
    const sosActive = sosMatch ? sosMatch[1] === '1' : false;
    const updatedAtMs = tsMatch ? Number(tsMatch[1]) * 1000 : Date.now();
    const sosMessage = (parts[6] ?? '').trim().slice(0, 160);

    return {
      userId: `nearby_${hashString(displayName.toLowerCase()).toString(36)}`,
      displayName,
      avatarColor: pickColorForName(displayName),
      lat,
      lng,
      accuracy: 25,
      batteryLevel,
      isCharging: false,
      isSharing: true,
      sosActive,
      sosMessage,
      connectionMode: 'nearby',
      updatedAtMs,
      isNearbyPeer: true,
    };
  }

  const coordMatch = trimmed.match(/(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})/);
  if (coordMatch) {
    const lat = Number(coordMatch[1]);
    const lng = Number(coordMatch[2]);
    if (Number.isFinite(lat) && Number.isFinite(lng) && Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
      return {
        userId: `nearby_${lat.toFixed(4)}_${lng.toFixed(4)}`,
        displayName: 'ھەمبەھىرلەنگەن ئورۇن',
        avatarColor: '#2563eb',
        lat,
        lng,
        accuracy: 30,
        batteryLevel: -1,
        isCharging: false,
        isSharing: true,
        sosActive: false,
        sosMessage: '',
        connectionMode: 'nearby',
        updatedAtMs: Date.now(),
        isNearbyPeer: true,
      };
    }
  }

  return null;
}

export function buildSmsShareUri(packet: string, sosActive: boolean): string {
  const prefix = sosActive
    ? 'جىددىي SOS - ئائىلە چەمبىرى ئورنۇم: '
    : 'ئائىلە چەمبىرى ئورۇن كودۇم: ';
  const body = encodeURIComponent(`${prefix}${packet}`);
  return `sms:?body=${body}`;
}

export interface AndroidNearbyBridge {
  startAdvertising?: (payload: string) => void;
  startDiscovery?: () => void;
  stopAll?: () => void;
  getNetworkName?: () => string | null;
}

declare global {
  interface Window {
    AileCemberiAndroidNearby?: AndroidNearbyBridge;
  }
}

export interface NetworkStatusInfo {
  isOnline: boolean;
  kind: 'offline' | 'wifi' | 'cellular' | 'ethernet' | 'bluetooth' | 'online';
  label: string;
  detail: string;
  hasNativeSsid: boolean;
}

interface BrowserNetworkConnection extends EventTarget {
  type?: string;
  effectiveType?: string;
  downlink?: number;
}

export function getBrowserConnection(): BrowserNetworkConnection | null {
  if (typeof navigator === 'undefined') return null;
  const nav = navigator as unknown as {
    connection?: BrowserNetworkConnection;
    mozConnection?: BrowserNetworkConnection;
    webkitConnection?: BrowserNetworkConnection;
  };
  return nav.connection ?? nav.mozConnection ?? nav.webkitConnection ?? null;
}

export function readNetworkStatus(): NetworkStatusInfo {
  const isOnline = typeof navigator !== 'undefined' ? navigator.onLine : true;
  if (!isOnline) {
    return {
      isOnline: false,
      kind: 'offline',
      label: 'تورسىز ھالەت',
      detail: 'تور ئۇلىنىشى يوق',
      hasNativeSsid: false,
    };
  }

  // If running inside the future Android native wrapper, show the exact Wi-Fi SSID / operator name.
  try {
    const nativeName =
      typeof window !== 'undefined'
        ? window.AileCemberiAndroidNearby?.getNetworkName?.()?.trim()
        : '';
    if (nativeName) {
      return {
        isOnline: true,
        kind: 'wifi',
        label: nativeName,
        detail: `ئۇلانغان تور: ${nativeName}`,
        hasNativeSsid: true,
      };
    }
  } catch {
    // Ignore bridge errors
  }

  const conn = getBrowserConnection();
  const type = conn?.type?.toLowerCase() ?? '';
  const eff = conn?.effectiveType?.toUpperCase() ?? '';
  const effLabel = eff === 'SLOW-2G' ? '2G' : eff;
  const speedDetail =
    typeof conn?.downlink === 'number' && conn.downlink > 0
      ? ` (~${conn.downlink.toFixed(1)} Mbps)`
      : '';

  if (type === 'wifi') {
    return {
      isOnline: true,
      kind: 'wifi',
      label: 'Wi-Fi',
      detail: `Wi-Fi تورىغا ئۇلاندى${speedDetail}`,
      hasNativeSsid: false,
    };
  }
  if (type === 'cellular') {
    const suffix = effLabel ? ` (${effLabel})` : '';
    return {
      isOnline: true,
      kind: 'cellular',
      label: `كۆچمە تور${suffix}`,
      detail: `كۆچمە تورغا ئۇلاندى${suffix}${speedDetail}`,
      hasNativeSsid: false,
    };
  }
  if (type === 'ethernet') {
    return {
      isOnline: true,
      kind: 'ethernet',
      label: 'سىملىق تور',
      detail: `سىملىق تورغا ئۇلاندى${speedDetail}`,
      hasNativeSsid: false,
    };
  }
  if (type === 'bluetooth') {
    return {
      isOnline: true,
      kind: 'bluetooth',
      label: 'Bluetooth تورى',
      detail: `Bluetooth ئارقىلىق تورغا ئۇلاندى${speedDetail}`,
      hasNativeSsid: false,
    };
  }

  if (effLabel) {
    return {
      isOnline: true,
      kind: 'online',
      label: `توردا (${effLabel})`,
      detail: `تورغا ئۇلاندى (${effLabel})${speedDetail}`,
      hasNativeSsid: false,
    };
  }

  return {
    isOnline: true,
    kind: 'online',
    label: 'توردا',
    detail: 'تورغا ئۇلاندى',
    hasNativeSsid: false,
  };
}

export function getNearbyCapabilities(): {
  hasAndroidNativeBridge: boolean;
  hasWebBluetooth: boolean;
} {
  const hasAndroidNativeBridge =
    typeof window !== 'undefined' && Boolean(window.AileCemberiAndroidNearby);
  const hasWebBluetooth =
    typeof navigator !== 'undefined' && 'bluetooth' in navigator;
  return { hasAndroidNativeBridge, hasWebBluetooth };
}

export async function scanNearbyBluetoothDevice(): Promise<{
  ok: boolean;
  deviceName?: string;
  message: string;
}> {
  if (typeof navigator === 'undefined' || !('bluetooth' in navigator)) {
    return {
      ok: false,
      message:
        'بۇ توركۆرگۈچ Web Bluetooth نى قوللىمايدۇ. تورسىز شارائىتتا يۇقىرىدىكى QR كود ياكى قىسقا ئۇچۇر (SMS) ئارقىلىق ئورنىڭىزنى ھەمبەھىرلىيەلەيسىز.',
    };
  }
  try {
    const bt = (navigator as unknown as {
      bluetooth: {
        requestDevice: (opts: { acceptAllDevices: boolean }) => Promise<{ name?: string; id: string }>;
      };
    }).bluetooth;
    const device = await bt.requestDevice({ acceptAllDevices: true });
    return {
      ok: true,
      deviceName: device.name || `Bluetooth ئۈسكۈنە (${device.id.slice(0, 6)})`,
      message: `يېقىندىكى Bluetooth ئۈسكۈنىسى تېپىلدى: ${device.name || 'ئىسىمسىز ئۈسكۈنە'}. ئارقا سۇپىدا بىۋاسىتە سانلىق مەلۇمات يوللاش Android نۇسخىسىدا ئىشلەيدۇ.`,
    };
  } catch (err: unknown) {
    const name = (err as { name?: string })?.name;
    if (name === 'NotFoundError') {
      return { ok: false, message: 'Bluetooth ئۈسكۈنە تاللاش بىكار قىلىندى.' };
    }
    return {
      ok: false,
      message: 'Bluetooth ئىزدەش باشلانمىدى (ئۈسكۈنە رۇخسىتى ياكى HTTPS تەلەپ قىلىنىدۇ).',
    };
  }
}
