package com.restaurant.orders.web;

import com.restaurant.orders.messaging.EmbeddedBroker;
import com.restaurant.orders.messaging.JsonCodec;
import com.restaurant.orders.model.MenuItem;
import com.restaurant.orders.model.Order;
import com.restaurant.orders.model.OrderLine;
import com.restaurant.orders.model.OrderStatus;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StatusEvent;
import com.restaurant.orders.service.OrderService;
import com.restaurant.orders.service.OrderTracker;
import com.restaurant.orders.service.StationWorker;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.jms.JMSException;

/**
 * Interface web : démarre le broker, les deux postes et un petit serveur HTTP.
 * La page envoie les commandes et relit leur état ; tout le reste passe par JMS.
 */
public final class WebServer implements AutoCloseable {

    private static final String BROKER_URL = "vm://restaurant?create=false";

    /** Pages et feuille de style : adresse demandée, puis fichier du dossier resources/web. */
    private static final Map<String, String> FILES = Map.of(
            "/", "index.html",
            "/commandes", "commandes.html",
            "/documentation", "documentation.html",
            "/style.css", "style.css");

    private final HttpServer http;
    private final EmbeddedBroker broker;
    private final OrderTracker tracker;
    private final Map<Station, Long> preparationMillis;
    private final Map<Station, StationWorker> workers = new EnumMap<>(Station.class);
    private final OrderService orders;
    /** Commandes affichées et postes en marche, protégés par le verrou « board ». */
    private final Map<String, OrderView> board = new LinkedHashMap<>();
    private final Set<Station> running = EnumSet.noneOf(Station.class);

    record StationRequest(boolean running) {
    }

    record StationView(boolean running, long preparationMillis) {
    }

    record StateView(List<OrderView> orders, Map<Station, StationView> stations) {
    }

    record OrderRequest(int table, boolean urgent, List<OrderLine> lines) {
    }

    record MenuEntry(String code, String label, BigDecimal price, Station station) {
    }

    record LineView(String label, int quantity, Station station) {
    }

    record OrderView(String id, int table, boolean urgent, BigDecimal total, long placedAt,
                     List<LineView> lines, Map<Station, OrderStatus> stations) {
    }

    public WebServer(int port, long kitchenMillis, long barMillis) throws Exception {
        // Le port est réservé en premier : s'il est déjà pris, rien d'autre n'est démarré.
        // Adresse locale uniquement : la page n'est pas visible depuis le réseau.
        http = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        broker = new EmbeddedBroker("vm://restaurant", false);
        tracker = new OrderTracker(BROKER_URL, this::onStatus, event -> { });
        preparationMillis = Map.of(Station.CUISINE, kitchenMillis, Station.BAR, barMillis);
        for (Station station : Station.values()) {
            setRunning(station, true);
        }
        orders = new OrderService(BROKER_URL);

        http.createContext("/", this::handle);
        http.start();
    }

