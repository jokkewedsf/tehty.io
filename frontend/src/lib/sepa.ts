/**
 * Paying purchase invoices in the browser demo: the same checks and the same SEPA credit transfer
 * file (ISO 20022 pain.001.001.03) as the server's PurchasePayments.
 */

function mod97(rearranged: string): boolean {
  const digits = [...rearranged].map((c) => (/[A-Z]/.test(c) ? String(c.charCodeAt(0) - 55) : c)).join("");
  return BigInt(digits) % BigInt(97) === BigInt(1);
}

/** Any SEPA IBAN without spaces; null when empty; throws when it does not pass mod 97. */
export function cleanIban(value: string | null | undefined): string | null {
  if (!value || !value.trim()) return null;
  const iban = value.replace(/\s/g, "").toUpperCase();
  if (!/^[A-Z]{2}\d{2}[A-Z0-9]{11,30}$/.test(iban) || !mod97(iban.slice(4) + iban.slice(0, 4))) throw new Error("Toimittajan tilinumero (IBAN) ei kelpaa.");
  return iban;
}

export function cleanBic(value: string | null | undefined): string | null {
  if (!value || !value.trim()) return null;
  const bic = value.replace(/\s/g, "").toUpperCase();
  if (!/^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$/.test(bic)) throw new Error("BIC ei kelpaa.");
  return bic;
}

/** A Finnish reference number (check digit with weights 7, 3, 1) or an RF creditor reference. */
export function cleanReference(value: string | null | undefined): string | null {
  if (!value || !value.trim()) return null;
  const ref = value.replace(/\s/g, "").toUpperCase();
  if (ref.startsWith("RF")) {
    if (/^RF\d{2}[A-Z0-9]{1,21}$/.test(ref) && mod97(ref.slice(4) + ref.slice(0, 4))) return ref;
    throw new Error("RF-viite ei kelpaa.");
  }
  if (!/^\d{4,20}$/.test(ref)) throw new Error("Viitenumero ei kelpaa.");
  const body = ref.slice(0, -1);
  const weights = [7, 3, 1];
  let sum = 0;
  for (let i = 0; i < body.length; i++) sum += Number(body[body.length - 1 - i]) * weights[i % 3];
  if ((10 - (sum % 10)) % 10 !== Number(ref.slice(-1))) throw new Error("Viitenumero ei kelpaa.");
  return ref.replace(/^0+(?=\d{4})/, "");
}

export type Payment = { invoiceNumber: string; supplierName: string; iban: string; bic: string | null; reference: string | null; amount: number };

const esc = (value: string) => value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const limit = (value: string, max: number) => value.trim().slice(0, max);

export function pain001(messageId: string, debtor: { name: string; iban: string; bic: string | null }, date: string, payments: Payment[], createdAt: string): string {
  const total = payments.reduce((sum, p) => sum + Math.round(p.amount * 100), 0) / 100;
  const amount = (value: number) => value.toFixed(2);
  const tx = payments.map((p) => [
    "<CdtTrfTxInf>",
    `<PmtId><EndToEndId>${esc(limit(p.invoiceNumber.replace(/[^A-Za-z0-9/-]/g, "") || "LASKU", 35))}</EndToEndId></PmtId>`,
    `<Amt><InstdAmt Ccy="EUR">${amount(p.amount)}</InstdAmt></Amt>`,
    p.bic ? `<CdtrAgt><FinInstnId><BIC>${p.bic}</BIC></FinInstnId></CdtrAgt>` : "",
    `<Cdtr><Nm>${esc(limit(p.supplierName, 70))}</Nm></Cdtr>`,
    `<CdtrAcct><Id><IBAN>${p.iban}</IBAN></Id></CdtrAcct>`,
    p.reference
      ? `<RmtInf><Strd><CdtrRefInf><Tp><CdOrPrtry><Cd>SCOR</Cd></CdOrPrtry></Tp><Ref>${p.reference}</Ref></CdtrRefInf></Strd></RmtInf>`
      : `<RmtInf><Ustrd>${esc(limit(`Lasku ${p.invoiceNumber}`, 140))}</Ustrd></RmtInf>`,
    "</CdtTrfTxInf>",
  ].join("")).join("");
  return `<?xml version="1.0" encoding="UTF-8"?><Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.001.001.03"><CstmrCdtTrfInitn>`
    + `<GrpHdr><MsgId>${messageId}</MsgId><CreDtTm>${createdAt}</CreDtTm><NbOfTxs>${payments.length}</NbOfTxs><CtrlSum>${amount(total)}</CtrlSum>`
    + `<InitgPty><Nm>${esc(limit(debtor.name, 70))}</Nm></InitgPty></GrpHdr>`
    + `<PmtInf><PmtInfId>${messageId}-1</PmtInfId><PmtMtd>TRF</PmtMtd><BtchBookg>false</BtchBookg><NbOfTxs>${payments.length}</NbOfTxs><CtrlSum>${amount(total)}</CtrlSum>`
    + `<PmtTpInf><SvcLvl><Cd>SEPA</Cd></SvcLvl></PmtTpInf><ReqdExctnDt>${date}</ReqdExctnDt><Dbtr><Nm>${esc(limit(debtor.name, 70))}</Nm></Dbtr>`
    + `<DbtrAcct><Id><IBAN>${debtor.iban}</IBAN></Id></DbtrAcct>`
    + `<DbtrAgt><FinInstnId>${debtor.bic ? `<BIC>${debtor.bic}</BIC>` : "<Othr><Id>NOTPROVIDED</Id></Othr>"}</FinInstnId></DbtrAgt><ChrgBr>SLEV</ChrgBr>`
    + `${tx}</PmtInf></CstmrCdtTrfInitn></Document>`;
}
