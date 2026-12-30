import { useEffect, useMemo, useState } from 'react';
import {
  APIProvider,
  AdvancedMarker,
  InfoWindow,
  Map as GoogleMap,
  useMap,
} from '@vis.gl/react-google-maps';
import { Battery, ExternalLink, Navigation, ShieldAlert } from 'lucide-react';
import type { GeoFix, MemberLocation } from '../types';
import {
  formatDistanceUg,
  formatRelativeTimeUg,
  getUyghurAvatarText,
  haversineDistanceMeters,
} from '../lib/offlineStore';

interface FamilyMapProps {
  members: MemberLocation[];
  myFix: GeoFix | null;
  selectedMemberId: string | null;
  onSelectMember: (id: string | null) => void;
  focusRequest: { lat: number; lng: number; seq: number } | null;
}

function CameraController({
  focusRequest,
}: {
  focusRequest: { lat: number; lng: number; seq: number } | null;
}) {
  const map = useMap();
  const lat = focusRequest?.lat;
  const lng = focusRequest?.lng;
  const seq = focusRequest?.seq;

  useEffect(() => {
    if (!map || lat === undefined || lng === undefined || seq === undefined) return;
    map.panTo({ lat, lng });
    if ((map.getZoom() ?? 0) < 14) {
      map.setZoom(15);
    }
  }, [map, lat, lng, seq]);

  return null;
}

