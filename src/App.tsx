import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { onAuthStateChanged, type User } from 'firebase/auth';
import {
  addDoc,
  arrayRemove,
  arrayUnion,
  collection,
  deleteDoc,
  doc,
  getDoc,
  onSnapshot,
  orderBy,
  query,
  limit,
  serverTimestamp,
  setDoc,
  updateDoc,
  type Timestamp,
  type Unsubscribe,
} from 'firebase/firestore';
import {
  Battery,
  BatteryCharging,
  CheckCircle2,
  Compass,
  Download,
  ExternalLink,
  LogIn,
  LogOut,
  Map as MapIcon,
  MapPin,
  Radio,
  RefreshCw,
  Share2,
  ShieldAlert,
  Signal,
  UserPlus,
  Users,
  Wifi,
  WifiOff,
  X,
} from 'lucide-react';
import {
  auth,
  db,
  getStandaloneUrl,
  handleFirestoreError,
  OperationType,
  signInWithGoogle,
  signOutUser,
} from './lib/firebase';
import {
  getBrowserConnection,
  readNetworkStatus,
  type NetworkStatusInfo,
} from './lib/nearbyBridge';
import {
  cacheFamilyMembers,
  deleteQueuedUpdate,
  enqueueLocationUpdate,
  formatDistanceUg,
  formatRelativeTimeUg,
  getUyghurAvatarText,
  haversineDistanceMeters,
  loadCachedFamilyMembers,
  loadNearbyPeers,
  loadQueuedUpdates,
  removeNearbyPeer,
  saveNearbyPeer,
} from './lib/offlineStore';
import type {
  BatteryInfo,
  FamilyGroup,
  GeoFix,
  MemberLocation,
  SosAlert,
  ToastItem,
  UserProfile,
} from './types';
import { FamilyMap } from './components/FamilyMap';
import { OfflineRadar } from './components/OfflineRadar';
import { NearbyPanel } from './components/NearbyPanel';
import { FamilySetupDialog, InstallPwaDialog, InviteDialog, SosDialog } from './components/Dialogs';

interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>;
}

const AVATAR_PALETTE = ['#0f5c46', '#1d4ed8', '#7c3aed', '#b45309', '#be123c', '#0369a1'];
const INVITE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

function generateInviteCode(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => INVITE_ALPHABET[b % INVITE_ALPHABET.length]).join('');
}

function colorForUid(uid: string): string {
  let h = 0;
  for (let i = 0; i < uid.length; i++) h = (h * 31 + uid.charCodeAt(i)) | 0;
  return AVATAR_PALETTE[Math.abs(h) % AVATAR_PALETTE.length];
}

function timestampToMs(val: unknown): number {
  if (!val) return Date.now();
  if (typeof val === 'number') return val;
  if (typeof (val as Timestamp).toMillis === 'function') {
    return (val as Timestamp).toMillis();
  }
  return Date.now();
}

function detectStandaloneMode(): boolean {
  if (typeof window === 'undefined') return false;
  return (
    window.matchMedia('(display-mode: standalone)').matches ||
    Boolean((window.navigator as unknown as { standalone?: boolean }).standalone)
  );
}

