# Sorties de tests (console)

Tests manuels faits avec le jar tout-en-un, serveur et clients sur la même machine
(Windows, `localhost:5000`). Les clients sont coupés brutalement avec `Ctrl+C`.
La saisie se mélange parfois avec les affichages asynchrones du serveur.

Durée de tour du serveur : chronomètre désactivé (`"-Dpendu.tour=0"`) pour les tests 1 à 5, et 9 à 12,
durée par défaut de 30 s pour les tests 6 et 13, et `"-Dpendu.tour=5"` pour le test 7. Pour le test 8,  
le serveur est lancé avec `"-Dpendu.reprise=10" "-Dpendu.purge=2" "-Dpendu.tour=0"` : une session  
déconnectée expire après 10 secondes, et la purge passe toutes les 2 secondes. L'affichage
`Session : <id>` à la création d'une partie a été ajouté en cours de série : les tests 1 à 3
ne l'ont pas.

## Test 1 : comptes

Un `login` sur un compte inexistant est refusé (`AUTH_FAILED`), `register` crée le compte.
Depuis une autre connexion : un pseudonyme déjà pris donne `USER_EXISTS`, un mauvais mot de passe
`AUTH_FAILED`, et toute requête avant `register` ou `login` est refusée (`INVALID_STATE`).

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
ERREUR AUTH_FAILED : Pseudo ou mot de passe incorrect
register Alice secret1
Bienvenue Alice
 
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
register Alice autre1
ERREUR USER_EXISTS : Pseudo déjà pris
login Alice mauvais
ERREUR AUTH_FAILED : Pseudo ou mot de passe incorrect
new
ERREUR INVALID_STATE : REGISTER ou LOGIN est obligatoire avant toute autre requête
```

## Test 2 : reprise en solo

Après chaque coupure, `login` indique les parties reprenables du compte et `resume` restaure
l'état exact (mot masqué, erreurs). Il n'y a plus de jeton : la session est reconnue grâce au
compte. Une lettre déjà jouée avant la coupure donne `DEJA_PROPOSEE`.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7)
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
e
Mot : _e_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : CORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
Parties reprenables : ["b502fe83-f6df-4050-b8a8-9232182a1c18"]  (tapez 'resume <session_id>')
resume
Mot : _e_ | état : EN_COURS | erreurs : 1 (reste 6)
j
Mot : je_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : CORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
Parties reprenables : ["b502fe83-f6df-4050-b8a8-9232182a1c18"]  (tapez 'resume <session_id>')
resume b502fe83-f6df-4050-b8a8-9232182a1c18
Mot : je_ | état : EN_COURS | erreurs : 1 (reste 6)
e
Mot : je_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE
mot jeu
Mot : jeu | état : GAGNEE | erreurs : 1 (reste 6) | coup : GAGNANT | mot complet : jeu
```

## Test 3 : reprise à deux joueurs

