"use client";

import { type DragEvent, type FormEvent, useEffect, useMemo, useState } from "react";
import { CalendarDays, CheckSquare, Link2, MoreHorizontal, Plus, Trash2, X } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import type { Board, BoardCard, BoardChecklistItem, BoardSummary, BoardTemplate, CardInput, Project } from "@/lib/types";
import { Editor, Field, Modal, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

/**
 * Work boards (Trello-style). Cards are dragged between columns on a computer; on a phone, or with a
 * keyboard, a card's "Sarake" field moves it. Owners and office manage boards and columns.
 */

type Person = { id: number; name: string };

const TEMPLATE_INFO: { id: BoardTemplate; name: string; text: string }[] = [
  { id: "TYOT", name: "Työt", text: "Pyynnöstä laskuun: uudet, tarjottu, sovittu, työn alla, valmis, laskutettu" },
  { id: "HUOLTO", name: "Huolto", text: "Huoltokäynnit: tulossa, tällä viikolla, työn alla, tehty" },
  { id: "MYYNTI", name: "Myynti", text: "Liidit, yhteydenotot ja tarjoukset" },
  { id: "TYHJA", name: "Tyhjä taulu", text: "Kolme saraketta, nimeä ne itse" },
];

const LABEL_COLORS = ["label-green", "label-blue", "label-amber", "label-red", "label-purple", "label-teal"];

function labelClass(label: string) {
  let hash = 0;
  for (const char of label) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  return LABEL_COLORS[hash % LABEL_COLORS.length];
}

function dueState(date: string | null): "" | "overdue" | "soon" {
  if (!date) return "";
  const today = new Date().toISOString().slice(0, 10);
  if (date < today) return "overdue";
  const soon = new Date(Date.now() + 2 * 86400000).toISOString().slice(0, 10);
  return date <= soon ? "soon" : "";
}

function shortDate(date: string) {
  const [, month, day] = date.split("-");
  return `${Number(day)}.${Number(month)}.`;
}

function initials(name: string) {
  return name.split(" ").filter(Boolean).slice(0, 2).map((part) => part[0]).join("").toUpperCase();
}

function toInput(card: BoardCard): CardInput {
  return { title: card.title, description: card.description, labels: card.labels, dueDate: card.dueDate, assigneeId: card.assigneeId,
    projectId: card.projectId, customerId: card.customerId, checklist: card.checklist };
}

const SELECTED_KEY = "kentta-board";

export function BoardsView({ search, userId, canManage, readOnly }: { search: string; userId: number; canManage: boolean; readOnly: boolean }) {
  const list = useData<BoardSummary[]>("/boards");
  const [selected, setSelected] = useState<number | null>(null);
  const [creating, setCreating] = useState(false);

  useEffect(() => {
    if (!list.data) return;
    const saved = Number(localStorage.getItem(SELECTED_KEY));
    const exists = (id: number | null) => id !== null && list.data!.some((board) => board.id === id);
    if (exists(selected)) return;
    setSelected(exists(saved) ? saved : list.data[0]?.id ?? null);
  }, [list.data, selected]);

  function choose(id: number) {
    localStorage.setItem(SELECTED_KEY, String(id));
    setSelected(id);
  }

  return (
    <div className="page-content boards-page">
      <div className="welcome-row">
        <div>
          <p className="eyebrow">Työt</p>
          <h1>Taulut</h1>
          <p className="subheading">Kaikki työt yhdellä silmäyksellä. Kun työ etenee, vedä kortti seuraavaan sarakkeeseen tai avaa kortti ja vaihda sarake.</p>
        </div>
        {canManage && !readOnly && list.data && list.data.length > 0 && (
          <div className="quick-create"><button className="ghost-button" type="button" onClick={() => setCreating(true)}><Plus size={16} aria-hidden="true" /> Uusi taulu</button></div>
        )}
      </div>
      {creating && <PlanNotice feature="BOARDS" />}
      <StateMessage loading={list.loading && !list.data} error={list.error} onRetry={() => void list.reload()} />
      {list.data && list.data.length === 0 && (
        canManage && !readOnly
          ? <TemplatePicker onCreated={(board) => { void list.reload(); choose(board.id); }} />
          : <section className="panel empty-board"><h2>Ei vielä tauluja</h2><p className="subheading">Toimisto luo taulut. Kun taulu on tehty, näet sen täällä.</p></section>
      )}
      {list.data && list.data.length > 1 && (
        <nav className="invoice-filters board-tabs" aria-label="Taulut">
          {list.data.map((board) => (
            <button key={board.id} type="button" className={board.id === selected ? "active" : ""} aria-pressed={board.id === selected}
              onClick={() => choose(board.id)}>{board.name} <span className="count">{board.cards}</span></button>
          ))}
        </nav>
      )}
      {selected !== null && (
        <BoardScreen key={selected} id={selected} search={search} userId={userId} canManage={canManage && !readOnly} readOnly={readOnly}
          onChanged={() => void list.reload()} onDeleted={() => { setSelected(null); void list.reload(); }} />
      )}
      {creating && (
        <Modal title="Uusi taulu" kicker="Taulut" onClose={() => setCreating(false)}>
          <TemplatePicker onCreated={(board) => { setCreating(false); void list.reload(); choose(board.id); }} />
        </Modal>
      )}
    </div>
  );
}

function TemplatePicker({ onCreated }: { onCreated: (board: Board) => void }) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function create(template: BoardTemplate) {
    setBusy(true);
    setError("");
    try {
      onCreated(await request<Board>("POST", "/boards", { template }));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Taulun luonti epäonnistui");
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel template-picker" aria-labelledby="template-title">
      <h2 id="template-title">Valitse pohja</h2>
      <p className="subheading">Sarakkeita voi nimetä, lisätä ja poistaa myöhemmin.</p>
      <div className="template-grid">
        {TEMPLATE_INFO.map((template) => (
          <button key={template.id} type="button" className="template-card" disabled={busy} onClick={() => void create(template.id)}>
            <b>{template.name}</b><span>{template.text}</span>
          </button>
        ))}
      </div>
      {error && <p className="form-error">{error}</p>}
    </section>
  );
}

type Drop = { columnId: number; index: number } | null;

function BoardScreen({ id, search, userId, canManage, readOnly, onChanged, onDeleted }: {
  id: number; search: string; userId: number; canManage: boolean; readOnly: boolean; onChanged: () => void; onDeleted: () => void;
}) {
  const board = useData<Board>(`/boards/${id}`);
  const people = useData<Person[]>("/technicians");
  const projects = useData<Project[]>("/projects");
  const [who, setWho] = useState("");
  const [label, setLabel] = useState("");
  const [editing, setEditing] = useState<BoardCard | null>(null);
  const [dragged, setDragged] = useState<BoardCard | null>(null);
  const [drop, setDrop] = useState<Drop>(null);
  const [adding, setAdding] = useState<number | null>(null);
  const [columnEdit, setColumnEdit] = useState<{ id: number | null; name: string } | null>(null);
  const [renaming, setRenaming] = useState(false);
  const [error, setError] = useState("");

  const labels = useMemo(() => [...new Set((board.data?.columns ?? []).flatMap((column) => column.cards.flatMap((card) => card.labels)))].sort(), [board.data]);
  const term = search.trim().toLowerCase();
  const visible = (card: BoardCard) =>
    (!who || (who === "me" ? card.assigneeId === userId : who === "none" ? card.assigneeId === null : String(card.assigneeId) === who))
    && (!label || card.labels.includes(label))
    && (!term || [card.title, card.description, card.customerName, card.projectCode, card.assigneeName].some((value) => value?.toLowerCase().includes(term)));
  const filtered = Boolean(who || label || term);

  async function run(work: () => Promise<unknown>) {
    setError("");
    try {
      await work();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    }
    await board.reload();
    onChanged();
  }

  async function move(card: BoardCard, columnId: number, index: number) {
    // The server takes the card out before inserting it, so a move down its own column lands one higher.
    const target = card.columnId === columnId && card.position < index ? index - 1 : index;
    if (card.columnId === columnId && card.position === target) return;
    if (board.data) {
      // Show the move at once; the reload after the request confirms it.
      const next: Board = structuredClone(board.data);
      for (const column of next.columns) column.cards = column.cards.filter((item) => item.id !== card.id);
      const into = next.columns.find((column) => column.id === columnId);
      into?.cards.splice(target, 0, { ...card, columnId });
      board.setData(next);
    }
    await run(() => request("POST", `/board-cards/${card.id}/move`, { columnId, index: target }));
  }

  function dragOverCard(event: DragEvent, columnId: number, index: number) {
    if (!dragged) return;
    event.preventDefault();
    event.stopPropagation();
    const box = (event.currentTarget as HTMLElement).getBoundingClientRect();
    const next = event.clientY > box.top + box.height / 2 ? index + 1 : index;
    if (drop?.columnId !== columnId || drop.index !== next) setDrop({ columnId, index: next });
  }

  if (!board.data) return <StateMessage loading={board.loading} error={board.error} onRetry={() => void board.reload()} />;

  return (
    <>
      <div className="board-toolbar">
        <div className="board-title">
          <h2>{board.data.name}</h2>
          {canManage && (
            <details className="menu">
              <summary className="icon-button" aria-label="Taulun toiminnot"><MoreHorizontal size={18} aria-hidden="true" /></summary>
              <div className="menu-items">
                <button type="button" onClick={() => setRenaming(true)}>Nimeä taulu uudelleen</button>
                <button type="button" onClick={() => setColumnEdit({ id: null, name: "" })}>Lisää sarake</button>
                <button type="button" className="danger" onClick={() => {
                  if (!window.confirm(`Poistetaanko taulu ${board.data!.name} kortteineen?`)) return;
                  void request("DELETE", `/boards/${id}`).then(onDeleted, (failure) => setError(failure instanceof Error ? failure.message : "Poisto epäonnistui"));
                }}>Poista taulu</button>
              </div>
            </details>
          )}
        </div>
        <div className="board-filters">
          <label><span className="sr-only">Tekijä</span>
            <select value={who} onChange={(event) => setWho(event.target.value)}>
              <option value="">Kaikki tekijät</option>
              <option value="me">Minun korttini</option>
              <option value="none">Ei tekijää</option>
              {(people.data ?? []).map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}
            </select>
          </label>
          {labels.length > 0 && (
            <label><span className="sr-only">Tunniste</span>
              <select value={label} onChange={(event) => setLabel(event.target.value)}>
                <option value="">Kaikki tunnisteet</option>
                {labels.map((item) => <option key={item} value={item}>{item}</option>)}
              </select>
            </label>
          )}
          {filtered && <button className="ghost-button" type="button" onClick={() => { setWho(""); setLabel(""); }}>Näytä kaikki</button>}
        </div>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}

      <div className="board" onDragEnd={() => { setDragged(null); setDrop(null); }}>
        {board.data.columns.map((column) => {
          const cards = column.cards.filter(visible);
          return (
            <section key={column.id} className={`board-column${drop?.columnId === column.id ? " drop-target" : ""}`} aria-label={column.name}
              onDragOver={(event) => { if (!dragged || filtered) return; event.preventDefault(); if (drop?.columnId !== column.id) setDrop({ columnId: column.id, index: column.cards.length }); }}
              onDrop={(event) => { event.preventDefault(); if (dragged && drop) void move(dragged, drop.columnId, drop.index); setDragged(null); setDrop(null); }}>
              <header className="board-column-heading">
                <h3>{column.name}</h3>
                <span className="count" aria-label={`${column.cards.length} korttia`}>{column.cards.length}</span>
                {canManage && (
                  <details className="menu">
                    <summary className="icon-button small" aria-label={`Sarakkeen ${column.name} toiminnot`}><MoreHorizontal size={16} aria-hidden="true" /></summary>
                    <div className="menu-items">
                      <button type="button" onClick={() => setColumnEdit({ id: column.id, name: column.name })}>Nimeä uudelleen</button>
                      {column.position > 0 && <button type="button" onClick={() => void run(() => request("PUT", `/board-columns/${column.id}`, { position: column.position - 1 }))}>Siirrä vasemmalle</button>}
                      {column.position < board.data!.columns.length - 1 && <button type="button" onClick={() => void run(() => request("PUT", `/board-columns/${column.id}`, { position: column.position + 1 }))}>Siirrä oikealle</button>}
                      <button type="button" className="danger" onClick={() => void run(() => request("DELETE", `/board-columns/${column.id}`))}>Poista sarake</button>
                    </div>
                  </details>
                )}
              </header>
              <ol className="board-cards">
                {cards.map((card) => (
                  <li key={card.id}
                    className={`board-card${dragged?.id === card.id ? " dragging" : ""}${drop?.columnId === column.id && drop.index === card.position ? " drop-before" : ""}${drop?.columnId === column.id && drop.index === card.position + 1 && card.position === column.cards.length - 1 ? " drop-after" : ""}`}
                    draggable={!readOnly && !filtered}
                    onDragStart={(event) => { event.dataTransfer.effectAllowed = "move"; event.dataTransfer.setData("text/plain", String(card.id)); setDragged(card); }}
                    onDragOver={(event) => { if (!filtered) dragOverCard(event, column.id, card.position); }}>
                    <button type="button" className="board-card-open" onClick={() => setEditing(card)}>
                      {card.labels.length > 0 && (
                        <span className="board-labels">{card.labels.map((item) => <span key={item} className={`board-label ${labelClass(item)}`}>{item}</span>)}</span>
                      )}
                      <span className="board-card-title">{card.title}</span>
                      {(card.projectCode || card.customerName) && (
                        <span className="board-card-link"><Link2 size={13} aria-hidden="true" /> {[card.projectCode, card.customerName].filter(Boolean).join(" · ")}</span>
                      )}
                      <span className="board-card-meta">
                        {card.dueDate && (
                          <span className={`due ${dueState(card.dueDate)}`}><CalendarDays size={13} aria-hidden="true" /> {shortDate(card.dueDate)}
                            {dueState(card.dueDate) === "overdue" && <span className="sr-only"> (myöhässä)</span>}</span>
                        )}
                        {card.checklist.length > 0 && (
                          <span className={`check ${card.checklist.every((item) => item.done) ? "complete" : ""}`}>
                            <CheckSquare size={13} aria-hidden="true" /> {card.checklist.filter((item) => item.done).length}/{card.checklist.length}
                          </span>
                        )}
                        {card.assigneeName && <span className="avatar" title={card.assigneeName}><span aria-hidden="true">{initials(card.assigneeName)}</span><span className="sr-only">{card.assigneeName}</span></span>}
                      </span>
                    </button>
                  </li>
                ))}
                {cards.length === 0 && <li className="board-empty">{filtered && column.cards.length > 0 ? "Ei osumia" : "Ei kortteja"}</li>}
              </ol>
              {!readOnly && (adding === column.id
                ? <NewCard onCancel={() => setAdding(null)} onAdd={(title) => run(() => request("POST", `/board-columns/${column.id}/cards`, { title, labels: [], checklist: [] }))} />
                : <button type="button" className="board-add" onClick={() => setAdding(column.id)}><Plus size={16} aria-hidden="true" /> Lisää kortti</button>)}
            </section>
          );
        })}
      </div>

      {editing && board.data && (
        <CardEditor card={editing} board={board.data} people={people.data ?? []} projects={projects.data ?? []}
          canDelete={!readOnly && (canManage || editing.createdById === userId)} readOnly={readOnly}
          onClose={() => setEditing(null)}
          onSave={async (input, columnId) => {
            await request("PUT", `/board-cards/${editing.id}`, input);
            if (columnId !== editing.columnId) await request("POST", `/board-cards/${editing.id}/move`, { columnId, index: 0 });
            setEditing(null);
            await board.reload();
            onChanged();
          }}
          onDelete={async () => {
            await request("DELETE", `/board-cards/${editing.id}`);
            setEditing(null);
            await board.reload();
            onChanged();
          }} />
      )}
      {renaming && (
        <NameEditor title="Nimeä taulu" initial={board.data.name} onClose={() => setRenaming(false)}
          onSave={async (name) => { await request("PUT", `/boards/${id}`, { name }); setRenaming(false); await board.reload(); onChanged(); }} />
      )}
      {columnEdit && (
        <NameEditor title={columnEdit.id === null ? "Uusi sarake" : "Nimeä sarake"} initial={columnEdit.name} onClose={() => setColumnEdit(null)}
          onSave={async (name) => {
            if (columnEdit.id === null) await request("POST", `/boards/${id}/columns`, { name });
            else await request("PUT", `/board-columns/${columnEdit.id}`, { name });
            setColumnEdit(null);
            await board.reload();
          }} />
      )}
    </>
  );
}

