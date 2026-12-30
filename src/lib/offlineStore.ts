import type { MemberLocation, QueuedLocationUpdate } from '../types';

const DB_NAME = 'ailecemberi_offline_v1';
const DB_VERSION = 1;
const STORE_MEMBERS = 'cached_members';
const STORE_NEARBY = 'nearby_peers';
const STORE_QUEUE = 'sync_queue';

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('IndexedDB قوللىمايدۇ'));
      return;
    }
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_MEMBERS)) {
        db.createObjectStore(STORE_MEMBERS, { keyPath: 'userId' });
      }
      if (!db.objectStoreNames.contains(STORE_NEARBY)) {
        db.createObjectStore(STORE_NEARBY, { keyPath: 'userId' });
      }
      if (!db.objectStoreNames.contains(STORE_QUEUE)) {
        db.createObjectStore(STORE_QUEUE, { keyPath: 'id' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('ساقلىغۇچ ئېچىلمىدى'));
  });
}

async function getAllFromStore<T>(storeName: string): Promise<T[]> {
  try {
    const db = await openDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(storeName, 'readonly');
      const req = tx.objectStore(storeName).getAll();
      req.onsuccess = () => resolve((req.result as T[]) ?? []);
      req.onerror = () => reject(req.error);
    });
  } catch {
    return [];
  }
}

export async function cacheFamilyMembers(members: MemberLocation[]): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_MEMBERS, 'readwrite');
      const store = tx.objectStore(STORE_MEMBERS);
      store.clear();
      for (const m of members) {
        store.put(m);
      }
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore storage quota / private mode failures
  }
}

export function loadCachedFamilyMembers(): Promise<MemberLocation[]> {
  return getAllFromStore<MemberLocation>(STORE_MEMBERS);
}

export async function saveNearbyPeer(peer: MemberLocation): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NEARBY, 'readwrite');
      tx.objectStore(STORE_NEARBY).put({ ...peer, isNearbyPeer: true });
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore private mode errors
  }
}

export async function removeNearbyPeer(userId: string): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NEARBY, 'readwrite');
      tx.objectStore(STORE_NEARBY).delete(userId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore
  }
}

export function loadNearbyPeers(): Promise<MemberLocation[]> {
  return getAllFromStore<MemberLocation>(STORE_NEARBY);
}

export async function enqueueLocationUpdate(item: QueuedLocationUpdate): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_QUEUE, 'readwrite');
      tx.objectStore(STORE_QUEUE).put(item);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore
  }
}

export function loadQueuedUpdates(): Promise<QueuedLocationUpdate[]> {
  return getAllFromStore<QueuedLocationUpdate>(STORE_QUEUE);
}

export async function deleteQueuedUpdate(id: string): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_QUEUE, 'readwrite');
      tx.objectStore(STORE_QUEUE).delete(id);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore
  }
}

export function haversineDistanceMeters(
  a: { lat: number; lng: number },
  b: { lat: number; lng: number }
): number {
  const R = 6371000;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const sinDLat = Math.sin(dLat / 2);
  const sinDLng = Math.sin(dLng / 2);
  const h =
    sinDLat * sinDLat +
    Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * sinDLng * sinDLng;
  return 2 * R * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
}

export function computeBearingDegrees(
  from: { lat: number; lng: number },
  to: { lat: number; lng: number }
): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const toDeg = (rad: number) => (rad * 180) / Math.PI;
  const lat1 = toRad(from.lat);
  const lat2 = toRad(to.lat);
  const dLng = toRad(to.lng - from.lng);
  const y = Math.sin(dLng) * Math.cos(lat2);
  const x =
    Math.cos(lat1) * Math.sin(lat2) -
    Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng);
  return (toDeg(Math.atan2(y, x)) + 360) % 360;
}

export function bearingToUyghurCardinal(deg: number): string {
  const dirs = [
    'شىمال',
    'شىمالىي شەرق',
    'شەرق',
    'جەنۇبىي شەرق',
    'جەنۇب',
    'جەنۇبىي غەرب',
    'غەرب',
    'شىمالىي غەرب',
  ];
  return dirs[Math.round(deg / 45) % 8];
}

export function formatDistanceUg(meters: number): string {
  if (meters < 1000) return `${Math.round(meters)} مېتىر`;
  return `${(meters / 1000).toFixed(1)} كىلومېتىر`;
}

export function formatShortDistanceUg(meters: number): string {
  if (meters < 1000) return `${Math.round(meters)} م`;
  return `${(meters / 1000).toFixed(1)} كم`;
}

export function formatRelativeTimeUg(timestampMs: number): string {
  const diffSec = Math.max(0, Math.floor((Date.now() - timestampMs) / 1000));
  if (diffSec < 15) return 'بايا';
  if (diffSec < 60) return `${diffSec} سېكۇنت بۇرۇن`;
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin} مىنۇت بۇرۇن`;
  const diffHour = Math.floor(diffMin / 60);
  if (diffHour < 24) return `${diffHour} سائەت بۇرۇن`;
  const diffDay = Math.floor(diffHour / 24);
  return `${diffDay} كۈن بۇرۇن`;
}

export function getUyghurAvatarText(name: string): string {
  const trimmed = name.trim();
  if (!trimmed) return 'ئە';
  const parts = trimmed.split(/\s+/).filter(Boolean);
  const first = parts[0];
  // In Arabic/Uyghur script, taking the first 2 characters of the first word
  // preserves natural cursive joining and distinguishes vowel-initial names (ئا، ئە، ئۆ، ئۈ).
  if (/[\u0600-\u06FF]/.test(first)) {
    return first.slice(0, 2);
  }
  if (parts.length === 1) return first.slice(0, 2).toUpperCase();
  return (first[0] + parts[parts.length - 1][0]).toUpperCase();
}
