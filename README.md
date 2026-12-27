# JMS Restaurant Orders Management

Gestion des commandes d'un restaurant en Java, avec des messages JMS (ActiveMQ).

Le serveur saisit une commande. Elle est découpée en bons : les plats vont à la cuisine, les boissons au bar. La salle suit l'avancement et sait quand la commande entière est prête.

```
serveur ──> file "restaurant.bons" ──┬──> cuisine ──┐
                                     └──> bar ──────┤
                                                    v
salle <────────────────────── sujet "restaurant.statuts"
```

## Prérequis

- JDK 17 ou plus récent
- Maven 3.8 ou plus récent

Le broker ActiveMQ est intégré : rien d'autre à installer.

## Lancer l'interface web

```bash
mvn compile exec:java "-Dexec.args=web"
```

Ouvrez ensuite http://localhost:8080. Cette commande démarre tout : broker, cuisine, bar et site web.

- `/` : simulation animée du trajet des messages
- `/commandes` : prise de commande et suivi
- `/documentation` : documentation du projet et glossaire

 Si le port 8080 est pris, ajoutez `"-Dweb.port=8081"`.

## Lancer la démo dans le terminal

```bash
mvn compile exec:java "-Dexec.args=demo"
```

## Lancer chaque rôle séparément

Ouvrez un terminal par rôle, en commençant par le broker :

```bash
mvn compile
mvn exec:java "-Dexec.args=broker"
mvn exec:java "-Dexec.args=cuisine"
mvn exec:java "-Dexec.args=bar"
mvn exec:java "-Dexec.args=salle"
mvn exec:java "-Dexec.args=serveur"
```

Sans argument, le programme affiche un menu pour choisir le rôle.

## Lancer les tests

```bash
mvn test
```

## Notions JMS utilisées

| Notion | Où | Rôle |
|---|---|---|
| Queue | `restaurant.bons` | Chaque bon est traité par un seul poste |
| Topic | `restaurant.statuts` | Chaque statut est reçu par tous les écrans |
| Sélecteur | `StationWorker` | La cuisine et le bar ne reçoivent que leurs bons |
| Transaction | `OrderService`, `StationWorker` | Envoi groupé des bons ; un bon non terminé retourne dans la file |
| Priorité | `OrderService` | Les commandes urgentes passent devant |
| File d'erreurs | `ActiveMQ.DLQ` | Reçoit les messages en échec après 3 essais |
| Persistance | `EmbeddedBroker` | Les bons survivent à un redémarrage du broker (dossier `data/`) |

## Limites

- L'écran de la salle ne voit que les statuts émis pendant qu'il est ouvert.
- Le broker n'a pas de mot de passe et n'écoute que sur `localhost`.
- En mode web, les commandes sont gardées en mémoire et disparaissent à l'arrêt du programme.
- Les commandes ne sont pas enregistrées dans une base de données.
