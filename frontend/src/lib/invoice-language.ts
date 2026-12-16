/** Invoice texts in the customer's language (Laskun kieli on the customer card): Finnish, Swedish or English. */
export type InvoiceLanguage = "fi" | "sv" | "en";

const TEXTS = {
  fi: { invoice: "Lasku", issueDate: "Laskupäivä", dueDate: "Eräpäivä", yourRef: "Viitteenne", reference: "Viitenumero", total: "Yhteensä", vat: "ALV 25,5 %",
    reverse: "ALV 0 % – rakentamispalvelujen käännetty verovelvollisuus (AVL 8 c §)", lateInterest: "Viivästyskorko", noAccount: "Tilinumero puuttuu",
    draft: "LUONNOS – laskunumero ja viitenumero annetaan, kun lasku on valmis.", labour: "Työ, veroton", materials: "Materiaalit, veroton", discount: "ale",
    net: (days: string) => `${days} pv netto` },
  sv: { invoice: "Faktura", issueDate: "Fakturadatum", dueDate: "Förfallodag", yourRef: "Er referens", reference: "Referensnummer", total: "Totalt", vat: "Moms 25,5 %",
    reverse: "Moms 0 % – omvänd skattskyldighet för byggtjänster (MomsL 8 c §)", lateInterest: "Dröjsmålsränta", noAccount: "Kontonummer saknas",
    draft: "UTKAST – fakturanummer och referensnummer ges när fakturan är klar.", labour: "Arbete, exkl. moms", materials: "Material, exkl. moms", discount: "rabatt",
    net: (days: string) => `${days} dagar netto` },
  en: { invoice: "Invoice", issueDate: "Invoice date", dueDate: "Due date", yourRef: "Your reference", reference: "Reference number", total: "Total", vat: "VAT 25.5%",
    reverse: "VAT 0% – reverse charge on construction services (Finnish VAT Act 8 c §)", lateInterest: "Late payment interest", noAccount: "Account number missing",
    draft: "DRAFT – the invoice and reference numbers are given when the invoice is finished.", labour: "Work, excl. VAT", materials: "Materials, excl. VAT", discount: "discount",
    net: (days: string) => `${days} days net` },
};

export function invoiceTexts(language: string | null | undefined) {
  return TEXTS[(language === "sv" || language === "en" ? language : "fi") as InvoiceLanguage];
}

/** "14 pv netto" in the invoice's language; other terms are left as written. */
export function paymentTermsIn(language: string | null | undefined, terms: string): string {
  const match = /^(\d+)\s*pv netto$/i.exec(terms.trim());
  return match ? invoiceTexts(language).net(match[1]) : terms;
}

export const LANGUAGE_NAMES: Record<string, string> = { fi: "suomi", sv: "ruotsi", en: "englanti" };
export const DELIVERY_NAMES: Record<string, string> = { EMAIL: "Sähköposti", EINVOICE: "Verkkolasku", PAPER: "Paperilasku" };
