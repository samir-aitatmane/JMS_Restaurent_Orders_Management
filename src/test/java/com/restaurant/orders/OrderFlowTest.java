package com.restaurant.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.restaurant.orders.messaging.EmbeddedBroker;
import com.restaurant.orders.messaging.JmsConfig;
import com.restaurant.orders.model.MenuItem;
import com.restaurant.orders.model.Order;
import com.restaurant.orders.model.OrderLine;
import com.restaurant.orders.model.OrderStatus;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StatusEvent;
import com.restaurant.orders.service.OrderService;
import com.restaurant.orders.service.OrderTracker;
import com.restaurant.orders.service.StationWorker;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.jms.Connection;
import javax.jms.Message;
import javax.jms.Session;
import javax.jms.TextMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderFlowTest {

    private static final String URL = "vm://restaurant?create=false";

    private final BlockingQueue<StatusEvent> statuses = new LinkedBlockingQueue<>();
    private final BlockingQueue<StatusEvent> completed = new LinkedBlockingQueue<>();
    private EmbeddedBroker broker;
    private OrderTracker tracker;

    @BeforeEach
    void start() throws Exception {
        broker = new EmbeddedBroker("vm://restaurant", false);
        tracker = new OrderTracker(URL, statuses::add, completed::add);
    }

    @AfterEach
    void stop() throws Exception {
        tracker.close();
        broker.close();
    }

    @Test
    void commandeCompleteSeulementQuandTousLesPostesOntFini() throws Exception {
        Order order = order(4, false, MenuItem.PIZZA, MenuItem.JUS);
        try (OrderService service = new OrderService(URL);
             StationWorker bar = new StationWorker(URL, Station.BAR, 10)) {
            service.place(order);
            assertNull(completed.poll(500, TimeUnit.MILLISECONDS), "la cuisine n'a pas fini");

            try (StationWorker kitchen = new StationWorker(URL, Station.CUISINE, 10)) {
                StatusEvent event = completed.poll(5, TimeUnit.SECONDS);
                assertNotNull(event);
                assertEquals(order.id(), event.orderId());
            }
        }
    }

    @Test
    void commandeUrgentePasseDevant() throws Exception {
        Order first = order(1, false, MenuItem.PIZZA);
        Order second = order(2, false, MenuItem.BURGER);
        Order urgent = order(3, true, MenuItem.SALADE);
        try (OrderService service = new OrderService(URL)) {
            service.place(first);
            service.place(second);
            service.place(urgent);
        }
        try (StationWorker kitchen = new StationWorker(URL, Station.CUISINE, 10)) {
            assertEquals(3, nextCompletedTable());
            assertEquals(1, nextCompletedTable());
            assertEquals(2, nextCompletedTable());
        }
    }

    @Test
    void bonIllisibleVaDansLaFileDesErreurs() throws Exception {
        Connection connection = JmsConfig.connect(URL);
        try (StationWorker kitchen = new StationWorker(URL, Station.CUISINE, 10)) {
            connection.start();
            Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            Message broken = session.createTextMessage("pas du JSON");
            broken.setStringProperty(JmsConfig.STATION_PROPERTY, Station.CUISINE.name());
            session.createProducer(session.createQueue(JmsConfig.TICKETS_QUEUE)).send(broken);

            Message dead = session.createConsumer(
                    session.createQueue(JmsConfig.DEAD_LETTER_QUEUE)).receive(5000);
            assertNotNull(dead);
            assertEquals("pas du JSON", ((TextMessage) dead).getText());
        } finally {
            connection.close();
        }
    }

    @Test
    void bonReprisSiLePosteSArreteEnPleinePreparation() throws Exception {
        Order order = order(5, false, MenuItem.PIZZA);
        try (OrderService service = new OrderService(URL)) {
            StationWorker slow = new StationWorker(URL, Station.CUISINE, 60_000);
            service.place(order);
            awaitStatus(OrderStatus.EN_PREPARATION);
            slow.close();
        }
        assertNull(completed.poll(200, TimeUnit.MILLISECONDS), "la préparation a été coupée");
        try (StationWorker replacement = new StationWorker(URL, Station.CUISINE, 10)) {
            assertEquals(5, nextCompletedTable());
        }
    }

    @Test
    void calculeLeTotalEtRefuseLesCommandesInvalides() {
        Order order = Order.create(1, false, List.of(
                new OrderLine(MenuItem.PIZZA, 2), new OrderLine(MenuItem.CAFE, 1)));
        assertEquals(new BigDecimal("25.20"), order.total());
        assertThrows(IllegalArgumentException.class, () -> Order.create(1, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new OrderLine(MenuItem.CAFE, 0));
    }

    private static Order order(int table, boolean urgent, MenuItem... items) {
        return Order.create(table, urgent,
                List.of(items).stream().map(item -> new OrderLine(item, 1)).toList());
    }

    private int nextCompletedTable() throws InterruptedException {
        StatusEvent event = completed.poll(5, TimeUnit.SECONDS);
        assertNotNull(event, "aucune commande terminée");
        return event.table();
    }

    private void awaitStatus(OrderStatus expected) throws InterruptedException {
        StatusEvent event;
        do {
            event = statuses.poll(5, TimeUnit.SECONDS);
            assertNotNull(event, "statut " + expected + " jamais reçu");
        } while (event.status() != expected);
    }
}
