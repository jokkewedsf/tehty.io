import { DemoError, demoRequest, resetDemo } from "./demo-store";
import { DEMO_USERS } from "./seed";
import type { Session } from "./types";
import { normalizeRole } from "./roles";
import { enqueue, flushQueue, newKey, type QueuedWrite, type SendResult } from "./offline-queue";

const SESSION_KEY = "kentta-session";

/**
 * Where the API answers. "/backend" when a proxy forwards to the API (local development);
 * "/api/v1" when the backend serves this site itself (the Render deployment builds with
 * NEXT_PUBLIC_API_BASE=/api/v1, the versioned API; plain /api is kept as an alias).
 */
const API_BASE = process.env.NEXT_PUBLIC_API_BASE || "/backend";

let memorySession: Session | null = null;

type AuthResponse = {
  email: string;
  name: string;
  role: string;
  tenantId: number;
  userId: number;
  company: string;
  url?: string | null;
  platformAdmin?: boolean;
  impersonatedBy?: string | null;
  demo?: boolean;
  demoExpiresAt?: string | null;
  token: string;
  expiresAt: string;
};

function expired(session: Session) {
  return session.mode === "api" && (!session.token || !session.expiresAt || Date.parse(session.expiresAt) <= Date.now());
}

export function loadSession(): Session | null {
  if (memorySession) return memorySession;
  if (typeof window === "undefined") return null;
  try {
    const raw = sessionStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Session;
    if (!parsed.email || expired(parsed)) return null;
    // Sessions saved before the four-role model carry ADMIN or FIELD_WORKER.
    memorySession = { ...parsed, role: normalizeRole(parsed.role) };
    return memorySession;
  } catch {
    return null;
  }
}

/**
 * Starts a support login opened from the platform panel: the token arrives in the address fragment
 * (#tuki=...&exp=...), which browsers never send to the server. Returns the new session, or null.
 */
export async function startSupportLoginFromUrl(): Promise<Session | null> {
  if (typeof window === "undefined" || !window.location.hash.startsWith("#tuki=")) return null;
  const params = new URLSearchParams(window.location.hash.slice(1));
  window.history.replaceState(null, "", window.location.pathname + window.location.search);
  const token = params.get("tuki");
  const expiresAt = params.get("exp");
  if (!token || !expiresAt) return null;
  const response = await fetch(`${API_BASE}/auth/me`, { headers: { Authorization: `Bearer ${token}` }, cache: "no-store" });
  if (!response.ok) throw new Error(await errorMessage(response, "Tukikirjautuminen ei ole voimassa"));
  return startSession({ ...(await response.json() as Omit<AuthResponse, "token" | "expiresAt">), token, expiresAt });
}

export function currentSession(): Session | null {
  return memorySession ?? loadSession();
}

function persist(session: Session | null) {
  memorySession = session;
  if (typeof window === "undefined") return;
  // The login token lives in sessionStorage: it survives a page reload but not closing the tab.
  if (session) sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  else sessionStorage.removeItem(SESSION_KEY);
}

/** Keeps the company name in the sidebar in step after an admin renames the company. */
export function updateSessionCompany(company: string): Session | null {
  const session = currentSession();
  if (!session) return null;
  const next = { ...session, company };
  persist(next);
  return next;
}

export function logout() {
  persist(null);
  // Cached answers belong to the user who logged out.
  if (typeof navigator !== "undefined" && navigator.serviceWorker?.controller) navigator.serviceWorker.controller.postMessage("clear-api");
}

/** Sends the offline queue of the logged-in user. Returns how many writes were sent. */
export async function sendOfflineQueue(): Promise<number> {
  const session = currentSession();
  if (!session || session.mode !== "api" || !session.token || expired(session)) return 0;
  return flushQueue(session.userId, async (item: QueuedWrite): Promise<SendResult> => {
    let response: Response;
    try {
      response = await fetch(`${API_BASE}${item.path}`, {
        method: item.method,
        headers: { Authorization: `Bearer ${session.token}`, "Idempotency-Key": item.id, ...(item.body === undefined ? {} : { "Content-Type": "application/json" }) },
        body: item.body === undefined ? undefined : JSON.stringify(item.body),
      });
    } catch {
      return "offline";
    }
    if (response.ok) return "sent";
    if (response.status === 401 || response.status >= 500) return "offline";
    return { failed: await errorMessage(response, "Palvelin ei hyväksynyt kirjausta") };
  });
}

