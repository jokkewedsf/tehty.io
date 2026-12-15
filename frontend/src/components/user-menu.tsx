"use client";

import { useEffect, useRef, useState } from "react";
import { ChevronUp, LogOut, Moon, Smartphone, Sun } from "lucide-react";
import { LanguagePicker, useI18n } from "@/lib/i18n";

/** The signed-in user at the foot of the menu; opens theme, language and log out. */
export function UserMenu({ name, role, dark, onToggleDark, onLogout, onConnectPhone }: {
  name: string; role: string; dark: boolean; onToggleDark: () => void; onLogout: () => void; onConnectPhone?: () => void;
}) {
  const { t } = useI18n();
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const initials = name.split(/\s+/).filter(Boolean).slice(0, 2).map((part) => part[0]?.toUpperCase()).join("") || "?";

  useEffect(() => {
    if (!open) return;
    const close = (event: MouseEvent | KeyboardEvent) => {
      if (event instanceof KeyboardEvent ? event.key === "Escape" : !box.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", close);
    return () => { document.removeEventListener("mousedown", close); document.removeEventListener("keydown", close); };
  }, [open]);

  return (
    <div className="user-menu" ref={box}>
      {open && (
        <div className="user-menu-panel" role="group" aria-label={name}>
          <button type="button" className="user-menu-item" onClick={onToggleDark}>
            {dark ? <Sun size={16} aria-hidden="true" /> : <Moon size={16} aria-hidden="true" />}
            {dark ? t("shell.themeLight") : t("shell.themeDark")}
          </button>
          {onConnectPhone && (
            <button type="button" className="user-menu-item" onClick={() => { setOpen(false); onConnectPhone(); }}><Smartphone size={16} aria-hidden="true" />Yhdistä puhelin</button>
          )}
          <LanguagePicker className="user-menu-language" />
          <button type="button" className="user-menu-item danger" onClick={onLogout}><LogOut size={16} aria-hidden="true" />{t("shell.logout")}</button>
        </div>
      )}
      <button type="button" className="user-row" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
        <span className="user-avatar" aria-hidden="true">{initials}</span>
        <span className="user-text"><b>{name}</b><span>{role}</span></span>
        <ChevronUp size={16} aria-hidden="true" className={open ? "" : "flipped"} />
      </button>
    </div>
  );
}
