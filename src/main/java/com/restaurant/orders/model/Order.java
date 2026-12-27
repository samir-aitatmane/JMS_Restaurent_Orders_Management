package com.restaurant.orders.model;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Commande complète d'une table, telle que saisie par le serveur. */
public record Order(String id, int table, boolean urgent, List<OrderLine> lines) {

    public Order {
        if (table < 1) {
            throw new IllegalArgumentException("Le numéro de table doit être positif");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Une commande doit contenir au moins un article");
        }
        lines = List.copyOf(lines);
    }

    public static Order create(int table, boolean urgent, List<OrderLine> lines) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        return new Order(id, table, urgent, lines);
    }

    /** Postes qui doivent travailler sur cette commande. */
    public Set<Station> stations() {
        Set<Station> stations = EnumSet.noneOf(Station.class);
        lines.forEach(line -> stations.add(line.item().station()));
        return stations;
    }

    public List<OrderLine> linesFor(Station station) {
        return lines.stream().filter(line -> line.item().station() == station).toList();
    }

    public BigDecimal total() {
        return lines.stream()
                .map(line -> line.item().price().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
