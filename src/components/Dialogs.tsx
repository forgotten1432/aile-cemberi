import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { CheckCircle2, Copy, Download, Share2, ShieldAlert, Smartphone, Users, X } from 'lucide-react';
import type { FamilyGroup } from '../types';

interface SosDialogProps {
  open: boolean;
  isSubmitting: boolean;
  onClose: () => void;
  onConfirmSos: (note: string) => void;
}

export function SosDialog({ open, isSubmitting, onClose, onConfirmSos }: SosDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const noteId = useId();
  const [note, setNote] = useState('');

  useEffect(() => {
    const el = dialogRef.current;
    if (!el) return;
    if (open && !el.open) {
      el.showModal();
    } else if (!open && el.open) {
      el.close();
    }
  }, [open]);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    onConfirmSos(note.trim());
    setNote('');
  }

  return (
    <dialog
      ref={dialogRef}
      className="app-dialog"
      aria-labelledby={titleId}
      onClose={() => {
        if (dialogRef.current) dialogRef.current.returnValue = '';
        onClose();
      }}
    >
      <div className="dialog-inner">
        <div className="dialog-header">
          <h1 id={titleId} className="dialog-title" style={{ color: 'var(--danger)' }}>
            <ShieldAlert size={20} aria-hidden="true" />
            جىددىي ياردەم (SOS) يوللاش
          </h1>
          <button type="button" className="dialog-close" aria-label="تاقاش" onClick={onClose}>
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <p style={{ margin: 0, fontSize: '0.9rem', color: 'var(--text-secondary)' }}>
          ھازىرقى GPS ئورنىڭىز ۋە تېلېفون توك مىقدارىڭىز بارلىق ئائىلە ئەزالىرىڭىزغا جىددىي
          ئۇقتۇرۇش قىلىپ يوللىنىدۇ. تور بولمىسا ئۇلىنىشى بىلەنلا ئاپتوماتىك يوللىنىدۇ، شۇنداقلا
          قىسقا ئۇچۇر (SMS) كودىڭىز تەييارلىنىدۇ.
        </p>

        <div className="alert-banner error" role="note">
          <strong>مۇھىم ئەسكەرتىش:</strong> ھاياتىي خەۋپ تۇغدۇرىدىغان جىددىي ئەھۋالدا بۇ ئەپ 112
          جىددىي قۇتقۇزۇشنىڭ ئورنىنى باسالمايدۇ؛ بىۋاسىتە <strong>112</strong> گە تېلېفون قىلىڭ.
        </div>

        <form onSubmit={handleSubmit}>
          <div className="field">
            <label htmlFor={noteId}>قىسقا ئەھۋال خاتىرىسى (ئىختىيارىي)</label>
            <input
              id={noteId}
              name="sosNote"
              type="text"
              maxLength={160}
              value={note}
              onChange={(e) => setNote(e.target.value)}
              placeholder="مەسىلەن: ماشىنا بۇزۇلدى، تېلېفون توكى تۈگەي دېدى..."
              enterKeyHint="send"
            />
          </div>

          <div className="dialog-actions" style={{ marginBlockStart: '1rem' }}>
            <button
              type="button"
              className="btn btn-secondary"
              autoFocus
              onClick={onClose}
              disabled={isSubmitting}
            >
              ۋاز كېچىش
            </button>
            <button type="submit" className="btn btn-danger" disabled={isSubmitting}>
              <ShieldAlert size={16} aria-hidden="true" />
              {isSubmitting ? 'يوللىنىۋاتىدۇ...' : 'جىددىي سىگنال يوللاش'}
            </button>
          </div>
        </form>
      </div>
    </dialog>
  );
}

interface FamilySetupDialogProps {
  open: boolean;
  initialMode: 'create' | 'join';
  isBusy: boolean;
  errorMessage: string | null;
  onClose: () => void;
  onCreateFamily: (familyName: string) => void;
  onJoinFamily: (inviteCode: string) => void;
}

