"use client";

import { useEffect, useState } from "react";
import { CheckCircle2, Circle, Smartphone, X } from "lucide-react";
import { useData } from "@/lib/use-data";
import { useI18n } from "@/lib/i18n";
import type { MessageKey } from "@/lib/messages";
import type { Customer, Invoice, Project, Quote } from "@/lib/types";

/** The company's feature switches (see FeatureFlag on the server). Missing means the default. */
export type Features = Record<string, boolean>;

export function useFeatures(): Features {
  return useData<Features>("/features").data ?? {};
}

type InstallPrompt = Event & { prompt: () => Promise<void>; userChoice: Promise<{ outcome: string }> };

const INSTALLED_KEY = "kentta-installed";

function runsInstalled(): boolean {
  if (typeof window === "undefined") return false;
  return window.matchMedia?.("(display-mode: standalone)").matches
    || (navigator as Navigator & { standalone?: boolean }).standalone === true
    || localStorage.getItem(INSTALLED_KEY) === "1";
}

/** Install button where the browser offers one, instructions where it does not (iPhone). */
const DISMISSED_KEY = "kentta-install-dismissed";

export function InstallCard({ comingSoon }: { comingSoon: boolean }) {
  const { t } = useI18n();
  const [prompt, setPrompt] = useState<InstallPrompt | null>(null);
  const [installed, setInstalled] = useState(false);
  const [ios, setIos] = useState(false);
  const [dismissed, setDismissed] = useState(false);
  const [showHow, setShowHow] = useState(false);

  useEffect(() => {
    setInstalled(runsInstalled());
    setDismissed(localStorage.getItem(DISMISSED_KEY) === "1");
    setIos(/iphone|ipad|ipod/i.test(navigator.userAgent));
    const offer = (event: Event) => { event.preventDefault(); setPrompt(event as InstallPrompt); };
    const done = () => { localStorage.setItem(INSTALLED_KEY, "1"); setInstalled(true); setPrompt(null); };
    window.addEventListener("beforeinstallprompt", offer);
    window.addEventListener("appinstalled", done);
    return () => { window.removeEventListener("beforeinstallprompt", offer); window.removeEventListener("appinstalled", done); };
  }, []);

  async function install() {
    if (!prompt) return;
    await prompt.prompt();
    const choice = await prompt.userChoice;
    if (choice.outcome === "accepted") { localStorage.setItem(INSTALLED_KEY, "1"); setInstalled(true); }
    setPrompt(null);
  }

  if (installed || dismissed) return null;
  return (
    <section className="install-strip" aria-labelledby="install-title">
      <Smartphone className="install-icon" size={20} aria-hidden="true" />
      <div className="install-text">
        <h2 id="install-title">{t("install.title")}</h2>
        <p>{showHow ? t(ios ? "install.ios" : "install.other") : t("install.intro")}</p>
        {comingSoon && <span className="badge">{t("install.comingSoon")}</span>}
      </div>
      <div className="install-actions">
        {prompt ? <button className="primary-button" type="button" onClick={() => void install()}>{t("install.button")}</button>
          : !showHow && <button className="ghost-button" type="button" onClick={() => setShowHow(true)}>{t("install.how")}</button>}
        <button className="icon-button" type="button" aria-label={t("install.dismiss")} onClick={() => { localStorage.setItem(DISMISSED_KEY, "1"); setDismissed(true); }}><X size={16} /></button>
      </div>
    </section>
  );
}

type Step = { key: MessageKey; done: boolean; open?: string };

/**
 * First steps for a new company's owner or office. Each step is ticked from the company's own data,
 * so it never needs saving; hiding it is remembered on this device.
 */
export function OnboardingChecklist({ userId, canManageUsers, onOpen }: { userId: number; canManageUsers: boolean; onOpen: (section: string) => void }) {
  const { t } = useI18n();
  const hiddenKey = `kentta-onboarding-hidden-${userId}`;
  const [hidden, setHidden] = useState(true);
  useEffect(() => setHidden(localStorage.getItem(hiddenKey) === "1"), [hiddenKey]);

  const company = useData<{ iban: string | null }>(hidden ? null : "/company");
  const customers = useData<Customer[]>(hidden ? null : "/customers");
  const projects = useData<Project[]>(hidden ? null : "/projects");
  const quotes = useData<Quote[]>(hidden ? null : "/quotes");
  const invoices = useData<Invoice[]>(hidden ? null : "/invoices");
  const users = useData<{ role: string; active: boolean }[]>(hidden || !canManageUsers ? null : "/admin/users");
  if (hidden || !company.data || !customers.data || !projects.data || !invoices.data) return null;

  const steps: Step[] = [
    { key: "start.iban", done: Boolean(company.data.iban), open: "Asetukset" },
    { key: "start.customer", done: customers.data.length > 0, open: "Asiakkaat" },
    { key: "start.job", done: projects.data.length > 0 || (quotes.data?.length ?? 0) > 0, open: "Työt" },
    ...(canManageUsers ? [{ key: "start.technician" as MessageKey, done: (users.data ?? []).some((user) => user.role === "TECHNICIAN"), open: "Käyttäjät" }] : []),
    { key: "start.invoice", done: invoices.data.some((invoice) => invoice.status !== "DRAFT"), open: "Laskut" },
    { key: "start.app", done: runsInstalled() },
  ];
  const done = steps.filter((step) => step.done).length;
  if (done === steps.length) return null;

  function hide() {
    localStorage.setItem(hiddenKey, "1");
    setHidden(true);
  }

  return (
    <section className="panel onboarding" aria-labelledby="onboarding-title">
      <div className="panel-header">
        <div>
          <h2 id="onboarding-title">{t("start.title")}</h2>
          <p className="subheading">{t("start.intro")}</p>
        </div>
        <button className="icon-button" type="button" onClick={hide} aria-label={t("start.hide")}><X size={16} aria-hidden="true" /></button>
      </div>
      <div className="onboarding-progress" role="progressbar" aria-valuemin={0} aria-valuemax={steps.length} aria-valuenow={done}
        aria-label={t("start.progress", { done, total: steps.length })}>
        <span style={{ width: `${(done / steps.length) * 100}%` }} />
      </div>
      <p className="hint">{t("start.progress", { done, total: steps.length })}</p>
      <ul className="onboarding-steps">
        {steps.map((step) => (
          <li key={step.key} className={step.done ? "done" : ""}>
            {step.done ? <CheckCircle2 size={20} aria-hidden="true" /> : <Circle size={20} aria-hidden="true" />}
            {step.open && !step.done
              ? <button type="button" className="link-button" onClick={() => onOpen(step.open!)}>{t(step.key)}</button>
              : <span>{t(step.key)}{step.done && <span className="sr-only"> ✓</span>}</span>}
          </li>
        ))}
      </ul>
    </section>
  );
}

/** What the home page shows above the day's work: first steps for new companies, then the install card. */
export function HomeExtras({ userId, role, demo, onOpen }: { userId: number; role: string; demo: boolean; onOpen: (section: string) => void }) {
  const features = useFeatures();
  const office = role === "OWNER" || role === "OFFICE";
  return (
    <>
      {office && !demo && features.ONBOARDING_CHECKLIST !== false
        && <OnboardingChecklist userId={userId} canManageUsers={role === "OWNER"} onOpen={onOpen} />}
      <InstallCard comingSoon={features.MOBILE_APPS_COMING_SOON !== false} />
    </>
  );
}
