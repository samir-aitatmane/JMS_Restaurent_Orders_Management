package com.restaurant.orders.model;

import java.util.Objects;

public record OrderLine(MenuItem item, int quantity) {

    public OrderLine {
        Objects.requireNonNull(item, "article manquant");
        if (quantity < 1) {
            throw new IllegalArgumentException("La quantité doit être d'au moins 1");
        }
    }

    @Override
    public String toString() {
        return quantity + " x " + item.label();
    }
}
