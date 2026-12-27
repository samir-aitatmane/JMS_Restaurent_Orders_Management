package com.restaurant.orders.service;

import com.restaurant.orders.messaging.JmsConfig;
import com.restaurant.orders.messaging.JsonCodec;
import com.restaurant.orders.model.Order;
import com.restaurant.orders.model.OrderStatus;
import com.restaurant.orders.model.Station;
import com.restaurant.orders.model.StationTicket;
import com.restaurant.orders.model.StatusEvent;
import javax.jms.Connection;
import javax.jms.DeliveryMode;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageProducer;
import javax.jms.Session;

/** Producteur : découpe une commande en bons, un par poste, et les envoie. */
public final class OrderService implements AutoCloseable {

    private final Connection connection;
    private final Session session;
    private final MessageProducer tickets;
    private final MessageProducer statuses;

    public OrderService(String brokerUrl) throws JMSException {
        connection = JmsConfig.connect(brokerUrl);
        session = connection.createSession(true, Session.SESSION_TRANSACTED);
        tickets = session.createProducer(session.createQueue(JmsConfig.TICKETS_QUEUE));
        tickets.setDeliveryMode(DeliveryMode.PERSISTENT);
        statuses = session.createProducer(session.createTopic(JmsConfig.STATUS_TOPIC));
    }

    /** Transaction : soit tous les bons de la commande partent, soit aucun. */
    public synchronized void place(Order order) throws JMSException {
        try {
            statuses.send(session.createTextMessage(JsonCodec.toJson(new StatusEvent(
                    order.id(), order.table(), OrderStatus.RECUE, null, order.stations()))));

            for (Station station : order.stations()) {
                StationTicket ticket = new StationTicket(order.id(), order.table(), station,
                        order.urgent(), order.linesFor(station), order.stations());
                Message message = session.createTextMessage(JsonCodec.toJson(ticket));
                message.setStringProperty(JmsConfig.STATION_PROPERTY, station.name());
                tickets.setPriority(order.urgent()
                        ? JmsConfig.PRIORITY_URGENT : JmsConfig.PRIORITY_NORMAL);
                tickets.send(message);
            }
            session.commit();
        } catch (JMSException | RuntimeException e) {
            session.rollback();
            throw e;
        }
    }

    @Override
    public void close() throws JMSException {
        connection.close();
    }
}
