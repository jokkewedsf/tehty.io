import { test } from "node:test";
import assert from "node:assert/strict";
import { visibleGroups, type Section } from "./navigation";

const office: Section[] = ["Tarjoukset", "Laskut", "Ostolaskut", "Raportit"];

test("company users see at most six menu groups", () => {
  const owner = visibleGroups((section) => section !== "Ylläpito");
  assert.equal(owner.length, 6);
  const technician = visibleGroups((section) => !office.includes(section) && section !== "Käyttäjät" && section !== "Ylläpito");
  assert.ok(technician.length <= 6);
});

test("a group with one page is labelled by that page", () => {
  const technician = visibleGroups((section) => !office.includes(section) && section !== "Käyttäjät" && section !== "Ylläpito");
  const money = technician.find((group) => group.id === "money");
  assert.deepEqual(money?.sections, ["Tunnit"]);
  assert.equal(money?.label, "section.Tunnit");
});

test("pages a user may not open are left out", () => {
  const technician = visibleGroups((section) => !office.includes(section));
  assert.ok(technician.every((group) => group.sections.every((section) => !office.includes(section))));
});