export function FamilySetupDialog({
  open,
  initialMode,
  isBusy,
  errorMessage,
  onClose,
  onCreateFamily,
  onJoinFamily,
}: FamilySetupDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const nameInputId = useId();
  const codeInputId = useId();
  const [mode, setMode] = useState<'create' | 'join'>(initialMode);
  const [familyName, setFamilyName] = useState('');
  const [inviteCode, setInviteCode] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    setMode(initialMode);
    setLocalError(null);
  }, [initialMode, open]);

  useEffect(() => {
    const el = dialogRef.current;
    if (!el) return;
    if (open && !el.open) {
      el.showModal();
    } else if (!open && el.open) {
      el.close();
    }
  }, [open]);

  function handleCreateSubmit(e: FormEvent) {
    e.preventDefault();
    const cleaned = familyName.trim();
    if (cleaned.length < 2 || cleaned.length > 60) {
      setLocalError('ئائىلە گۇرۇپپىسىنىڭ ئىسمى 2 دىن 60 ھەرپكىچە بولۇشى كېرەك.');
      return;
    }
    setLocalError(null);
    onCreateFamily(cleaned);
  }

  function handleJoinSubmit(e: FormEvent) {
    e.preventDefault();
    const cleaned = inviteCode.trim().toUpperCase().replace(/[^A-Z2-9]/g, '');
    if (cleaned.length !== 8) {
      setLocalError('تەكلىپ كودى 8 خانىلىق بولۇشى كېرەك (مەسىلەن: K7M9P2X4).');
      return;
    }
    setLocalError(null);
    onJoinFamily(cleaned);
  }

  return (
    <dialog
      ref={dialogRef}
      className="app-dialog"
      aria-labelledby={titleId}
      onClose={() => {
        if (dialogRef.current) dialogRef.current.returnValue = '';
        onClose();
      }}
    >
      <div className="dialog-inner">
        <div className="dialog-header">
          <h1 id={titleId} className="dialog-title">
            <Users size={20} aria-hidden="true" />
            ئائىلە گۇرۇپپىسى
          </h1>
          <button type="button" className="dialog-close" aria-label="تاقاش" onClick={onClose}>
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <div className="segmented" role="tablist" aria-label="گۇرۇپپا مەشغۇلاتى" style={{ width: '100%' }}>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'create'}
            aria-pressed={mode === 'create'}
            style={{ flex: 1 }}
            onClick={() => {
              setMode('create');
              setLocalError(null);
            }}
          >
            يېڭى گۇرۇپپا قۇرۇش
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'join'}
            aria-pressed={mode === 'join'}
            style={{ flex: 1 }}
            onClick={() => {
              setMode('join');
              setLocalError(null);
            }}
          >
            كود بىلەن قوشۇلۇش
          </button>
        </div>

        {(localError || errorMessage) && (
          <div role="alert" className="alert-banner error">
            {localError || errorMessage}
          </div>
        )}

        {mode === 'create' ? (
          <form onSubmit={handleCreateSubmit} noValidate>
            <div className="field">
              <label htmlFor={nameInputId}>
                ئائىلە گۇرۇپپىسىنىڭ ئىسمى <span aria-hidden="true">*</span>
              </label>
              <input
                id={nameInputId}
                name="familyName"
                type="text"
                minLength={2}
                maxLength={60}
                required
                autoFocus
                value={familyName}
                onChange={(e) => {
                  setFamilyName(e.target.value);
                  if (localError) setLocalError(null);
                }}
                placeholder="مەسىلەن: تۇرسۇن ئائىلىسى"
                enterKeyHint="done"
              />
              <span className="field-hint">
                گۇرۇپپا قۇرۇلغاندىن كېيىن، باشقا ئائىلە ئەزالىرىنى تەكلىپ قىلىش ئۈچۈن 8 خانىلىق
                بىخەتەر كود ھاسىل قىلىنىدۇ.
              </span>
            </div>
            <div className="dialog-actions" style={{ marginBlockStart: '1rem' }}>
              <button type="button" className="btn btn-secondary" onClick={onClose} disabled={isBusy}>
                تاقاش
              </button>
              <button type="submit" className="btn btn-primary" disabled={isBusy}>
                {isBusy ? 'قۇرۇلۇۋاتىدۇ...' : 'گۇرۇپپا قۇرۇش'}
              </button>
            </div>
          </form>
        ) : (
          <form onSubmit={handleJoinSubmit} noValidate>
            <div className="field">
              <label htmlFor={codeInputId}>
                8 خانىلىق تەكلىپ كودى <span aria-hidden="true">*</span>
              </label>
              <input
                id={codeInputId}
                name="inviteCode"
                type="text"
                className="mono ltr-value"
                minLength={8}
                maxLength={8}
                pattern="[A-Za-z2-9]{8}"
                required
                autoFocus
                autoCorrect="off"
                autoCapitalize="characters"
                spellCheck={false}
                value={inviteCode}
                onChange={(e) => {
                  setInviteCode(e.target.value.toUpperCase());
                  if (localError) setLocalError(null);
                }}
                placeholder="K7M9P2X4"
                enterKeyHint="done"
              />
              <span className="field-hint">
                ئائىلە گۇرۇپپىسىنى قۇرغان كىشى بەرگەن 8 خانىلىق كودنى كىرگۈزۈڭ.
              </span>
            </div>
            <div className="dialog-actions" style={{ marginBlockStart: '1rem' }}>
              <button type="button" className="btn btn-secondary" onClick={onClose} disabled={isBusy}>
                تاقاش
              </button>
              <button type="submit" className="btn btn-primary" disabled={isBusy}>
                {isBusy ? 'قوشۇلۇۋاتىدۇ...' : 'گۇرۇپپىغا قوشۇلۇش'}
              </button>
            </div>
          </form>
        )}
      </div>
    </dialog>
  );
}

