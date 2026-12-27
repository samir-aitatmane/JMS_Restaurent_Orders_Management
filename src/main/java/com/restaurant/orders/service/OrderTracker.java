package com.restaurant.orders.service;

import com.restaurant.orders.messaging.JmsConfig;
import com.restaurant.orders.messaging.JsonCodec;
import com.restaurant.orders.model.OrderStatus;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StatusEvent;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.jms.Connection;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.Session;
import javax.jms.TextMessage;

/** Abonné aux statuts : signale une commande complète quand tous ses postes ont terminé. */
public final class OrderTracker implements AutoCloseable {

    private final Connection connection;
    private final Consumer<StatusEvent> onStatus;
    private final Consumer<StatusEvent> onComplete;
    private final Map<String, Set<Station>> readyStations = new HashMap<>();

    /**
     * @param onStatus   appelé à chaque changement de statut
     * @param onComplete appelé quand la commande entière peut être servie
     */
    public OrderTracker(String brokerUrl, Consumer<StatusEvent> onStatus,
                        Consumer<StatusEvent> onComplete) throws JMSException {
        this.onStatus = onStatus;
        this.onComplete = onComplete;
        connection = JmsConfig.connect(brokerUrl);
        Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
        session.createConsumer(session.createTopic(JmsConfig.STATUS_TOPIC))
                .setMessageListener(this::onMessage);
        connection.start();
    }

    private void onMessage(Message message) {
        try {
            StatusEvent event =
                    JsonCodec.fromJson(((TextMessage) message).getText(), StatusEvent.class);
            onStatus.accept(event);
            if (event.status() == OrderStatus.PRETE) {
                markReady(event);
            }
        } catch (JMSException | RuntimeException e) {
            System.err.println("[SALLE] Statut illisible : " + e.getMessage());
        }
    }

    private void markReady(StatusEvent event) {
        Set<Station> ready = readyStations.computeIfAbsent(
                event.orderId(), id -> EnumSet.noneOf(Station.class));
        ready.add(event.station());
        if (ready.containsAll(event.allStations())) {
            readyStations.remove(event.orderId());
            onComplete.accept(event);
        }
    }

    @Override
    public void close() throws JMSException {
        connection.close();
    }
}
