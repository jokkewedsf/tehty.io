import { TECHNICIANS } from "./schedule";
import type { Board, BoardCard, BoardColumn, BoardSummary, BoardTemplate, CardInput, DemoDb } from "./types";

/** The browser demo's work boards: the same rules as BoardService on the server, kept in the demo data. */

export const TEMPLATES: Record<BoardTemplate, { name: string; columns: string[] }> = {
  TYOT: { name: "Työt", columns: ["Uudet pyynnöt", "Tarjottu", "Sovittu", "Työn alla", "Valmis", "Laskutettu"] },
  HUOLTO: { name: "Huolto", columns: ["Tulossa", "Tällä viikolla", "Työn alla", "Tehty"] },
  MYYNTI: { name: "Myynti", columns: ["Liidit", "Yhteydenotto", "Tarjous lähetetty", "Voitettu", "Hävitty"] },
  TYHJA: { name: "Uusi taulu", columns: ["Tehtävät", "Työn alla", "Valmis"] },
};

type Fail = (message: string, status?: number) => never;
type NextId = () => number;

const COLUMN_BY_STATUS: Record<string, number> = { LEAD: 0, PLANNING: 2, ON_HOLD: 2, ACTIVE: 3, COMPLETED: 4, CANCELLED: 4 };

function blankCard(id: number, columnId: number, title: string): BoardCard {
  return { id, columnId, position: 0, title, description: null, labels: [], dueDate: null, assigneeId: null, assigneeName: null,
    projectId: null, projectName: null, projectCode: null, customerId: null, customerName: null, checklist: [], createdById: null };
}

function seedBoards(db: DemoDb, nextId: NextId): Board[] {
  const columns: BoardColumn[] = TEMPLATES.TYOT.columns.map((name, position) => ({ id: nextId(), name, position, cards: [] }));
  const add = (column: number, card: Partial<BoardCard> & { title: string }) => {
    const target = columns[column];
    target.cards.push({ ...blankCard(nextId(), target.id, card.title), ...card, columnId: target.id, position: target.cards.length });
  };
  const inDays = (days: number) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
  add(0, { title: "Vuotava hana, Kauppakatu 3", description: "Asiakas soitti, toivoo käyntiä tällä viikolla.", labels: ["Kiireellinen"], dueDate: inDays(2) });
  add(0, { title: "Tarjouspyyntö: kylpyhuoneen remontti", description: "Pyyntö verkkosivuilta. Kuvat sähköpostissa.", labels: ["Tarjous"], dueDate: inDays(5),
    checklist: [{ text: "Sovi katselmus", done: false }, { text: "Mittaa ja kuvaa", done: false }, { text: "Lähetä tarjous", done: false }] });
  add(1, { title: "Huoltosopimus: As Oy Rantapuisto", description: "Vuosihuolto 24 asuntoa, tarjous lähetetty.", labels: ["Sopimus"], dueDate: inDays(10) });
  db.projects.forEach((project, index) => {
    const column = COLUMN_BY_STATUS[project.status] ?? 2;
    const tech = TECHNICIANS[index % TECHNICIANS.length];
    add(column, {
      title: project.name, description: project.description, dueDate: project.endDate, assigneeId: tech.id, assigneeName: tech.name,
      projectId: project.id, projectName: project.name, projectCode: project.code, customerId: project.customerId, customerName: project.clientName,
      checklist: column === 3 ? [{ text: "Materiaalit tilattu", done: true }, { text: "Asennus", done: false }, { text: "Asiakkaan kuittaus", done: false }] : [],
    });
  });
  return [{ id: nextId(), name: TEMPLATES.TYOT.name, columns }];
}

function renumber(cards: BoardCard[]) {
  cards.forEach((card, index) => { card.position = index; });
}

function findColumn(db: DemoDb, id: number) {
  for (const board of db.boards ?? []) {
    const column = board.columns.find((item) => item.id === id);
    if (column) return { board, column };
  }
  return undefined;
}

function findCard(db: DemoDb, id: number) {
  for (const board of db.boards ?? []) {
    for (const column of board.columns) {
      const card = column.cards.find((item) => item.id === id);
      if (card) return { board, column, card };
    }
  }
  return undefined;
}

function applyInput(db: DemoDb, card: BoardCard, input: CardInput, fail: Fail) {
  const title = input.title?.trim();
  if (!title) fail("Otsikko puuttuu.");
  if (title.length > 200) fail("Otsikko on liian pitkä (enintään 200 merkkiä).");
  const labels = [...new Set((input.labels ?? []).map((label) => label.trim().slice(0, 40)).filter(Boolean))];
  if (labels.length > 10) fail("Kortilla voi olla enintään 10 tunnistetta.");
  const checklist = (input.checklist ?? []).filter((item) => item.text?.trim()).map((item) => ({ text: item.text.trim().slice(0, 200), done: Boolean(item.done) }));
  if (checklist.length > 50) fail("Tarkistuslistalla voi olla enintään 50 kohtaa.");
  const tech = input.assigneeId == null ? undefined : TECHNICIANS.find((item) => item.id === input.assigneeId);
  if (input.assigneeId != null && !tech) fail("Tekijää ei löydy.");
  const project = input.projectId == null ? undefined : db.projects.find((item) => item.id === input.projectId);
  if (input.projectId != null && !project) fail("Työtä ei löydy.");
  const customer = input.customerId == null ? undefined : db.customers.find((item) => item.id === input.customerId);
  Object.assign(card, {
    title, description: input.description?.trim() || null, labels, dueDate: input.dueDate || null, checklist,
    assigneeId: tech?.id ?? null, assigneeName: tech?.name ?? null,
    projectId: project?.id ?? null, projectName: project?.name ?? null, projectCode: project?.code ?? null,
    customerId: customer?.id ?? project?.customerId ?? null, customerName: customer?.name ?? project?.clientName ?? null,
  });
}