interface InviteDialogProps {
  open: boolean;
  family: FamilyGroup | null;
  onClose: () => void;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'warning' | 'danger') => void;
}

export function InviteDialog({ open, family, onClose, onNotify }: InviteDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  useEffect(() => {
    const el = dialogRef.current;
    if (!el) return;
    if (open && family && !el.open) {
      el.showModal();
    } else if ((!open || !family) && el.open) {
      el.close();
    }
  }, [open, family]);

  if (!family) return null;

  async function handleCopy() {
    if (!family) return;
    try {
      await navigator.clipboard.writeText(family.inviteCode);
      onNotify('تەكلىپ كودى كۆچۈرۈلدى.', 'success');
    } catch {
      onNotify('كۆچۈرۈش قوللىمىدى.', 'warning');
    }
  }

  async function handleShare() {
    if (!family) return;
    const text = `ئائىلە چەمبىرى «${family.name}» گۇرۇپپىسىغا قوشۇلۇش ئۈچۈن تەكلىپ كودىمىز: ${family.inviteCode}\nئەپ ئادرېسى: ${window.location.origin}`;
    if (navigator.share) {
      try {
        await navigator.share({ title: `${family.name} تەكلىپ كودى`, text });
        return;
      } catch {
        // User cancelled share
      }
    }
    await handleCopy();
  }

  return (
    <dialog
      ref={dialogRef}
      className="app-dialog"
      aria-labelledby={titleId}
      onClose={() => {
        if (dialogRef.current) dialogRef.current.returnValue = '';
        onClose();
      }}
    >
      <div className="dialog-inner">
        <div className="dialog-header">
          <h1 id={titleId} className="dialog-title">
            ئائىلە ئەزاسىنى تەكلىپ قىلىش
          </h1>
          <button type="button" className="dialog-close" aria-label="تاقاش" onClick={onClose}>
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <p style={{ margin: 0, fontSize: '0.9rem', color: 'var(--text-secondary)' }}>
          <strong>«{family.name}»</strong> گۇرۇپپىسىغا قوشۇلۇشىنى خالىغان ئائىلە ئەزالىرىڭىزغا
          تۆۋەندىكى مەخسۇس تەكلىپ كودىنى يوللاڭ.
        </p>

        <div className="invite-code-box">
          <span className="invite-code-value mono ltr-value">{family.inviteCode}</span>
          <button type="button" className="btn btn-secondary btn-sm" onClick={handleCopy}>
            <Copy size={15} aria-hidden="true" /> كۆچۈرۈش
          </button>
        </div>

        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            تاقاش
          </button>
          <button type="button" className="btn btn-primary" autoFocus onClick={handleShare}>
            <Share2 size={15} aria-hidden="true" /> ھەمبەھىرلەش
          </button>
        </div>
      </div>
    </dialog>
  );
}

