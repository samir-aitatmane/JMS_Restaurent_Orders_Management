package com.restaurant.orders.messaging;

import java.io.File;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.policy.PolicyEntry;
import org.apache.activemq.broker.region.policy.PolicyMap;

/** Broker ActiveMQ lancé depuis Java : aucune installation séparée n'est nécessaire. */
public final class EmbeddedBroker implements AutoCloseable {

    private final BrokerService broker = new BrokerService();

    /**
     * @param url        adresse d'écoute, par exemple tcp://localhost:61616
     * @param persistent true pour conserver les bons sur disque après un redémarrage
     */
    public EmbeddedBroker(String url, boolean persistent) throws Exception {
        broker.setBrokerName("restaurant");
        broker.setUseJmx(false);
        broker.setPersistent(persistent);
        if (persistent) {
            broker.setDataDirectoryFile(new File("data"));
        }

        PolicyEntry policy = new PolicyEntry();
        policy.setQueue(">");
        policy.setPrioritizedMessages(true);
        PolicyMap policies = new PolicyMap();
        policies.setDefaultEntry(policy);
        broker.setDestinationPolicy(policies);

        broker.addConnector(url);
        broker.start();
        broker.waitUntilStarted();
    }

    @Override
    public void close() throws Exception {
        broker.stop();
        broker.waitUntilStopped();
    }
}
