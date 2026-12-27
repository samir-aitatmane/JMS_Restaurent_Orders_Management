package com.restaurant.orders.messaging;

import javax.jms.Connection;
import javax.jms.JMSException;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.RedeliveryPolicy;

/** Noms des destinations et création des connexions, au même endroit pour toute l'application. */
public final class JmsConfig {

    public static final String BROKER_URL =
            System.getProperty("broker.url", "tcp://localhost:61616");

    /** File des bons à préparer : chaque bon est traité par un seul poste. */
    public static final String TICKETS_QUEUE = "restaurant.bons";

    /** Sujet des statuts : chaque événement est reçu par tous les abonnés. */
    public static final String STATUS_TOPIC = "restaurant.statuts";

    /** File où ActiveMQ range les messages impossibles à traiter. */
    public static final String DEAD_LETTER_QUEUE = "ActiveMQ.DLQ";

    /** Propriété JMS utilisée par les sélecteurs des postes. */
    public static final String STATION_PROPERTY = "poste";

    public static final int PRIORITY_NORMAL = 4;
    public static final int PRIORITY_URGENT = 9;

    private JmsConfig() {
    }

    public static Connection connect(String brokerUrl) throws JMSException {
        ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory(brokerUrl);

        // Aucun bon réservé à l'avance : un bon urgent passe ainsi devant tous ceux qui attendent
        factory.getPrefetchPolicy().setQueuePrefetch(0);

        // Deux nouvelles tentatives, puis le message part dans la file des erreurs
        RedeliveryPolicy redelivery = new RedeliveryPolicy();
        redelivery.setMaximumRedeliveries(2);
        redelivery.setInitialRedeliveryDelay(200);
        redelivery.setRedeliveryDelay(200);
        // Un poste arrêté en pleine préparation ne compte pas comme un échec du bon
        redelivery.setPreDispatchCheck(false);
        factory.setRedeliveryPolicy(redelivery);

        return factory.createConnection();
    }
}
