import { useMemo, useState } from 'react';
import { Compass, Radio, ShieldAlert } from 'lucide-react';
import type { GeoFix, MemberLocation } from '../types';
import {
  bearingToUyghurCardinal,
  computeBearingDegrees,
  formatDistanceUg,
  formatRelativeTimeUg,
  formatShortDistanceUg,
  haversineDistanceMeters,
} from '../lib/offlineStore';

interface OfflineRadarProps {
  myFix: GeoFix | null;
  members: MemberLocation[];
  selectedMemberId: string | null;
  onSelectMember: (id: string) => void;
  isOnline: boolean;
}

const RANGES_METERS = [250, 1000, 5000, 25000] as const;

export function OfflineRadar({
  myFix,
  members,
  selectedMemberId,
  onSelectMember,
  isOnline,
}: OfflineRadarProps) {
  const [rangeMeters, setRangeMeters] = useState<number>(1000);

  const origin = useMemo(() => {
    if (myFix) return { lat: myFix.lat, lng: myFix.lng, isMine: true };
    if (members.length > 0) return { lat: members[0].lat, lng: members[0].lng, isMine: false };
    return null;
  }, [myFix, members]);

  const plotted = useMemo(() => {
    if (!origin) return [];
    return members.map((m) => {
      const dist = haversineDistanceMeters(origin, { lat: m.lat, lng: m.lng });
      const bearing = computeBearingDegrees(origin, { lat: m.lat, lng: m.lng });
      const ratio = Math.min(dist / rangeMeters, 0.94);
      const rad = ((bearing - 90) * Math.PI) / 180;
      const cx = 200 + Math.cos(rad) * (ratio * 162);
      const cy = 200 + Math.sin(rad) * (ratio * 162);
      return {
        member: m,
        dist,
        bearing,
        cardinal: bearingToUyghurCardinal(bearing),
        clamped: dist > rangeMeters,
        cx,
        cy,
      };
    });
  }, [origin, members, rangeMeters]);

  const selectedPlot = useMemo(
    () => plotted.find((p) => p.member.userId === selectedMemberId) ?? plotted[0] ?? null,
    [plotted, selectedMemberId]
  );

  return (
    <div className="radar-wrapper" aria-label="تورسىز كومپاس ۋە ئارىلىق رادارى">
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: '0.5rem',
          fontSize: '0.88rem',
          color: '#a7f3d0',
          fontWeight: 600,
          textAlign: 'center',
        }}
      >
        <Radio size={16} aria-hidden="true" />
        <span>
          {isOnline
            ? 'تورسىز كومپاس رادارى (تور ئۈزۈلگەندە ئاپتوماتىك ئېچىلىدۇ)'
            : 'تور يوق — ئاخىرقى بىلىنگەن ۋە يېقىن ئارىلىقتىكى ئورۇنلار كۆرسىتىلىۋاتىدۇ'}
        </span>
      </div>

      <div className="radar-canvas-box" dir="ltr">
        <svg
          viewBox="0 0 400 400"
          width="100%"
          height="100%"
          role="img"
          aria-label="ئائىلە ئەزالىرىنىڭ يۆنىلىش ۋە ئارىلىق رادارى"
        >
          <circle
            cx="200"
            cy="200"
            r="168"
            fill="rgba(16, 185, 129, 0.08)"
            stroke="#34d399"
            strokeOpacity="0.45"
            strokeWidth="1.5"
          />
          <circle
            cx="200"
            cy="200"
            r="112"
            fill="none"
            stroke="#34d399"
            strokeOpacity="0.3"
            strokeDasharray="4 4"
          />
          <circle
            cx="200"
            cy="200"
            r="56"
            fill="none"
            stroke="#34d399"
            strokeOpacity="0.25"
            strokeDasharray="4 4"
          />
          <line x1="200" y1="26" x2="200" y2="374" stroke="#34d399" strokeOpacity="0.22" />
          <line x1="26" y1="200" x2="374" y2="200" stroke="#34d399" strokeOpacity="0.22" />

          {/* Geographic compass points: North top, South bottom, East right, West left */}
          <text x="200" y="20" textAnchor="middle" fill="#a7f3d0" fontSize="13" fontWeight="700">
            شىمال
          </text>
          <text x="200" y="394" textAnchor="middle" fill="#6ee7b7" fontSize="12" fontWeight="600">
            جەنۇب
          </text>
          <text x="383" y="204" textAnchor="middle" fill="#6ee7b7" fontSize="12" fontWeight="600">
            شەرق
          </text>
          <text x="17" y="204" textAnchor="middle" fill="#6ee7b7" fontSize="12" fontWeight="600">
            غەرب
          </text>

          <text x="208" y="149" fill="#6ee7b7" fillOpacity="0.82" fontSize="10">
            {formatShortDistanceUg(rangeMeters / 3)}
          </text>
          <text x="208" y="93" fill="#6ee7b7" fillOpacity="0.82" fontSize="10">
            {formatShortDistanceUg((rangeMeters * 2) / 3)}
          </text>
          <text x="208" y="39" fill="#a7f3d0" fontSize="10" fontWeight="600">
            {formatShortDistanceUg(rangeMeters)}
          </text>

          {/* Center (User GPS) */}
          <circle cx="200" cy="200" r="9" fill="#10b981" stroke="#ffffff" strokeWidth="2.5" />

          {/* Members */}
          {plotted.map(({ member, cx, cy, clamped }) => {
            const isSelected = selectedPlot?.member.userId === member.userId;
            return (
              <g
                key={member.userId}
                onClick={() => onSelectMember(member.userId)}
                style={{ cursor: 'pointer' }}
              >
                <line
                  x1="200"
                  y1="200"
                  x2={cx}
                  y2={cy}
                  stroke={member.sosActive ? '#f87171' : '#6ee7b7'}
                  strokeOpacity={isSelected ? '0.85' : '0.32'}
                  strokeWidth={isSelected ? '2' : '1.2'}
                  strokeDasharray={clamped ? '4 4' : undefined}
                />
                {member.sosActive && (
                  <circle
                    cx={cx}
                    cy={cy}
                    r="20"
                    fill="rgba(239, 68, 68, 0.3)"
                    stroke="#ef4444"
                    strokeWidth="2"
                  />
                )}
                <circle
                  cx={cx}
                  cy={cy}
                  r={isSelected ? 13 : 10}
                  fill={member.sosActive ? '#dc2626' : member.avatarColor || '#2563eb'}
                  stroke="#ffffff"
                  strokeWidth="2.5"
                />
                <text
                  x={cx}
                  y={cy - 16}
                  textAnchor="middle"
                  fill="#ffffff"
                  fontSize="12"
                  fontWeight="700"
                >
                  {member.displayName.split(' ')[0]}
                </text>
              </g>
            );
          })}
        </svg>
      </div>

      <div className="segmented" role="group" aria-label="رادار دائىرىسى">
        {RANGES_METERS.map((r) => (
          <button
            key={r}
            type="button"
            aria-pressed={rangeMeters === r}
            onClick={() => setRangeMeters(r)}
          >
            {formatShortDistanceUg(r)}
          </button>
        ))}
      </div>

      <div className="radar-footer">
        {myFix ? (
          <span className="mono ltr-value">
            GPS: {myFix.lat.toFixed(5)}, {myFix.lng.toFixed(5)} (±{Math.round(myFix.accuracy)}m)
          </span>
        ) : (
          <span>
            <Compass size={14} style={{ verticalAlign: 'middle' }} aria-hidden="true" /> GPS رۇخسىتى
            بېرىلگەندە، ئۆز ئورنىڭىز مەركەزدە كۆرۈنىدۇ.
          </span>
        )}
      </div>

      {selectedPlot && (
        <div
          style={{
            width: 'min(440px, 92vw)',
            background: 'rgba(255,255,255,0.08)',
            border: selectedPlot.member.sosActive
              ? '1px solid #f87171'
              : '1px solid rgba(167,243,208,0.28)',
            borderRadius: '14px',
            padding: '0.75rem 1rem',
            fontSize: '0.86rem',
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 700, gap: '0.5rem' }}>
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
              {selectedPlot.member.sosActive && (
                <ShieldAlert size={15} style={{ color: '#f87171' }} aria-hidden="true" />
              )}
              {selectedPlot.member.displayName}
            </span>
            <span>
              {formatDistanceUg(selectedPlot.dist)} · {selectedPlot.cardinal} (
              {Math.round(selectedPlot.bearing)}°)
            </span>
          </div>
          <div style={{ marginTop: '4px', color: '#a7f3d0', fontSize: '0.8rem' }}>
            ئاخىرقى يېڭىلىنىش: {formatRelativeTimeUg(selectedPlot.member.updatedAtMs)}
            {selectedPlot.member.batteryLevel >= 0
              ? ` · توك %${selectedPlot.member.batteryLevel}`
              : ''}
            {selectedPlot.member.sosActive && selectedPlot.member.sosMessage
              ? ` · جىددىي SOS: ${selectedPlot.member.sosMessage}`
              : ''}
          </div>
        </div>
      )}
    </div>
  );
}
