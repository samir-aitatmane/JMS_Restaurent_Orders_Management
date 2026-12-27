package com.restaurant.orders;

import com.restaurant.orders.model.MenuItem;
import com.restaurant.orders.model.Order;
import com.restaurant.orders.model.OrderLine;
import com.restaurant.orders.service.OrderService;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import javax.jms.JMSException;

/** Saisie des commandes au clavier. */
final class WaiterConsole {

    private final Scanner in;
    private final OrderService orders;

    WaiterConsole(Scanner in, OrderService orders) {
        this.in = in;
        this.orders = orders;
    }

    void run() throws JMSException {
        while (true) {
            Integer table = readInt("\nNuméro de table (0 pour quitter) : ");
            if (table == null || table == 0) {
                return;
            }
            if (table < 0) {
                System.out.println("Le numéro de table doit être positif.");
                continue;
            }
            List<OrderLine> lines = readLines();
            if (lines.isEmpty()) {
                System.out.println("Commande annulée : aucun article.");
                continue;
            }
            System.out.print("Commande urgente ? (o/n) : ");
            boolean urgent = in.hasNextLine() && in.nextLine().trim().equalsIgnoreCase("o");

            Order order = Order.create(table, urgent, lines);
            orders.place(order);
            System.out.println("Commande " + order.id() + " envoyée, total " + order.total() + " EUR");
        }
    }

    private List<OrderLine> readLines() {
        MenuItem[] menu = MenuItem.values();
        for (int i = 0; i < menu.length; i++) {
            System.out.printf("  %d. %-18s %6s EUR%n", i + 1, menu[i].label(), menu[i].price());
        }
        List<OrderLine> lines = new ArrayList<>();
        while (true) {
            Integer choice = readInt("Article (0 pour terminer) : ");
            if (choice == null || choice == 0) {
                return lines;
            }
            if (choice < 1 || choice > menu.length) {
                System.out.println("Choix inconnu.");
                continue;
            }
            Integer quantity = readInt("Quantité : ");
            if (quantity == null) {
                return lines;
            }
            if (quantity < 1) {
                System.out.println("La quantité doit être d'au moins 1.");
                continue;
            }
            lines.add(new OrderLine(menu[choice - 1], quantity));
        }
    }

    /** Redemande tant que la saisie n'est pas un nombre ; null si l'entrée est fermée. */
    private Integer readInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            if (!in.hasNextLine()) {
                return null;
            }
            try {
                return Integer.valueOf(in.nextLine().trim());
            } catch (NumberFormatException e) {
                System.out.println("Merci de saisir un nombre.");
            }
        }
    }
}
