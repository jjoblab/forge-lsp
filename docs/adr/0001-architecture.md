# ADR 0001 — Architecture : modules, règles de dépendance, vérification par le build

- **Date** : 2026-12-07 (lot L0)
- **Statut** : acceptée

## Contexte

Le prompt de mission (§4) fixe l'architecture cible : quinze modules Gradle,
des règles de dépendance strictes (les moteurs ne se connaissent pas ;
`workspace-model` ne dépend de rien ; les serveurs assemblent), et
l'interdit absolu de `code-lsp` et du moteur Forge. L'expérience des dépôts
frères (forge, code-lsp) montre que des règles seulement DOCUMENTÉES
pourrissent : la question n'est pas « quelles règles » mais « qui les
vérifie, et quand ».

## Options

1. **Documenter les règles** (README + diagrammes). Rejeté : rien ne les
   vérifie ; la dérive est silencieuse.
2. **Un outil externe** (ArchUnit, dependency-analysis-gradle-plugin).
   Rejeté pour L0 : ces outils vérifient le bytecode des classes mais mal
   les dépendances entre MODULES Gradle, et ajoutent des dépendances de
   build à épingler/maintenir — le budget de la fondation est mieux dépensé
   dans une garde maison de ~120 ligns qui lit exactement ce qui nous
   intéresse.
3. **Une tâche maison `checkArchitecture`** dans le build racine, qui lit
   les configurations Gradle RÉELLES (pas les intentions), refuse les
   coordonnées interdites, scanne le bytecode des jars PRODUITS à la
   recherche des paquets interdits (elle attrape aussi le copié-collé),
   détecte les cycles par DFS, et dont la table des règles vit à côté du
   code qu'elle gouverne.

## Choix

L'option 3. La table `autorisations` (module → dépendances de projet
autorisées) vit dans `build.gradle.kts` à la racine ; la modifier est un
acte délibéré qui se consigne (cette ADR se met à jour).

Le test négatif exigé par le critère d'acceptation du lot L0 est un test
d'INTÉGRATION exécuté en CI après le passage vert : une dépendance de
projet interdite (`provider-static → engine-java`) est injectée dans le
build, `checkArchitecture` doit échouer en NOMMANT la faute, puis le
fichier est restauré. Une dépendance de projet est utilisée (et non une
coordonnée `code-lsp`) pour que l'injection soit résoluble : l'échec
prouvé est bien celui de la GARDE, pas celui d'une résolution réseau.

## Détails tranchés

- Les configurations résolues de CHAQUE module sont parcourues (pas
  seulement `implementation`) : une dépendance interdite passée par
  `api`, `testImplementation` ou une configuration personnalisée est
  attrapée pareil.
- Le bytecode scanné est celui des JARS PRODUITS (`tasks.withType(Jar)`) :
  la garde s'applique à ce qui sort du dépôt, pas seulement aux sources.
- `ecj-art` (coordonnées `jo.forge` (branche maven du dépôt forge)) est réservé à
  `engine-java` (D2) : le groupe entier est refusé ailleurs.
- Cycle : DFS avec trois états ; le chemin complet est nommé dans l'erreur.
- `provider-gradle` ne dépend de RIEN : le script d'initialisation Gradle
  est livré en RESSOURCE (D5 — il tourne dans la JVM de Gradle de
  l'utilisateur, jamais dans le serveur).

## Conséquences

- Ajouter un module = l'ajouter à la table sous peine d'échec immédiat
  (contrôle positif : un module inconnu est une faute).
- Les tests unitaires de la logique d'architecture sont différés : la
  garde est testée par intégration réelle en CI (le test négatif), ce qui
  teste la tâche VRAIE, pas une copie. Si la logique grossit (> ~300
  lignes), l'extraire dans un module testable sera une ADR à part.
- La vérification du bytecode cible les PRÉFIXES de paquets interdits
  (`jo/forge/engine/`, `jo/codeide/`, `com/github/jjoblab/code-lsp/`) —
  les paquets propres `jo/forge/lsp/` ne sont pas confondus avec
  l'interdit `jo/forge/engine/` (préfixe complet, pas à la troncature).
