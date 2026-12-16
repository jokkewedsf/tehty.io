"use client";

import { useState, type ReactNode } from "react";
import { ArrowDown, ArrowUp } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Modal } from "./ui";

/**
 * A person's own job page: which sections show as tiles and in which order, which cards the
 * Tiedot section shows, and whether the figures under the title show. Saved on the server so it
 * is the same on the phone and the desktop; nothing saved means the default.
 */
export type JobView = { tiles?: string[]; infoCards?: string[]; stats?: boolean };

/** The everyday sections; the rest are one tap away under "Lisää". */
export const DEFAULT_TILES = ["info", "work", "tasks", "forms", "files", "diary", "billing", "economy"];

export const INFO_CARDS: { id: string; label: string; office?: boolean }[] = [
  { id: "customer", label: "Asiakastiedot" },
  { id: "contacts", label: "Yhteyshenkilöt" },
  { id: "resources", label: "Kalusto" },
  { id: "details", label: "Työn tiedot" },
  { id: "billingStatus", label: "Laskutuksen tila", office: true },
  { id: "messages", label: "Viestit asiakkaalle" },
  { id: "survey", label: "Asiakaspalaute", office: true },
];

export type ViewTile = { id: string; label: string; icon: ReactNode; tone?: "warn" | "bad" | "good" | null };

export function useJobView() {
  const pref = useData<{ value: JobView | null }>("/me/preferences/job-view");
  return {
    view: pref.data?.value ?? null,
    async save(view: JobView) { await request("PUT", "/me/preferences/job-view", view); await pref.reload(); },
    async reset() { await request("DELETE", "/me/preferences/job-view"); await pref.reload(); },
  };
}

/**
 * Splits the sections a person may open into the tiles they chose and the rest. A hidden section
 * that needs attention (an open complaint, unfinished forms) shows anyway, so nothing is missed.
 */
export function arrangeTiles<T extends ViewTile>(available: T[], view: JobView | null): { shown: T[]; more: T[] } {
  const chosen = view?.tiles ?? DEFAULT_TILES;
  const byId = new Map(available.map((tile) => [tile.id, tile]));
  const shown = chosen.map((id) => byId.get(id)).filter((tile): tile is T => Boolean(tile));
  const rest = available.filter((tile) => !chosen.includes(tile.id));
  const urgent = rest.filter((tile) => tile.tone === "bad" || tile.tone === "warn");
  return { shown: [...shown, ...urgent], more: rest.filter((tile) => !urgent.includes(tile)) };
}

export function infoCardsOf(view: JobView | null): string[] {
  return view?.infoCards ?? INFO_CARDS.map((card) => card.id);
}

export function JobViewEditor({ available, view, office, onSave, onReset, onClose }: {
  available: ViewTile[]; view: JobView | null; office: boolean;
  onSave: (view: JobView) => Promise<void>; onReset: () => Promise<void>; onClose: () => void;
}) {
  const chosen = (view?.tiles ?? DEFAULT_TILES).filter((id) => available.some((tile) => tile.id === id));
  const [order, setOrder] = useState<string[]>([...chosen, ...available.map((tile) => tile.id).filter((id) => !chosen.includes(id))]);
  const [shown, setShown] = useState<Set<string>>(new Set(chosen));
  const cards = INFO_CARDS.filter((card) => office || !card.office);
  const [infoCards, setInfoCards] = useState<Set<string>>(new Set(infoCardsOf(view)));
  const [stats, setStats] = useState(view?.stats ?? true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const label = (id: string) => available.find((tile) => tile.id === id);

  const move = (index: number, by: number) => setOrder((list) => {
    const next = [...list];
    [next[index], next[index + by]] = [next[index + by], next[index]];
    return next;
  });
  const toggle = (set: Set<string>, id: string) => { const next = new Set(set); if (next.has(id)) next.delete(id); else next.add(id); return next; };
  const run = (work: () => Promise<void>) => {
    setBusy(true);
    setError("");
    work().then(onClose).catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui")).finally(() => setBusy(false));
  };

  return (
    <Modal title="Muokkaa näkymää" kicker="Työn sivu" onClose={onClose}>
      <p className="hint">Valitse, mitä työn sivulla näkyy. Valinnat ovat omiasi, ja ne näkyvät samoina puhelimella ja tietokoneella. Piilotetut osiot löytyvät Lisää-napin takaa.</p>
      <fieldset className="form-section view-editor">
        <legend>Osiot</legend>
        <ol className="view-order">
          {order.map((id, index) => {
            const tile = label(id);
            if (!tile) return null;
            return (
              <li key={id} className={shown.has(id) ? "" : "is-hidden"}>
                <label className="check"><input type="checkbox" checked={shown.has(id)} disabled={id === "info"} onChange={() => setShown((set) => toggle(set, id))} />
                  <span className="view-order-icon" aria-hidden="true">{tile.icon}</span>{tile.label}</label>
                <span className="view-order-move">
                  <button type="button" className="icon-button" disabled={index === 0} onClick={() => move(index, -1)} aria-label={`Siirrä ylemmäs: ${tile.label}`}><ArrowUp size={16} /></button>
                  <button type="button" className="icon-button" disabled={index === order.length - 1} onClick={() => move(index, 1)} aria-label={`Siirrä alemmas: ${tile.label}`}><ArrowDown size={16} /></button>
                </span>
              </li>
            );
          })}
        </ol>
      </fieldset>
      <fieldset className="form-section">
        <legend>Tiedot-osion kortit</legend>
        {cards.map((card) => (
          <label className="check" key={card.id}><input type="checkbox" checked={infoCards.has(card.id)} onChange={() => setInfoCards((set) => toggle(set, card.id))} /> {card.label}</label>
        ))}
      </fieldset>
      <fieldset className="form-section">
        <legend>Tunnusluvut</legend>
        <label className="check"><input type="checkbox" checked={stats} onChange={(event) => setStats(event.target.checked)} /> Näytä eteneminen, tunnit, budjetti ja kate otsikon alla</label>
      </fieldset>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="modal-actions">
        <button type="button" className="ghost-button" disabled={busy} onClick={() => run(onReset)}>Palauta oletus</button>
        <button type="button" className="ghost-button" onClick={onClose}>Peruuta</button>
        <button type="button" className="primary-button" disabled={busy}
          onClick={() => run(() => onSave({ tiles: order.filter((id) => shown.has(id)), infoCards: cards.map((card) => card.id).filter((id) => infoCards.has(id)), stats }))}>Tallenna</button>
      </div>
    </Modal>
  );
}
