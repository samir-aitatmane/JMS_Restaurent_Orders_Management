package com.restaurant.orders.service;

import com.restaurant.orders.messaging.JmsConfig;
import com.restaurant.orders.messaging.JsonCodec;
import com.restaurant.orders.model.OrderStatus;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StationTicket;
import com.restaurant.orders.model.StatusEvent;
import javax.jms.Connection;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageConsumer;
import javax.jms.MessageProducer;
import javax.jms.Session;
import javax.jms.TextMessage;
import org.apache.activemq.ActiveMQMessageConsumer;
import org.apache.activemq.RedeliveryPolicy;

/**
 * Consommateur d'un poste (cuisine ou bar).
 * Plusieurs instances du même poste peuvent tourner : elles se partagent les bons.
 */
public final class StationWorker implements AutoCloseable {

    private final Station station;
    private final long preparationMillis;
    private final Connection connection;
    private final Session workSession;
    private final Session statusSession;
    private final MessageConsumer tickets;
    private final MessageProducer statuses;
    private final Thread thread;
    private volatile boolean closing;

    public StationWorker(String brokerUrl, Station station, long preparationMillis)
            throws JMSException {
        this.station = station;
        this.preparationMillis = preparationMillis;
        connection = JmsConfig.connect(brokerUrl);

        // Transaction : si le poste s'arrête en pleine préparation, le bon retourne dans la file
        workSession = connection.createSession(true, Session.SESSION_TRANSACTED);
        // Session à part : le statut EN_PREPARATION doit partir tout de suite, sans attendre le commit
        statusSession = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
        statuses = statusSession.createProducer(
                statusSession.createTopic(JmsConfig.STATUS_TOPIC));

        // Sélecteur : le broker ne livre à ce poste que ses propres bons
        String selector = JmsConfig.STATION_PROPERTY + " = '" + station.name() + "'";
        tickets = workSession.createConsumer(
                workSession.createQueue(JmsConfig.TICKETS_QUEUE), selector);
        connection.start();
        thread = new Thread(this::run, "poste-" + station);
        thread.start();
    }

    /** Demande les bons un par un ; receive() attend qu'il y en ait un. */
    private void run() {
        try {
            Message message;
            while ((message = tickets.receive()) != null) {
                prepare(message);
            }
        } catch (JMSException e) {
            if (!closing) {
                System.err.println("[" + station + "] Erreur JMS : " + e.getMessage());
            }
        }
        if (!closing) {
            System.err.println("[" + station + "] Connexion au broker perdue : relancez le poste.");
        }
    }

    private void prepare(Message message) {
        try {
            StationTicket ticket =
                    JsonCodec.fromJson(((TextMessage) message).getText(), StationTicket.class);
            publish(ticket, OrderStatus.EN_PREPARATION);
            Thread.sleep(preparationMillis);
            publish(ticket, OrderStatus.PRETE);
            workSession.commit();
        } catch (Exception e) {
            if (closing) {
                return; // connexion fermée : le broker remet lui-même le bon dans la file
            }
            System.err.println("[" + station + "] Bon non traité : " + e.getMessage());
            rollback();
        }
    }

    private void publish(StationTicket ticket, OrderStatus status) throws JMSException {
        statuses.send(statusSession.createTextMessage(JsonCodec.toJson(new StatusEvent(
                ticket.orderId(), ticket.table(), status, station, ticket.allStations()))));
    }

    /** Le bon sera représenté, puis envoyé dans la file des erreurs après deux échecs de plus. */
    private void rollback() {
        try {
            workSession.rollback();
        } catch (JMSException e) {
            System.err.println("[" + station + "] Retour en file impossible : " + e.getMessage());
        }
    }

    @Override
    public void close() throws JMSException {
        closing = true;
        // La fermeture annule la transaction en cours. Sans cette ligne, ActiveMQ compterait un
        // échec du bon et l'écarterait dans la file des erreurs après plusieurs arrêts du poste.
        ((ActiveMQMessageConsumer) tickets).getRedeliveryPolicy()
                .setMaximumRedeliveries(RedeliveryPolicy.NO_MAXIMUM_REDELIVERIES);
        connection.close();
        thread.interrupt();
    }
}
