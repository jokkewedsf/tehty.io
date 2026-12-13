import { test } from "node:test";
import assert from "node:assert/strict";
import { isOwner, isReadOnly, normalizeRole, seesOfficeData } from "./roles";

test("roles from before the four-role model map to their new names", () => {
  assert.equal(normalizeRole("ADMIN"), "OWNER");
  assert.equal(normalizeRole("FIELD_WORKER"), "TECHNICIAN");
  assert.equal(normalizeRole("OFFICE"), "OFFICE");
  assert.equal(normalizeRole("something else"), "TECHNICIAN");
});

test("who sees office data, who owns the account", () => {
  assert.equal(seesOfficeData("OWNER"), true);
  assert.equal(seesOfficeData("OFFICE"), true);
  assert.equal(seesOfficeData("READ_ONLY"), true);
  assert.equal(seesOfficeData("TECHNICIAN"), false);
  assert.equal(isOwner("ADMIN"), true);
  assert.equal(isOwner("OFFICE"), false);
  assert.equal(isReadOnly("READ_ONLY"), true);
});
