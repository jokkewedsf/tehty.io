package com.erp.backend.ai;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Checks a draft against its JSON schema (the subset the schemas use: object, array, string,
 * number, integer, boolean, enum, required). Structured outputs already enforce the schema; this
 * is a second check so a misbehaving provider can never put an unexpected shape in front of a user.
 */
final class AiSchemaCheck {

    private AiSchemaCheck() {
    }

    static List<String> problems(JsonNode schema, JsonNode value) {
        List<String> problems = new ArrayList<>();
        check(schema, value, "$", problems);
        return problems;
    }

    private static void check(JsonNode schema, JsonNode value, String path, List<String> problems) {
        if (problems.size() > 20) return;
        if (value == null || value.isMissingNode()) {
            problems.add(path + " puuttuu");
            return;
        }
        if (schema.has("enum")) {
            boolean found = false;
            for (JsonNode option : schema.get("enum")) found |= option.equals(value);
            if (!found) problems.add(path + " ei ole sallittu arvo");
            return;
        }
        String type = schema.path("type").asText("");
        switch (type) {
            case "object" -> {
                if (!value.isObject()) { problems.add(path + " ei ole objekti"); return; }
                for (JsonNode required : schema.path("required")) {
                    if (!value.has(required.asText())) problems.add(path + "." + required.asText() + " puuttuu");
                }
                JsonNode properties = schema.path("properties");
                for (Iterator<String> it = value.fieldNames(); it.hasNext(); ) {
                    String name = it.next();
                    if (properties.has(name)) check(properties.get(name), value.get(name), path + "." + name, problems);
                    else problems.add(path + "." + name + " ei kuulu luonnokseen");
                }
            }
            case "array" -> {
                if (!value.isArray()) { problems.add(path + " ei ole lista"); return; }
                int i = 0;
                for (JsonNode item : value) check(schema.path("items"), item, path + "[" + i++ + "]", problems);
            }
            case "string" -> { if (!value.isTextual()) problems.add(path + " ei ole tekstiä"); }
            case "number" -> { if (!value.isNumber()) problems.add(path + " ei ole luku"); }
            case "integer" -> { if (!value.isIntegralNumber()) problems.add(path + " ei ole kokonaisluku"); }
            case "boolean" -> { if (!value.isBoolean()) problems.add(path + " ei ole kyllä/ei"); }
            default -> problems.add(path + ": tuntematon tyyppi skeemassa");
        }
    }
}