    public int port() {
        return http.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            String route = exchange.getRequestMethod() + " " + path;
            try {
                if (exchange.getRequestMethod().equals("GET") && FILES.containsKey(path)) {
                    sendFile(exchange, FILES.get(path));
                } else if (route.equals("GET /api/state")) {
                    send(exchange, 200, state());
                } else if (route.startsWith("PUT /api/stations/")) {
                    Station station = Station.valueOf(path.substring("/api/stations/".length()));
                    setRunning(station, readJson(exchange, StationRequest.class).running());
                    send(exchange, 200, Map.of());
                } else if (route.equals("GET /api/menu")) {
                    send(exchange, 200, menu());
                } else if (route.equals("GET /api/orders")) {
                    send(exchange, 200, snapshot());
                } else if (route.equals("POST /api/orders")) {
                    send(exchange, 201, Map.of("id", place(readOrder(exchange))));
                } else if (route.startsWith("DELETE /api/orders/")) {
                    markServed(route.substring("DELETE /api/orders/".length()));
                    send(exchange, 200, Map.of());
                } else {
                    send(exchange, 404, Map.of("error", "Page inconnue"));
                }
            } catch (IllegalArgumentException e) {
                send(exchange, 400, Map.of("error", "Demande invalide"));
            } catch (JMSException e) {
                System.err.println("[WEB] Envoi impossible : " + e.getMessage());
                send(exchange, 500, Map.of("error", "Le broker n'a pas répondu"));
            }
        }
    }

    private static Order readOrder(HttpExchange exchange) throws IOException {
        OrderRequest request = readJson(exchange, OrderRequest.class);
        return Order.create(request.table(), request.urgent(), request.lines());
    }

    private static <T> T readJson(HttpExchange exchange, Class<T> type) throws IOException {
        // Un autre site ouvert dans le navigateur ne peut pas envoyer ce type sans autorisation
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.startsWith("application/json")) {
            throw new IllegalArgumentException("JSON attendu");
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        T value = JsonCodec.fromJson(body, type);
        if (value == null) {
            throw new IllegalArgumentException("Demande vide");
        }
        return value;
    }

    /** Démarre ou arrête un poste. Un bon inachevé est remis dans la file par le broker. */
    private void setRunning(Station station, boolean start) throws JMSException {
        synchronized (workers) {
            if (start == workers.containsKey(station)) {
                return;
            }
            if (start) {
                synchronized (board) {
                    running.add(station);
                }
                workers.put(station, new StationWorker(
                        BROKER_URL, station, preparationMillis.get(station)));
            } else {
                synchronized (board) {
                    running.remove(station);
                    board.values().forEach(view -> view.stations().replace(
                            station, OrderStatus.EN_PREPARATION, OrderStatus.RECUE));
                }
                workers.remove(station).close();
            }
        }
    }

    /** La commande est affichée avant l'envoi, car les statuts peuvent revenir très vite. */
    private String place(Order order) throws JMSException {
        Map<Station, OrderStatus> stations = new EnumMap<>(Station.class);
        order.stations().forEach(station -> stations.put(station, OrderStatus.RECUE));
        List<LineView> lines = order.lines().stream().map(line -> new LineView(
                line.item().label(), line.quantity(), line.item().station())).toList();
        synchronized (board) {
            board.put(order.id(), new OrderView(order.id(), order.table(), order.urgent(),
                    order.total(), System.currentTimeMillis(), lines, stations));
        }
        try {
            orders.place(order);
        } catch (JMSException | RuntimeException e) {
            markServed(order.id());
            throw e;
        }
        return order.id();
    }

    private void onStatus(StatusEvent event) {
        synchronized (board) {
            OrderView view = board.get(event.orderId());
            if (view == null || event.station() == null
                    || view.stations().get(event.station()) == OrderStatus.PRETE) {
                return;
            }
            // Un poste qui vient d'être arrêté a pu annoncer un début de préparation juste avant
            if (event.status() == OrderStatus.PRETE || running.contains(event.station())) {
                view.stations().put(event.station(), event.status());
            }
        }
    }

    private void markServed(String orderId) {
        synchronized (board) {
            board.remove(orderId);
        }
    }

    /** Conversion en JSON sous verrou, pour ne pas lire une commande en cours de modification. */
    private String snapshot() {
        synchronized (board) {
            return JsonCodec.toJson(new ArrayList<>(board.values()));
        }
    }

    private String state() {
        synchronized (board) {
            Map<Station, StationView> stations = new EnumMap<>(Station.class);
            preparationMillis.forEach((station, millis) -> stations.put(
                    station, new StationView(running.contains(station), millis)));
            return JsonCodec.toJson(new StateView(new ArrayList<>(board.values()), stations));
        }
    }

    private static List<MenuEntry> menu() {
        return Arrays.stream(MenuItem.values()).map(item -> new MenuEntry(
                item.name(), item.label(), item.price(), item.station())).toList();
    }

    private static void sendFile(HttpExchange exchange, String name) throws IOException {
        try (InputStream file = WebServer.class.getResourceAsStream("/web/" + name)) {
            if (file == null) {
                throw new IOException("web/" + name + " introuvable");
            }
            String type = name.endsWith(".css") ? "text/css" : "text/html";
            write(exchange, 200, type + "; charset=utf-8", file.readAllBytes());
        }
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        String json = body instanceof String text ? text : JsonCodec.toJson(body);
        write(exchange, status, "application/json; charset=utf-8",
                json.getBytes(StandardCharsets.UTF_8));
    }

    private static void write(HttpExchange exchange, int status, String type, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    @Override
    public void close() throws Exception {
        http.stop(0);
        orders.close();
        synchronized (workers) {
            for (StationWorker worker : workers.values()) {
                worker.close();
            }
        }
        tracker.close();
        broker.close();
    }
}
