export function portalHref(token: string) {
  const prefix = typeof window !== "undefined" && window.location.pathname.startsWith("/tehty.io") ? "/tehty.io" : "";
  const origin = typeof window !== "undefined" ? window.location.origin : "";
  return `${origin}${prefix}/portaali/?t=${encodeURIComponent(token)}`;
}