export function FamilyMap({
  members,
  myFix,
  selectedMemberId,
  onSelectMember,
  focusRequest,
}: FamilyMapProps) {
  const apiKey = import.meta.env.VITE_GOOGLE_MAPS_API_KEY || '';
  const mapId = import.meta.env.VITE_GOOGLE_MAPS_MAP_ID || 'DEMO_MAP_ID';
  const [authError, setAuthError] = useState<string | null>(null);

  useEffect(() => {
    const win = window as unknown as { gm_authFailure?: () => void };
    win.gm_authFailure = () => {
      setAuthError(
        'خەرىتە دەلىللەش مەغلۇپ بولدى (gm_authFailure). تور ئۇلىنىشىڭىزنى تەكشۈرۈڭ ياكى ئۈستىدىن «تورسىز رادار» كۆرۈنۈشىگە ئالمىشىڭ.'
      );
    };
    return () => {
      delete win.gm_authFailure;
    };
  }, []);

  const defaultCenter = useMemo(() => {
    if (myFix) return { lat: myFix.lat, lng: myFix.lng };
    if (members.length > 0) return { lat: members[0].lat, lng: members[0].lng };
    return { lat: 39.9255, lng: 32.8663 };
  }, [myFix, members]);

  const selectedMember = useMemo(
    () => members.find((m) => m.userId === selectedMemberId) ?? null,
    [members, selectedMemberId]
  );

  if (!apiKey || authError) {
    return (
      <div style={{ padding: '4.5rem 1.25rem 1.25rem' }}>
        <div role="alert" className="alert-banner error">
          <strong>خەرىتە ھازىرچە ئېچىلمىدى</strong>
          <span>
            {authError ??
              'خەرىتە ئاچقۇچى تېپىلمىدى (VITE_GOOGLE_MAPS_API_KEY). ئۈستىدىن «تورسىز رادار» كۆرۈنۈشىنى ئىشلىتەلەيسىز.'}
          </span>
        </div>
      </div>
    );
  }

  return (
    <APIProvider apiKey={apiKey} language="ug">
      <div className="map-container">
        <GoogleMap
          defaultCenter={defaultCenter}
          defaultZoom={myFix || members.length > 0 ? 14 : 6}
          mapId={mapId}
          internalUsageAttributionIds={['gmp_git_agentskills_v1']}
          gestureHandling="greedy"
          disableDefaultUI={false}
          style={{ width: '100%', height: '100%' }}
        >
          <CameraController focusRequest={focusRequest} />

          {myFix && (
            <AdvancedMarker
              position={{ lat: myFix.lat, lng: myFix.lng }}
              title="مېنىڭ ئورنۇم"
              zIndex={30}
            >
              <div className="member-pin">
                <div
                  className="member-pin-avatar"
                  style={{ background: '#0f5c46', width: '36px', height: '36px' }}
                >
                  <Navigation size={16} aria-hidden="true" />
                </div>
                <span className="member-pin-label">سىز</span>
              </div>
            </AdvancedMarker>
          )}

          {members.map((member) => (
            <AdvancedMarker
              key={member.userId}
              position={{ lat: member.lat, lng: member.lng }}
              title={member.displayName}
              zIndex={member.sosActive ? 50 : 20}
              onClick={() => onSelectMember(member.userId)}
            >
              <div className={`member-pin${member.sosActive ? ' sos' : ''}`}>
                <div
                  className="member-pin-avatar"
                  style={{ background: member.avatarColor || '#0f766e' }}
                >
                  {member.sosActive ? (
                    <ShieldAlert size={20} aria-hidden="true" />
                  ) : (
                    getUyghurAvatarText(member.displayName)
                  )}
                </div>
                <span className="member-pin-label">
                  {member.displayName.split(' ')[0]}
                  {member.batteryLevel >= 0 ? ` · %${member.batteryLevel}` : ''}
                </span>
              </div>
            </AdvancedMarker>
          ))}

          {selectedMember && (
            <InfoWindow
              position={{ lat: selectedMember.lat, lng: selectedMember.lng }}
              onCloseClick={() => onSelectMember(null)}
            >
              <div dir="rtl" style={{ minWidth: '215px', color: '#13221d', fontFamily: 'inherit', textAlign: 'start' }}>
                <div style={{ fontWeight: 700, fontSize: '0.96rem', marginBottom: '4px' }}>
                  {selectedMember.displayName}
                </div>
                {selectedMember.sosActive && (
                  <div
                    style={{
                      background: '#fde8e8',
                      color: '#9b1c1c',
                      padding: '4px 8px',
                      borderRadius: '6px',
                      fontSize: '0.82rem',
                      fontWeight: 700,
                      marginBottom: '6px',
                    }}
                  >
                    جىددىي SOS{selectedMember.sosMessage ? `: ${selectedMember.sosMessage}` : ''}
                  </div>
                )}
                <div style={{ fontSize: '0.84rem', color: '#4a5b54', display: 'grid', gap: '3px' }}>
                  <span>يېڭىلانغان ۋاقتى: {formatRelativeTimeUg(selectedMember.updatedAtMs)}</span>
                  {selectedMember.batteryLevel >= 0 && (
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                      <Battery size={14} aria-hidden="true" /> توك: %{selectedMember.batteryLevel}
                      {selectedMember.isCharging ? ' (توكلىنىۋاتىدۇ)' : ''}
                    </span>
                  )}
                  {myFix && (
                    <span>
                      ئارىلىق:{' '}
                      {formatDistanceUg(
                        haversineDistanceMeters(myFix, {
                          lat: selectedMember.lat,
                          lng: selectedMember.lng,
                        })
                      )}
                    </span>
                  )}
                  <span className="mono ltr-value" style={{ fontSize: '0.75rem' }}>
                    {selectedMember.lat.toFixed(5)}, {selectedMember.lng.toFixed(5)}
                  </span>
                </div>
                <a
                  href={`https://www.google.com/maps/dir/?api=1&destination=${selectedMember.lat},${selectedMember.lng}`}
                  target="_blank"
                  rel="noopener noreferrer"
                  style={{
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: '4px',
                    marginTop: '8px',
                    color: '#0f5c46',
                    fontWeight: 700,
                    fontSize: '0.84rem',
                    textDecoration: 'none',
                  }}
                >
                  يول كۆرسەتمىسى ئېلىش <ExternalLink size={13} aria-hidden="true" />
                </a>
              </div>
            </InfoWindow>
          )}
        </GoogleMap>
      </div>
    </APIProvider>
  );
}