Alice crée une partie à deux (`new 2`), Bob la rejoint avec le code. Quand Alice est coupée, Bob
voit la partie repasser `EN_ATTENTE` et ses coups sont refusés (`INVALID_STATE`). À la reprise
d'Alice, la partie repasse `EN_COURS` chez les deux, et Alice n'a pas la main
(`PLAYER_NOT_ALLOWED : Ce n'est pas votre tour`). La partie se termine par la règle de la
dernière erreur : Bob commet la septième erreur, il perd et Alice gagne.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new 2
Mot : ____ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : 53BK3G | joueurs : ["Alice"]
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
a
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
Parties reprenables : ["e8e69a1c-ab37-4ee4-8be6-3ce46b17a915"]  (tapez 'resume <session_id>')
resume
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
c
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
c
Mot : c_a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 2 (reste 5) | joueurs : ["Alice","Bob"] | votre tour : true
e
Mot : c_a_ | état : EN_COURS | erreurs : 3 (reste 4) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 4 (reste 3) | joueurs : ["Alice","Bob"] | votre tour : true
g
Mot : c_a_ | état : EN_COURS | erreurs : 5 (reste 2) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : cha_ | état : EN_COURS | erreurs : 5 (reste 2) | joueurs : ["Alice","Bob"] | votre tour : true
i
Mot : cha_ | état : EN_COURS | erreurs : 6 (reste 1) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : cha_ | état : PERDUE | erreurs : 7 (reste 0) | mot complet : chat | joueurs : ["Alice","Bob"] | vainqueur : Alice (vous)
 
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Bob secret2
Bienvenue Bob
join 53BK3G
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : __a_ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : 53BK3G | joueurs : ["Alice","Bob"]
b
ERREUR INVALID_STATE : La partie n'est pas en cours : EN_ATTENTE
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
b
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
d
Mot : c_a_ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 3 (reste 4) | joueurs : ["Alice","Bob"] | votre tour : true
f
Mot : c_a_ | état : EN_COURS | erreurs : 4 (reste 3) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : c_a_ | état : EN_COURS | erreurs : 5 (reste 2) | joueurs : ["Alice","Bob"] | votre tour : true
h
Mot : cha_ | état : EN_COURS | erreurs : 5 (reste 2) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
Mot : cha_ | état : EN_COURS | erreurs : 6 (reste 1) | joueurs : ["Alice","Bob"] | votre tour : true
j
Mot : cha_ | état : PERDUE | erreurs : 7 (reste 0) | coup : PERDANT | mot complet : chat | joueurs : ["Alice","Bob"] | vainqueur : Alice
```

## Test 4 : propriété d'une session

Une session appartient à un compte. Bob ne peut pas reprendre celle d'Alice
(`PLAYER_NOT_ALLOWED : Cette session n'est pas la vôtre`). Alice, elle, peut la reprendre depuis
une autre connexion : la session est alors détachée de l'ancienne (section 8.5 du protocole), qui
reçoit un dernier `STATE` puis `PLAYER_NOT_ALLOWED : Session non attachée à cette connexion` au
coup suivant. Les `login Bob secret2` tapés par erreur montrent qu'un second `login` sur la même
connexion est refusé (`INVALID_STATE`).

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new
Session : 948d1181-68f1-4660-8ef6-2d7b3133303d
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7)
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7)
b
ERREUR PLAYER_NOT_ALLOWED : Session non attachée à cette connexion
login Bob secret2
ERREUR INVALID_STATE : Déjà authentifié sur cette connexion
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Bob secret2
Bienvenue Bob
resume 948d1181-68f1-4660-8ef6-2d7b3133303d
ERREUR PLAYER_NOT_ALLOWED : Cette session n'est pas la vôtre
 
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
resume 948d1181-68f1-4660-8ef6-2d7b3133303d
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7)
login Bob secret2
ERREUR INVALID_STATE : Déjà authentifié sur cette connexion
d
Mot : d_a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE
```

## Test 5 : idempotence et messages invalides

Une requête renvoyée avec le même `request_id` renvoie la réponse mémorisée : la lettre n'est
pas rejouée, y compris après une coupure et un `resume`. Les messages invalides renvoient
`INVALID_MESSAGE` ou `INVALID_LETTER` sans fermer la connexion. Le client console filtre déjà
`ab` ; la commande `raw` permet de montrer que le serveur le refuse aussi.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
Parties reprenables : ["04eb419b-cb22-420e-bfdd-7c7dd84517ab"]  (tapez 'resume <session_id>')
new
Session : 5d4210ab-3e72-43ea-9252-8faae077dd34
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7)
a
Mot : __a_ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE
raw {"type":"LETTER","request_id":100,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"w"}}
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
raw {"type":"LETTER","request_id":100,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"w"}}
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
w
Mot : __a_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE
raw {"type":"LETTER","request_id":102,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"x"}}
Mot : __a_ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
Parties reprenables : ["5d4210ab-3e72-43ea-9252-8faae077dd34","04eb419b-cb22-420e-bfdd-7c7dd84517ab"]  (tapez 'resume <session_id>')
resume 5d4210ab-3e72-43ea-9252-8faae077dd34
Mot : __a_ | état : EN_COURS | erreurs : 2 (reste 5)
raw {"type":"LETTER","request_id":102,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"x"}}
Mot : __a_ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE
raw pas du json
ERREUR INVALID_MESSAGE : JSON mal formé
raw {"type":"TRUC","request_id":1}
ERREUR INVALID_MESSAGE : Type inconnu : TRUC
raw {"type":"LETTER","request_id":1,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{}}
ERREUR INVALID_MESSAGE : 'letter' est obligatoire
mot ab1
ERREUR INVALID_LETTER : Un mot ne contient que des lettres.
lettre ab
Commande invalide : une seule lettre ou une commande connue
lettre 1
Commande invalide : une seule lettre ou une commande connue
ab
Commande invalide : une seule lettre ou une commande connue
1
ERREUR INVALID_LETTER : Une seule lettre est attendue.
raw {"type":"LETTER","request_id":103,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"1"}}
ERREUR INVALID_LETTER : Une seule lettre est attendue.
raw {"type":"LETTER","request_id":103,"session_id":"5d4210ab-3e72-43ea-9252-8faae077dd34","payload":{"letter":"ab"}}
ERREUR INVALID_LETTER : Une seule lettre est attendue
```

