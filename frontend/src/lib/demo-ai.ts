import type { DemoDb } from "./types";

/**
 * AI drafts in the browser-only demo. There is no model here: each feature returns a believable
 * sample draft built from the demo's own data, so a prospect sees how the flow works. The real
 * service calls Claude (see AiService on the server).
 */

type Fail = (message: string, status?: number) => never;

const FEATURES: [string, string][] = [
  ["JOB_REPORT", "Työraportti muistiinpanoista"], ["FORM_FILL", "Lomakkeen täyttö kuvista"], ["CHECKLIST", "Tehtävälistan ehdotus"],
  ["WORK_DESCRIPTION", "Työn kuvaus asiakkaalle"], ["QUOTE_FROM_REQUEST", "Tarjous tarjouspyynnöstä"], ["INVOICE_CHECK", "Laskun tarkistus"],
  ["JOB_INSIGHT", "Työn tilannekatsaus"], ["COMPLAINT_TRIAGE", "Reklamaation käsittely"], ["SUPPLIER_INVOICE", "Ostolaskun luku"],
];

type DemoAiRun = { id: number; feature: string; projectId: number | null; createdAt: string; decision: string | null; costEur: number };

export function aiRequest(db: DemoDb, method: string, path: string, body: unknown, nextId: () => number, fail: Fail): { handled: boolean; result?: unknown } {
  if (!path.startsWith("/ai/")) return { handled: false };
  const runs = ((db as DemoDb & { aiRuns?: DemoAiRun[] }).aiRuns ??= []);
  const input = (body ?? {}) as Record<string, unknown>;

  if (method === "GET" && path === "/ai/status") {
    const used = runs.reduce((sum, run) => sum + run.costEur, 0);
    return { handled: true, result: { available: true, reason: null, usedEur: Math.round(used * 100) / 100, limitEur: 20, runsThisMonth: runs.length,
      features: FEATURES.map(([key, label]) => ({ key, label, enabled: true })) } };
  }
  if (method === "GET" && path.startsWith("/ai/runs")) {
    const label = new Map(FEATURES);
    return { handled: true, result: [...runs].reverse().map((run) => ({ id: run.id, featureLabel: label.get(run.feature) ?? run.feature, projectId: run.projectId,
      userName: "Demo Käyttäjä", model: "claude-opus-5-5", status: "OK", error: null, costEur: run.costEur, durationMs: 9000, decision: run.decision,
      decidedBy: run.decision ? "Demo Käyttäjä" : null, createdAt: run.createdAt })) };
  }
  const decision = path.match(/^\/ai\/runs\/(\d+)\/decision$/);
  if (method === "POST" && decision) {
    const run = runs.find((item) => item.id === Number(decision[1])) ?? fail("Luonnosta ei löydy.", 404);
    run.decision = String(input.decision ?? "ACCEPTED");
    return { handled: true, result: undefined };
  }
  const feature = path.match(/^\/ai\/([a-z-]+)$/);
  if (method !== "POST" || !feature) return { handled: false };
  const key = feature[1].toUpperCase().replace(/-/g, "_");
  const projectId = input.projectId ? Number(input.projectId) : null;
  const params = typeof input.params === "string" ? (JSON.parse(input.params) as Record<string, unknown>) : {};
  const notes = typeof input.notes === "string" ? input.notes : "";
  const { draft, links } = sample(db, key, projectId, params, notes, fail);
  const run: DemoAiRun = { id: nextId(), feature: key, projectId, createdAt: new Date().toISOString(), decision: null, costEur: 0.02 + Math.round(Math.random() * 3) / 100 };
  runs.push(run);
  return { handled: true, result: { runId: run.id, feature: key, draft, links, model: "claude-opus-5-5", costEur: run.costEur } };
}

