export type ConnectionMode = 'online' | 'offline-sync' | 'nearby';

export interface UserProfile {
  uid: string;
  displayName: string;
  photoURL?: string;
  activeFamilyId: string;
  avatarColor: string;
  updatedAt?: number;
}

export interface FamilyGroup {
  id: string;
  name: string;
  inviteCode: string;
  ownerId: string;
  memberIds: string[];
  createdAt?: number;
  updatedAt?: number;
}

export interface MemberLocation {
  userId: string;
  displayName: string;
  avatarColor: string;
  lat: number;
  lng: number;
  accuracy: number;
  batteryLevel: number; // 0-100, or -1 if unsupported
  isCharging: boolean;
  isSharing: boolean;
  sosActive: boolean;
  sosMessage: string;
  connectionMode: ConnectionMode;
  updatedAtMs: number;
  isNearbyPeer?: boolean;
}

export interface SosAlert {
  id: string;
  userId: string;
  displayName: string;
  message: string;
  lat: number;
  lng: number;
  batteryLevel: number;
  status: 'active' | 'resolved';
  createdAtMs: number;
  resolvedAtMs?: number;
}

export interface GeoFix {
  lat: number;
  lng: number;
  accuracy: number;
  heading?: number | null;
  speed?: number | null;
  timestamp: number;
}

export interface BatteryInfo {
  supported: boolean;
  level: number; // 0-100 or -1
  charging: boolean;
}

export interface QueuedLocationUpdate {
  id: string;
  familyId: string;
  userId: string;
  displayName: string;
  avatarColor: string;
  lat: number;
  lng: number;
  accuracy: number;
  batteryLevel: number;
  isCharging: boolean;
  isSharing: boolean;
  sosActive: boolean;
  sosMessage: string;
  queuedAtMs: number;
}

export interface ToastItem {
  id: string;
  message: string;
  tone: 'info' | 'success' | 'warning' | 'danger';
}
