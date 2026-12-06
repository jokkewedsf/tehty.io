"use client";

import { X } from "lucide-react";
import type { FormEvent, ReactNode } from "react";
import { labelStatus, statusClass } from "@/lib/labels";

export function StatusBadge({ status }: { status: string }) {
  return <span className={`status-badge ${statusClass(status)}`}><i />{labelStatus(status)}</span>;
}

export function StateMessage({ loading, error, empty, onRetry }: { loading: boolean; error: string; empty?: boolean; onRetry: () => void }) {
  if (loading) return <div className="skeleton-stack" aria-hidden="true"><i /><i /><i /></div>;
  if (error) {
    return (
      <div className="empty-state">
        <p className="form-error">{error}</p>
        <button className="ghost-button" type="button" onClick={onRetry}>Yritä uudelleen</button>
      </div>
    );
  }
  if (empty) return <div className="empty-state">Ei vielä tietoja.</div>;
  return null;
}

export function Modal({ title, kicker, onClose, children }: { title: string; kicker: string; onClose: () => void; children: ReactNode }) {
  return (
    <div className="modal-scrim">
      <div className="create-modal">
        <div className="panel-heading">
          <div><p className="section-kicker">{kicker}</p><h2>{title}</h2></div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Sulje"><X size={18} /></button>
        </div>
        {children}
      </div>
    </div>
  );
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label>{label}{children}</label>;
}

export function Editor({ title, kicker, onClose, onSubmit, saving, error, submitLabel, children }: {
  title: string;
  kicker: string;
  onClose: () => void;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
  saving: boolean;
  error: string;
  submitLabel: string;
  children: ReactNode;
}) {
  return (
    <Modal title={title} kicker={kicker} onClose={onClose}>
      <form onSubmit={onSubmit}>
        {children}
        {error && <p className="form-error">{error}</p>}
        <div className="modal-actions">
          <button type="button" className="ghost-button" onClick={onClose}>Peruuta</button>
          <button className="primary-button" type="submit" disabled={saving}>{saving ? "Tallennetaan…" : submitLabel}</button>
        </div>
      </form>
    </Modal>
  );
}
