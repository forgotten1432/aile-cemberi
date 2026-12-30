import { useEffect, useId, useMemo, useState, type FormEvent } from 'react';
import QRCode from 'qrcode';
import {
  Bluetooth,
  Copy,
  MessageSquare,
  QrCode,
  Radio,
  Smartphone,
  Trash2,
  UserPlus,
} from 'lucide-react';
import type { BatteryInfo, GeoFix, MemberLocation } from '../types';
import {
  buildSmsShareUri,
  decodeOfflineBeacon,
  encodeOfflineBeacon,
  getNearbyCapabilities,
  scanNearbyBluetoothDevice,
} from '../lib/nearbyBridge';
import { formatRelativeTimeUg } from '../lib/offlineStore';

interface NearbyPanelProps {
  myName: string;
  myFix: GeoFix | null;
  battery: BatteryInfo;
  mySosActive: boolean;
  mySosMessage: string;
  nearbyPeers: MemberLocation[];
  onImportPeer: (peer: MemberLocation) => void;
  onRemovePeer: (userId: string) => void;
  onFocusPeer: (peer: MemberLocation) => void;
  onRequestGps: () => void;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'warning' | 'danger') => void;
}

export function NearbyPanel({
  myName,
  myFix,
  battery,
  mySosActive,
  mySosMessage,
  nearbyPeers,
  onImportPeer,
  onRemovePeer,
  onFocusPeer,
  onRequestGps,
  onNotify,
}: NearbyPanelProps) {
  const inputId = useId();
  const errorId = useId();
  const [qrDataUrl, setQrDataUrl] = useState<string>('');
  const [showQr, setShowQr] = useState(false);
  const [packetInput, setPacketInput] = useState('');
  const [importError, setImportError] = useState<string | null>(null);
  const [btStatus, setBtStatus] = useState<string | null>(null);
  const [btScanning, setBtScanning] = useState(false);

  const capabilities = useMemo(() => getNearbyCapabilities(), []);

  const myPacket = useMemo(() => {
    if (!myFix) return '';
    return encodeOfflineBeacon({
      displayName: myName,
      lat: myFix.lat,
      lng: myFix.lng,
      batteryLevel: battery.level,
      sosActive: mySosActive,
      sosMessage: mySosMessage,
      timestampMs: myFix.timestamp,
    });
  }, [myName, myFix, battery.level, mySosActive, mySosMessage]);

  useEffect(() => {
    if (!showQr || !myPacket) {
      setQrDataUrl('');
      return;
    }
    let cancelled = false;
    QRCode.toDataURL(myPacket, {
      width: 240,
      margin: 1,
      color: { dark: '#0f4c3a', light: '#ffffff' },
    })
      .then((url) => {
        if (!cancelled) setQrDataUrl(url);
      })
      .catch(() => {
        if (!cancelled) setQrDataUrl('');
      });
    return () => {
      cancelled = true;
    };
  }, [showQr, myPacket]);

  async function handleCopyPacket() {
    if (!myPacket) return;
    try {
      await navigator.clipboard.writeText(myPacket);
      onNotify('تورسىز ئورۇن كودى كۆچۈرۈلدى.', 'success');
    } catch {
      onNotify('ئاپتوماتىك كۆچۈرۈش قوللىمىدى؛ كودنى قولدا تاللاپ كۆچۈرەلەيسىز.', 'warning');
    }
  }

  function handleImportSubmit(e: FormEvent) {
    e.preventDefault();
    const decoded = decodeOfflineBeacon(packetInput);
    if (!decoded) {
      setImportError(
        'ئىناۋەتلىك ئورۇن كودى (AC1|...) ياكى كوئوردىنات (مەسىلەن: 41.0082, 28.9784) كىرگۈزۈڭ.'
      );
      return;
    }
    setImportError(null);
    setPacketInput('');
    onImportPeer(decoded);
    onNotify(`${decoded.displayName} تورسىز رادارغا قوشۇلدى.`, 'success');
  }

  async function handleBluetoothScan() {
    setBtScanning(true);
    const res = await scanNearbyBluetoothDevice();
    setBtScanning(false);
    setBtStatus(res.message);
    onNotify(res.message, res.ok ? 'info' : 'warning');
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
      <section className="card card-muted" aria-labelledby="offline-beacon-title">
        <h2 id="offline-beacon-title" className="card-title">
          <Radio size={17} aria-hidden="true" /> تورسىز ئورۇن كودۇم
        </h2>
        <p style={{ margin: 0, fontSize: '0.85rem', color: 'var(--text-secondary)' }}>
          GPS سۈنئىي ھەمراھ ئارقىلىق ئىشلىگەچكە، تور پۈتۈنلەي يوق چاغدىمۇ ئورنىڭىزنى كودقا
          ئايلاندۇرۇپ QR كود، قىسقا ئۇچۇر (SMS) ياكى يېقىن ئۈسكۈنە بىلەن ھەمبەھىرلىيەلەيسىز.
        </p>

        {!myFix ? (
          <button type="button" className="btn btn-primary" onClick={onRequestGps}>
            GPS ئورنىنى ئېلىش (تورسىز ئىشلەيدۇ)
          </button>
        ) : (
          <>
            <div
              className="mono ltr-value"
              style={{
                fontSize: '0.78rem',
                background: '#ffffff',
                border: '1px solid var(--border-subtle)',
                borderRadius: '10px',
                padding: '0.65rem 0.75rem',
                wordBreak: 'break-all',
              }}
            >
              {myPacket}
            </div>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem' }}>
              <button
                type="button"
                className="btn btn-primary btn-sm"
                onClick={() => setShowQr((prev) => !prev)}
                aria-expanded={showQr}
              >
                <QrCode size={15} aria-hidden="true" />
                {showQr ? 'QR كودنى يوشۇرۇش' : 'QR كودنى كۆرسىتىش'}
              </button>
              <button type="button" className="btn btn-secondary btn-sm" onClick={handleCopyPacket}>
                <Copy size={15} aria-hidden="true" /> كۆچۈرۈش
              </button>
              <a
                href={buildSmsShareUri(myPacket, mySosActive)}
                className="btn btn-secondary btn-sm"
              >
                <MessageSquare size={15} aria-hidden="true" /> SMS بىلەن يوللاش
              </a>
            </div>
            {showQr && qrDataUrl && (
              <div className="qr-box">
                <img src={qrDataUrl} alt="تورسىز ئائىلە ئورۇن QR كودى" />
                <span style={{ fontSize: '0.8rem', color: 'var(--text-secondary)', textAlign: 'center' }}>
                  يېنىڭىزدىكى ئائىلە ئەزاسى كامېرا بىلەن سىكاننېرلاپ رادارغا قوشالايدۇ
                </span>
              </div>
            )}
          </>
        )}
      </section>

      <section className="card" aria-labelledby="import-packet-title">
        <h2 id="import-packet-title" className="card-title">
          <UserPlus size={17} aria-hidden="true" /> يېقىندىن ياكى SMS تىن كەلگەن ئورۇننى قوشۇش
        </h2>
        <form onSubmit={handleImportSubmit} noValidate>
          <div className="field">
            <label htmlFor={inputId}>ئورۇن كودى ياكى كوئوردىنات</label>
            <textarea
              id={inputId}
              name="beaconPacket"
              className="ltr-value"
              value={packetInput}
              onChange={(e) => {
                setPacketInput(e.target.value);
                if (importError) setImportError(null);
              }}
              placeholder="AC1|ئايگۈل|41.00820,28.97840|b:82|s:0|t:1735568400"
              aria-invalid={importError ? 'true' : undefined}
              aria-describedby={importError ? errorId : undefined}
              autoCorrect="off"
              autoCapitalize="none"
              spellCheck={false}
              required
            />
            {importError && (
              <span id={errorId} className="field-error" role="alert">
                {importError}
              </span>
            )}
          </div>
          <div style={{ marginBlockStart: '0.65rem' }}>
            <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
              رادار ۋە خەرىتىگە قوشۇش
            </button>
          </div>
        </form>
      </section>

      <section className="card" aria-labelledby="bt-nearby-title">
        <h2 id="bt-nearby-title" className="card-title">
          <Bluetooth size={17} aria-hidden="true" /> يېقىن ئارىلىق (Bluetooth / Wi-Fi Direct)
        </h2>
        <p style={{ margin: 0, fontSize: '0.84rem', color: 'var(--text-secondary)' }}>
          توركۆرگۈچلەر بىخەتەرلىك سەۋەبىدىن ئارقا سۇپىدا Wi-Fi Direct تورى قۇرۇشقا رۇخسەت قىلمايدۇ.
          {capabilities.hasWebBluetooth
            ? ' ئۈسكۈنىڭىز Web Bluetooth نى قوللايدۇ؛ يېقىن ئەتراپتىكى Bluetooth ئۈسكۈنىلىرىنى ئىزدىيەلەيسىز.'
            : ' بۇ توركۆرگۈچتە Web Bluetooth تاقاق؛ تورسىز شارائىتتا QR كود ياكى SMS ئارقىلىق ئورۇن ھەمبەھىرلىيەلەيسىز.'}
        </p>
        <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem' }}>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={handleBluetoothScan}
            disabled={btScanning}
          >
            <Bluetooth size={15} aria-hidden="true" />
            {btScanning ? 'ئىزدىلىۋاتىدۇ...' : 'يېقىندىكى Bluetooth ئۈسكۈنىلىرىنى ئىزدەش'}
          </button>
        </div>
        {btStatus && (
          <div className="field-hint" role="status">
            {btStatus}
          </div>
        )}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '0.45rem',
            fontSize: '0.8rem',
            color: 'var(--brand-primary)',
            background: 'var(--brand-soft)',
            padding: '0.55rem 0.7rem',
            borderRadius: '10px',
          }}
        >
          <Smartphone size={15} aria-hidden="true" style={{ flexShrink: 0 }} />
          <span>
            {capabilities.hasAndroidNativeBridge
              ? 'Android يېقىن ئارىلىق ئۇلىنىشى (Bluetooth / Wi-Fi Direct) ئاكتىپ.'
              : 'كېيىنكى باسقۇچتىكى Android نۇسخىسىدا Bluetooth ۋە Wi-Fi Direct ئارقىلىق تورسىز بىۋاسىتە ئۇلىنىشقا تەييار.'}
          </span>
        </div>
      </section>

      {nearbyPeers.length > 0 && (
        <section className="card" aria-labelledby="nearby-peers-title">
          <h2 id="nearby-peers-title" className="card-title">
            يېقىندىن قوشۇلغان كىشىلەر ({nearbyPeers.length})
          </h2>
          <ul className="member-list">
            {nearbyPeers.map((peer) => (
              <li
                key={peer.userId}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: '0.5rem',
                  padding: '0.55rem 0.7rem',
                  border: '1px solid var(--border-subtle)',
                  borderRadius: '12px',
                }}
              >
                <button
                  type="button"
                  onClick={() => onFocusPeer(peer)}
                  style={{
                    background: 'none',
                    border: 'none',
                    textAlign: 'start',
                    padding: 0,
                    flex: 1,
                    color: 'inherit',
                  }}
                >
                  <div style={{ fontWeight: 700, fontSize: '0.9rem' }}>{peer.displayName}</div>
                  <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)' }}>
                    {formatRelativeTimeUg(peer.updatedAtMs)}
                    {peer.batteryLevel >= 0 ? ` · توك %${peer.batteryLevel}` : ''}
                  </div>
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  aria-label={`${peer.displayName} خاتىرىسىنى ئۆچۈرۈش`}
                  onClick={() => onRemovePeer(peer.userId)}
                >
                  <Trash2 size={14} aria-hidden="true" />
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}