function sample(db: DemoDb, key: string, projectId: number | null, params: Record<string, unknown>, notes: string, fail: Fail):
  { draft: Record<string, unknown>; links: Record<string, unknown> } {
  const job = projectId == null ? null : db.projects.find((project) => project.id === projectId) ?? fail("Työtä ei löydy.", 404);
  const hub = db.jobHub;
  const name = job?.name ?? "työ";
  switch (key) {
    case "JOB_REPORT": {
      const said = notes.trim() ? `${notes.trim().charAt(0).toUpperCase()}${notes.trim().slice(1)}${/[.!?]$/.test(notes.trim()) ? "" : "."}` : `Jatkettiin kohteen ${name} töitä suunnitelman mukaan.`;
      return { draft: { workDone: `${said}\nTyömaa siivottiin ja jätteet vietiin lavalle.`, deviations: "Yksi venttiili vuoti kiristyksen jälkeen; vaihdetaan seuraavalla käynnillä.",
        weather: "", workers: "", followUps: ["Tilaa vaihtoventtiili DN15", "Sovi asiakkaan kanssa seuraava käynti"],
        customerSummary: `Kohteessa ${name} tehtiin tänään sovitut työt. Yksi venttiili vaihdetaan vielä seuraavalla käynnillä.`, missingInfo: ["Sää", "Paikalla olleet henkilöt"] }, links: {} };
    }
    case "CHECKLIST":
      return { draft: { tasks: [
        { title: "Tarkista lähtötilanne ja kuvaa kohde ennen töitä", why: "Dokumentointi suojaa reklamaatioilta." },
        { title: "Varmista sulut ja tyhjennä linja", why: "Työturvallisuus ja vesivahinkojen välttäminen." },
        { title: "Tee painekoe ja kirjaa tulos lomakkeelle", why: "Vaaditaan ennen luovutusta." },
        { title: "Siivoa työmaa ja vie jätteet", why: "Kuuluu urakkaan." },
        { title: "Luovuta työ asiakkaalle ja pyydä kuittaus", why: "Valmistumispäivä ja takuun alku." },
      ] }, links: {} };
    case "WORK_DESCRIPTION":
      return { draft: { text: `Kohteessa ${name} tehtiin sovitut asennustyöt. Työhön sisältyivät purku, uusien osien asennus, painekoe ja käyttöönotto. Työmaa siivottiin ja jätteet toimitettiin asianmukaisesti. Laitteiden käyttöohjeet luovutettiin asiakkaalle.` }, links: {} };
    case "JOB_INSIGHT":
      return { draft: { summary: `${name} on edennyt aikataulussa. Pääosa töistä on tehty ja materiaalit on toimitettu.`,
        nextStep: "Sovi luovutus ja pyydä asiakkaalta kuittaus.",
        profitability: { state: "watch", explanation: "Materiaalikustannukset ovat noin 12 % budjetin yli, mutta tunnit ovat arviossa. Kate on yhä positiivinen." },
        risks: [{ level: "medium", text: "Yksi lisätyö odottaa asiakkaan hyväksyntää." }, { level: "low", text: "Painekoelomake on vielä kesken." }] }, links: {} };
    case "INVOICE_CHECK":
      return { draft: { summary: "Laskuttamattomat tunnit ja materiaalit vastaavat päiväkirjaa yhtä poikkeusta lukuun ottamatta.", readyToInvoice: false,
        findings: [{ severity: "warning", title: "Päiväkirjan työ ilman tunteja", detail: "Päiväkirjassa mainitaan lisäkaivon asennus, mutta sille ei ole kirjattu tunteja." },
          { severity: "info", title: "Materiaalit kunnossa", detail: "Kaikki kirjatut materiaalit ovat laskuttamatta ja hinnoiteltu." }],
        suggestedLines: [{ description: "Lisäkaivon asennus", quantity: 2, unit: "h", unitPrice: 62, reason: "Mainittu päiväkirjassa, ei tunteja eikä lisätyötä." }],
        invoiceText: `Kohteen ${name} asennustyöt sekä niihin kuuluneet materiaalit sopimuksen mukaisesti.` }, links: {} };
    case "COMPLAINT_TRIAGE": {
      const complaint = hub?.complaints.find((item) => item.id === Number(params.complaintId));
      return { draft: { category: "workmanship", urgency: "high", likelyCause: `Todennäköisesti liitos on löystynyt (${complaint?.title ?? "ilmoitettu vika"}).`,
        warrantyAssessment: "Työ valmistui alle kaksi vuotta sitten, joten asia kuuluu todennäköisesti takuuseen.",
        suggestedActions: ["Soita asiakkaalle tänään ja sovi käynti", "Ota mukaan vaihtotiivisteet", "Kuvaa korjaus ja kirjaa se reklamaatioon"],
        customerReply: "Hei, kiitos ilmoituksesta. Olemme pahoillamme haitasta. Asentajamme tulee tarkastamaan vian mahdollisimman pian ja olemme teihin yhteydessä tänään käyntiajan sopimiseksi. Ystävällisin terveisin" }, links: {} };
    }
    case "FORM_FILL": {
      const form = hub?.forms?.find((item) => item.id === Number(params.formId));
      const values: Record<string, unknown> = {};
      const rows: Record<string, unknown>[] = [];
      for (const field of form?.fields ?? []) {
        if (field.type === "number" && rows.length < 4) { values[field.key] = 10.5; rows.push({ key: field.key, value: "10.5", confidence: "high", note: `Kuva 1, ${field.label}` }); }
        if (field.type === "yesno" && rows.length < 5) { values[field.key] = field.key === "leaks" ? false : true; rows.push({ key: field.key, value: values[field.key] ? "yes" : "no", confidence: "low", note: field.label }); }
      }
      return { draft: { values: rows, warnings: ["Tarkista mittarin lukema: kuva oli osin heijastava."] }, links: { values } };
    }
    case "QUOTE_FROM_REQUEST": {
      const customer = db.customers[0];
      const material = db.materials[0];
      return { draft: { customerName: customer?.name ?? "As Oy Esimerkki", customerContact: "", siteAddress: "", matchedCustomer: customer?.name ?? "",
        title: "Kylpyhuoneen lattiakaivon vaihto", description: notes.slice(0, 300) || "Asiakas pyytää tarjousta vanhan lattiakaivon vaihdosta.",
        source: /urakkamaailma/i.test(notes) ? "Urakkamaailma" : "Sähköposti", workType: db.workTypes[0]?.name ?? "", laborHours: 6,
        hoursReasoning: "Purku, kaivon vaihto, vesieristyksen paikkaus ja laatoitus noin päivän työ.",
        rows: material ? [{ material: material.name, inCatalogue: true, quantity: 1, unit: "kpl", note: "" }] : [],
        quoteText: "Tarjoukseen sisältyy vanhan lattiakaivon purku, uuden kaivon asennus, vesieristyksen paikkaus kaivon ympäriltä sekä laattojen uusiminen kaivon kohdalta. Tarjous ei sisällä laajempaa lattian uusimista.",
        questions: ["Minkä ikäinen kylpyhuone on?", "Onko laattoja varalla?"] }, links: { customerId: customer?.id ?? null, rows: [] } };
    }
    case "SUPPLIER_INVOICE": {
      const order = hub?.orders?.find((item) => item.status === "SENT" || item.status === "CONFIRMED" || item.status === "RECEIVED");
      const lines = order?.lines.map((line) => ({ description: line.description, quantity: line.quantity, unit: line.unit ?? "kpl", unitPrice: line.unitPrice ?? 0,
        total: Math.round((line.unitPrice ?? 0) * line.quantity * 100) / 100 })) ?? [{ description: "Palloventtiili DN20", quantity: 4, unit: "kpl", unitPrice: 18.5, total: 74 }];
      const net = Math.round(lines.reduce((sum, line) => sum + line.total, 0) * 100) / 100;
      const today = new Date().toISOString().slice(0, 10);
      return { draft: { supplierName: order?.supplierName ?? "LVI-Tukku Oy", supplierBusinessId: "1234567-8", invoiceNumber: `${Math.floor(50000 + Math.random() * 9999)}`,
        invoiceDate: today, dueDate: new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10), netAmount: net, vatAmount: Math.round(net * 25.5) / 100,
        reverseCharge: false, purchaseOrderNumber: order?.number ?? "", projectCode: "", lines, warnings: [] },
        links: { purchaseOrderId: order?.id ?? null, projectId: order?.projectId ?? null, orderDifferences: [] } };
    }
    default:
      return fail("Toimintoa ei löydy.", 404);
  }
}
