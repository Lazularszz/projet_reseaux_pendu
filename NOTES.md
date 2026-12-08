# Notes de conception

Le métier a été conçu pour que les extensions s'ajoutent sans réécrire l'existant, grâce aux
points d'extension de `Partie` (`verifierCoupAutorise`, `apresCoup`, `apresExpiration`, `delaiDepasse`, `apresAbandon`, 
`terminer`).

## Déjà réalisé

Les extensions réalisées n'ont réécrit aucune logique existante : `PartieMulti` hérite de `Partie`,
et `proposerMot` est une méthode ajoutée à côté de `proposerLettre`. Seul `GestionnaireParties`
a été étendu : `creerPartie` choisit désormais entre `Partie` et `PartieMulti`, le gestionnaire
tient en plus un index des parties par code, et la purge retire ce code. Le comportement du solo n'a pas changé.

- **Parties à deux joueurs** : `PartieMulti extends Partie` (tour de jeu via `verifierCoupAutorise`
  et `apresCoup`, vainqueur, forfait via `apresExpiration` et `terminer`). Le code de partie
  aléatoire (réservé atomiquement par `putIfAbsent`) et `rejoindrePartieParCode` sont dans
  `GestionnaireParties`.
- **Notifications à l'adversaire** : `Session.setEcouteur`, avec une file d'envoi par connexion
  côté serveur (une notification ne doit jamais écrire sur un socket pendant que la partie
  est verrouillée).
- **Idempotence** : `Session.executerUneFois`, appelée par `ClientHandler` pour `LETTER`, `WORD`, `SAVE`, et `QUIT`.
- **Mot entier** (`WORD`) : `Partie.proposerMot`, qui réutilise les mêmes points d'extension
  que `proposerLettre`.
- **Comptes** : `GestionnaireComptes` (inscription et connexion par pseudonyme et mot de passe).
  Mot de passe haché avec PBKDF2-HMAC-SHA256 (120 000 itérations, sel aléatoire par compte),
  comparaison en temps constant, compte factice pour ne pas révéler si un pseudo existe, délai
  croissant après chaque échec. Les comptes sont enregistrés dans `comptes.json` (écriture atomique).
  Les messages `REGISTER` et `LOGIN` remplacent `HELLO` ; nouvelles erreurs `AUTH_FAILED` et `USER_EXISTS`.
- **Reprise liée au compte** : plus de jeton. `RESUME` n'est accepté que du joueur propriétaire de la
  session, et le `WELCOME` renvoie la liste `resumable` des sessions reprenables
  (`GestionnaireParties.sessionsReprenables`). Le client n'a plus rien à mémoriser.
- **Interface graphique** : écran d'accueil (connexion, création de compte, jouer, reprendre) puis
  écran de jeu.
- **Test réseau** : serveur lancé depuis le jar sur un PC, partie à deux jouée de bout en bout
  depuis un second PC, sur un partage de connexion de téléphone (réseau prévu pour la démo).
  Sur eduroam, la connexion échoue (isolation des clients Wi-Fi probable).
- **IPv4 et IPv6** : le serveur écoute sur toutes les adresses de la machine ; testé en local
  (`127.0.0.1`, `::1`) et entre deux PC en IPv4 et en IPv6 (adresse globale).
- **Chronomètre** : durée limite par tour (30 s par défaut, `-Dpendu.tour=<secondes>`, 0 pour
  désactiver). `Partie` gère l'échéance et le point d'extension `delaiDepasse` : en solo le
  dépassement compte une erreur, à deux le joueur perd son tour (`PartieMulti`). Une tâche du
  serveur vérifie les délais chaque seconde, et le `STATE` contient `time_left`. Un coup arrivé
  après l'échéance reçoit `TIMEOUT`.
- **Rejeu après reprise** (client console) : les requêtes `LETTER`, `WORD`, `SAVE`, et `QUIT` restées sans
  réponse sont renvoyées avec leur `request_id` après `LOGIN` et `RESUME` (commande `reconnexion`).
  Le serveur ne les applique qu'une fois. La commande `perdre <lettre>` simule une réponse perdue
  pour la démonstration. L'interface graphique n'a pas ce rejeu.
- **Forfait notifié** : à l'expiration d'une session, `Partie.expirer` notifie l'adversaire connecté.
  Les propriétés `pendu.reprise` et `pendu.purge` raccourcissent les délais pour les tests.
- **Abandon** : `QUIT` (commande console `abandonner`). `Partie.abandonner` termine la partie à
  l'état `PERDUE` pour celui qui quitte ; `PartieMulti.apresAbandon` désigne l'adversaire comme
  vainqueur, et `notifierTous` le prévient. La partie n'est plus reprenable et est supprimée
  comme les parties terminées (10 minutes). `QUIT` est dédoublonné par `request_id`. Tant qu'aucun 
  coup n'est joué (`Partie.estDemarree`), `PartieMulti.apresAbandon` ne désigne pas de 
  vainqueur : la partie est annulée.
