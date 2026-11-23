# Sorties de tests (console)

Tests manuels faits avec le jar tout-en-un, serveur et clients sur la même machine
(Windows, `localhost:5000`). Les clients sont coupés brutalement avec `Ctrl+C`.

## Test 1 : reprise en solo

Après chaque coupure, `resume` restaure l'état exact (mot masqué, erreurs).

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
new
Session mémorisée : 43641e52-19d4-4ba4-8a80-fd7caf33ca0a / jeton : caWDmL6vjU0aaiAyRjak0A
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7)
a
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
e
Mot : ______ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
resume 43641e52-19d4-4ba4-8a80-fd7caf33ca0a caWDmL6vjU0aaiAyRjak0A
Mot : ______ | état : EN_COURS | erreurs : 2 (reste 5)
s
Mot : s____s | état : EN_COURS | erreurs : 2 (reste 5) | coup : CORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
resume 43641e52-19d4-4ba4-8a80-fd7caf33ca0a caWDmL6vjU0aaiAyRjak0A
Mot : s____s | état : EN_COURS | erreurs : 2 (reste 5)
o
Mot : so___s | état : EN_COURS | erreurs : 2 (reste 5) | coup : CORRECTE
mot souris
Mot : souris | état : GAGNEE | erreurs : 2 (reste 5) | coup : GAGNANT | mot complet : souris
```

## Test 2 : reprise à deux joueurs

Quand un joueur est coupé, l'adversaire reçoit `EN_ATTENTE` et ses coups sont refusés
(`INVALID_STATE`). Au `resume`, la partie repasse `EN_COURS` chez les deux.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
new 2
Session mémorisée : cd4abff8-ed57-47db-b26f-3d806bf55846 / jeton : -yj_zHMulqH6-3wY1LEz6A
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : HXRL8B | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
[Connexion perdue : Socket closed]
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
resume 48ec5208-e56e-4d47-9319-b53dc690e628 al5WswuJVRpT0efMGY3tNA
Mot : __a___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : HXRL8B | joueurs : ["Alice","Bob"]
d
ERREUR INVALID_STATE : La partie n'est pas en cours : EN_ATTENTE

PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Bob  
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Bob
join HXRL8B
Session mémorisée : 48ec5208-e56e-4d47-9319-b53dc690e628 / jeton : al5WswuJVRpT0efMGY3tNA
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : __a___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : HXRL8B | joueurs : ["Alice","Bob"]
e
ERREUR INVALID_STATE : La partie n'est pas en cours : EN_ATTENTE
Mot : __a___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : HXRL8B | joueurs : ["Alice","Bob"]
d
ERREUR PLAYER_NOT_ALLOWED : Session non attachée à cette connexion
```

## Test 2 bis : reprise d'une session depuis une autre connexion

Alice a repris la session de Bob (avec son `session_id` et son jeton) par erreur. Le serveur
l'accepte et détache la session de l'ancienne connexion : Bob reçoit ensuite
`PLAYER_NOT_ALLOWED : Session non attachée à cette connexion` (section 7.5 du protocole).

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
new 2
Session mémorisée : 46c26c51-f0d7-4d35-9185-278f87b75e7e / jeton : S19YuUfYcPmd_4vuIH4fVQ
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : QZH365 | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
a
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
resume 46c26c51-f0d7-4d35-9185-278f87b75e7e S19YuUfYcPmd_4vuIH4fVQ
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : ______ | état : EN_COURS | erreurs : 2 (reste 5) | joueurs : ["Alice","Bob"] | votre tour : true
mot souris
Mot : souris | état : GAGNEE | erreurs : 2 (reste 5) | coup : GAGNANT | mot complet : souris | joueurs : ["Alice","Bob"] | vainqueur : Alice (vous)
new 2
Session mémorisée : 5ea91f0c-1c64-43bb-91a5-62ce3a389a49 / jeton : INOCNtC_EALOCBp6DgAWYA
Mot : ____ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : SYZTSG | joueurs : ["Alice"]
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
a
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : __a_ | état : EN_ATTENTE | erreurs : 1 (reste 6) | code : SYZTSG | joueurs : ["Alice","Bob"]
e
ERREUR INVALID_STATE : La partie n'est pas en cours : EN_ATTENTE
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
c
Mot : c_a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : chat | état : GAGNEE | erreurs : 1 (reste 6) | mot complet : chat | joueurs : ["Alice","Bob"] | vainqueur : Bob

PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Bob
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Bob
join QZH365
Session mémorisée : 6467aa1d-d54b-4ddf-9a34-65cfa418e90b / jeton : yjRq_S37GwjNsCp3gqUQNw
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : ______ | état : EN_ATTENTE | erreurs : 1 (reste 6) | code : QZH365 | joueurs : ["Alice","Bob"]
e
ERREUR INVALID_STATE : La partie n'est pas en cours : EN_ATTENTE
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
e
Mot : ______ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : souris | état : GAGNEE | erreurs : 2 (reste 5) | mot complet : souris | joueurs : ["Alice","Bob"] | vainqueur : Alice
join SYZTSG
Session mémorisée : 40144d17-ebb4-4b8f-9c63-286e295aa514 / jeton : yxVEeVYtU5kiLAnMZ8V4cA
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
e
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
[Connexion perdue : Socket closed]
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Bob
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Bob
resume 40144d17-ebb4-4b8f-9c63-286e295aa514 yxVEeVYtU5kiLAnMZ8V4cA
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
mot chat
Mot : chat | état : GAGNEE | erreurs : 1 (reste 6) | coup : GAGNANT | mot complet : chat | joueurs : ["Alice","Bob"] | vainqueur : Bob (vous)
```

## Test 3 : idempotence et messages invalides

Une requête rejouée avec le même `request_id` renvoie la réponse mémorisée (la lettre n'est
pas rejouée), y compris après une coupure et un `resume`. Les messages invalides renvoient
`INVALID_MESSAGE` ou `INVALID_LETTER` sans fermer la connexion.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
new
Session mémorisée : cdebc947-d6e6-416b-8fe7-d0c9077c7a66 / jeton : mP9-9PC3lNiCoIlFpIG0MQ
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7)
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE
raw {"type":"LETTER","request_id":100,"session_id":"cdebc947-d6e6-416b-8fe7-d0c9077c7a66","payload":{"letter":"w"}}
Mot : __a___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
raw {"type":"LETTER","request_id":100,"session_id":"cdebc947-d6e6-416b-8fe7-d0c9077c7a66","payload":{"letter":"w"}}
Mot : __a___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
w
Mot : __a___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE
raw {"type":"LETTER","request_id":102,"session_id":"cdebc947-d6e6-416b-8fe7-d0c9077c7a66","payload":{"letter":"x"}}
Mot : __a___ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target\pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000 Alice
Commandes : new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id token] | raw <json> | quit
Bienvenue Alice
resume cdebc947-d6e6-416b-8fe7-d0c9077c7a66 mP9-9PC3lNiCoIlFpIG0MQ
Mot : __a___ | état : EN_COURS | erreurs : 2 (reste 5)
raw {"type":"LETTER","request_id":102,"session_id":"cdebc947-d6e6-416b-8fe7-d0c9077c7a66","payload":{"letter":"x"}}
Mot : __a___ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE
raw pas du json
ERREUR INVALID_MESSAGE : JSON mal formé
raw {"type":"TRUC","request_id":1}
ERREUR INVALID_MESSAGE : Type inconnu : TRUC
raw {"type":"LETTER","request_id":1,"session_id":"<id>","payload":{}}
ERREUR INVALID_MESSAGE : 'letter' est obligatoire
mot ab1
ERREUR INVALID_LETTER : Un mot ne contient que des lettres.
```