export default function App() {
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [family, setFamily] = useState<FamilyGroup | null>(null);
  const [cloudMembers, setCloudMembers] = useState<MemberLocation[]>([]);
  const [cachedMembers, setCachedMembers] = useState<MemberLocation[]>([]);
  const [nearbyPeers, setNearbyPeers] = useState<MemberLocation[]>([]);
  const [sosAlerts, setSosAlerts] = useState<SosAlert[]>([]);
  const [pendingQueueCount, setPendingQueueCount] = useState(0);

  const [networkInfo, setNetworkInfo] = useState<NetworkStatusInfo>(readNetworkStatus);
  const isOnline = networkInfo.isOnline;
  const [stageMode, setStageMode] = useState<'map' | 'radar'>(() =>
    typeof navigator !== 'undefined' && !navigator.onLine ? 'radar' : 'map'
  );
  const [sidebarTab, setSidebarTab] = useState<'members' | 'nearby' | 'group'>('members');
  const [mobileView, setMobileView] = useState<'map' | 'panel'>('map');

  // PWA installability state
  const [deferredInstallPrompt, setDeferredInstallPrompt] =
    useState<BeforeInstallPromptEvent | null>(null);
  const [isInstalledPwa, setIsInstalledPwa] = useState<boolean>(detectStandaloneMode);
  const [swReady, setSwReady] = useState(false);
  const [installDialogOpen, setInstallDialogOpen] = useState(false);

  const [myFix, setMyFix] = useState<GeoFix | null>(null);
  const [gpsError, setGpsError] = useState<string | null>(null);
  const [isSharing, setIsSharing] = useState(false);
  const [mySosActive, setMySosActive] = useState(false);
  const [mySosMessage, setMySosMessage] = useState('');
  const [activeSosAlertId, setActiveSosAlertId] = useState<string | null>(null);
  const [battery, setBattery] = useState<BatteryInfo>({
    supported: false,
    level: -1,
    charging: false,
  });

  const [selectedMemberId, setSelectedMemberId] = useState<string | null>(null);
  const [focusRequest, setFocusRequest] = useState<{ lat: number; lng: number; seq: number } | null>(
    null
  );
  const [standaloneSignInUrl, setStandaloneSignInUrl] = useState<string | null>(null);
  const [authBanner, setAuthBanner] = useState<string | null>(null);

  const [sosDialogOpen, setSosDialogOpen] = useState(false);
  const [sosBusy, setSosBusy] = useState(false);
  const [familyDialogOpen, setFamilyDialogOpen] = useState(false);
  const [familyDialogMode, setFamilyDialogMode] = useState<'create' | 'join'>('create');
  const [familyDialogBusy, setFamilyDialogBusy] = useState(false);
  const [familyDialogError, setFamilyDialogError] = useState<string | null>(null);
  const [inviteDialogOpen, setInviteDialogOpen] = useState(false);

  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const watchIdRef = useRef<number | null>(null);
  const lastCloudSyncRef = useRef<number>(0);

  const notify = useCallback(
    (message: string, tone: ToastItem['tone'] = 'info') => {
      const id = `${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
      setToasts((prev) => [...prev.slice(-2), { id, message, tone }]);
      window.setTimeout(() => {
        setToasts((prev) => prev.filter((t) => t.id !== id));
      }, 5000);
    },
    []
  );

  // Capture PWA beforeinstallprompt & Service Worker readiness
  useEffect(() => {
    const handleBeforeInstall = (e: Event) => {
      e.preventDefault();
      setDeferredInstallPrompt(e as BeforeInstallPromptEvent);
    };
    const handleInstalled = () => {
      setIsInstalledPwa(true);
      setDeferredInstallPrompt(null);
      setInstallDialogOpen(false);
      notify('ئائىلە چەمبىرى ئۈسكۈنىڭىزگە مۇۋەپپەقىيەتلىك قاچىلاندى!', 'success');
    };

    window.addEventListener('beforeinstallprompt', handleBeforeInstall);
    window.addEventListener('appinstalled', handleInstalled);

    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.ready
        .then(() => setSwReady(true))
        .catch(() => {});
    }

    return () => {
      window.removeEventListener('beforeinstallprompt', handleBeforeInstall);
      window.removeEventListener('appinstalled', handleInstalled);
    };
  }, [notify]);

  const handleInstallClick = useCallback(async () => {
    if (deferredInstallPrompt) {
      await deferredInstallPrompt.prompt();
      const choice = await deferredInstallPrompt.userChoice;
      if (choice.outcome === 'accepted') {
        setDeferredInstallPrompt(null);
      }
      return;
    }
    setInstallDialogOpen(true);
  }, [deferredInstallPrompt]);

  // Load IndexedDB cached members, nearby peers, and queued updates on startup
  useEffect(() => {
    loadCachedFamilyMembers().then((rows) => {
      if (rows.length > 0) setCachedMembers(rows);
    });
    loadNearbyPeers().then((peers) => {
      if (peers.length > 0) setNearbyPeers(peers);
    });
    loadQueuedUpdates().then((items) => setPendingQueueCount(items.length));
  }, []);

  // Online / Offline & Network Information live listener
  useEffect(() => {
    const refreshNetwork = () => setNetworkInfo(readNetworkStatus());
    const handleOnline = () => {
      const next = readNetworkStatus();
      setNetworkInfo(next);
      notify(`تور ئۇلىنىشى ئەسلىگە كەلدى (${next.label}) — ئورۇنلار يېڭىلىنىۋاتىدۇ.`, 'success');
    };
    const handleOffline = () => {
      setNetworkInfo(readNetworkStatus());
      setStageMode('radar');
      notify('تورسىز ھالەتكە ئۆتتى. ئاخىرقى ئورۇنلار ۋە تورسىز رادار ئاكتىپ.', 'warning');
    };

    const conn = getBrowserConnection();
    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);
    window.addEventListener('ailecemberi-network-change', refreshNetwork);
    conn?.addEventListener('change', refreshNetwork);

    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
      window.removeEventListener('ailecemberi-network-change', refreshNetwork);
      conn?.removeEventListener('change', refreshNetwork);
    };
  }, [notify]);

  // Real Battery Status API
  useEffect(() => {
    let cancelled = false;
    let cleanup: (() => void) | undefined;

    const nav = navigator as unknown as {
      getBattery?: () => Promise<{
        level: number;
        charging: boolean;
        addEventListener: (ev: string, fn: () => void) => void;
        removeEventListener: (ev: string, fn: () => void) => void;
      }>;
    };

    if (typeof nav.getBattery === 'function') {
      nav
        .getBattery()
        .then((bm) => {
          if (cancelled) return;
          const syncBat = () => {
            setBattery({
              supported: true,
              level: Math.round(bm.level * 100),
              charging: Boolean(bm.charging),
            });
          };
          syncBat();
          bm.addEventListener('levelchange', syncBat);
          bm.addEventListener('chargingchange', syncBat);
          cleanup = () => {
            bm.removeEventListener('levelchange', syncBat);
            bm.removeEventListener('chargingchange', syncBat);
          };
        })
        .catch(() => {});
    }

    return () => {
      cancelled = true;
      cleanup?.();
    };
  }, []);

  // Firebase Auth listener + strictly gated user profile subscription
  useEffect(() => {
    let unsubProfile: Unsubscribe | null = null;

    const unsubAuth = onAuthStateChanged(auth, (nextUser) => {
      unsubProfile?.();
      unsubProfile = null;
      setUser(nextUser);
      setAuthReady(true);

      if (!nextUser) {
        setProfile(null);
        setFamily(null);
        setCloudMembers([]);
        setSosAlerts([]);
        setIsSharing(false);
        setMySosActive(false);
        setMySosMessage('');
        return;
      }

      setStandaloneSignInUrl(null);
      setAuthBanner(null);

      const userRef = doc(db, 'users', nextUser.uid);
      unsubProfile = onSnapshot(
        userRef,
        (snap) => {
          if (snap.exists()) {
            const d = snap.data();
            setProfile({
              uid: nextUser.uid,
              displayName: String(d.displayName || nextUser.displayName || 'ئائىلە ئەزاسى'),
              photoURL: typeof d.photoURL === 'string' ? d.photoURL : nextUser.photoURL ?? '',
              activeFamilyId: typeof d.activeFamilyId === 'string' ? d.activeFamilyId : '',
              avatarColor:
                typeof d.avatarColor === 'string' ? d.avatarColor : colorForUid(nextUser.uid),
              updatedAt: timestampToMs(d.updatedAt),
            });
          } else {
            const initialProfile = {
              uid: nextUser.uid,
              displayName: (nextUser.displayName || 'ئائىلە ئەزاسى').slice(0, 60),
              photoURL: (nextUser.photoURL || '').slice(0, 500),
              activeFamilyId: '',
              avatarColor: colorForUid(nextUser.uid),
              updatedAt: serverTimestamp(),
            };
            setDoc(userRef, initialProfile).catch((err) =>
              handleFirestoreError(err, OperationType.CREATE, `users/${nextUser.uid}`)
            );
          }
        },
        (err) => {
          handleFirestoreError(err, OperationType.GET, `users/${nextUser.uid}`);
        }
      );
    });

    return () => {
      unsubProfile?.();
      unsubAuth();
    };
  }, []);

  // Family group, member locations, and SOS alerts realtime listeners
  useEffect(() => {
    if (!user || !profile?.activeFamilyId) {
      setFamily(null);
      setCloudMembers([]);
      setSosAlerts([]);
      return;
    }

    const familyId = profile.activeFamilyId;
    const famRef = doc(db, 'families', familyId);
    const locsRef = collection(db, 'families', familyId, 'locations');
    const alertsQuery = query(
      collection(db, 'families', familyId, 'sosAlerts'),
      orderBy('createdAt', 'desc'),
      limit(15)
    );

    const unsubFam = onSnapshot(
      famRef,
      (snap) => {
        if (!snap.exists()) {
          setFamily(null);
          return;
        }
        const d = snap.data();
        setFamily({
          id: snap.id,
          name: String(d.name || 'ئائىلە گۇرۇپپىسى'),
          inviteCode: String(d.inviteCode || ''),
          ownerId: String(d.ownerId || ''),
          memberIds: Array.isArray(d.memberIds) ? d.memberIds.map(String) : [],
          createdAt: timestampToMs(d.createdAt),
          updatedAt: timestampToMs(d.updatedAt),
        });
      },
      (err) => {
        handleFirestoreError(err, OperationType.GET, `families/${familyId}`);
      }
    );

    const unsubLocs = onSnapshot(
      locsRef,
      (snap) => {
        const list: MemberLocation[] = snap.docs.map((docSnap) => {
          const d = docSnap.data();
          return {
            userId: String(d.userId || docSnap.id),
            displayName: String(d.displayName || 'ئائىلە ئەزاسى'),
            avatarColor: String(d.avatarColor || colorForUid(docSnap.id)),
            lat: Number(d.lat),
            lng: Number(d.lng),
            accuracy: Number(d.accuracy ?? 0),
            batteryLevel: Number(d.batteryLevel ?? -1),
            isCharging: Boolean(d.isCharging),
            isSharing: Boolean(d.isSharing),
            sosActive: Boolean(d.sosActive),
            sosMessage: String(d.sosMessage || ''),
            connectionMode:
              d.connectionMode === 'offline-sync' || d.connectionMode === 'nearby'
                ? d.connectionMode
                : 'online',
            updatedAtMs: timestampToMs(d.updatedAt),
          };
        });
        setCloudMembers(list);
        setCachedMembers(list);
        cacheFamilyMembers(list);

        const mine = list.find((m) => m.userId === user.uid);
        if (mine) {
          setMySosActive(mine.sosActive);
          setMySosMessage(mine.sosMessage);
        }
      },
      (err) => {
        handleFirestoreError(err, OperationType.LIST, `families/${familyId}/locations`);
      }
    );

    const unsubAlerts = onSnapshot(
      alertsQuery,
      (snap) => {
        const alerts: SosAlert[] = snap.docs.map((docSnap) => {
          const d = docSnap.data();
          return {
            id: docSnap.id,
            userId: String(d.userId || ''),
            displayName: String(d.displayName || 'ئائىلە ئەزاسى'),
            message: String(d.message || ''),
            lat: Number(d.lat),
            lng: Number(d.lng),
            batteryLevel: Number(d.batteryLevel ?? -1),
            status: d.status === 'resolved' ? 'resolved' : 'active',
            createdAtMs: timestampToMs(d.createdAt),
            resolvedAtMs: d.resolvedAt ? timestampToMs(d.resolvedAt) : undefined,
          };
        });
        setSosAlerts(alerts);
        const myOpenAlert = alerts.find((a) => a.userId === user.uid && a.status === 'active');
        setActiveSosAlertId(myOpenAlert?.id ?? null);
      },
      (err) => {
        handleFirestoreError(err, OperationType.LIST, `families/${familyId}/sosAlerts`);
      }
    );

    return () => {
      unsubFam();
      unsubLocs();
      unsubAlerts();
    };
  }, [user, profile?.activeFamilyId]);

  const publishLocation = useCallback(
    async (
      fix: GeoFix,
      opts?: { force?: boolean; sosActiveOverride?: boolean; sosMessageOverride?: string; sharingOverride?: boolean }
    ) => {
      if (!user || !profile?.activeFamilyId) return;
      const now = Date.now();
      if (!opts?.force && now - lastCloudSyncRef.current < 12000) return;
      lastCloudSyncRef.current = now;

      const payload = {
        userId: user.uid,
        displayName: (profile.displayName || user.displayName || 'ئائىلە ئەزاسى').slice(0, 60),
        avatarColor: profile.avatarColor || colorForUid(user.uid),
        lat: fix.lat,
        lng: fix.lng,
        accuracy: Math.min(100000, Math.max(0, Math.round(fix.accuracy || 0))),
        batteryLevel: battery.level,
        isCharging: battery.charging,
        isSharing: opts?.sharingOverride ?? isSharing,
        sosActive: opts?.sosActiveOverride ?? mySosActive,
        sosMessage: (opts?.sosMessageOverride ?? mySosMessage).slice(0, 160),
        connectionMode: isOnline ? ('online' as const) : ('offline-sync' as const),
      };

      if (!navigator.onLine) {
        await enqueueLocationUpdate({
          id: `${profile.activeFamilyId}_${user.uid}`,
          familyId: profile.activeFamilyId,
          ...payload,
          queuedAtMs: now,
        });
        const q = await loadQueuedUpdates();
        setPendingQueueCount(q.length);
        return;
      }

      const locPath = `families/${profile.activeFamilyId}/locations/${user.uid}`;
      try {
        await setDoc(doc(db, 'families', profile.activeFamilyId, 'locations', user.uid), {
          ...payload,
          updatedAt: serverTimestamp(),
        });
      } catch (err) {
        handleFirestoreError(err, OperationType.WRITE, locPath);
      }
    },
    [user, profile, battery.level, battery.charging, isSharing, mySosActive, mySosMessage, isOnline]
  );

  // Flush queued offline updates when connection returns
  useEffect(() => {
    if (!isOnline || !user) return;
    let cancelled = false;

    loadQueuedUpdates().then(async (items) => {
      for (const item of items) {
        if (cancelled) break;
        if (item.userId !== user.uid) continue;
        try {
          await setDoc(doc(db, 'families', item.familyId, 'locations', item.userId), {
            userId: item.userId,
            displayName: item.displayName,
            avatarColor: item.avatarColor,
            lat: item.lat,
            lng: item.lng,
            accuracy: item.accuracy,
            batteryLevel: item.batteryLevel,
            isCharging: item.isCharging,
            isSharing: item.isSharing,
            sosActive: item.sosActive,
            sosMessage: item.sosMessage,
            connectionMode: 'offline-sync',
            updatedAt: serverTimestamp(),
          });
          await deleteQueuedUpdate(item.id);
        } catch {
          // Will retry on next reconnect
        }
      }
      if (!cancelled) {
        const remaining = await loadQueuedUpdates();
        setPendingQueueCount(remaining.length);
      }
    });

    return () => {
      cancelled = true;
    };
  }, [isOnline, user]);

  const requestSingleGps = useCallback(() => {
    if (!('geolocation' in navigator)) {
      setGpsError('توركۆرگۈچىڭىز ئورۇن (GPS) ئىقتىدارىنى قوللىمايدۇ.');
      return;
    }
    setGpsError(null);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const fix: GeoFix = {
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
          accuracy: pos.coords.accuracy,
          heading: pos.coords.heading,
          speed: pos.coords.speed,
          timestamp: pos.timestamp,
        };
        setMyFix(fix);
        setFocusRequest({ lat: fix.lat, lng: fix.lng, seq: Date.now() });
        if (isSharing) {
          publishLocation(fix, { force: true });
        }
      },
      (err) => {
        if (err.code === err.PERMISSION_DENIED) {
          setGpsError('ئورۇن رۇخسىتى رەت قىلىندى. توركۆرگۈچ تەڭشىكىدىن ئورۇن زىيارىتىگە رۇخسەت بېرىڭ.');
        } else {
          setGpsError('GPS سىگنالى ئېلىنالمىدى. ئوچۇق جايدا قايتا سىناڭ.');
        }
      },
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 5000 }
    );
  }, [isSharing, publishLocation]);

  useEffect(() => {
    if (!isSharing || !('geolocation' in navigator)) {
      if (watchIdRef.current !== null) {
        navigator.geolocation.clearWatch(watchIdRef.current);
        watchIdRef.current = null;
      }
      return;
    }

    setGpsError(null);
    watchIdRef.current = navigator.geolocation.watchPosition(
      (pos) => {
        const fix: GeoFix = {
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
          accuracy: pos.coords.accuracy,
          heading: pos.coords.heading,
          speed: pos.coords.speed,
          timestamp: pos.timestamp,
        };
        setMyFix(fix);
        publishLocation(fix);
      },
      (err) => {
        if (err.code === err.PERMISSION_DENIED) {
          setGpsError('جانلىق ئورۇن ھەمبەھىرلەش ئۈچۈن ئورۇن رۇخسىتى زۆرۈر.');
          setIsSharing(false);
        }
      },
      { enableHighAccuracy: true, timeout: 20000, maximumAge: 4000 }
    );

    return () => {
      if (watchIdRef.current !== null) {
        navigator.geolocation.clearWatch(watchIdRef.current);
        watchIdRef.current = null;
      }
    };
  }, [isSharing, publishLocation]);

  const ensureSignedIn = useCallback(async (): Promise<User | null> => {
    if (auth.currentUser) return auth.currentUser;
    const res = await signInWithGoogle();
    if (res.user) {
      notify(`خۇش كەپسىز، ${res.user.displayName || 'ئائىلە ئەزاسى'}!`, 'success');
      return res.user;
    }
    if (res.needsStandaloneBrowser && res.standaloneUrl) {
      setStandaloneSignInUrl(res.standaloneUrl);
      setAuthBanner(res.errorMessage || 'كىرىش ئۈچۈن ئەپنى توركۆرگۈچتە ئايرىم ئېچىڭ.');
    } else if (res.errorMessage) {
      setAuthBanner(res.errorMessage);
    }
    return null;
  }, [notify]);

  async function handleToggleSharing() {
    if (isSharing) {
      setIsSharing(false);
      if (myFix && user && profile?.activeFamilyId) {
        await publishLocation(myFix, { force: true, sharingOverride: false });
      }
      notify('جانلىق ئورۇن ھەمبەھىرلەش توختىتىلدى.', 'info');
      return;
    }

    const signedIn = await ensureSignedIn();
    if (!signedIn) return;

    if (!profile?.activeFamilyId) {
      setFamilyDialogMode('create');
      setFamilyDialogOpen(true);
      notify('ئاۋۋال بىر ئائىلە گۇرۇپپىسى قۇرۇڭ ياكى تەكلىپ كودى بىلەن قوشۇلۇڭ.', 'info');
      return;
    }

    setIsSharing(true);
    requestSingleGps();
    notify('جانلىق ئورۇن ھەمبەھىرلەش باشلاندى.', 'success');
  }

  async function handleCreateFamily(name: string) {
    setFamilyDialogBusy(true);
    setFamilyDialogError(null);
    try {
      const signedIn = await ensureSignedIn();
      if (!signedIn) return;

      const inviteCode = generateInviteCode();
      const familyRef = doc(collection(db, 'families'));
      const familyId = familyRef.id;

      await setDoc(familyRef, {
        name,
        inviteCode,
        ownerId: signedIn.uid,
        memberIds: [signedIn.uid],
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });

      await setDoc(doc(db, 'invites', inviteCode), {
        familyId,
        familyName: name,
        ownerId: signedIn.uid,
        createdAt: serverTimestamp(),
      });

      await setDoc(
        doc(db, 'users', signedIn.uid),
        {
          uid: signedIn.uid,
          displayName: (signedIn.displayName || 'ئائىلە ئەزاسى').slice(0, 60),
          photoURL: (signedIn.photoURL || '').slice(0, 500),
          activeFamilyId: familyId,
          avatarColor: profile?.avatarColor || colorForUid(signedIn.uid),
          updatedAt: serverTimestamp(),
        },
        { merge: true }
      );

      setFamilyDialogOpen(false);
      setInviteDialogOpen(true);
      notify(`«${name}» گۇرۇپپىسى قۇرۇلدى! تەكلىپ كودىڭىز: ${inviteCode}`, 'success');
    } catch (err) {
      setFamilyDialogError('گۇرۇپپا قۇرۇلمىدى. تور ئۇلىنىشىڭىزنى تەكشۈرۈپ قايتا سىناڭ.');
      console.error(err);
    } finally {
      setFamilyDialogBusy(false);
    }
  }

  async function handleJoinFamily(rawCode: string) {
    setFamilyDialogBusy(true);
    setFamilyDialogError(null);
    try {
      const signedIn = await ensureSignedIn();
      if (!signedIn) return;

      const code = rawCode.trim().toUpperCase();
      const inviteSnap = await getDoc(doc(db, 'invites', code));
      if (!inviteSnap.exists()) {
        setFamilyDialogError('بۇ تەكلىپ كودىغا ماس كېلىدىغان ئائىلە گۇرۇپپىسى تېپىلمىدى.');
        return;
      }

      const inviteData = inviteSnap.data();
      const familyId = String(inviteData.familyId || '');
      const familyName = String(inviteData.familyName || 'ئائىلە گۇرۇپپىسى');

      await updateDoc(doc(db, 'families', familyId), {
        memberIds: arrayUnion(signedIn.uid),
        lastJoinProof: `${code}_${signedIn.uid}`,
        updatedAt: serverTimestamp(),
      });

      await setDoc(
        doc(db, 'users', signedIn.uid),
        {
          uid: signedIn.uid,
          displayName: (signedIn.displayName || 'ئائىلە ئەزاسى').slice(0, 60),
          photoURL: (signedIn.photoURL || '').slice(0, 500),
          activeFamilyId: familyId,
          avatarColor: profile?.avatarColor || colorForUid(signedIn.uid),
          updatedAt: serverTimestamp(),
        },
        { merge: true }
      );

      setFamilyDialogOpen(false);
      notify(`«${familyName}» ئائىلە گۇرۇپپىسىغا قوشۇلدىڭىز.`, 'success');
    } catch (err) {
      setFamilyDialogError('گۇرۇپپىغا قوشۇلۇش مەغلۇپ بولدى. كودنى ۋە تور ئۇلىنىشىنى تەكشۈرۈڭ.');
      console.error(err);
    } finally {
      setFamilyDialogBusy(false);
    }
  }

  async function handleLeaveFamily() {
    if (!user || !family) return;
    try {
      setIsSharing(false);
      await deleteDoc(doc(db, 'families', family.id, 'locations', user.uid)).catch(() => {});

      const remainingMembers = family.memberIds.filter((id) => id !== user.uid);
      if (remainingMembers.length === 0) {
        await deleteDoc(doc(db, 'invites', family.inviteCode)).catch(() => {});
        await deleteDoc(doc(db, 'families', family.id));
      } else if (family.ownerId === user.uid) {
        await updateDoc(doc(db, 'families', family.id), {
          memberIds: arrayRemove(user.uid),
          ownerId: remainingMembers[0],
          updatedAt: serverTimestamp(),
        });
      } else {
        await updateDoc(doc(db, 'families', family.id), {
          memberIds: arrayRemove(user.uid),
          updatedAt: serverTimestamp(),
        });
      }

      await updateDoc(doc(db, 'users', user.uid), {
        activeFamilyId: '',
        updatedAt: serverTimestamp(),
      });
      notify('ئائىلە گۇرۇپپىسىدىن چېكىندىڭىز.', 'info');
    } catch (err) {
      handleFirestoreError(err, OperationType.UPDATE, `families/${family.id}`);
    }
  }

  async function handleConfirmSos(note: string) {
    setSosBusy(true);
    try {
      setMySosActive(true);
      setMySosMessage(note);

      let fix = myFix;
      if (!fix && 'geolocation' in navigator) {
        fix = await new Promise<GeoFix | null>((resolve) => {
          navigator.geolocation.getCurrentPosition(
            (pos) =>
              resolve({
                lat: pos.coords.latitude,
                lng: pos.coords.longitude,
                accuracy: pos.coords.accuracy,
                timestamp: pos.timestamp,
              }),
            () => resolve(null),
            { enableHighAccuracy: true, timeout: 8000 }
          );
        });
        if (fix) setMyFix(fix);
      }

      if (user && profile?.activeFamilyId && fix) {
        await publishLocation(fix, {
          force: true,
          sosActiveOverride: true,
          sosMessageOverride: note,
          sharingOverride: true,
        });
        setIsSharing(true);

        if (navigator.onLine) {
          const alertRef = await addDoc(
            collection(db, 'families', profile.activeFamilyId, 'sosAlerts'),
            {
              userId: user.uid,
              displayName: (profile.displayName || user.displayName || 'ئائىلە ئەزاسى').slice(0, 60),
              message: note.slice(0, 200),
              lat: fix.lat,
              lng: fix.lng,
              batteryLevel: battery.level,
              status: 'active',
              createdAt: serverTimestamp(),
            }
          );
          setActiveSosAlertId(alertRef.id);
        }
        notify(
          navigator.onLine
            ? 'جىددىي ياردەم (SOS) سىگنالى بارلىق ئائىلە ئەزالىرىغا يوللاندى!'
            : 'جىددىي SOS ساقلىنىپ قويدى. «تورسىز» بۆلىكىدىن SMS بىلەن دەرھال يوللىيالايسىز!',
          'danger'
        );
      } else {
        setSidebarTab('nearby');
        setMobileView('panel');
        notify(
          'جىددىي SOS ھالىتى ئېچىلدى. «تورسىز» بۆلىكىدىن ئورۇن كودىڭىزنى SMS بىلەن دەرھال يوللىيالايسىز.',
          'danger'
        );
      }
      setSosDialogOpen(false);
    } catch (err) {
      console.error(err);
      notify('جىددىي سىگنال يوللاشتا خاتالىق كۆرۈلدى؛ SMS ھەمبەھىرلەشنى ئىشلىتىڭ.', 'danger');
    } finally {
      setSosBusy(false);
    }
  }

  async function handleClearMySos() {
    setMySosActive(false);
    setMySosMessage('');
    if (user && profile?.activeFamilyId) {
      if (myFix) {
        await publishLocation(myFix, {
          force: true,
          sosActiveOverride: false,
          sosMessageOverride: '',
        });
      }
      if (activeSosAlertId && navigator.onLine) {
        await updateDoc(
          doc(db, 'families', profile.activeFamilyId, 'sosAlerts', activeSosAlertId),
          {
            status: 'resolved',
            resolvedAt: serverTimestamp(),
          }
        ).catch(() => {});
      }
    }
    notify('ھالىتىڭىز «مەن ئامان» دەپ يېڭىلاندى.', 'success');
  }

  const allVisibleMembers = useMemo(() => {
    const base = isOnline && user && family ? cloudMembers : cachedMembers;
    const byId = new globalThis.Map<string, MemberLocation>();
    for (const m of base) byId.set(m.userId, m);
    for (const p of nearbyPeers) byId.set(p.userId, p);
    return Array.from(byId.values()).sort((a, b) => {
      if (a.sosActive !== b.sosActive) return a.sosActive ? -1 : 1;
      return b.updatedAtMs - a.updatedAtMs;
    });
  }, [isOnline, user, family, cloudMembers, cachedMembers, nearbyPeers]);

  const activeSosMembers = useMemo(
    () => allVisibleMembers.filter((m) => m.sosActive),
    [allVisibleMembers]
  );

  function focusOnMember(m: MemberLocation) {
    setSelectedMemberId(m.userId);
    setFocusRequest({ lat: m.lat, lng: m.lng, seq: Date.now() });
    setMobileView('map');
  }

  async function handleImportNearbyPeer(peer: MemberLocation) {
    await saveNearbyPeer(peer);
    setNearbyPeers((prev) => [
      peer,
      ...prev.filter((p) => p.userId !== peer.userId),
    ]);
    focusOnMember(peer);
  }

  async function handleRemoveNearbyPeer(userId: string) {
    await removeNearbyPeer(userId);
    setNearbyPeers((prev) => prev.filter((p) => p.userId !== userId));
  }

  const displayName = profile?.displayName || user?.displayName || 'ئائىلە ئەزاسى';

  return (
    <div className="app-shell">
      <header className="app-header">
        <div className="brand">
          <div className="brand-mark" aria-hidden="true">
            <MapPin size={21} />
          </div>
          <div className="brand-text">
            <h1 className="brand-name">ئائىلە چەمبىرى</h1>
            <p className="brand-sub">
              {family
                ? `${family.name} · ${family.memberIds.length} ئەزا`
                : 'تور بولمىسىمۇ ئىشلەيدىغان ئائىلە ئورنى'}
            </p>
          </div>
        </div>

        <div className="header-controls">
          <span
            className={`status-pill ${isOnline ? 'online' : 'offline'}`}
            role="status"
            aria-live="polite"
            title={networkInfo.detail}
          >
            {!isOnline ? (
              <WifiOff size={14} aria-hidden="true" />
            ) : networkInfo.kind === 'cellular' ? (
              <Signal size={14} aria-hidden="true" />
            ) : (
              <Wifi size={14} aria-hidden="true" />
            )}
            <span>{networkInfo.label}</span>
            {pendingQueueCount > 0 ? ` (${pendingQueueCount} كۈتۈۋاتىدۇ)` : ''}
          </span>

          {battery.supported && battery.level >= 0 && (
            <span
              className="status-pill"
              style={{ background: 'var(--bg-surface-muted)', color: 'var(--text-primary)' }}
            >
              {battery.charging ? (
                <BatteryCharging size={14} aria-hidden="true" />
              ) : (
                <Battery size={14} aria-hidden="true" />
              )}
              %{battery.level}
            </span>
          )}

          {mySosActive ? (
            <button type="button" className="btn btn-primary btn-sm" onClick={handleClearMySos}>
              <CheckCircle2 size={15} aria-hidden="true" /> مەن ئامان
            </button>
          ) : (
            <button
              type="button"
              className="btn btn-danger btn-sm"
              onClick={() => setSosDialogOpen(true)}
            >
              <ShieldAlert size={15} aria-hidden="true" /> جىددىي SOS
            </button>
          )}

          {authReady &&
            (user ? (
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                onClick={() => {
                  signOutUser().then(() => notify('ھېسابتىن چىقتىڭىز.', 'info'));
                }}
              >
                <LogOut size={15} aria-hidden="true" /> چىقىش
              </button>
            ) : (
              <button
                type="button"
                className="btn btn-primary btn-sm"
                onClick={() => {
                  ensureSignedIn();
                }}
              >
                <LogIn size={15} aria-hidden="true" /> Google بىلەن كىرىش
              </button>
            ))}
        </div>
      </header>

      {activeSosMembers.length > 0 && (
        <div className="sos-banner" role="alert">
          <div className="sos-banner-main">
            <ShieldAlert size={20} aria-hidden="true" />
            <span>
              جىددىي SOS: {activeSosMembers.map((m) => m.displayName).join('، ')} ياردەم كۈتۈۋاتىدۇ!
              {activeSosMembers[0].sosMessage ? ` — «${activeSosMembers[0].sosMessage}»` : ''}
            </span>
          </div>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => focusOnMember(activeSosMembers[0])}
          >
            ئورنىنى كۆرۈش
          </button>
        </div>
      )}

      <main className="workspace" data-mobile-view={mobileView}>
        <aside className="sidebar" aria-label="ئائىلە ۋە تورسىز قوراللار">
          <div className="sidebar-tabs" role="tablist" aria-label="بۆلەك تاللاش">
            <button
              type="button"
              role="tab"
              className="tab-btn"
              aria-selected={sidebarTab === 'members'}
              onClick={() => setSidebarTab('members')}
            >
              <Users size={15} aria-hidden="true" /> ئەزالار ({allVisibleMembers.length})
            </button>
            <button
              type="button"
              role="tab"
              className="tab-btn"
              aria-selected={sidebarTab === 'nearby'}
              onClick={() => setSidebarTab('nearby')}
            >
              <Radio size={15} aria-hidden="true" /> تورسىز
            </button>
            <button
              type="button"
              role="tab"
              className="tab-btn"
              aria-selected={sidebarTab === 'group'}
              onClick={() => setSidebarTab('group')}
            >
              <Share2 size={15} aria-hidden="true" /> گۇرۇپپا
            </button>
          </div>

          <div className="sidebar-body">
            {authBanner && (
              <div role="alert" className="alert-banner">
                <span>{authBanner}</span>
                {standaloneSignInUrl && (
                  <a
                    href={standaloneSignInUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="btn btn-primary btn-sm"
                  >
                    توركۆرگۈچتە ئېچىپ كىرىش <ExternalLink size={14} aria-hidden="true" />
                  </a>
                )}
              </div>
            )}

            {gpsError && (
              <div role="alert" className="alert-banner error">
                {gpsError}
              </div>
            )}

            {sidebarTab === 'members' && (
              <>
                <section className="card card-muted" aria-label="ئورۇن ھەمبەھىرلەش كونترولى">
                  <div className="member-row">
                    <div>
                      <div style={{ fontWeight: 700, fontSize: '0.94rem' }}>
                        {isSharing ? 'جانلىق ھەمبەھىرلەش ئوچۇق' : 'ئورۇن ھەمبەھىرلەش تاقاق'}
                      </div>
                      <div style={{ fontSize: '0.8rem', color: 'var(--text-secondary)' }}>
                        {myFix
                          ? `GPS تەييار (±${Math.round(myFix.accuracy)} مېتىر)`
                          : 'ئورنىڭىز پەقەت سىزنىڭ رۇخسىتىڭىز بىلەنلا ھەمبەھىرلىنىدۇ.'}
                      </div>
                    </div>
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      aria-label="GPS ئورنىنى يېڭىلاش"
                      onClick={requestSingleGps}
                    >
                      <RefreshCw size={15} aria-hidden="true" />
                    </button>
                  </div>

                  <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                    <button
                      type="button"
                      className={`btn ${isSharing ? 'btn-danger-soft' : 'btn-primary'}`}
                      style={{ flex: 1 }}
                      onClick={handleToggleSharing}
                    >
                      <MapPin size={16} aria-hidden="true" />
                      {isSharing ? 'ھەمبەھىرلەشنى توختىتىش' : 'ئورنۇمنى ھەمبەھىرلەش'}
                    </button>
                    {!family && (
                      <button
                        type="button"
                        className="btn btn-secondary"
                        onClick={() => {
                          setFamilyDialogMode('create');
                          setFamilyDialogOpen(true);
                        }}
                      >
                        <UserPlus size={16} aria-hidden="true" /> گۇرۇپپا
                      </button>
                    )}
                  </div>
                </section>

                {allVisibleMembers.length === 0 ? (
                  <div className="card" style={{ textAlign: 'center', padding: '1.5rem 1rem' }}>
                    <Users
                      size={32}
                      style={{ margin: '0 auto', color: 'var(--brand-primary)' }}
                      aria-hidden="true"
                    />
                    <h2 style={{ margin: '0.25rem 0 0', fontSize: '1rem' }}>
                      تېخى ھەمبەھىرلەنگەن ئورۇن يوق
                    </h2>
                    <p style={{ margin: 0, fontSize: '0.86rem', color: 'var(--text-secondary)' }}>
                      ئائىلە گۇرۇپپىسى قۇرۇپ تەكلىپ كودىنى ھەمبەھىرلەڭ، ياكى تور يوق جايدا
                      «تورسىز» بۆلىكىدىن ئورۇن كودى قوشۇڭ.
                    </p>
                    <div style={{ display: 'flex', gap: '0.5rem', justifyContent: 'center', flexWrap: 'wrap' }}>
                      <button
                        type="button"
                        className="btn btn-primary btn-sm"
                        onClick={() => {
                          setFamilyDialogMode('create');
                          setFamilyDialogOpen(true);
                        }}
                      >
                        ئائىلە گۇرۇپپىسى قۇرۇش
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => {
                          setFamilyDialogMode('join');
                          setFamilyDialogOpen(true);
                        }}
                      >
                        كود بىلەن قوشۇلۇش
                      </button>
                    </div>
                  </div>
                ) : (
                  <ul className="member-list" aria-label="ئائىلە ئەزالىرى تىزىملىكى">
                    {allVisibleMembers.map((m) => {
                      const dist = myFix
                        ? formatDistanceUg(
                            haversineDistanceMeters(myFix, { lat: m.lat, lng: m.lng })
                          )
                        : null;
                      return (
                        <li key={m.userId}>
                          <button
                            type="button"
                            className={`member-item${selectedMemberId === m.userId ? ' selected' : ''}${m.sosActive ? ' sos' : ''}`}
                            onClick={() => focusOnMember(m)}
                          >
                            <div
                              className="avatar-circle"
                              style={{ background: m.sosActive ? 'var(--danger)' : m.avatarColor }}
                              aria-hidden="true"
                            >
                              {getUyghurAvatarText(m.displayName)}
                            </div>
                            <div className="member-meta">
                              <div className="member-row">
                                <span className="member-name">
                                  {m.displayName}
                                  {user && m.userId === user.uid ? ' (سىز)' : ''}
                                </span>
                                <span style={{ fontSize: '0.78rem', color: 'var(--text-secondary)' }}>
                                  {formatRelativeTimeUg(m.updatedAtMs)}
                                </span>
                              </div>
                              <div className="chip-row">
                                {m.sosActive && <span className="chip sos">جىددىي SOS</span>}
                                {m.isNearbyPeer && <span className="chip nearby">يېقىن ئورۇن</span>}
                                {!isOnline && !m.isNearbyPeer && (
                                  <span className="chip">ساقلانغان</span>
                                )}
                                {dist && <span className="chip">{dist}</span>}
                                {m.batteryLevel >= 0 && (
                                  <span className={`chip${m.batteryLevel <= 20 ? ' low-bat' : ''}`}>
                                    توك %{m.batteryLevel}
                                    {m.isCharging ? ' ⚡' : ''}
                                  </span>
                                )}
                              </div>
                              {m.sosActive && m.sosMessage && (
                                <div style={{ fontSize: '0.82rem', color: 'var(--danger)', fontWeight: 600 }}>
                                  «{m.sosMessage}»
                                </div>
                              )}
                            </div>
                          </button>
                        </li>
                      );
                    })}
                  </ul>
                )}
              </>
            )}

            {sidebarTab === 'nearby' && (
              <NearbyPanel
                myName={displayName}
                myFix={myFix}
                battery={battery}
                mySosActive={mySosActive}
                mySosMessage={mySosMessage}
                nearbyPeers={nearbyPeers}
                onImportPeer={handleImportNearbyPeer}
                onRemovePeer={handleRemoveNearbyPeer}
                onFocusPeer={focusOnMember}
                onRequestGps={requestSingleGps}
                onNotify={notify}
              />
            )}

            {sidebarTab === 'group' && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                {family ? (
                  <section className="card">
                    <h2 className="card-title">
                      <Users size={17} aria-hidden="true" /> {family.name}
                    </h2>
                    <p style={{ margin: 0, fontSize: '0.86rem', color: 'var(--text-secondary)' }}>
                      جەمئىي <strong>{family.memberIds.length}</strong> نەپەر ئائىلە ئەزاسى بۇ
                      چەمبەردە. يېڭى ئەزا قوشۇش ئۈچۈن تەكلىپ كودىنى ھەمبەھىرلەڭ.
                    </p>
                    <div className="invite-code-box">
                      <span className="invite-code-value mono ltr-value">{family.inviteCode}</span>
                      <button
                        type="button"
                        className="btn btn-primary btn-sm"
                        onClick={() => setInviteDialogOpen(true)}
                      >
                        <Share2 size={15} aria-hidden="true" /> تەكلىپ قىلىش
                      </button>
                    </div>
                    <button
                      type="button"
                      className="btn btn-danger-soft btn-sm"
                      onClick={handleLeaveFamily}
                    >
                      گۇرۇپپىدىن چېكىنىش
                    </button>
                  </section>
                ) : (
                  <section className="card">
                    <h2 className="card-title">
                      <Users size={17} aria-hidden="true" /> ئائىلە چەمبىرىڭىزنى باشلاڭ
                    </h2>
                    <p style={{ margin: 0, fontSize: '0.86rem', color: 'var(--text-secondary)' }}>
                      تور بار چاغدا بىر-بىرىڭىزنى خەرىتىدە كۆرۈش، تور ئۈزۈلگەندە بولسا ئاخىرقى
                      ئورۇنلارنى تېلېفونىڭىزدا ساقلاش ئۈچۈن ئائىلە گۇرۇپپىسى قۇرۇڭ ياكى تەكلىپ
                      كودى بىلەن قوشۇلۇڭ.
                    </p>
                    <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                      <button
                        type="button"
                        className="btn btn-primary"
                        style={{ flex: 1 }}
                        onClick={() => {
                          setFamilyDialogMode('create');
                          setFamilyDialogOpen(true);
                        }}
                      >
                        يېڭى گۇرۇپپا قۇرۇش
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary"
                        style={{ flex: 1 }}
                        onClick={() => {
                          setFamilyDialogMode('join');
                          setFamilyDialogOpen(true);
                        }}
                      >
                        كود بىلەن قوشۇلۇش
                      </button>
                    </div>
                  </section>
                )}

                {!isInstalledPwa && (
                  <section className="card card-muted">
                    <h2 className="card-title">
                      <Download size={17} aria-hidden="true" /> تېلېفونغا ئەپ قىلىپ قاچىلاش
                    </h2>
                    <p style={{ margin: 0, fontSize: '0.84rem', color: 'var(--text-secondary)' }}>
                      باش ئېكرانغا قاچىلىۋالسىڭىز، تور پۈتۈنلەي ئۈزۈلگەندىمۇ ئەپنى دەرھال ئېچىپ
                      تورسىز رادار ۋە ئاخىرقى ئورۇنلارنى كۆرەلەيسىز.
                    </p>
                    <button type="button" className="btn btn-primary btn-sm" onClick={handleInstallClick}>
                      <Download size={15} aria-hidden="true" /> ئەپنى قاچىلاش
                    </button>
                  </section>
                )}

                <section className="card">
                  <h2 className="card-title">
                    <ShieldAlert size={17} aria-hidden="true" /> يېقىنقى جىددىي ئۇقتۇرۇشلار
                  </h2>
                  {sosAlerts.length === 0 ? (
                    <p style={{ margin: 0, fontSize: '0.85rem', color: 'var(--text-secondary)' }}>
                      تېخى جىددىي ياردەم سىگنالى يوللانمىدى. ھەممەيلەن ئامان كۆرۈنىدۇ.
                    </p>
                  ) : (
                    <ul className="member-list">
                      {sosAlerts.map((a) => (
                        <li
                          key={a.id}
                          style={{
                            padding: '0.7rem',
                            borderRadius: '12px',
                            border:
                              a.status === 'active'
                                ? '1px solid var(--danger)'
                                : '1px solid var(--border-subtle)',
                            background: a.status === 'active' ? 'var(--danger-soft)' : 'var(--bg-page)',
                            fontSize: '0.84rem',
                          }}
                        >
                          <div className="member-row">
                            <strong>{a.displayName}</strong>
                            <span>{formatRelativeTimeUg(a.createdAtMs)}</span>
                          </div>
                          {a.message && <div style={{ marginTop: '4px' }}>{a.message}</div>}
                          <div style={{ marginTop: '4px', color: 'var(--text-secondary)' }}>
                            ھالىتى: {a.status === 'active' ? 'جىددىي SOS ئاكتىپ' : 'ئامان دەپ بەلگىلەندى'}
                            {a.batteryLevel >= 0 ? ` · توك %${a.batteryLevel}` : ''}
                          </div>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>

                <section className="card card-muted" style={{ fontSize: '0.8rem', color: 'var(--text-secondary)' }}>
                  <strong>مەخپىيەتلىك ۋە ئىشلىتىش ئەسكەرتىشى:</strong> ئورۇن ھەمبەھىرلەش پۈتۈنلەي
                  سىزنىڭ ئوچۇق رۇخسىتىڭىزگە باغلىق بولۇپ، خالىغان ۋاقىتتا توختىتالايسىز. خەرىتە
                  ئىقتىدارلىرى Google Maps مۇلازىمەت شەرتلىرى ۋە مەخپىيەتلىك سىياسىتىگە بويسۇنىدۇ.
                </section>
              </div>
            )}
          </div>
        </aside>

        <section className="map-stage" aria-label="خەرىتە ۋە تورسىز رادار">
          <div className="map-topbar">
            <div className="segmented" role="group" aria-label="خەرىتە كۆرۈنۈشىنى تاللاش">
              <button
                type="button"
                aria-pressed={stageMode === 'map'}
                onClick={() => setStageMode('map')}
              >
                <MapIcon size={15} aria-hidden="true" /> جانلىق خەرىتە
              </button>
              <button
                type="button"
                aria-pressed={stageMode === 'radar'}
                onClick={() => setStageMode('radar')}
              >
                <Compass size={15} aria-hidden="true" /> تورسىز رادار
              </button>
            </div>

            <button
              type="button"
              className="btn btn-secondary btn-sm"
              style={{ background: 'rgba(255,255,255,0.95)', boxShadow: 'var(--shadow-sm)' }}
              onClick={requestSingleGps}
            >
              <MapPin size={15} aria-hidden="true" /> مېنىڭ ئورنۇم
            </button>
          </div>

          {stageMode === 'radar' || !isOnline ? (
            <OfflineRadar
              myFix={myFix}
              members={allVisibleMembers}
              selectedMemberId={selectedMemberId}
              onSelectMember={setSelectedMemberId}
              isOnline={isOnline}
            />
          ) : (
            <FamilyMap
              members={allVisibleMembers}
              myFix={myFix}
              selectedMemberId={selectedMemberId}
              onSelectMember={setSelectedMemberId}
              focusRequest={focusRequest}
            />
          )}
        </section>
      </main>

      <nav className="mobile-nav" aria-label="ئاستىنقى يولباشچى">
        <button
          type="button"
          aria-current={mobileView === 'map' ? 'page' : undefined}
          onClick={() => setMobileView('map')}
        >
          <MapIcon size={18} aria-hidden="true" />
          <span>خەرىتە</span>
        </button>
        <button
          type="button"
          aria-current={mobileView === 'panel' && sidebarTab === 'members' ? 'page' : undefined}
          onClick={() => {
            setSidebarTab('members');
            setMobileView('panel');
          }}
        >
          <Users size={18} aria-hidden="true" />
          <span>ئەزالار</span>
        </button>
        <button
          type="button"
          aria-current={mobileView === 'panel' && sidebarTab === 'nearby' ? 'page' : undefined}
          onClick={() => {
            setSidebarTab('nearby');
            setMobileView('panel');
          }}
        >
          <Radio size={18} aria-hidden="true" />
          <span>تورسىز</span>
        </button>
        <button
          type="button"
          aria-current={mobileView === 'panel' && sidebarTab === 'group' ? 'page' : undefined}
          onClick={() => {
            setSidebarTab('group');
            setMobileView('panel');
          }}
        >
          <Share2 size={18} aria-hidden="true" />
          <span>گۇرۇپپا</span>
        </button>
      </nav>

      <SosDialog
        open={sosDialogOpen}
        isSubmitting={sosBusy}
        onClose={() => setSosDialogOpen(false)}
        onConfirmSos={handleConfirmSos}
      />

      <FamilySetupDialog
        open={familyDialogOpen}
        initialMode={familyDialogMode}
        isBusy={familyDialogBusy}
        errorMessage={familyDialogError}
        onClose={() => {
          setFamilyDialogOpen(false);
          setFamilyDialogError(null);
        }}
        onCreateFamily={handleCreateFamily}
        onJoinFamily={handleJoinFamily}
      />

      <InviteDialog
        open={inviteDialogOpen}
        family={family}
        onClose={() => setInviteDialogOpen(false)}
        onNotify={notify}
      />

      <InstallPwaDialog
        open={installDialogOpen}
        canPromptNative={Boolean(deferredInstallPrompt)}
        swReady={swReady}
        onTriggerNativeInstall={handleInstallClick}
        onClose={() => setInstallDialogOpen(false)}
      />

      <div className="toast-region" role="region" aria-label="ئۇقتۇرۇشلار" aria-live="polite">
        {toasts.map((toast) => (
          <div key={toast.id} className={`toast-item ${toast.tone}`}>
            <span>{toast.message}</span>
            <button
              type="button"
              className="toast-close"
              aria-label="ئۇقتۇرۇشنى تاقاش"
              onClick={() => setToasts((prev) => prev.filter((t) => t.id !== toast.id))}
            >
              <X size={14} aria-hidden="true" />
            </button>
          </div>
        ))}
      </div>

      <span className="visually-hidden">{getStandaloneUrl()}</span>
    </div>
  );
}
