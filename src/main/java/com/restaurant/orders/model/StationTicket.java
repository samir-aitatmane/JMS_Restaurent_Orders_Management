package com.restaurant.orders.model;

import java.util.List;
import java.util.Set;

/**
 * Bon envoyé à un poste : seulement les articles qui le concernent.
 *
 * @param allStations tous les postes concernés par la commande, pour savoir quand elle est complète
 */
public record StationTicket(String orderId, int table, Station station, boolean urgent,
                            List<OrderLine> lines, Set<Station> allStations) {
}
