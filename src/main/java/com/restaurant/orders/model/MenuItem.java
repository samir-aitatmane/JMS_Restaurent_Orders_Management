package com.restaurant.orders.model;

import java.math.BigDecimal;

/** Carte du restaurant. Pour ajouter un plat, il suffit d'ajouter une ligne ici. */
public enum MenuItem {
    PIZZA("Pizza margherita", "11.50", Station.CUISINE),
    BURGER("Burger maison", "13.00", Station.CUISINE),
    SALADE("Salade César", "9.50", Station.CUISINE),
    TIRAMISU("Tiramisu", "6.00", Station.CUISINE),
    CAFE("Café", "2.20", Station.BAR),
    JUS("Jus d'orange", "4.00", Station.BAR),
    EAU("Eau minérale", "3.00", Station.BAR);

    private final String label;
    private final BigDecimal price;
    private final Station station;

    MenuItem(String label, String price, Station station) {
        this.label = label;
        this.price = new BigDecimal(price);
        this.station = station;
    }

    public String label() {
        return label;
    }

    public BigDecimal price() {
        return price;
    }

    public Station station() {
        return station;
    }
}