function NewCard({ onAdd, onCancel }: { onAdd: (title: string) => Promise<void>; onCancel: () => void }) {
  const [title, setTitle] = useState("");
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!title.trim()) return;
    await onAdd(title.trim());
    setTitle("");
  }
  return (
    <form className="board-new-card" onSubmit={(event) => void submit(event)}>
      <label className="sr-only" htmlFor="new-card-title">Kortin otsikko</label>
      <textarea id="new-card-title" autoFocus rows={2} value={title} placeholder="Mitä pitää tehdä?" maxLength={200}
        onChange={(event) => setTitle(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Enter" && !event.shiftKey) { event.preventDefault(); void submit(event); }
          if (event.key === "Escape") onCancel();
        }} />
      <div className="board-new-card-actions">
        <button className="primary-button" type="submit">Lisää</button>
        <button className="icon-button" type="button" onClick={onCancel} aria-label="Peruuta"><X size={16} aria-hidden="true" /></button>
      </div>
    </form>
  );
}

function NameEditor({ title, initial, onClose, onSave }: { title: string; initial: string; onClose: () => void; onSave: (name: string) => Promise<void> }) {
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  return (
    <Editor title={title} kicker="Taulut" submitLabel="Tallenna" saving={saving} error={error} onClose={onClose}
      onSubmit={(event) => {
        event.preventDefault();
        const name = String(new FormData(event.currentTarget).get("name") ?? "").trim();
        setSaving(true);
        onSave(name).catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui")).finally(() => setSaving(false));
      }}>
      <Field label="Nimi"><input name="name" defaultValue={initial} required maxLength={120} autoFocus /></Field>
    </Editor>
  );
}