/** Handles a /boards, /board-columns or /board-cards request; returns undefined for other paths. */
export function boardRequest(db: DemoDb, method: string, path: string, body: unknown, nextId: NextId, fail: Fail): { handled: boolean; result?: unknown } {
  if (!path.startsWith("/boards") && !path.startsWith("/board-columns") && !path.startsWith("/board-cards")) return { handled: false };
  if (!db.boards) db.boards = seedBoards(db, nextId);
  const boards = db.boards;
  const view = (board: Board) => board;
  const parts = path.split("/").filter(Boolean);
  const id = Number(parts[1]);
  const input = (body ?? {}) as Record<string, unknown>;

  if (parts[0] === "boards") {
    if (parts.length === 1 && method === "GET") {
      return { handled: true, result: boards.map((board): BoardSummary => ({ id: board.id, name: board.name, cards: board.columns.reduce((sum, column) => sum + column.cards.length, 0) })) };
    }
    if (parts.length === 1 && method === "POST") {
      const template = TEMPLATES[(input.template as BoardTemplate) ?? "TYHJA"] ?? fail("Tuntematon taulupohja.");
      const name = typeof input.name === "string" && input.name.trim() ? input.name.trim() : template.name;
      const board: Board = { id: nextId(), name, columns: template.columns.map((column, position) => ({ id: nextId(), name: column, position, cards: [] })) };
      boards.push(board);
      return { handled: true, result: view(board) };
    }
    const board = boards.find((item) => item.id === id) ?? fail("Taulua ei löydy.", 404);
    if (parts.length === 2 && method === "GET") return { handled: true, result: view(board) };
    if (parts.length === 2 && method === "PUT") {
      const name = String(input.name ?? "").trim();
      if (!name) fail("Taulun nimi puuttuu.");
      board.name = name;
      return { handled: true, result: view(board) };
    }
    if (parts.length === 2 && method === "DELETE") {
      db.boards = boards.filter((item) => item.id !== id);
      return { handled: true, result: undefined };
    }
    if (parts[2] === "columns" && method === "POST") {
      const name = String(input.name ?? "").trim();
      if (!name) fail("Sarakkeen nimi puuttuu.");
      board.columns.push({ id: nextId(), name, position: board.columns.length, cards: [] });
      return { handled: true, result: view(board) };
    }
  }

  if (parts[0] === "board-columns") {
    const found = findColumn(db, id) ?? fail("Saraketta ei löydy.", 404);
    const { board, column } = found;
    if (parts.length === 2 && method === "PUT") {
      if (typeof input.name === "string") {
        if (!input.name.trim()) fail("Sarakkeen nimi puuttuu.");
        column.name = input.name.trim();
      }
      if (typeof input.position === "number") {
        const rest = board.columns.filter((item) => item.id !== id);
        rest.splice(Math.max(0, Math.min(input.position, rest.length)), 0, column);
        board.columns = rest;
        board.columns.forEach((item, index) => { item.position = index; });
      }
      return { handled: true, result: view(board) };
    }
    if (parts.length === 2 && method === "DELETE") {
      if (column.cards.length) fail("Siirrä kortit ensin pois sarakkeesta.", 409);
      board.columns = board.columns.filter((item) => item.id !== id);
      board.columns.forEach((item, index) => { item.position = index; });
      return { handled: true, result: view(board) };
    }
    if (parts[2] === "cards" && method === "POST") {
      const card = blankCard(nextId(), column.id, "");
      card.createdById = 1;
      applyInput(db, card, input as unknown as CardInput, fail);
      card.position = column.cards.length;
      column.cards.push(card);
      return { handled: true, result: card };
    }
  }

  if (parts[0] === "board-cards") {
    const found = findCard(db, id) ?? fail("Korttia ei löydy.", 404);
    const { column, card } = found;
    if (parts.length === 2 && method === "PUT") {
      applyInput(db, card, input as unknown as CardInput, fail);
      return { handled: true, result: card };
    }
    if (parts.length === 2 && method === "DELETE") {
      column.cards = column.cards.filter((item) => item.id !== id);
      renumber(column.cards);
      return { handled: true, result: undefined };
    }
    if (parts[2] === "move" && method === "POST") {
      const target = findColumn(db, Number(input.columnId)) ?? fail("Saraketta ei löydy.", 404);
      column.cards = column.cards.filter((item) => item.id !== id);
      renumber(column.cards);
      const list = target.column.id === column.id ? column.cards : target.column.cards;
      const index = typeof input.index === "number" ? input.index : list.length;
      list.splice(Math.max(0, Math.min(index, list.length)), 0, card);
      card.columnId = target.column.id;
      renumber(list);
      return { handled: true, result: card };
    }
  }
  return fail("Tuntematon pyyntö.", 404);
}
