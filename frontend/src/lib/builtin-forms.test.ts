import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { BUILTIN_FORMS } from "./builtin-forms";

test("the browser demo has the same built-in forms as the server", () => {
  const dir = join(process.cwd(), "..", "src", "main", "resources", "form-templates");
  const files = readdirSync(dir).filter((file) => file.endsWith(".json"));
  assert.equal(BUILTIN_FORMS.length, files.length, "run node scripts/sync-form-templates.mjs");
  for (const file of files) {
    const data = JSON.parse(readFileSync(join(dir, file), "utf8"));
    const copy = BUILTIN_FORMS.find((template) => template.key === `builtin:${data.key}`);
    assert.ok(copy, `${data.key} is missing: run node scripts/sync-form-templates.mjs`);
    assert.deepEqual(copy.fields.map((field) => [field.key, field.type, field.label, field.required]),
      data.fields.map((field: { key: string; type: string; label: string; required?: boolean }) => [field.key, field.type, field.label, Boolean(field.required)]));
  }
});