interface InstallPwaDialogProps {
  open: boolean;
  canPromptNative: boolean;
  swReady: boolean;
  onTriggerNativeInstall: () => void;
  onClose: () => void;
}

export function InstallPwaDialog({
  open,
  canPromptNative,
  swReady,
  onTriggerNativeInstall,
  onClose,
}: InstallPwaDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  useEffect(() => {
    const el = dialogRef.current;
    if (!el) return;
    if (open && !el.open) {
      el.showModal();
    } else if (!open && el.open) {
      el.close();
    }
  }, [open]);

  return (
    <dialog
      ref={dialogRef}
      className="app-dialog"
      aria-labelledby={titleId}
      onClose={() => {
        if (dialogRef.current) dialogRef.current.returnValue = '';
        onClose();
      }}
    >
      <div className="dialog-inner">
        <div className="dialog-header">
          <h1 id={titleId} className="dialog-title">
            <Smartphone size={20} aria-hidden="true" />
            ئەپنى تېلېفونغا قاچىلاش (PWA)
          </h1>
          <button type="button" className="dialog-close" aria-label="تاقاش" onClick={onClose}>
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <p style={{ margin: 0, fontSize: '0.9rem', color: 'var(--text-secondary)' }}>
          ئائىلە چەمبىرىنى باش ئېكرانىڭىزغا قاچىلىۋالسىڭىز، خۇددى مۇستەقىل ئەپتەك ئېچىلىدۇ ۋە تور
          ئۈزۈلگەندىمۇ ئىشلەيدۇ.
        </p>

        {canPromptNative && (
          <button type="button" className="btn btn-primary" onClick={onTriggerNativeInstall}>
            <Download size={17} aria-hidden="true" /> بىر چېكىش بىلەن ھازىرلا قاچىلاش
          </button>
        )}

        <div className="card card-muted" style={{ gap: '0.55rem' }}>
          <strong style={{ fontSize: '0.9rem' }}>Android (Chrome / Edge):</strong>
          <ol className="install-steps">
            <li>توركۆرگۈچنىڭ يۇقىرى بۇلۇڭىدىكى تىزىملىك (⋮) كۇنۇپكىسىنى بېسىڭ.</li>
            <li>
              <strong>«ئەپنى قاچىلاش»</strong> (Install app) ياكى{' '}
              <strong>«باش ئېكرانغا قوشۇش»</strong> نى تاللاڭ.
            </li>
          </ol>
        </div>

        <div className="card card-muted" style={{ gap: '0.55rem' }}>
          <strong style={{ fontSize: '0.9rem' }}>iPhone / iPad (Safari):</strong>
          <ol className="install-steps">
            <li>
              Safari نىڭ ئاستىدىكى <strong>«ھەمبەھىرلەش»</strong> (ئۈستىگە قارىغان يا ئوق)
              كۇنۇپكىسىنى بېسىڭ.
            </li>
            <li>
              تۆۋەنگە سىيرىپ <strong>«باش ئېكرانغا قوشۇش»</strong> (Add to Home Screen) نى تاللاپ،
              <strong>«قوشۇش»</strong> نى بېسىڭ.
            </li>
          </ol>
        </div>

        {swReady && (
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '0.45rem',
              fontSize: '0.82rem',
              color: 'var(--brand-primary)',
              fontWeight: 600,
            }}
          >
            <CheckCircle2 size={16} aria-hidden="true" />
            <span>تورسىز ساقلاش سىستېمىسى تەييار — قاچىلىغاندىن كېيىن تورسىزمۇ ئېچىلىدۇ.</span>
          </div>
        )}

        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" autoFocus onClick={onClose}>
            چۈشەندىم
          </button>
        </div>
      </div>
    </dialog>
  );
}
