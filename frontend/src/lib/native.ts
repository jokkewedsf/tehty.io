/**
 * The native apps (iPhone, Android) are this web app inside Capacitor. There the pages come from the
 * phone, so the API is called at an absolute address: the company's own Kenttä address once known,
 * before that the main address, where anyone can log in and learn their company's address.
 */
export const SERVER_KEY = "kentta-server";
export const MAIN_SERVER = process.env.NEXT_PUBLIC_MAIN_SERVER || "https://tehty.io";
const PUSH_KEY = "kentta-push-token";

type CapacitorGlobal = { isNativePlatform?: () => boolean; getPlatform?: () => string };

export function isNativeApp(): boolean {
  if (typeof window === "undefined") return false;
  const cap = (window as unknown as { Capacitor?: CapacitorGlobal }).Capacitor;
  return Boolean(cap?.isNativePlatform?.());
}

export function nativePlatform(): "ios" | "android" | "web" {
  const cap = typeof window === "undefined" ? undefined : (window as unknown as { Capacitor?: CapacitorGlobal }).Capacitor;
  const p = cap?.getPlatform?.();
  return p === "ios" || p === "android" ? p : "web";
}

/** The server the app talks to (only in the native app). */
export function nativeServer(): string | null {
  if (!isNativeApp()) return null;
  try {
    return window.localStorage.getItem(SERVER_KEY) || MAIN_SERVER;
  } catch {
    return MAIN_SERVER;
  }
}

/** "yritys", "yritys.tehty.io" or a full address → "https://yritys.tehty.io". */
export function normaliseServer(input: string): string | null {
  let v = input.trim().toLowerCase();
  if (!v) return null;
  if (!/^https?:\/\//.test(v)) v = "https://" + (v.includes(".") ? v : `${v}.tehty.io`);
  try {
    const url = new URL(v);
    return url.protocol === "https:" || url.hostname === "localhost" || url.hostname === "10.0.2.2" ? url.origin : null;
  } catch {
    return null;
  }
}

/** Switches the app to another server and restarts it there. */
export function switchServer(origin: string | null) {
  if (origin) window.localStorage.setItem(SERVER_KEY, origin);
  else window.localStorage.removeItem(SERVER_KEY);
  window.location.reload();
}

/** After login in the app: continue at the company's own address when it differs from where we logged in. */
export function followCompanyAddress(companyUrl: string | null | undefined): boolean {
  if (!isNativeApp() || !companyUrl) return false;
  let origin: string;
  try {
    origin = new URL(companyUrl).origin;
  } catch {
    return false;
  }
  if (origin === nativeServer()) return false;
  switchServer(origin);
  return true;
}

/** Asks for notification permission and registers this phone with the company's Kenttä. */
export async function registerPush(send: (platform: string, token: string) => Promise<unknown>, openJob: (jobId: number) => void) {
  if (!isNativeApp()) return;
  const { PushNotifications } = await import("@capacitor/push-notifications");
  const permission = await PushNotifications.requestPermissions();
  if (permission.receive !== "granted") return;
  await PushNotifications.removeAllListeners();
  await PushNotifications.addListener("registration", (token) => {
    window.localStorage.setItem(PUSH_KEY, token.value);
    void send(nativePlatform(), token.value);
  });
  await PushNotifications.addListener("pushNotificationActionPerformed", (action) => {
    const jobId = Number(action.notification.data?.jobId);
    if (jobId) openJob(jobId);
  });
  await PushNotifications.register();
}

/** The token to remove from the server at logout. */
export function pushToken(): string | null {
  try {
    return window.localStorage.getItem(PUSH_KEY);
  } catch {
    return null;
  }
}

/** A tapped company link (https://yritys.tehty.io/yhdista/) connects the app to that company. */
export async function listenForCompanyLinks() {
  if (!isNativeApp()) return;
  const { App } = await import("@capacitor/app");
  await App.addListener("appUrlOpen", ({ url }) => {
    const origin = normaliseServer(url);
    if (origin && origin !== nativeServer()) switchServer(origin);
  });
}