## Test 6 : rejeu après une réponse perdue

La commande `perdre <lettre>` envoie une lettre, laisse le serveur la traiter, jette la réponse
et coupe la connexion. `reconnexion` rétablit la connexion (`LOGIN` puis `RESUME`) et renvoie la
lettre avec le même `request_id`. Le `STATE` de la reprise montre que la lettre est déjà
comptée ; le rejeu renvoie le résultat du coup d'origine, et le nombre d'erreurs n'augmente pas
une deuxième fois.

Le dernier `perdre j` est une nouvelle requête (nouvel `request_id`) sur une lettre déjà jouée :
la réponse `DEJA_PROPOSEE` confirme que la première lettre `j` n'a été appliquée qu'une fois.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Julie motdepasse
Bienvenue Julie
new
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | temps : 30 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | temps : 30 s
perdre e
[Réponse perdue, connexion coupée : tapez 'reconnexion']
reconnexion
[Rejeu de la requête 1796484413644 (LETTER)]
Bienvenue Julie
Parties reprenables : ["30a39054-a80a-45d8-bc82-3783dbbce939"]  (tapez 'resume <session_id>')
Mot : _e_ | état : EN_COURS | erreurs : 1 (reste 6) | temps : 30 s
Mot : _e_ | état : EN_COURS | erreurs : 1 (reste 6) | coup : CORRECTE | temps : 30 s
b
Mot : _e_ | état : EN_COURS | erreurs : 2 (reste 5) | coup : INCORRECTE | temps : 30 s
perdre c
[Réponse perdue, connexion coupée : tapez 'reconnexion']
reconnexion
[Rejeu de la requête 1796484413648 (LETTER)]
Bienvenue Julie
Parties reprenables : ["30a39054-a80a-45d8-bc82-3783dbbce939"]  (tapez 'resume <session_id>')
Mot : _e_ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 30 s
Mot : _e_ | état : EN_COURS | erreurs : 3 (reste 4) | coup : INCORRECTE | temps : 30 s
perdre j
[Réponse perdue, connexion coupée : tapez 'reconnexion']
reconnexion
[Rejeu de la requête 1796484413651 (LETTER)]
Bienvenue Julie
Parties reprenables : ["30a39054-a80a-45d8-bc82-3783dbbce939"]  (tapez 'resume <session_id>')
Mot : je_ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 30 s
Mot : je_ | état : EN_COURS | erreurs : 3 (reste 4) | coup : CORRECTE | temps : 30 s
perdre j
[Réponse perdue, connexion coupée : tapez 'reconnexion']
reconnexion
[Rejeu de la requête 1796484413654 (LETTER)]
Bienvenue Julie
Parties reprenables : ["30a39054-a80a-45d8-bc82-3783dbbce939"]  (tapez 'resume <session_id>')
Mot : je_ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 30 s
Mot : je_ | état : EN_COURS | erreurs : 3 (reste 4) | coup : DEJA_PROPOSEE | temps : 30 s
u
Mot : jeu | état : GAGNEE | erreurs : 3 (reste 4) | coup : GAGNANT | mot complet : jeu
```

## Test 7 : chronomètre

Serveur lancé avec `"-Dpendu.tour=5"` : chaque tour dure 5 secondes. Le `STATE` contient alors
`temps` (secondes restantes du tour).

### 7.1 En solo

Chaque délai dépassé ajoute une erreur, jusqu'à la défaite. Un coup arrivé après l'échéance reçoit
d'abord un `STATE` à jour (l'erreur est déjà comptée), puis `ERROR TIMEOUT`, et n'est pas appliqué.
Le même coup renvoyé ensuite est accepté.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 2 (reste 5) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 4 (reste 3) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 5 (reste 2) | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 6 (reste 1) | temps : 5 s
Mot : ___ | état : PERDUE | erreurs : 7 (reste 0) | mot complet : jeu
new
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | temps : 5 s
a
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | temps : 5 s
a
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | temps : 2 s
a
Mot : ______ | état : EN_COURS | erreurs : 2 (reste 5) | temps : 5 s
ERREUR TIMEOUT : Temps écoulé : votre tour est perdu.
Mot : ______ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 5 s
b
Mot : ______ | état : EN_COURS | erreurs : 4 (reste 3) | coup : INCORRECTE | temps : 5 s
Mot : ______ | état : EN_COURS | erreurs : 5 (reste 2) | temps : 5 s
s
Mot : s____s | état : EN_COURS | erreurs : 5 (reste 2) | coup : CORRECTE | temps : 5 s
o
Mot : s____s | état : EN_COURS | erreurs : 6 (reste 1) | temps : 5 s
ERREUR TIMEOUT : Temps écoulé : votre tour est perdu.
o
Mot : so___s | état : EN_COURS | erreurs : 6 (reste 1) | coup : CORRECTE | temps : 5 s
Mot : so___s | état : PERDUE | erreurs : 7 (reste 0) | mot complet : souris
```

