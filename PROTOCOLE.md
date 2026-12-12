# Protocole applicatif du jeu du pendu en réseau

## 1. Service rendu

Le serveur héberge des parties de pendu. Un joueur se crée un compte, se connecte, puis peut créer des parties, proposer des lettres ou le mot entier, jouer contre un adversaire, sauvegarder une partie, puis la reprendre plus tard (même après une coupure réseau). Un même client peut jouer plusieurs parties, sur une même connexion. Chaque tour est limité en temps.

Le **serveur est autoritaire** : il choisit le mot, vérifie chaque coup, décide de la victoire ou de la défaite. Le client n'envoie que des intentions (« je propose la lettre e ») et affiche l'état reçu. Le mot caché n'est jamais envoyé avant la fin de la partie.

Informations conservées par le serveur pour chaque partie : numéro, mot à trouver, lettres proposées, nombre d'erreurs, état, le code de partie, le joueur dont c'est le tour, la fin du tour courant et le vainqueur, et pour chaque joueur une session (identifiant, compte propriétaire, présence, date de déconnexion). Pour chaque compte : pseudonyme et empreinte du mot de passe.

## 2. Transport et framing

- Transport : TCP. Le serveur a une socket d'écoute (toutes les adresses de la machine, IPv4 et IPv6) et une socket par client.
- Encodage des messages : JSON, UTF-8.
- **Framing par longueur** : chaque message est précédé de sa taille en octets, sur 4 octets, entier non signé en grand-boutiste (big-endian).

```
[ longueur N : 4 octets ][ N octets de JSON UTF-8 ]
```

Réception : lire exactement 4 octets (`readFully`), puis exactement N octets. Une lecture partielle est complétée en boucle, et plusieurs messages reçus d'un coup sont traités l'un après l'autre. Une longueur supérieure à **65 536 octets** (ou nulle) est refusée : le serveur répond `INVALID_MESSAGE` puis ferme la connexion, car le flux n'est plus synchronisé.

## 3. Chiffrement du transport (TLS)

Le chiffrement est une couche facultative sous le protocole, choisie au lancement du serveur. Ce caractère facultatif est voulu : sans TLS, le trafic reste lisible dans une capture réseau (Wireshark), ce qui permet de vérifier le format des messages et le framing décrits dans ce document. Il est recommandé de l'activer en usage réel.

- **Messages inchangés** : le JSON et le framing (4 octets de longueur) sont identiques avec ou sans TLS. Le TLS n'ajoute aucun type de message ni code d'erreur.
- **Un seul mode par serveur**, sur le même port (5000) : un serveur écoute soit en clair, soit en TLS. Un client doit utiliser le même mode.
- **Authentification et version** : TLS 1.3 (repli sur 1.2). Le serveur s'authentifie par un certificat auto-signé et le client n'accepte que celui de son truststore (épinglage) ; le nom d'hôte n'est pas vérifié. Le client ne présente pas de certificat : il s'authentifie par `REGISTER` / `LOGIN`, à l'intérieur du tunnel.
- **Modes incompatibles** : un client en clair face à un serveur TLS échoue au handshake. Le serveur ferme la connexion sans échanger de message du protocole, et le client interprète l'alerte TLS comme une longueur invalide (`Taille de message invalide`). Un client en clair qui n'envoie rien est refusé au bout de 10 secondes (délai du handshake). Un client TLS face à un serveur en clair abandonne après 10 secondes sans réponse au handshake.

## 4. Format général d'un message

```json
{
  "type": "LETTER",
  "request_id": 17,
  "session_id": "3f2b...",
  "payload": { "letter": "e" }
}
```

| Champ | Présence | Rôle                                                  |
|---|---|-------------------------------------------------------|
| `type` | obligatoire | Type du message (voir section 5).                     |
| `request_id` | obligatoire dans toutes les requêtes (`REGISTER`, `LOGIN`, `NEW_GAME`, `JOIN_GAME`, `LETTER`, `WORD`, `SAVE`, `QUIT`, `CHAT`, `RESUME`, `LIST_ROOMS`) | Entier choisi par le client. Recopié dans la réponse. |
| `session_id` | obligatoire pour `LETTER`, `WORD`, `SAVE`, `QUIT`, `CHAT` et `RESUME` | Identifie la session visée. Public, non secret.       |
| `payload` | selon le type | Objet contenant les champs propres au message.        |

Un champ inconnu est ignoré. Un champ obligatoire absent ou d'un mauvais type donne `INVALID_MESSAGE`.

Numérotation de `request_id` : pour les requêtes portant sur une session (`LETTER`, `WORD`, `SAVE`, `QUIT`, `CHAT`), il est strictement croissant. Pour `REGISTER`, `LOGIN`, `NEW_GAME`, `JOIN_GAME`, `RESUME` et `LIST_ROOMS`, il est unique dans la connexion. Un client qui se reconnecte ne doit pas réutiliser, pour une requête différente, un `request_id` que le serveur a déjà mémorisé pour la même session : les clients (console et graphique) partent de l'heure courante en millisecondes, ce qui évite toute collision (voir section 9).

## 5. Messages

### 5.1 Client vers serveur