function CardEditor({ card, board, people, projects, canDelete, readOnly, onClose, onSave, onDelete }: {
  card: BoardCard; board: Board; people: Person[]; projects: Project[]; canDelete: boolean; readOnly: boolean;
  onClose: () => void; onSave: (input: CardInput, columnId: number) => Promise<void>; onDelete: () => Promise<void>;
}) {
  const [input, setInput] = useState<CardInput>(toInput(card));
  const [columnId, setColumnId] = useState(card.columnId);
  const [labelText, setLabelText] = useState(card.labels.join(", "));
  const [newItem, setNewItem] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (patch: Partial<CardInput>) => setInput((current) => ({ ...current, ...patch }));
  const setItem = (index: number, item: BoardChecklistItem | null) =>
    set({ checklist: item === null ? input.checklist.filter((_, at) => at !== index) : input.checklist.map((current, at) => (at === index ? item : current)) });
  const done = input.checklist.filter((item) => item.done).length;

  function submit(event: FormEvent) {
    event.preventDefault();
    const labels = labelText.split(",").map((item) => item.trim()).filter(Boolean);
    const checklist = newItem.trim() ? [...input.checklist, { text: newItem.trim(), done: false }] : input.checklist;
    setSaving(true);
    setError("");
    onSave({ ...input, labels, checklist }, columnId)
      .catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"))
      .finally(() => setSaving(false));
  }

  return (
    <Modal title={readOnly ? card.title : "Kortti"} kicker={board.name} onClose={onClose}>
      <form className="card-editor" onSubmit={submit}>
        <fieldset disabled={readOnly}>
          <Field label="Otsikko"><input value={input.title} required maxLength={200} onChange={(event) => set({ title: event.target.value })} /></Field>
          <Field label="Kuvaus"><textarea rows={3} maxLength={4000} value={input.description ?? ""} onChange={(event) => set({ description: event.target.value })} /></Field>
          <div className="form-grid two">
            <Field label="Sarake">
              <select value={columnId} onChange={(event) => setColumnId(Number(event.target.value))}>
                {board.columns.map((column) => <option key={column.id} value={column.id}>{column.name}</option>)}
              </select>
            </Field>
            <Field label="Määräpäivä"><input type="date" value={input.dueDate ?? ""} onChange={(event) => set({ dueDate: event.target.value || null })} /></Field>
            <Field label="Tekijä">
              <select value={input.assigneeId ?? ""} onChange={(event) => set({ assigneeId: event.target.value ? Number(event.target.value) : null })}>
                <option value="">Ei tekijää</option>
                {people.map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}
              </select>
            </Field>
            <Field label="Työ">
              <select value={input.projectId ?? ""} onChange={(event) => {
                const project = projects.find((item) => item.id === Number(event.target.value));
                set({ projectId: project?.id ?? null, customerId: project?.customerId ?? input.customerId });
              }}>
                <option value="">Ei linkitetty</option>
                {projects.map((project) => <option key={project.id} value={project.id}>{project.code} {project.name}</option>)}
              </select>
            </Field>
          </div>
          <Field label="Tunnisteet (pilkulla erotettuna)"><input value={labelText} onChange={(event) => setLabelText(event.target.value)} placeholder="esim. Kiireellinen, LVI" /></Field>

          <div className="card-checklist">
            <div className="card-checklist-heading"><b>Tarkistuslista</b>{input.checklist.length > 0 && <span>{done}/{input.checklist.length}</span>}</div>
            {input.checklist.length > 0 && (
              <div className="onboarding-progress" aria-hidden="true"><span style={{ width: `${(done / input.checklist.length) * 100}%` }} /></div>
            )}
            <ul>
              {input.checklist.map((item, index) => (
                <li key={index}>
                  <label className="check-row"><input type="checkbox" checked={item.done} onChange={(event) => setItem(index, { ...item, done: event.target.checked })} /> <span className={item.done ? "done" : ""}>{item.text}</span></label>
                  {!readOnly && <button type="button" className="icon-button small" aria-label={`Poista kohta ${item.text}`} onClick={() => setItem(index, null)}><X size={14} aria-hidden="true" /></button>}
                </li>
              ))}
            </ul>
            {!readOnly && (
              <div className="card-checklist-add">
                <label className="sr-only" htmlFor="checklist-new">Uusi kohta</label>
                <input id="checklist-new" value={newItem} placeholder="Lisää kohta" maxLength={200} onChange={(event) => setNewItem(event.target.value)}
                  onKeyDown={(event) => {
                    if (event.key !== "Enter") return;
                    event.preventDefault();
                    if (!newItem.trim()) return;
                    set({ checklist: [...input.checklist, { text: newItem.trim(), done: false }] });
                    setNewItem("");
                  }} />
              </div>
            )}
          </div>
        </fieldset>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="modal-actions">
          {canDelete && (
            <button type="button" className="ghost-button danger" onClick={() => {
              if (!window.confirm(`Poistetaanko kortti ${card.title}?`)) return;
              onDelete().catch((failure) => setError(failure instanceof Error ? failure.message : "Poisto epäonnistui"));
            }}><Trash2 size={15} aria-hidden="true" /> Poista</button>
          )}
          <button type="button" className="ghost-button" onClick={onClose}>{readOnly ? "Sulje" : "Peruuta"}</button>
          {!readOnly && <button className="primary-button" type="submit" disabled={saving}>{saving ? "Tallennetaan…" : "Tallenna"}</button>}
        </div>
      </form>
    </Modal>
  );
}