### 7.2 À deux joueurs

Un délai dépassé fait passer le tour sans ajouter d'erreur. Un coup proposé hors de son tour est
refusé (`PLAYER_NOT_ALLOWED`). Une lettre déjà proposée (`DEJA_PROPOSEE`) ne relance pas le
chronomètre.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new 2
Mot : ___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : KYK96H | joueurs : ["Alice"]
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
aMot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
a
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
a
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
a
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
a
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 4 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 4 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 4 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 3 s
a
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | joueurs : ["Alice","Bob"] | votre tour : true | temps : 3 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
mot motMot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
 
Mot : mot | état : GAGNEE | erreurs : 1 (reste 6) | coup : GAGNANT | mot complet : mot | joueurs : ["Alice","Bob"] | vainqueur : Alice (vous)
 
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Bob secret2
Bienvenue Bob
join  KYK96H
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
b
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
b
ERREUR PLAYER_NOT_ALLOWED : Ce n'est pas votre tour
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true | temps : 5 s
Mot : ___ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : false | temps : 5 s
Mot : mot | état : GAGNEE | erreurs : 1 (reste 6) | mot complet : mot | joueurs : ["Alice","Bob"] | vainqueur : Alice
```

### 7.3 Chronomètre et `DEJA_PROPOSEE`

Une lettre déjà proposée n'est pas un coup valide : elle ne relance pas le chrono, `temps` continue
de descendre (de 5 s à 1 s) jusqu'au dépassement. Le mot proposé trop tard (`mot dragon`) reçoit
`TIMEOUT`, puis le même mot renvoyé est accepté.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | temps : 5 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE | temps : 5 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 4 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 4 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 3 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 3 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 3 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 3 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 2 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 2 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 2 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 2 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 1 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 1 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 1 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 1 s
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : DEJA_PROPOSEE | temps : 1 s
a
Mot : __a___ | état : EN_COURS | erreurs : 1 (reste 6) | temps : 5 s
ERREUR TIMEOUT : Temps écoulé : votre tour est perdu.
a
Mot : __a___ | état : EN_COURS | erreurs : 1 (reste 6) | coup : DEJA_PROPOSEE | temps : 3 s
Mot : __a___ | état : EN_COURS | erreurs : 2 (reste 5) | temps : 5 s
mot dragon
Mot : __a___ | état : EN_COURS | erreurs : 3 (reste 4) | temps : 5 s
ERREUR TIMEOUT : Temps écoulé : votre tour est perdu.
mot Mot : __a___ | état : EN_COURS | erreurs : 4 (reste 3) | temps : 5 s
    dragon
Mot : dragon | état : GAGNEE | erreurs : 4 (reste 3) | coup : GAGNANT | mot complet : dragon
```

