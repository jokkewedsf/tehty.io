"use client";

import { Lock } from "lucide-react";
import { FEATURE_LABEL, FEATURE_PLAN, type PlanFeature, usePlan } from "@/lib/plan";

/** Shown above a feature the company's plan does not include: what it is and which plan has it. */
export function PlanNotice({ feature }: { feature: PlanFeature }) {
  const { has } = usePlan();
  if (has(feature)) return null;
  return (
    <p className="plan-notice" role="note">
      <Lock size={15} aria-hidden="true" />
      <span><b>{FEATURE_LABEL[feature]} kuuluu {FEATURE_PLAN[feature]}-pakettiin.</b> Tallennetut tiedot näkyvät, mutta muutokset vaativat paketin vaihdon kohdasta Asetukset &gt; Paketti.</span>
    </p>
  );
}
