package com.restaurant.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.restaurant.orders.web.WebServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebServerTest {

    private final HttpClient client = HttpClient.newHttpClient();
    private WebServer server;

    @BeforeEach
    void start() throws Exception {
        server = new WebServer(0, 10, 10);
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    @Test
    void commandePasseeDepuisLeWebPuisServie() throws Exception {
        HttpResponse<String> created = post("application/json",
                "{\"table\":4,\"urgent\":true,\"lines\":["
                        + "{\"item\":\"PIZZA\",\"quantity\":2},{\"item\":\"JUS\",\"quantity\":1}]}");
        assertEquals(201, created.statusCode());
        String id = created.body().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        String ready = "\"stations\":{\"CUISINE\":\"PRETE\",\"BAR\":\"PRETE\"}";
        String board = "";
        for (int i = 0; i < 100 && !board.contains(ready); i++) {
            Thread.sleep(50);
            board = send(request("/api/orders").GET()).body();
        }
        assertTrue(board.contains(ready), board);
        assertTrue(board.contains("\"total\":27.00"), board);

        send(request("/api/orders/" + id).DELETE());
        assertEquals("[]", send(request("/api/orders").GET()).body());
    }

    @Test
    void bonConserveMemeApresPlusieursPannesDuPoste() throws Exception {
        server.close();
        server = new WebServer(0, 400, 10);
        post("application/json", "{\"table\":8,\"lines\":[{\"item\":\"PIZZA\",\"quantity\":1}]}");
        for (int i = 0; i < 5; i++) {
            awaitState("\"CUISINE\":\"EN_PREPARATION\"");
            kitchen(false);
            awaitState("\"CUISINE\":\"RECUE\"");
            kitchen(true);
        }
        awaitState("\"CUISINE\":\"PRETE\"");
    }

    private void kitchen(boolean running) throws Exception {
        assertEquals(200, send(request("/api/stations/CUISINE")
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"running\":" + running + "}")))
                .statusCode());
    }

    private void awaitState(String expected) throws Exception {
        String state = "";
        for (int i = 0; i < 250 && !state.contains(expected); i++) {
            Thread.sleep(20);
            state = send(request("/api/state").GET()).body();
        }
        assertTrue(state.contains(expected), state);
    }

    @Test
    void refuseLesCommandesInvalides() throws Exception {
        assertEquals(400, post("application/json", "{\"table\":1,\"lines\":[]}").statusCode());
        assertEquals(400, post("application/json", "{\"table\":0}").statusCode());
        assertEquals(400, post("application/json", "null").statusCode());
        assertEquals(400, post("text/plain", "{}").statusCode());
        assertEquals("[]", send(request("/api/orders").GET()).body());
    }

    @Test
    void afficheLaPageEtLeMenu() throws Exception {
        assertTrue(send(request("/commandes").GET()).body().contains("Nouvelle commande"));
        assertTrue(send(request("/").GET()).body().contains("Simulation"));
        assertTrue(send(request("/documentation").GET()).body().contains("Glossaire"));
        assertEquals(200, send(request("/style.css").GET()).statusCode());
        assertTrue(send(request("/api/menu").GET()).body().contains("Pizza margherita"));
        assertEquals(404, send(request("/inconnu").GET()).statusCode());
    }

    private HttpResponse<String> post(String type, String body) throws Exception {
        return send(request("/api/orders").header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + path));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