## Test 8 : forfait notifié

Alice crée une partie à deux, Bob la rejoint, Alice joue une lettre puis est coupée (`Ctrl+C`).
Bob voit la partie repasser `EN_ATTENTE`. Quand la session d'Alice expire (ici après 10 s),
Alice perd par forfait et Bob reçoit aussitôt un `STATE` spontané : `PERDUE`, avec le mot révélé
et `vainqueur : Bob (vous)`. Il n'a rien tapé entre-temps.
Le bloc montre d'abord la console d'Alice (coupée par `Ctrl+C`), puis celle de Bob.

```text
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Alice secret1
Bienvenue Alice
new 2
Session : 97b953eb-6835-4ea1-847b-de10b72e7f50
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : V2G8UE | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
a
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | coup : CORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> 

PS C:\Users\Thom5\Documents\M1\Réseaux\projet_réseaux_pendu\projet_reseaux> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole localhost 5000
Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> | <lettre> | mot <mot> | save | resume [session_id] | reconnexion | perdre <lettre> | raw <json> | quit
login Bob secret2
Bienvenue Bob
join V2G8UE
Session : 05214c1c-cad3-4bc6-967a-2e9f0a45168d
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : __a___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : __a___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : V2G8UE | joueurs : ["Alice","Bob"]
Mot : __a___ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : dragon | joueurs : ["Alice","Bob"] | vainqueur : Bob (vous)
```

## Test 9 : abandon (`QUIT`)

Chronomètre désactivé (`"-Dpendu.tour=0"`). La commande console `abandonner` envoie `QUIT`
(la commande `quit` ferme la console).

### 9.1 En solo

L'abandon termine la partie tout de suite : état `PERDUE`, mot révélé, pas de vainqueur.

```text
login Alice secret1
Bienvenue Alice
new
Session : 03d380ea-7f10-4b23-a12e-e85400797ab0
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7)
e
Mot : ____ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE
abandonner
Mot : ____ | état : PERDUE | erreurs : 1 (reste 6) | mot complet : chat
```

### 9.2 À deux joueurs, après un coup

Alice joue une lettre (erreur), puis abandonne : Bob gagne par forfait et reçoit aussitôt un
`STATE` spontané.

```text
# Alice
login Alice secret1
Bienvenue Alice
new 2
Session : ea00b9c0-848d-4afc-8a06-f0125e27b257
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : UM9XJ8 | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
e
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | coup : INCORRECTE | joueurs : ["Alice","Bob"] | votre tour : false
abandonner
Mot : ______ | état : PERDUE | erreurs : 1 (reste 6) | mot complet : dragon | joueurs : ["Alice","Bob"] | vainqueur : Bob

# Bob
login Bob secret2
Bienvenue Bob
join UM9XJ8
Session : 50b4bd8b-dea1-4574-b556-7a1282524287
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : ______ | état : EN_COURS | erreurs : 1 (reste 6) | joueurs : ["Alice","Bob"] | votre tour : true
Mot : ______ | état : PERDUE | erreurs : 1 (reste 6) | mot complet : dragon | joueurs : ["Alice","Bob"] | vainqueur : Bob (vous)
```

### 9.3 Abandon sur une partie déjà terminée

Sans effet : le serveur renvoie l'état final, sans erreur.

```text
login Alice secret1
Bienvenue Alice
new
Session : 05ce642a-bf8f-4d27-a405-d28c66c491a7
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7)
abandonner
Mot : ______ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : souris
abandonner
Mot : ______ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : souris
```

### 9.4 Annulation : abandon avant tout coup

Tant qu'aucun coup n'a été joué, abandonner n'est pas une défaite pour celui qui reste : la partie
se termine à l'état `PERDUE` pour les deux joueurs, **sans vainqueur** (pas de champ `vainqueur`).