| Type | Payload                                                                                                                       | Réponse | Erreurs possibles |
|---|-------------------------------------------------------------------------------------------------------------------------------|---|---|
| `REGISTER` | `pseudonym` (3 à 20 caractères `A-Z a-z 0-9 _`), `password` (6 caractères au moins)                                           | `WELCOME` | `INVALID_MESSAGE` (champ absent ou format invalide), `INVALID_STATE` (déjà authentifié), `USER_EXISTS` |
| `LOGIN` | `pseudonym`, `password`                                                                                                       | `WELCOME` | `INVALID_MESSAGE`, `INVALID_STATE` (déjà authentifié), `AUTH_FAILED` |
| `NEW_GAME` | `players` (entier, 1 ou 2, facultatif, défaut 1), `public` (booléen, facultatif, faux par défaut, réservé aux parties à deux) | `STATE` | `INVALID_STATE` (pas authentifié), `INVALID_MESSAGE` |
| `JOIN_GAME` | `code` (texte, obligatoire)                                                                                                   | `STATE` | `INVALID_STATE` (pas authentifié, ou partie terminée), `UNKNOWN_GAME`, `PLAYER_NOT_ALLOWED` (partie complète, ou joueur déjà dans la partie), `INVALID_MESSAGE` |
| `LETTER` | `letter` (une seule lettre)                                                                                                   | `STATE` | `INVALID_LETTER`, `INVALID_STATE`, `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED` (dont : pas son tour), `TIMEOUT`, `INVALID_MESSAGE` |
| `WORD` | `word` (texte, obligatoire)                                                                                                   | `STATE` | `INVALID_LETTER` (autre chose que des lettres), `INVALID_STATE`, `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED` (dont : pas son tour), `TIMEOUT`, `INVALID_MESSAGE` |
| `SAVE` | aucun                                                                                                                         | `STATE` (état `SAUVEGARDEE`) | `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED` |
| `QUIT` | aucun                                                                                                                         | `STATE` (état `PERDUE`) | `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED` |
| `RESUME` | aucun (la session est désignée par `session_id`)                                                                              | `STATE` | `INVALID_STATE` (pas authentifié), `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED` (session d'un autre compte), `INVALID_MESSAGE` |
| `LIST_ROOMS` | aucun                                                                                                                         | `ROOMS` | `INVALID_STATE` (pas authentifié) |
| `CHAT` | `text` (1 à 200 caractères, section 5.7)                                                                                      | `CHAT_OK` | `INVALID_MESSAGE`, `INVALID_STATE` (partie solo ou terminée), `UNKNOWN_SESSION`, `PLAYER_NOT_ALLOWED`, `RATE_LIMITED` |

**`REGISTER` ou `LOGIN` est obligatoire** : c'est le premier message de toute connexion, y compris avant un `RESUME`. Tout autre message reçu avant donne `INVALID_STATE`. `REGISTER` crée le compte et authentifie la connexion comme le fait `LOGIN` ; ils remplacent l'ancien `HELLO`. Une connexion ne s'authentifie qu'une fois : un second `REGISTER` ou `LOGIN` donne `INVALID_STATE`. Le pseudonyme sert d'identité (et de nom affiché dans les parties à deux) ; il est insensible à la casse (`Alice` et `alice` désignent le même compte). Après un échec d'authentification, le serveur attend 300 ms multipliées par le nombre d'échecs de la connexion avant de répondre, pour ralentir les essais successifs.

`SAVE` met la partie de côté, sans l'abandonner. **`SAVE` ne ferme pas la connexion** : le client peut aussitôt créer ou reprendre une autre partie. Une fermeture de la socket sauvegarde toutes les sessions encore rattachées à la connexion. L'abandon définitif passe par `QUIT`.

`QUIT` abandonne définitivement la partie désignée par `session_id` : elle se termine aussitôt à l'état `PERDUE` pour celui qui quitte, et le mot est révélé (`revealed`). En solo, il n'y a pas de vainqueur. À deux, si au moins un coup a été joué, l'adversaire gagne par forfait ; s'il est connecté, il reçoit immédiatement un `STATE` spontané (`PERDUE`, avec `winner` et `you_won`). Tant qu'aucun coup n'a été joué, l'abandon est une **annulation** : la partie se termine à l'état `PERDUE` sans `winner`, et l'adversaire connecté en est notifié de la même façon. Une partie `EN_ATTENTE` que personne d'autre n'a rejointe est simplement terminée : son code ne permet plus de la rejoindre (`INVALID_STATE`). La partie disparaît de `resumable` et est supprimée comme toute partie terminée (section 8.3). Sur une partie déjà terminée, `QUIT` est sans effet et renvoie l'état final, comme `SAVE`. La connexion reste ouverte. `QUIT` est dédoublonné par `request_id` comme `LETTER`, `WORD` et `SAVE` (section 9).

`WORD` propose **le mot entier**, en solo comme à deux. Si le mot est exact, la partie est gagnée immédiatement par celui qui l'a proposé. S'il est faux, c'est une erreur de plus (sans cette pénalité, on pourrait deviner sans risque). Il suit les mêmes règles que `LETTER` : partie `EN_COURS`, et à son tour dans une partie à deux.

### 5.2 Serveur vers client

| Type | Payload | Quand                                                                                                                                              |
|---|---|----------------------------------------------------------------------------------------------------------------------------------------------------|
| `WELCOME` | `pseudonym`, `resumable` | Réponse à `REGISTER` ou `LOGIN`.                                                                                                                   |
| `STATE` | voir ci-dessous | Réponse à `NEW_GAME`, `JOIN_GAME`, `LETTER`, `WORD`, `SAVE`, `RESUME`. Envoyé aussi spontanément (sans `request_id`) dans les cas listés plus bas. |
| `ROOMS` | `rooms` | Réponse à `LIST_ROOMS` (section 5.6).                                                                                                              |
| `CHAT_OK` | `delivered` | Réponse à `CHAT` (section 5.7).                                                                                                                    |
| `CHAT_MESSAGE` | `from`, `text`, `history` (facultatif) | Message d'un adversaire, envoyé spontanément (section 5.7).                                                                                        |
| `ERROR` | `code`, `message` | Toute requête refusée.                                                                                                                             |

`WELCOME` recopie le `request_id` de la requête `REGISTER` ou `LOGIN` à laquelle il répond. Il porte le pseudonyme du compte et `resumable` : la liste (éventuellement vide) des `session_id` que ce compte peut reprendre (sessions déconnectées, non expirées, dans une partie non terminée). Le client n'a donc rien à mémoriser entre deux connexions.

**Payload de `STATE`**

| Champ | Type | Remarque |
|---|---|---|
| `state` | texte | `EN_ATTENTE`, `EN_COURS`, `GAGNEE`, `PERDUE` ou `SAUVEGARDEE`. |
| `time_left` | entier, facultatif | Secondes restantes pour le tour courant (arrondi à la seconde supérieure). Présent seulement si `state` vaut `EN_COURS` et que le chronomètre est actif. |
| `word` | texte | Mot masqué, par exemple `_e__e`. |
| `remaining` | entier | Erreurs encore permises. |
| `errors` | entier | Erreurs commises. |
| `result` | texte, facultatif | Résultat du coup : `CORRECTE`, `INCORRECTE`, `DEJA_PROPOSEE`, `GAGNANT`, `PERDANT`. Présent seulement en réponse à `LETTER` ou `WORD` (pour `WORD` : `INCORRECTE`, `GAGNANT` ou `PERDANT`). |
| `revealed` | texte, facultatif | Mot complet, présent uniquement si `state` vaut `GAGNEE` ou `PERDUE`. |
| `letters` | texte | Lettres déjà proposées, en minuscules, par ordre alphabétique (ex. `aeo`). Toujours présent, vide au début. |

Chaque `STATE` porte le `session_id` au niveau racine, ce qui permet au client de savoir de quelle partie il s'agit quand il en joue plusieurs.

**`STATE` spontané** (sans `request_id`) : le serveur en envoie un quand l'état d'une partie change sans que le destinataire ait rien demandé :
- l'adversaire joue, arrive, se déconnecte ou reprend sa partie ;
- un délai de tour est dépassé (section 6.1) ;
- un joueur perd par forfait ou abandonne avec `QUIT` (section 5.5).

**Payload de `ERROR`** : `code` (voir section 7) et `message` (description lisible). `request_id` est recopié quand l'erreur répond à une requête qui en portait un.

### 5.3 Exemples

```json
{"type":"REGISTER","request_id":1,"payload":{"pseudonym":"Alice","password":"secret1"}}
{"type":"WELCOME","request_id":1,"payload":{"pseudonym":"Alice","resumable":[]}}
 
{"type":"NEW_GAME","request_id":2,"payload":{"players":1}}
{"type":"STATE","request_id":2,"session_id":"3f2b9c1e","payload":
  {"state":"EN_COURS","time_left":30,"word":"____","remaining":7,"errors":0,"letters":""}}
 
{"type":"LETTER","request_id":3,"session_id":"3f2b9c1e","payload":{"letter":"e"}}
{"type":"STATE","request_id":3,"session_id":"3f2b9c1e","payload":
  {"state":"EN_COURS","time_left":30,"word":"_e__","remaining":7,"errors":0,"result":"CORRECTE","letters":"e"}}
 
{"type":"LETTER","request_id":4,"session_id":"3f2b9c1e","payload":{"letter":"1"}}
{"type":"ERROR","request_id":4,"payload":
  {"code":"INVALID_LETTER","message":"Une seule lettre est attendue."}}
 
{"type":"WORD","request_id":5,"session_id":"3f2b9c1e","payload":{"word":"chat"}}
{"type":"STATE","request_id":5,"session_id":"3f2b9c1e","payload":
  {"state":"GAGNEE","word":"chat","remaining":7,"errors":0,"result":"GAGNANT","letters":"acht","revealed":"chat"}}
```

Salle publique et lobby (Alice crée la salle, Bob la trouve et la rejoint) :

```json
{"type":"NEW_GAME","request_id":2,"payload":{"players":2,"public":true}}
{"type":"LIST_ROOMS","request_id":7}
{"type":"ROOMS","request_id":7,"payload":{"rooms":[{"code":"GVHD35","host":"Alice","players":1,"capacity":2}]}}
{"type":"JOIN_GAME","request_id":8,"payload":{"code":"GVHD35"}}
```

Discussion (Alice écrit, Bob la reçoit ; Bob, arrivé plus tard, reçoit l'historique) :

```json
{"type":"CHAT","request_id":9,"session_id":"3f2b9c1e","payload":{"text":"salut, j'attends"}}
{"type":"CHAT_OK","request_id":9,"session_id":"3f2b9c1e","payload":{"delivered":0}}
 
{"type":"CHAT_MESSAGE","session_id":"a81d4e07","payload":{"from":"Alice","text":"salut, j'attends","history":true}}
{"type":"CHAT_MESSAGE","session_id":"a81d4e07","payload":{"from":"Alice","text":"on commence ?"}}
```

Reprise après une coupure (nouvelle connexion) :

```json
{"type":"LOGIN","request_id":1,"payload":{"pseudonym":"Alice","password":"secret1"}}
{"type":"WELCOME","request_id":1,"payload":{"pseudonym":"Alice","resumable":["3f2b9c1e"]}}
 
{"type":"RESUME","request_id":2,"session_id":"3f2b9c1e"}
{"type":"STATE","request_id":2,"session_id":"3f2b9c1e","payload":
  {"state":"EN_COURS","time_left":30,"word":"_e__","remaining":7,"errors":0,"letters":"e"}}
```

Coup arrivé après l'échéance du tour : un `STATE` à jour (le délai est déjà appliqué), puis l'erreur :

```json
{"type":"LETTER","request_id":8,"session_id":"3f2b9c1e","payload":{"letter":"s"}}
{"type":"STATE","session_id":"3f2b9c1e","payload":
  {"state":"EN_COURS","time_left":30,"word":"_e__","remaining":6,"errors":1,"letters":"e"}}
{"type":"ERROR","request_id":8,"payload":
  {"code":"TIMEOUT","message":"Temps écoulé : votre tour est perdu."}}
```

### 5.4 JOIN_GAME (client vers serveur)

Rejoint une partie à deux joueurs à partir de son code.

| Champ | Où | Description |
|---|---|---|
| `request_id` | racine, obligatoire | Identifiant de la requête, unique dans la connexion. |
| `code` | payload, obligatoire | Code de la partie (6 caractères, non sensible à la casse), communiqué par son créateur. |

Réponse : un `STATE` qui porte le `session_id` de la nouvelle session, comme pour `NEW_GAME`.
Erreurs : `UNKNOWN_GAME` (code inconnu), `PLAYER_NOT_ALLOWED` (partie complète, ou même compte que le créateur), `INVALID_STATE` (partie terminée).

### 5.5 Parties à deux joueurs

`NEW_GAME` accepte `players` valant 1 (défaut) ou 2. Avec 2, la partie reste `EN_ATTENTE` jusqu'à l'arrivée du second joueur. Le mot est partagé et les joueurs proposent une lettre à tour de rôle, le créateur commençant. **Il faut deux comptes différents** : un joueur ne peut pas occuper les deux places.

- Celui qui **complète le mot** gagne. Il peut aussi proposer **le mot entier** (`WORD`) pendant son tour : exact, il gagne immédiatement ; faux, c'est une erreur de plus et le tour passe.
- Si le pendu est complet, celui qui a commis la **dernière erreur** (lettre ou mot) perd, et l'autre gagne.
- Si un joueur est déconnecté plus longtemps que le délai de reprise, il perd par **forfait**. L'adversaire, s'il est connecté, reçoit aussitôt un `STATE` spontané : `PERDUE`, avec `winner` et `you_won` (il en est le vainqueur).
- Un joueur peut aussi **abandonner** avec `QUIT` : il perd aussitôt, comme par forfait, et l'adversaire en est notifié de la même façon. Si aucun coup n'a encore été joué, c'est une annulation, sans vainqueur.
- Une lettre déjà proposée ne fait pas perdre son tour, et ne relance pas le chronomètre.
- Un joueur qui dépasse le délai de son tour **perd son tour**, sans erreur (section 6.1).

Champs supplémentaires du `STATE` (parties à deux joueurs seulement) :

| Champ | Type | Description |
|---|---|---|
| `code` | texte | Code de la partie, présent tant qu'elle est `EN_ATTENTE`. |
| `players` | tableau de textes | Pseudonymes, dans l'ordre d'arrivée. |
| `your_turn` | booléen | `true` si c'est au destinataire de jouer. Présent si `state` vaut `EN_COURS`. |
| `winner` | texte | Pseudonyme du vainqueur. Présent si `state` vaut `GAGNEE` ou `PERDUE`. |
| `you_won` | booléen | `true` si le destinataire a gagné. Présent en même temps que `winner`. |

Dans une partie à deux, `state` décrit la **partie** (mot trouvé ou pendu complet) ; c'est `you_won` qui dit si le destinataire a gagné ou perdu.

Le serveur envoie spontanément un `STATE` (sans `request_id`) à l'autre joueur quand l'adversaire joue, arrive, se déconnecte ou reprend sa partie, quand un délai de tour est dépassé, et quand un joueur perd par forfait.

Erreur supplémentaire : `PLAYER_NOT_ALLOWED` si une lettre ou un mot est proposé hors de son tour.

Machine à états d'une partie à deux : `EN_ATTENTE` (un seul joueur connecté) passe à `EN_COURS` quand les deux sont connectés, puis à `GAGNEE` ou `PERDUE`. Si un joueur se déconnecte, la partie repasse à `EN_ATTENTE`, et à `SAUVEGARDEE` si les deux sont partis. `LETTER` et `WORD` ne sont acceptés qu'en `EN_COURS` et pour le joueur dont c'est le tour.

### 5.6 Salles ouvertes (lobby)

Une **salle** est une partie à deux joueurs en attente de son second joueur. Le **lobby** est l'état d'un client authentifié qui consulte les salles ouvertes : le serveur ne garde rien pour lui, c'est une simple requête.

`NEW_GAME` avec `players` valant 2 et `public` valant `true` crée une salle **publique**. Sans `public` (ou à `false`), la partie reste privée : on ne la rejoint qu'avec son code, comme avant. `public` avec `players` valant 1 est refusé (`INVALID_MESSAGE`).

`LIST_ROOMS` (sans payload, authentification obligatoire) renvoie `ROOMS` avec `rooms`, un tableau éventuellement vide d'objets :

| Champ | Type | Description |
|---|---|---|
| `code` | texte | Code à donner à `JOIN_GAME`. |
| `host` | texte | Pseudonyme du créateur. |
| `players` | entier | Joueurs déjà dans la salle. |
| `capacity` | entier | Joueurs requis (2). |

Une salle est listée si elle est publique, `EN_ATTENTE`, pas pleine, et si son créateur est connecté. Les salles où se trouve déjà le demandeur ne sont pas listées. Les salles sont triées par ordre de création.

On rejoint une salle avec `JOIN_GAME` et son code. Si elle s'est remplie entre la liste et la demande, la réponse est `PLAYER_NOT_ALLOWED`. La liste n'est pas poussée par le serveur : le client la redemande avec `LIST_ROOMS`. Quitter une salle se fait avec `QUIT` (section 5.1) : tant qu'aucun coup n'a été joué, c'est une annulation sans vainqueur.

### 5.7 Discussion (chat)

Les joueurs d'une partie à deux peuvent s'écrire, dans la salle d'attente comme pendant la partie, et même hors de leur tour. Il n'y a ni chat global ni message privé, et pas de chat en solo (`INVALID_STATE`).

`CHAT` porte `session_id`, `request_id` et `payload.text` : un texte de 1 à 200 caractères après suppression des espaces aux extrémités (`INVALID_MESSAGE` sinon). La réponse est `CHAT_OK`, avec `delivered` : le nombre de destinataires connectés au moment de l'envoi (0 si l'adversaire est absent ou si la salle est vide). `CHAT_OK` confirme que le serveur a accepté le message, pas qu'il a été lu.

Les autres joueurs connectés de la partie reçoivent `CHAT_MESSAGE`, sans `request_id` et avec leur propre `session_id` : `from` (pseudonyme de l'expéditeur), `text`, et `history` (booléen, présent et vrai pour un message rejoué).

**Historique.** Le serveur garde en mémoire les 20 derniers messages de chaque partie à deux. Quand un joueur rejoint (`JOIN_GAME`) ou reprend (`RESUME`) une partie, il reçoit ces messages dans l'ordre juste après le `STATE`, avec `history` à `true` : les siens comme ceux de l'adversaire. L'historique est conservé avec la partie, y compris après un redémarrage du serveur (section 8.3), et disparaît avec elle quand la purge la supprime. Un message envoyé pendant qu'un joueur est absent n'est donc pas perdu pour lui, dans la limite de 20 messages.

**Limites.** Au plus 5 messages par fenêtre de 10 secondes et par connexion : au-delà, `RATE_LIMITED`. `CHAT` est refusé sur une partie terminée (`INVALID_STATE`). Il n'est pas dédoublonné par `request_id` (section 9). Un message envoyé au moment précis où un joueur arrive peut lui parvenir deux fois (en direct et dans l'historique).

## 6. Machine à états d'une partie

États : `EN_ATTENTE`, `EN_COURS`, `GAGNEE`, `PERDUE`, `SAUVEGARDEE`.

Règle générale : l'état dépend de la présence des joueurs. Avec `p` joueurs connectés sur `n` requis :

| Condition | État |
|---|---|
| partie déjà gagnée ou perdue | inchangé (états terminaux) |
| `p = 0` et au moins un coup joué | `SAUVEGARDEE` |
| `p = n` | `EN_COURS` |
| sinon | `EN_ATTENTE` |

| Depuis | Événement | Vers |
|---|---|---|
| (création) | `NEW_GAME`, `n = 1` | `EN_COURS` |
| (création) | `NEW_GAME`, `n > 1` | `EN_ATTENTE` |
| `EN_ATTENTE` | tous les joueurs présents | `EN_COURS` |
| `EN_COURS` | `LETTER` qui complète le mot, ou `WORD` exact | `GAGNEE` |
| `EN_COURS` | `LETTER` ou `WORD` qui atteint le maximum d'erreurs | `PERDUE` |
| `EN_COURS` (solo) | délai de tour dépassé | `EN_COURS` (une erreur de plus), ou `PERDUE` au maximum d'erreurs |
| `EN_COURS` (à deux) | délai de tour dépassé | `EN_COURS`, le tour passe à l'adversaire |
| `EN_COURS` | un joueur part, d'autres restent | `EN_ATTENTE` |
| `EN_COURS`, `EN_ATTENTE` ou `SAUVEGARDEE` | un joueur expire (partie à deux, adversaire non expiré) | `PERDUE` (forfait, l'autre gagne) |
| `EN_COURS` ou `EN_ATTENTE` | `QUIT` | `PERDUE` (abandon ; à deux, l'adversaire gagne, sauf si aucun coup n'a été joué : annulation sans vainqueur) |
| `EN_COURS` ou `EN_ATTENTE` | le dernier joueur connecté part (`SAVE` ou coupure), au moins un coup joué | `SAUVEGARDEE` |
| `SAUVEGARDEE` | `RESUME` valide, partie complète | `EN_COURS` |
| `SAUVEGARDEE` | `RESUME` valide, joueurs manquants | `EN_ATTENTE` |
| `SAUVEGARDEE` | délai de conservation dépassé | supprimée |

Une partie multijoueur où aucun coup n'a été joué (personne n'a encore rejoint) reste `EN_ATTENTE` même quand tout le monde est parti. Elle suit la même règle de conservation que les parties sauvegardées : elle est supprimée quand toutes ses sessions ont expiré.

**Messages autorisés par état**

| État | `LETTER` / `WORD` | `SAVE` | `RESUME` | `NEW_GAME` |
|---|---|---|---|---|
| `EN_ATTENTE` | `INVALID_STATE` | oui | oui | oui |
| `EN_COURS` | oui (à son tour dans une partie à deux, sinon `PLAYER_NOT_ALLOWED`) | oui | sans effet (déjà connectée) | oui |
| `GAGNEE` / `PERDUE` | `INVALID_STATE` | sans effet | oui (renvoie l'état final) | oui |
| `SAUVEGARDEE` | `PLAYER_NOT_ALLOWED` (session déconnectée) | sans effet | oui | oui |

`QUIT` est accepté en `EN_ATTENTE` et `EN_COURS`. En `GAGNEE` ou `PERDUE`, il est sans effet. Sur une session `SAUVEGARDEE` (détachée de la connexion), il donne `PLAYER_NOT_ALLOWED` : il faut d'abord la reprendre avec `RESUME`.

`RESUME` n'est accepté que du compte propriétaire de la session (`PLAYER_NOT_ALLOWED` sinon). `NEW_GAME` concerne une nouvelle partie : son autorisation ne dépend pas de l'état des autres parties du joueur.

`JOIN_GAME` n'est possible que tant que la partie n'est pas complète (`PLAYER_NOT_ALLOWED` sinon) ni terminée (`INVALID_STATE`).

### 6.1 Chronomètre

Chaque tour est limité dans le temps : 30 secondes par défaut. La durée est un réglage du serveur (propriété `pendu.tour`, en secondes ; `0` désactive le chronomètre) et n'est pas négociée par le protocole : le client la découvre grâce au champ `time_left` du `STATE`.

- **Quand il tourne** : seulement en `EN_COURS`. Il démarre quand la partie devient `EN_COURS` (création en solo, arrivée du second joueur, reprise), puis repart de zéro après chaque coup valide et à chaque changement de tour. Il s'arrête à la fin de la partie, à une déconnexion qui la sort de `EN_COURS`, et ne repart pas sur une lettre déjà proposée (`DEJA_PROPOSEE`).
- **Dépassement** : le serveur vérifie les délais chaque seconde. En **solo**, le dépassement compte une erreur (`PERDUE` si le maximum est atteint). **À deux**, le joueur perd son tour, sans erreur. Dans les deux cas, le chronomètre repart pour le tour suivant et les joueurs connectés reçoivent un `STATE` spontané.
- **Coup tardif** : si le joueur dont c'est le tour envoie un coup après l'échéance et avant que le serveur ne l'ait détectée, le serveur applique d'abord le dépassement, puis envoie un `STATE` à jour, puis répond `ERROR TIMEOUT`. Le coup n'est pas appliqué : le client peut le renvoyer (avec un nouveau `request_id`) pour le tour suivant. Un joueur qui n'a pas la main reçoit `PLAYER_NOT_ALLOWED` et ne déclenche aucun dépassement.
- **Reprise** : le chronomètre ne conserve pas le temps restant, il repart de zéro à chaque `RESUME`.

## 7. Erreurs

Format : `{"type":"ERROR","payload":{"code":"...","message":"..."}}`.

| Code | Signification | Exemple |
|---|---|---|
| `INVALID_MESSAGE` | JSON mal formé, champ obligatoire absent ou invalide, type inconnu, longueur incorrecte, pseudonyme ou mot de passe d'un format invalide | `LETTER` sans `payload.letter`, pseudonyme de 2 caractères |
| `INVALID_STATE` | Opération interdite dans l'état courant | `LETTER` sur une partie terminée, message avant `REGISTER`/`LOGIN`, second `LOGIN` |
| `INVALID_LETTER` | Ce n'est pas une lettre unique (`LETTER`), ou le mot proposé contient autre chose que des lettres (`WORD`) | `"1"`, `"ab1"` |
| `UNKNOWN_SESSION` | Session absente ou expirée | `RESUME` après le délai de conservation |
| `UNKNOWN_GAME` | Code de partie inconnu ou partie supprimée | `JOIN_GAME` avec un code faux |
| `PLAYER_NOT_ALLOWED` | Joueur non autorisé : session d'un autre compte, session non rattachée à la connexion, session déconnectée, partie complète, joueur déjà dans la partie, ce n'est pas son tour | `RESUME` sur la session d'un autre compte |
| `AUTH_FAILED` | `LOGIN` refusé : pseudonyme inconnu ou mot de passe incorrect (même réponse dans les deux cas, pour ne pas révéler les pseudonymes existants) | mauvais mot de passe |
| `USER_EXISTS` | `REGISTER` d'un pseudonyme déjà pris (casse ignorée) | `register Alice` deux fois |
| `TIMEOUT` | Le tour du joueur était déjà écoulé : le coup n'est pas appliqué, et la réponse est précédée d'un `STATE` à jour | `LETTER` envoyé trop tard |
| `INTERNAL_ERROR` | Erreur inattendue du serveur ; la connexion reste ouverte | |
| `RATE_LIMITED` | Trop de messages `CHAT` sur la connexion (plus de 5 en 10 secondes) | 6 messages en rafale |

**Erreur de transport et erreur applicative.** Une erreur applicative est renvoyée dans un message `ERROR` et la connexion reste ouverte. Une erreur de transport (connexion coupée, timeout réseau) ferme la socket : le serveur déconnecte les sessions encore rattachées à cette connexion (état `SAUVEGARDEE` pour celles dont plus personne n'est présent) et attend un `RESUME`. Seul `INVALID_MESSAGE` pour une longueur illégale ferme aussi la connexion, car le découpage du flux n'est plus fiable.

## 8. Connexions, sessions et reprise

### 8.1 Une connexion, plusieurs sessions

Une connexion TCP n'est pas liée à une seule partie. Elle porte :

- un joueur, identifié par `REGISTER` ou `LOGIN` ;
- un ensemble de **sessions rattachées**.

`NEW_GAME`, `JOIN_GAME` et `RESUME` rattachent la session créée ou reprise à la connexion. Chaque message de jeu désigne sa partie par `session_id`, et le serveur refuse (`PLAYER_NOT_ALLOWED`) tout `session_id` qui n'est pas rattaché à la connexion : connaître un identifiant ne suffit pas. `SAVE` détache une session sans fermer la connexion. À la fermeture de la connexion, toutes les sessions encore rattachées sont déconnectées.

### 8.2 Comptes et propriété d'une session

Une session appartient au **compte** qui l'a créée. `session_id` est un UUID aléatoire, public : il identifie la session, mais ne prouve rien. C'est l'authentification du compte (`LOGIN`) qui autorise la reprise : `RESUME` n'est accepté que du compte propriétaire, sinon `PLAYER_NOT_ALLOWED` (`UNKNOWN_SESSION` si l'identifiant n'existe pas). Il n'y a plus de jeton à mémoriser côté client.

Les comptes sont enregistrés dans un fichier `comptes.json` créé dans le dossier de lancement du serveur (écriture atomique) :
- le mot de passe n'est jamais stocké : seulement une empreinte PBKDF2-HMAC-SHA256 (120 000 itérations, sel aléatoire de 16 octets propre à chaque compte) ;
- la comparaison se fait en temps constant ;
- un `LOGIN` sur un pseudonyme inconnu effectue le même calcul sur un compte factice et renvoie la même erreur, pour ne pas révéler quels pseudonymes existent.

### 8.3 Durée de conservation

Les sessions déconnectées sont conservées pendant un délai configurable côté serveur, **7 jours par défaut** (propriété `pendu.reprise`, en secondes). Le but de l'expiration n'est pas de punir le joueur, mais de borner la mémoire du serveur : une partie sauvegardée volontairement doit rester disponible longtemps.

- Une tâche périodique (une fois par minute par défaut, propriété `pendu.purge`) marque les sessions expirées et supprime les parties dont toutes les sessions ont expiré. L'expiration d'un joueur d'une partie à deux déclenche le forfait (section 5.5).
- Les parties **terminées** (`GAGNEE`, `PERDUE`) sont conservées beaucoup moins longtemps (10 minutes par défaut), le temps de permettre une retransmission ou une reprise qui affiche le résultat.
- Au-delà du délai, `RESUME` donne `UNKNOWN_SESSION`.

**Persistance.** Les parties vivent en mémoire, mais chaque changement est recopié dans un fichier unique `parties.json` (dossier de lancement du serveur ; propriété `pendu.parties` pour un autre chemin). Un thread dédié l'écrit de façon atomique, en regroupant les changements rapprochés (environ 50 ms). Il contient toutes les parties en mémoire (mot, lettres, erreurs, état, tour, vainqueur, code, visibilité, historique du chat), leurs sessions (compte propriétaire, date de déconnexion, expirée ou non) et les 20 dernières réponses mémorisées par session : le dédoublonnage par `request_id` survit donc à un redémarrage. Ce que la purge retire de la mémoire est retiré du fichier à l'écriture suivante.

Au démarrage, le serveur recharge le fichier. Toutes les sessions reviennent déconnectées : une partie non terminée devient `SAUVEGARDEE` si un coup a été joué, sinon `EN_ATTENTE`. Les chronomètres repartent de zéro, le délai de reprise repart de l'instant du démarrage pour les sessions qui étaient connectées, et une salle publique ne réapparaît dans `ROOMS` que quand son créateur se reconnecte. Un fichier illisible est conservé sous `parties.json.corrompu`, et le serveur démarre sans parties.

**Limites.** Un arrêt brutal peut perdre les dernières dizaines de millisecondes d'activité. Le fichier contient les mots en clair : il reste côté serveur. Un seul serveur doit utiliser un fichier donné.

### 8.4 Reprise

À la connexion, le `WELCOME` liste les sessions reprenables du compte (`resumable`). `RESUME` reconnecte la session choisie, la rattache à la connexion courante et renvoie un `STATE` complet : le client retrouve exactement l'état précédent (mot, erreurs, état). Le chronomètre du tour repart de zéro.

### 8.5 Ancienne connexion

Après une coupure brutale (câble débranché, Wi-Fi perdu), le serveur peut ne pas s'apercevoir pendant plusieurs minutes que l'ancienne socket est morte : la session reste marquée connectée. Si le serveur refusait le `RESUME` pour cette raison, le joueur serait bloqué jusqu'à la détection de la coupure.

Règle : un `RESUME` du compte propriétaire est toujours accepté. Si la session était rattachée à une autre connexion, le serveur la détache de l'ancienne et la rattache à la nouvelle. L'ancienne connexion peut encore recevoir un dernier `STATE` pendant la bascule, puis `PLAYER_NOT_ALLOWED` (session non rattachée) si elle essaie de jouer. La fermeture tardive de l'ancienne connexion ne déconnecte pas les sessions qu'elle n'a plus : seule la connexion à laquelle une session est rattachée peut la déconnecter.

## 9. Ambiguïté après coupure et retransmission

Cas : le client envoie `LETTER e`, le serveur la traite, la réponse est perdue. Le client ne sait pas si la lettre a été appliquée.

Règle : chaque requête modifiante sur une session (`LETTER`, `WORD`, `SAVE` et `QUIT`) porte un `request_id`. Le serveur mémorise, par session, la réponse associée à chaque `request_id` traité (au moins les 20 dernières).

- Requête avec un `request_id` déjà traité : le serveur **n'applique pas l'opération une deuxième fois** et renvoie la réponse mémorisée, à l'identique.
- Requête avec un nouveau `request_id` : traitement normal.

Procédure côté client après une coupure : se reconnecter, envoyer `LOGIN` puis `RESUME`, puis **renvoyer la dernière requête sans réponse avec le même `request_id`**. Si elle avait été traitée, le client reçoit la réponse mémorisée. Sinon, elle est traitée maintenant. Le client console et l'interface graphique l'implémentent : ils gardent les requêtes `LETTER`, `WORD`, `SAVE` et `QUIT` jusqu'à leur réponse, et les rejouent après la reprise (console : commande `reconnexion`, avec `perdre <lettre>` pour simuler une réponse perdue ; interface : reconnexion automatique, avec les entrées « Test : ... » du menu Partie).

Les autres requêtes se renvoient sans danger : `LOGIN` et `RESUME` n'ont pas d'effet de bord ; renvoyer un `REGISTER` déjà traité donne `USER_EXISTS`, et le client doit alors faire un `LOGIN`.

Sans ce mécanisme, la lettre serait rejouée et renverrait `DEJA_PROPOSEE`, ce qui masquerait son vrai résultat. Il ne s'agit pas d'un « exactly-once » distribué complet : la mémoire des réponses est limitée et disparaît avec la session.

**Exception : `NEW_GAME` et `JOIN_GAME`.** La session n'existe pas encore côté client si la réponse est perdue : il n'a pas de `session_id`, et la requête ne peut pas être dédoublonnée. Retransmettre `NEW_GAME` crée une deuxième partie (l'orpheline expirera). Retransmettre `JOIN_GAME` depuis une nouvelle connexion échoue avec `PLAYER_NOT_ALLOWED` (le joueur est déjà dans la partie) : la session créée reste visible dans `resumable` à la prochaine connexion. Dédoublonner ces deux requêtes par compte est une amélioration possible.

## 10. Concurrence côté serveur

Un thread (virtuel) par client lit les messages, les décode, appelle le gestionnaire de parties et écrit la réponse. Les parties sont protégées par leur propre verrou, et la table des sessions est concurrente : plusieurs parties évoluent en parallèle sans interférer. Les opérations qui changent le propriétaire d'une session (`RESUME`, `SAVE`, fermeture de connexion) sont sérialisées sur le serveur, qui prend son verrou avant celui de la partie.

Les `STATE` destinés à un autre joueur passent par une **file d'envoi propre à sa connexion**, vidée par un thread d'écriture. Les notifications sont déclenchées pendant que la partie est verrouillée : elles ne doivent jamais écrire directement sur une socket, sinon un client lent bloquerait toute la partie.

Deux tâches périodiques tournent côté serveur : la vérification des délais de tour (chaque seconde) et la purge des sessions expirées (chaque minute par défaut).

## 11. Évolutions prévues (sans changer le format)

- Dédoublonnage de `NEW_GAME` et `JOIN_GAME` par compte (section 9).
- TLS : certificat signé par une autorité, vérification du nom d'hôte en option (section 3).

## 12. Sécurité et limites

- **Sans TLS, le mot de passe circule en clair** entre le client et le serveur : seul son stockage est protégé (section 8.2). Avec le TLS (section 3), il est chiffré dans le transport. Le TLS est facultatif par choix (observation du protocole, tests sans certificat) mais recommandé ; le serveur avertit au démarrage quand il est désactivé. 
- Le délai après un échec d'authentification est propre à la connexion : se reconnecter remet le compteur à zéro.
- Le `session_id` n'est pas secret : la sécurité d'une session repose sur la propriété du compte (section 8.2).
- Si deux joueurs restent connectés sans jouer, le tour alterne indéfiniment à chaque délai dépassé.
- **Distribution des certificats** : pas d'autorité de certification. Le client n'accepte que les certificats de son truststore (section 3) ; transmettre `serveur.cer` aux clients est à la charge de l'administrateur, et le certificat se renouvelle à la main.