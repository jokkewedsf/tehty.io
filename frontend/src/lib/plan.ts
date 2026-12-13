import { useData } from "./use-data";

/** Plan features (docs/PRICING.md). Data of a locked feature stays readable; changes need a bigger plan. */
export type PlanFeature = "PURCHASES" | "PURCHASE_ORDERS" | "CONTRACT_BILLING" | "OWN_FORMS" | "CALENDAR_SYNC" | "BOARDS" | "MAP" | "INTEGRATIONS" | "CUSTOM_DOMAIN";

export type PlanFeatures = { plan: string; label: string; trialExpired: boolean; trialEndsAt: string | null; features: PlanFeature[] };

export const FEATURE_LABEL: Record<PlanFeature, string> = {
  PURCHASES: "Ostolaskut ja kustannusseuranta", PURCHASE_ORDERS: "Tilaukset toimittajille", CONTRACT_BILLING: "Urakkalaskutus",
  OWN_FORMS: "Omat lomakepohjat", CALENDAR_SYNC: "Google- ja Outlook-kalenterit", BOARDS: "Useita työtauluja", MAP: "Kartta ja reitit", INTEGRATIONS: "Rajapintayhteydet", CUSTOM_DOMAIN: "Oma verkko-osoite",
};

export const FEATURE_PLAN: Record<PlanFeature, string> = {
  PURCHASES: "Pro", PURCHASE_ORDERS: "Pro", CONTRACT_BILLING: "Pro", OWN_FORMS: "Pro", CALENDAR_SYNC: "Pro", BOARDS: "Pro", MAP: "Pro", INTEGRATIONS: "Yritys", CUSTOM_DOMAIN: "Yritys",
};

export function usePlan() {
  const data = useData<PlanFeatures>("/billing/features");
  // Until the answer arrives (or if it fails), show nothing locked: the server still refuses changes.
  const has = (feature: PlanFeature) => !data.data || data.data.features.includes(feature);
  return { plan: data.data, has };
}