```text
# Alice
login Alice secret1
Bienvenue Alice
new 2
Session : b6bf7643-ee00-4a96-8650-8a4f9466c63b
Mot : ____ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : B5R8FP | joueurs : ["Alice"]
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
abandonner
Mot : ____ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : chat | joueurs : ["Alice","Bob"]

# Bob
login Bob secret2
Bienvenue Bob
join B5R8FP
Session : afa01c0d-8ac3-4008-b170-986846402fa4
Mot : ____ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
Mot : ____ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : chat | joueurs : ["Alice","Bob"]
```

## Test 10 : salles publiques et lobby

Chronomètre désactivé (`"-Dpendu.tour=0"`). `new 2 public` crée une salle publique ; `salles` envoie
`LIST_ROOMS` et affiche les salles ouvertes. Une salle est listée si elle est publique, en
attente d'un second joueur, et si son créateur est connecté. Le créateur ne la voit pas dans sa
propre liste. Une fois la salle pleine, elle disparaît de la liste. Une partie privée (`new 2`)
n'est jamais listée. `new 1 public` est refusé par le serveur (`INVALID_MESSAGE`). La console exige
le nombre de joueurs avant `public` : `new public` est refusé côté console.

```text
# Alice
login Alice secret1
Bienvenue Alice
new 2 public
Session : b69bcee0-167c-4819-99a6-8a453d314e6b
Mot : ___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : C7LX87 | joueurs : ["Alice"]
salles
Aucune salle ouverte.
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
new 2
Session : 6fabe185-209f-482f-a8ad-2e89cd3f58d5
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : 74BWC2 | joueurs : ["Alice"]
new public
Commande invalide : For input string: "public"
new 1 public
ERREUR INVALID_MESSAGE : 'public' n'a de sens que pour une partie à deux

# Bob
login Bob secret2
Bienvenue Bob
salles
Salle C7LX87 | hôte : Alice | joueurs : 1/2  (tapez 'join C7LX87')
join C7LX87
Session : e3d589ac-86eb-4a0d-bb3e-a05df91c4c74
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
salles
Aucune salle ouverte.
salles
Aucune salle ouverte.
```

## Test 11 : discussion (`CHAT`)

Chronomètre désactivé (`"-Dpendu.tour=0"`). La commande `chat <message>` envoie `CHAT` ; la
réponse est `[Message envoyé à N joueur(s)]` (`CHAT_OK`, avec `delivered`), et l'adversaire reçoit
`<pseudo> message` (`CHAT_MESSAGE`).

### 11.1 Discussion, historique et reprise

Alice crée une salle publique et écrit avant que quiconque soit là : personne ne reçoit le message
(`0 joueur(s)`). Bob la trouve avec `salles`, la rejoint et reçoit l'historique (`[historique]`),
puis les messages arrivent en direct dans les deux sens. Alice est ensuite coupée (`Ctrl+C`) ; Bob
écrit pendant son absence (`0 joueur(s)`). À sa reprise, Alice reçoit les quatre messages, dans
l'ordre, y compris celui de Bob écrit en son absence. Les blocs montrent la première console
d'Alice, celle de Bob, puis la nouvelle console d'Alice.

```text
# Alice (première connexion)
login Alice secret1
Bienvenue Alice
new 2 public
Session : 376466e0-52fe-40b6-9255-21d71312879f
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : UK2XF9 | joueurs : ["Alice"]
chat salut, j'attends
[Message envoyé à 0 joueur(s)]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
<Bob> coucou
chat on joue
[Message envoyé à 1 joueur(s)]
```
```text
# Bob
login Bob secret2
Bienvenue Bob
salles
Salle UK2XF9 | hôte : Alice | joueurs : 1/2  (tapez 'join UK2XF9')
join UK2XF9
Session : ca354d02-8209-4fdc-a061-4860bd7b82d1
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
[historique] <Alice> salut, j'attends
chat coucou
[Message envoyé à 1 joueur(s)]
<Alice> on joue
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : UK2XF9 | joueurs : ["Alice","Bob"]
chat tu es là ?
[Message envoyé à 0 joueur(s)]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : false
```
```text
# Alice (nouvelle connexion, après la coupure)
login Alice secret1
Bienvenue Alice
Parties reprenables : ["376466e0-52fe-40b6-9255-21d71312879f"]  (tapez 'resume <session_id>')
resume
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
[historique] <Alice> salut, j'attends
[historique] <Bob> coucou
[historique] <Alice> on joue
[historique] <Bob> tu es là ?
```

