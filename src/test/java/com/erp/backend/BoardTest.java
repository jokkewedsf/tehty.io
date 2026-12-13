package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Work boards: templates, card ordering, who may change what, and company isolation. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class BoardTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void templateCardsAndMoves() throws Exception {
        String owner = signUp();
        JsonNode board = json(call(HttpMethod.POST, "/api/v1/boards", Map.of("template", "TYOT"), owner).andExpect(status().isCreated()));
        assertThat(board.get("name").asText()).isEqualTo("Työt");
        assertThat(names(board.get("columns"))).containsExactly("Uudet pyynnöt", "Tarjottu", "Sovittu", "Työn alla", "Valmis", "Laskutettu");
        long first = board.get("columns").get(0).get("id").asLong();
        long doing = board.get("columns").get(3).get("id").asLong();

        long a = card(owner, first, "A");
        long b = card(owner, first, "B");
        long c = card(owner, first, "C");
        Map<String, Object> full = input("Lämpöpumppu Virtanen");
        full.put("labels", List.of("Kiireellinen", "LVI", "Kiireellinen", " "));
        full.put("dueDate", "2027-01-15");
        full.put("checklist", List.of(Map.of("text", "Tilaa laite", "done", true), Map.of("text", "Asenna", "done", false)));
        JsonNode updated = json(call(HttpMethod.PUT, "/api/v1/board-cards/" + b, full, owner).andExpect(status().isOk()));
        assertThat(updated.get("labels").toString()).isEqualTo("[\"Kiireellinen\",\"LVI\"]");
        assertThat(updated.get("checklist").get(0).get("done").asBoolean()).isTrue();
        assertThat(updated.get("dueDate").asText()).isEqualTo("2027-01-15");

        call(HttpMethod.POST, "/api/v1/board-cards/" + c, null, owner);
        call(HttpMethod.POST, "/api/v1/board-cards/" + c + "/move", Map.of("columnId", first, "index", 0), owner).andExpect(status().isOk());
        assertThat(titles(board(owner, board), 0)).containsExactly("C", "A", "Lämpöpumppu Virtanen");

        call(HttpMethod.POST, "/api/v1/board-cards/" + a + "/move", Map.of("columnId", doing, "index", 5), owner).andExpect(status().isOk());
        JsonNode after = board(owner, board);
        assertThat(titles(after, 0)).containsExactly("C", "Lämpöpumppu Virtanen");
        assertThat(titles(after, 3)).containsExactly("A");
        assertThat(positions(after, 0)).containsExactly(0, 1);

        call(HttpMethod.DELETE, "/api/v1/board-columns/" + doing, null, owner).andExpect(status().isConflict());
        call(HttpMethod.DELETE, "/api/v1/board-cards/" + a, null, owner).andExpect(status().isNoContent());
        call(HttpMethod.DELETE, "/api/v1/board-columns/" + doing, null, owner).andExpect(status().isOk());
        JsonNode summary = json(call(HttpMethod.GET, "/api/v1/boards", null, owner));
        assertThat(summary.get(0).get("cards").asLong()).isEqualTo(2);
    }

    @Test
    void technicianWorksWithCardsButNotTheBoardItself() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode board = json(call(HttpMethod.POST, "/api/v1/boards", Map.of("name", "Huolto " + unique(), "template", "HUOLTO"), owner)
            .andExpect(status().isCreated()));
        long column = board.get("columns").get(0).get("id").asLong();
        long next = board.get("columns").get(1).get("id").asLong();

        call(HttpMethod.POST, "/api/v1/boards", Map.of("template", "TYHJA"), technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/boards/" + board.get("id").asLong() + "/columns", Map.of("name", "Oma"), technician).andExpect(status().isForbidden());

        long own = card(technician, column, "Suodattimen vaihto");
        call(HttpMethod.POST, "/api/v1/board-cards/" + own + "/move", Map.of("columnId", next, "index", 0), technician).andExpect(status().isOk());
        long others = card(owner, column, "Toimiston kortti");
        call(HttpMethod.DELETE, "/api/v1/board-cards/" + others, null, technician).andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/api/v1/board-cards/" + own, null, technician).andExpect(status().isNoContent());
        call(HttpMethod.DELETE, "/api/v1/boards/" + board.get("id").asLong(), null, owner).andExpect(status().isNoContent());
    }

    @Test
    void anotherCompanysBoardsAreInvisible() throws Exception {
        String a = signUp();
        String b = signUp();
        JsonNode board = json(call(HttpMethod.POST, "/api/v1/boards", Map.of("template", "MYYNTI"), a));
        long column = board.get("columns").get(0).get("id").asLong();
        long card = card(a, column, "Salainen liidi");

        call(HttpMethod.GET, "/api/v1/boards/" + board.get("id").asLong(), null, b).andExpect(status().isNotFound());
        call(HttpMethod.POST, "/api/v1/board-columns/" + column + "/cards", input("Tunkeutuja"), b).andExpect(status().isNotFound());
        call(HttpMethod.PUT, "/api/v1/board-cards/" + card, input("Muutettu"), b).andExpect(status().isNotFound());
        assertThat(json(call(HttpMethod.GET, "/api/v1/boards", null, b))).isEmpty();

        // Linking another company's user is refused.
        Map<String, Object> foreign = input("Väärä tekijä");
        foreign.put("assigneeId", 1);
        call(HttpMethod.PUT, "/api/v1/board-cards/" + card, foreign, a).andExpect(status().isBadRequest());
    }

    private long card(String token, long column, String title) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/board-columns/" + column + "/cards", input(title), token)
            .andExpect(status().isCreated())).get("id").asLong();
    }

    private JsonNode board(String token, JsonNode board) throws Exception {
        return json(call(HttpMethod.GET, "/api/v1/boards/" + board.get("id").asLong(), null, token).andExpect(status().isOk()));
    }

    private static Map<String, Object> input(String title) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        return body;
    }

    private static List<String> names(JsonNode columns) {
        List<String> result = new ArrayList<>();
        columns.forEach((column) -> result.add(column.get("name").asText()));
        return result;
    }

    private static List<String> titles(JsonNode board, int column) {
        List<String> result = new ArrayList<>();
        board.get("columns").get(column).get("cards").forEach((card) -> result.add(card.get("title").asText()));
        return result;
    }

    private static List<Integer> positions(JsonNode board, int column) {
        List<Integer> result = new ArrayList<>();
        board.get("columns").get(column).get("cards").forEach((card) -> result.add(card.get("position").asInt()));
        return result;
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Taulu " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "taulu-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