- **Salles et lobby** : `NEW_GAME` accepte `public` ; `PartieMulti.estOuverte` et
  `GestionnaireParties.sallesOuvertes` filtrent les salles publiques en attente dont l'hôte est
  connecté. `LIST_ROOMS` répond par `ROOMS`. Une salle est une partie à deux : pas de nouveaux
  messages pour créer, rejoindre ou quitter (`NEW_GAME`, `JOIN_GAME`, `QUIT`).
- **Chat** : `CHAT` (commande console `chat`), réservé aux parties à deux. `PartieMulti.discuter`
  diffuse via un second écouteur de `Session` (`setEcouteurChat`), qui ne fait que placer le
  message dans la file d'envoi. Historique de 20 messages par partie, rejoué à `JOIN_GAME` et
  `RESUME` (`history: true`). `CHAT_OK` renvoie `delivered`. Limitation de débit par connexion
  dans `ClientHandler` (`RATE_LIMITED`). Non dédoublonné par `request_id`.
- **Persistance des parties** : `DepotParties` écrit toutes les parties et leurs sessions dans `parties.json` (écriture atomique par un thread dédié, déclenchée par `Partie.changer`). `GestionnaireParties` recharge le fichier au démarrage, toutes les sessions revenant déconnectées, et ce que la purge retire de la mémoire est retiré du fichier. La mémoire des réponses par `request_id` est conservée, donc l'idempotence survit au redémarrage. La mémoire des réponses a son propre verrou dans `Session` pour éviter un blocage avec le thread de sauvegarde.

## Restant à faire

- Rédaction propre du compte rendu présentant l'architecture client-serveur, la spécification du protocole
  et les formats de messages, la machine à états, la gestion des erreurs, la gestion des sessions et des 
  déconnexions, ainsi que les principaux choix techniques et leur justification. `PROTOCOLE.md` répond
  en grande partie à toutes ces questions, mais un compte rendu PDF serait bien plus avenant.
- Interface graphique : l'écran de jeu ne gère que le solo (pas de partie à deux, ni de saisie du mot).
- Interface graphique : afficher le temps restant (`time_left`) et réagir aux changements d'état
  qui arrivent sans action du joueur (dépassement de délai).
- Interface graphique : rejeu des requêtes sans réponse après une reprise (le client console l'a déjà).
- Interface graphique : choix de la partie à reprendre. Le serveur renvoie toute la liste
  (`resumable`) et la console permet de choisir (`resume <session_id>`), mais l'interface
  semble reprendre toujours la première.
- Chiffrer les échanges (TLS) : voir « Limites connues ».

## Limites connues

- **Le mot de passe circule en clair** sur le réseau : sans TLS, il peut être lu par quelqu'un
  qui écoute le réseau (partage de connexion, Wi-Fi partagé). Seul son stockage est protégé.
- Le délai après un échec de connexion est propre à la connexion : se reconnecter remet le compteur à zéro.
- Les parties sont recopiées dans `parties.json` à chaque changement et rechargées au démarrage. Un arrêt brutal peut perdre les dernières dizaines de millisecondes. Le fichier contient les mots en clair, et il est créé dans le dossier de lancement du serveur (comme `comptes.json`).
- `comptes.json` est créé dans le dossier de lancement du serveur : lancé ailleurs, le serveur ne voit
  pas les mêmes comptes.
- Un joueur ne peut pas occuper les deux places d'une partie à deux (même compte) : il faut deux comptes.
- Plus de deux joueurs : les tours et le code de partie fonctionnent déjà pour N joueurs. Restent
  à définir la règle de fin (stocker un perdant plutôt qu'un vainqueur), le forfait (continuer
  sans le joueur expiré) et, si l'hôte décide du démarrage, la condition `presents ==
  nbJoueursRequis` de `recalculerEtat`.
- Une retransmission de `NEW_GAME` ou de `JOIN_GAME` après une coupure ne peut pas être
  dédoublonnée : la session n'existe pas encore côté client si la réponse a été perdue, donc il
  n'a pas de `session_id`. Un nouveau `NEW_GAME` crée une deuxième partie (l'orpheline
  expirera) ; un nouveau `JOIN_GAME` échoue avec `PLAYER_NOT_ALLOWED`, la place étant prise par
  une session que le joueur ne connaît plus (elle reste visible dans `resumable` à la prochaine connexion).
- Le jar tout-en-un contient le serveur et le client console, mais pas l'interface graphique :
  JavaFX dépend du système d'exploitation, donc l'interface se lance avec `mvn javafx:run`.
- Si les deux joueurs restent connectés sans jouer, le tour alterne indéfiniment à chaque délai.
  Le chronomètre repart de zéro à la reprise d'une partie : il ne conserve pas le temps restant.
- Un message de chat envoyé au moment précis où un joueur arrive peut lui parvenir deux fois (en
  direct et dans l'historique) ; `CHAT` n'est pas dédoublonné par `request_id`.

## Pistes d'amélioration

- **TLS** pour protéger le mot de passe et les échanges.
- **Dédoublonnage de `NEW_GAME` et `JOIN_GAME`** : mémoriser par compte le `request_id` et le
  `session_id` créé, pour qu'une retransmission après coupure renvoie la même session au lieu d'en 
  créer une autre. Les `request_id` doivent alors rester uniques d'une connexion à l'autre.