### 11.2 Limitation du débit

Au plus 5 messages par fenêtre de 10 secondes et par connexion. Six messages collés d'un coup : les
cinq premiers passent, le sixième est refusé (`RATE_LIMITED`).

```text
login Alice secret1
Bienvenue Alice
new 2 public
Session : bd095b33-352b-424c-9576-93d082984bc1
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : 5KYTQ2 | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
chat 1
chat 2
chat 3
chat 4
chat 5
chat 6[Message envoyé à 1 joueur(s)]
[Message envoyé à 1 joueur(s)]
[Message envoyé à 1 joueur(s)]
[Message envoyé à 1 joueur(s)]
[Message envoyé à 1 joueur(s)]

ERREUR RATE_LIMITED : Trop de messages : 5 au plus toutes les 10 secondes
```

### 11.3 Refus

Un texte vide est refusé (`INVALID_MESSAGE`) : la première ligne est une faute de frappe (sans `raw`),
refusée par la console, la deuxième est envoyée au serveur. Le chat n'existe pas en solo
(`INVALID_STATE`), et il est refusé sur une partie terminée (`INVALID_STATE`). Le début de la
console (reprise d'une ancienne partie) est omis.

```text
new 2 
Session : 6ab8ce57-6f3a-45f7-a34a-b051f6c83cfa
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : LRCQRD | joueurs : ["Alice"]
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
{"type":"CHAT","request_id":999,"session_id":"6ab8ce57-6f3a-45f7-a34a-b051f6c83cfa","payload":{"text":"   "}}
Commande invalide : une seule lettre ou une commande connue
raw {"type":"CHAT","request_id":999,"session_id":"6ab8ce57-6f3a-45f7-a34a-b051f6c83cfa","payload":{"text":"   "}}
ERREUR INVALID_MESSAGE : 'text' doit faire de 1 à 200 caractères
abandonner
Mot : ______ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : souris | joueurs : ["Alice","Bob"]
new
Session : 0210c9af-2c9c-43e0-9966-6b68d4509878
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7)
chat bonjour
ERREUR INVALID_STATE : Le chat n'existe que dans les parties à deux
abandonner
Mot : ______ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : dragon
new 2
Session : 804b8321-f1e5-461e-a07b-f9650bcdc4c6
Mot : ___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : AJD56L | joueurs : ["Alice"]
Mot : ___ | état : EN_COURS | erreurs : 0 (reste 7) | joueurs : ["Alice","Bob"] | votre tour : true
abandonner
Mot : ___ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : jeu | joueurs : ["Alice","Bob"]
chat bonjour
ERREUR INVALID_STATE : La partie est terminée
```

## Test 12 : persistance des parties (`parties.json`)

Les parties sont recopiées dans `parties.json` à chaque changement. Un arrêt brutal du serveur
ne les perd pas. Ce qui sort de la mémoire (purge) sort aussi du fichier.

### 12.1 Rechargement au démarrage

Le serveur est arrêté puis relancé : il recharge le fichier.

```
PS> java "-Dpendu.tour=0" -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar serveur.Serveur
[persistance] 1 partie(s) rechargée(s)
Serveur du pendu en écoute sur le port 5000
[+] /127.0.0.1:58540
[-] /127.0.0.1:58540

(arrêt brutal : Stop-Process -Id 19652 -Force, puis relance)

PS> java "-Dpendu.tour=0" -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar serveur.Serveur
[persistance] 2 partie(s) rechargée(s)
Serveur du pendu en écoute sur le port 5000
[+] /127.0.0.1:60411
[-] /127.0.0.1:60411
[+] /127.0.0.1:63843
[+] /127.0.0.1:63845
```

La console retrouve la partie et l'historique du chat après `login` puis `resume` :

```
login Charlie secret3
Bienvenue Charlie
Parties reprenables : ["c91c2aa0-a4ac-431e-9595-2e06229090ff"]  (tapez 'resume <session_id>')
resume
Mot : ___ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : 7ZX7EW | joueurs : ["Charlie"]
[historique] <Charlie> Helloooo
```

### 12.2 Arrêt brutal (`Stop-Process`, pas de `Ctrl+C`)

Charlie abandonne sa première partie, en crée une publique à deux et y écrit un message :

```
abandonner
Mot : ___ | état : PERDUE | erreurs : 0 (reste 7) | mot complet : mot | joueurs : ["Charlie"]
new 2 public
Session : 7b3d7a61-7c08-48f6-a248-d58afa332420
Mot : ______ | état : EN_ATTENTE | erreurs : 0 (reste 7) | code : YYRKFV | joueurs : ["Charlie"]
chat Hellooooo
[Message envoyé à 0 joueur(s)]
quit
```

Le serveur (pid 19652) est tué brutalement, puis on cherche les données dans le fichier :

```
PS> Stop-Process -Id 19652 -Force
PS> Select-String -Path parties.json -Pattern "Charlie","Hellooooo"
parties.json:18:      "auteur" : "Charlie",
parties.json:23:      "pseudo" : "Charlie",
parties.json:46:      "auteur" : "Charlie",
parties.json:47:      "texte" : "Hellooooo"
parties.json:51:      "pseudo" : "Charlie",
```

La partie abandonnée n'est plus dans `resumable` : seule la nouvelle partie reste reprenable.

### 12.3 Salle publique après redémarrage

Après la relance du serveur, Alice (autre console) ne voit pas la salle tant que son créateur n'est pas
reconnecté. Une fois Charlie revenu (`login` puis `resume`), la salle apparaît :

```
login Alice secret1
Bienvenue Alice
salles
Aucune salle ouverte.
```

Charlie s'est reconnecté (`login`, `resume`) entre les deux salles.

```
salles
Salle YYRKFV | hôte : Charlie | joueurs : 1/2  (tapez 'join YYRKFV')
```

## Test 13 : chiffrement TLS

Le TLS est facultatif par choix de conception : sans lui, le protocole reste lisible dans une capture réseau (Wireshark) et les tests ne demandent aucun certificat. Il est recommandé en usage réel. Le serveur et ses clients doivent être dans le même mode (13.2), et un serveur sans TLS le signale à chaque démarrage (13.3).

### 13.1 Serveur et client en TLS

```text
PS> java "-Dpendu.tls=true" "-Dpendu.keystorepass=<mdp>" -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar serveur.Serveur
[persistance] 3 partie(s) rechargée(s)
Serveur du pendu en écoute sur le port 5000 (TLS)

PS> java "-Dpendu.tls=true" -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole 127.0.0.1 5000
[Connexion chiffrée par TLS]
login Alice secret1
Bienvenue Alice
new
Session : 12126de0-ec1b-48af-b48a-597c71b9113d
Mot : ______ | état : EN_COURS | erreurs : 0 (reste 7) | temps : 30 s
```

### 13.2 Client en clair face à un serveur TLS

Le client ne reçoit que des octets TLS : il les lit comme une longueur de message, la rejette, et la connexion est perdue.

```text
PS> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar client.ClientConsole 127.0.0.1 5000
login Bob secret2
[Connexion perdue : Taille de message invalide : 352518912 ; tapez 'reconnexion']
```

Côté serveur :

```text
[tls] connexion refusée : Unsupported or unrecognized SSL message
```

Un client en clair qui reste silencieux est coupé au bout de 10 secondes :

```text
[tls] connexion refusée : Read timed out
```

### 13.3 Serveur sans TLS

```text
PS> java -cp target/pendu-reseau-1.0-SNAPSHOT-tout-en-un.jar serveur.Serveur
[persistance] 3 partie(s) rechargée(s)
Serveur du pendu en écoute sur le port 5000
[securite] TLS desactive : les mots de passe circulent en clair (activer avec -Dpendu.tls=true, voir README)
```