export function resetDemoData() {
  resetDemo();
}

/** True when no server answers, so the app runs as the in-browser demo. */
export async function isDemoMode(): Promise<boolean> {
  return !(await backendReachable());
}

async function backendReachable(): Promise<boolean> {
  try {
    const response = await fetch(`${API_BASE}/auth/health`, { cache: "no-store" });
    const type = response.headers.get("content-type") ?? "";
    return response.ok && type.includes("json");
  } catch {
    return false;
  }
}

export async function login(email: string, password: string): Promise<Session> {
  if (await backendReachable()) {
    const response = await fetch(`${API_BASE}/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password }),
    });
    if (!response.ok) throw new Error(await errorMessage(response, "Virheellinen sähköposti tai salasana"));
    return startSession(await response.json() as AuthResponse);
  }

  const user = DEMO_USERS.find((item) => item.email === email && item.password === password);
  if (!user) throw new Error("Virheellinen sähköposti tai salasana");
  const session: Session = {
    email: user.email,
    name: user.name,
    role: normalizeRole(user.role),
    tenantId: user.tenantId,
    userId: user.userId,
    mode: "demo",
  };
  persist(session);
  return session;
}

function startSession(body: AuthResponse): Session {
  const session: Session = {
    email: body.email,
    name: body.name,
    role: normalizeRole(body.role),
    tenantId: String(body.tenantId),
    userId: body.userId,
    company: body.company,
    url: body.url ?? null,
    platformAdmin: body.platformAdmin === true,
    impersonatedBy: body.impersonatedBy ?? null,
    demo: body.demo === true,
    demoExpiresAt: body.demoExpiresAt ?? null,
    token: body.token,
    expiresAt: body.expiresAt,
    mode: "api",
  };
  persist(session);
  return session;
}

async function errorMessage(response: Response, fallback: string) {
  try {
    const payload = await response.json() as { message?: string };
    return payload.message || fallback;
  } catch {
    return fallback;
  }
}

async function authPost(path: string, body: unknown, fallback: string, headers: Record<string, string> = {}): Promise<Session> {
  if (!(await backendReachable())) throw new Error("Palvelimeen ei saada yhteyttä. Demo-tilassa uusia tilejä ei voi luoda.");
  const response = await fetch(`${API_BASE}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
  if (!response.ok) throw new Error(await errorMessage(response, fallback));
  return startSession(await response.json() as AuthResponse);
}

export type SignUpForm = {
  companyName: string;
  businessId: string;
  firstName: string;
  lastName: string;
  email: string;
  password: string;
};

/**
 * Creates the company. Pass the same key when the same form is sent again (a double click, a retry
 * after a network error): the server then returns the company it already created.
 */
export function signUp(form: SignUpForm, idempotencyKey: string): Promise<Session> {
  return authPost("/auth/signup", form, "Tilin luominen epäonnistui", { "Idempotency-Key": idempotencyKey });
}

/** Opens a demo from its share link, as the owner or as a technician (the phone view). */
export function demoLogin(token: string, asTechnician: boolean): Promise<Session> {
  return authPost("/auth/demo", { token, as: asTechnician ? "TECHNICIAN" : "OWNER" }, "Demolinkki ei ole voimassa");
}

/** Puts the demo back to its starting state; the demo's people are recreated, so this logs in again. */
export async function resetDemoCompany(): Promise<Session> {
  const session = currentSession();
  if (!session?.token) throw new Error("Kirjaudu sisään");
  const response = await fetch(`${API_BASE}/auth/demo-reset`, { method: "POST", headers: { Authorization: `Bearer ${session.token}` } });
  if (!response.ok) throw new Error(await errorMessage(response, "Palautus epäonnistui"));
  return startSession(await response.json() as AuthResponse);
}

/** Which company this address belongs to, for its login page. */
export type AddressOwner = { kind: "ROOT" | "TENANT" | "UNKNOWN"; name?: string; slug?: string };

export async function fetchAddressOwner(): Promise<AddressOwner> {
  try {
    const response = await fetch(`${API_BASE}/auth/tenant`, { cache: "no-store" });
    const type = response.headers.get("content-type") ?? "";
    if (!response.ok || !type.includes("json")) return { kind: "ROOT" };
    return await response.json() as AddressOwner;
  } catch {
    return { kind: "ROOT" };
  }
}

export type InviteDetails = { email: string; firstName: string; lastName: string; company: string; role: string };

export async function fetchInvite(token: string): Promise<InviteDetails> {
  const response = await fetch(`${API_BASE}/auth/invites/${encodeURIComponent(token)}`, { cache: "no-store" });
  if (!response.ok) throw new Error(await errorMessage(response, "Kutsu ei ole voimassa"));
  return response.json() as Promise<InviteDetails>;
}

export function acceptInvite(token: string, password: string): Promise<Session> {
  return authPost("/auth/invites/accept", { token, password }, "Kutsun hyväksyminen epäonnistui");
}

export async function publicRequest<T>(method: string, path: string, body?: unknown): Promise<T> {
  const [pathname, search = ""] = path.split("?");
  if (!(await backendReachable())) {
    try {
      return demoRequest(method, path, body) as T;
    } catch (error) {
      if (error instanceof DemoError) throw new Error(error.message);
      throw error;
    }
  }
  const headers: Record<string, string> = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const response = await fetch(`${API_BASE}${pathname}${search ? `?${search}` : ""}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    let message = "Pyyntö epäonnistui";
    try {
      const payload = await response.json() as { message?: string };
      if (payload.message) message = payload.message;
    } catch { /* keep the fallback */ }
    throw new Error(message);
  }
  return response.json() as Promise<T>;
}

/**
 * Calls the API. With {@code offlineLabel}, a write that cannot reach the server is kept in the
 * offline queue and sent when the connection returns (it resolves without an answer); such writes
 * always carry an Idempotency-Key, so a resend never doubles them.
 */
export async function request<T>(method: string, path: string, body?: unknown, extraHeaders: Record<string, string> = {},
                                 offlineLabel?: string): Promise<T> {
  const session = currentSession();
  if (!session) throw new Error("Kirjaudu sisään");
  const [pathname, search = ""] = path.split("?");

  if (session.mode === "demo") {
    try {
      return demoRequest(method, path, body) as T;
    } catch (error) {
      if (error instanceof DemoError) throw new Error(error.message);
      throw error;
    }
  }

  const headers: Record<string, string> = { ...extraHeaders };
  const queueable = offlineLabel !== undefined && method !== "GET";
  if (queueable && !headers["Idempotency-Key"]) headers["Idempotency-Key"] = newKey();
  if (expired(session)) {
    logout();
    throw new Error("Kirjautuminen vanheni. Kirjaudu uudelleen.");
  }
  headers.Authorization = `Bearer ${session.token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";

  let response: Response;
  try {
    response = await fetch(`${API_BASE}${pathname}${search ? `?${search}` : ""}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    if (queueable) {
      enqueue(session.userId, { id: headers["Idempotency-Key"], method, path, body, label: offlineLabel, createdAt: new Date().toISOString() });
      return undefined as T;
    }
    throw new Error("Palvelimeen ei saada yhteyttä");
  }

  const type = response.headers.get("content-type") ?? "";
  if (response.status === 404 && type.includes("text/html")) {
    throw new Error("Palvelimeen ei saada yhteyttä");
  }
  if (response.status === 401) {
    logout();
    throw new Error("Kirjautuminen vanheni. Kirjaudu uudelleen.");
  }
  if (!response.ok) throw new Error(await errorMessage(response, "Pyyntö epäonnistui"));
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}
