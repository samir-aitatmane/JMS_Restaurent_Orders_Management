package com.restaurant.orders.model;

import java.util.Set;

/**
 * Changement de statut diffusé à tous les abonnés.
 *
 * @param station poste à l'origine du changement, ou null quand la commande vient d'être reçue
 */
public record StatusEvent(String orderId, int table, OrderStatus status, Station station,
                          Set<Station> allStations) {
}
