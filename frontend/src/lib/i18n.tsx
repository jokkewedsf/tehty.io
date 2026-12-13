"use client";

import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { MESSAGES, type MessageKey } from "./messages";

/** Finnish is the default; English and Swedish are available. */
export type Lang = "fi" | "en" | "sv";
export const LANGUAGES: { code: Lang; name: string }[] = [
  { code: "fi", name: "Suomi" },
  { code: "sv", name: "Svenska" },
  { code: "en", name: "English" },
];

const STORAGE_KEY = "kentta-lang";

/** A message in the language, with {name} placeholders filled in. Falls back to Finnish. */
export function translate(lang: Lang, key: MessageKey, vars?: Record<string, string | number>): string {
  const entry = MESSAGES[key];
  let text: string = entry[lang] ?? entry.fi;
  if (vars) for (const [name, value] of Object.entries(vars)) text = text.replaceAll(`{${name}}`, String(value));
  return text;
}

function initialLang(): Lang {
  if (typeof window === "undefined") return "fi";
  const saved = localStorage.getItem(STORAGE_KEY);
  if (saved === "fi" || saved === "en" || saved === "sv") return saved;
  // Finnish unless the browser asks for Swedish: many Finns run English browsers but expect a
  // Finnish app. English is one tap away in the language picker.
  return navigator.language.toLowerCase().startsWith("sv") ? "sv" : "fi";
}

type I18n = { lang: Lang; setLang: (lang: Lang) => void; t: (key: MessageKey, vars?: Record<string, string | number>) => string };

const I18nContext = createContext<I18n>({ lang: "fi", setLang: () => undefined, t: (key, vars) => translate("fi", key, vars) });

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLangState] = useState<Lang>("fi");
  useEffect(() => setLangState(initialLang()), []);
  useEffect(() => { document.documentElement.lang = lang; }, [lang]);
  const setLang = useCallback((next: Lang) => {
    localStorage.setItem(STORAGE_KEY, next);
    setLangState(next);
  }, []);
  const t = useCallback((key: MessageKey, vars?: Record<string, string | number>) => translate(lang, key, vars), [lang]);
  return <I18nContext.Provider value={{ lang, setLang, t }}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18n {
  return useContext(I18nContext);
}

/** A compact language picker. */
export function LanguagePicker({ className }: { className?: string }) {
  const { lang, setLang, t } = useI18n();
  return (
    <label className={className ?? "language-picker"}>
      <span>{t("shell.language")}</span>
      <select value={lang} onChange={(event) => setLang(event.target.value as Lang)}>
        {LANGUAGES.map((language) => <option key={language.code} value={language.code}>{language.name}</option>)}
      </select>
    </label>
  );
}
