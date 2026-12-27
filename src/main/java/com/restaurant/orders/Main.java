package com.restaurant.orders;

import com.restaurant.orders.messaging.EmbeddedBroker;
import com.restaurant.orders.messaging.JmsConfig;
import com.restaurant.orders.model.MenuItem;
import com.restaurant.orders.model.Order;
import com.restaurant.orders.model.OrderLine;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StatusEvent;
import com.restaurant.orders.service.OrderService;
import com.restaurant.orders.service.OrderTracker;
import com.restaurant.orders.service.StationWorker;
import com.restaurant.orders.web.WebServer;
import java.net.BindException;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.jms.JMSException;

/** Point d'entrée : le rôle est donné en argument, ou choisi dans un menu. */
public final class Main {

    private static final long PREPARATION_MILLIS = 3000;
    private static final int WEB_PORT = Integer.getInteger("web.port", 8080);

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        Scanner in = new Scanner(System.in);
        String role = args.length > 0 ? args[0] : askRole(in);
        try {
            switch (role.toLowerCase()) {
                case "demo", "1" -> demo();
                case "broker", "2" -> broker(in);
                case "cuisine", "3" -> station(in, Station.CUISINE);
                case "bar", "4" -> station(in, Station.BAR);
                case "salle", "5" -> diningRoom(in);
                case "serveur", "6" -> waiter(in);
                case "web", "7" -> web(in);
                default -> System.out.println(
                        "Rôle inconnu. Choix : demo, broker, cuisine, bar, salle, serveur, web");
            }
        } catch (JMSException e) {
            System.err.println("Problème de connexion au broker " + JmsConfig.BROKER_URL
                    + " : " + e.getMessage());
            System.err.println("Lancez d'abord le rôle « broker » dans un autre terminal.");
        }
    }

    private static String askRole(Scanner in) {
        System.out.print("""
                Gestion des commandes du restaurant
                  1. demo     (tout en une fois, pour voir le résultat)
                  2. broker   (à lancer en premier)
                  3. cuisine
                  4. bar
                  5. salle    (écran de suivi)
                  6. serveur  (prise de commande)
                  7. web      (interface dans le navigateur, tout en une fois)
                Votre choix :\s""");
        return in.hasNextLine() ? in.nextLine().trim() : "";
    }

    /** Broker, postes, suivi et trois commandes dans un seul programme. */
    private static void demo() throws Exception {
        String url = "vm://restaurant?create=false";
        List<Order> orders = List.of(
                Order.create(4, false, List.of(
                        new OrderLine(MenuItem.PIZZA, 2), new OrderLine(MenuItem.JUS, 2))),
                Order.create(7, false, List.of(
                        new OrderLine(MenuItem.BURGER, 1), new OrderLine(MenuItem.EAU, 1))),
                Order.create(2, true, List.of(new OrderLine(MenuItem.SALADE, 1))));
        CountDownLatch served = new CountDownLatch(orders.size());

        try (EmbeddedBroker broker = new EmbeddedBroker("vm://restaurant", false);
             OrderTracker tracker = new OrderTracker(url, Main::printStatus, event -> {
                 printComplete(event);
                 served.countDown();
             });
             StationWorker kitchen = new StationWorker(url, Station.CUISINE, 1500);
             StationWorker bar = new StationWorker(url, Station.BAR, 500);
             OrderService service = new OrderService(url)) {
            for (Order order : orders) {
                System.out.println("[SERVEUR] Table " + order.table() + " : " + order.lines()
                        + (order.urgent() ? " URGENT" : "") + ", total " + order.total() + " EUR");
                service.place(order);
            }
            if (served.await(30, TimeUnit.SECONDS)) {
                System.out.println("Démo terminée : toutes les commandes sont servies.");
            } else {
                System.err.println("Démo interrompue : des commandes n'ont pas abouti.");
            }
        }
    }

    private static void broker(Scanner in) throws Exception {
        try (EmbeddedBroker broker = new EmbeddedBroker(JmsConfig.BROKER_URL, true)) {
            waitForEnter(in, "Broker démarré sur " + JmsConfig.BROKER_URL);
        }
    }

    private static void station(Scanner in, Station station) throws JMSException {
        try (OrderTracker log = new OrderTracker(JmsConfig.BROKER_URL, event -> {
                 if (event.station() == station) {
                     printStatus(event);
                 }
             }, event -> { });
             StationWorker worker =
                     new StationWorker(JmsConfig.BROKER_URL, station, PREPARATION_MILLIS)) {
            waitForEnter(in, "Poste " + station + " en attente de bons");
        }
    }

    private static void diningRoom(Scanner in) throws JMSException {
        try (OrderTracker tracker = new OrderTracker(
                JmsConfig.BROKER_URL, Main::printStatus, Main::printComplete)) {
            waitForEnter(in, "Écran de suivi actif");
        }
    }

    private static void waiter(Scanner in) throws JMSException {
        try (OrderService service = new OrderService(JmsConfig.BROKER_URL)) {
            new WaiterConsole(in, service).run();
        }
    }

    private static void web(Scanner in) throws Exception {
        try (WebServer server = new WebServer(WEB_PORT, 6000, 3000)) {
            waitForEnter(in, "Interface web prête : ouvrez http://localhost:" + server.port());
        } catch (BindException e) {
            System.err.println("Le port " + WEB_PORT + " est déjà utilisé. Fermez l'autre programme"
                    + " ou choisissez un autre port avec -Dweb.port=8081");
        }
    }

    private static void waitForEnter(Scanner in, String message) {
        System.out.println(message + ". Appuyez sur Entrée pour arrêter.");
        if (in.hasNextLine()) {
            in.nextLine();
        }
    }

    private static void printStatus(StatusEvent event) {
        String source = event.station() == null ? "SALLE" : event.station().name();
        System.out.println("[" + source + "] Table " + event.table() + ", commande "
                + event.orderId() + " : " + event.status());
    }

    private static void printComplete(StatusEvent event) {
        System.out.println("[SALLE] >>> Table " + event.table() + ", commande "
                + event.orderId() + " complète : à servir !");
    }
}
