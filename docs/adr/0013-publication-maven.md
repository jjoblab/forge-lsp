# ADR 0013 — La publication Maven de l'hôte unique : la branche `maven`

- **Date** : 2026-12-09 (lot L13)
- **Statut** : acceptée

## Contexte

joide (l'IDE Android, SEUL consommateur de forge-lsp — projet directeur :
c'est forge-lsp qui s'adapte) n'embarque pas les distributions assemblées
(zip `bin/` + `lib/`) : sur ART, l'hôte appelle `LspServerFactory` dans son
propre processus (docs/editeurs/codeide.md §1) — il lui faut les
BIBLIOTHÈQUES. Or le dépôt n'a AUCUN canal de publication : le
`jitpack.yml` référençait une tâche inexistante, les seuls artefacts
produits étaient les zips de distribution.

Le dépôt frère forge a déjà résolu ce problème pour sa face hôte : une
branche orpheline `maven` servie en lecture anonyme par GitHub
(`raw.githubusercontent.com`), consommée par JoIDE sans cloner ni publier
localement. Le précédent existe, il est éprouvé par la CI de code-lsp.

## Options

1. **JitPack** (`com.github.jjoblab.forge-lsp:*`). Rejeté comme canal
   PRINCIPAL : le build JitPack réclame des dépôts que la plateforme
   n'offre pas tels quels (intellij-dependencies via cache-redirector,
   Google pour d8) et le résultat n'est pas sous notre contrôle. Le
   `jitpack.yml` reste ce qu'il est (opportuniste) — sans promesse.
2. **GitHub Releases (zip téléchargés à l'exécution)**. Rejeté : une
   dépendance de build est plus honnête qu'un téléchargement à la
   première utilisation (l'app doit marcher hors ligne dès l'install).
3. **La branche `maven`** (le précédent forge) — retenu : dépôt Maven
   ordinaire, résolution Gradle standard, aucun outil supplémentaire.

## Décision

1. **Neuf modules publiés, groupe `jo.forge.lsp`, version = version du
   dépôt** : `workspace-model`, `provider-api`, `provider-static`,
   `provider-file`, `lsp-core`, `server-common`, `engine-java`,
   `engine-kotlin`, `engine-xml`. La configuration vit dans le bloc
   `subprojects` du build racine (après l'application de Kotlin) ;
   publication `hote` vers le dépôt `staging`
   (`build/maven-staging`).
2. **EXCLUS, volontairement** :
   - `server-java|kotlin|xml|all` : assemblages de DISTRIBUTIONS (le
     lanceur CLI, les scripts `bin/`), pas des bibliothèques — l'hôte
     appelle la fabrique directement ;
   - `engine-kotlin-k2` : 55 Mo de `kotlin-compiler-embeddable` — sur
     ART l'étage 2 se provisionne à part (ADR 0011), jamais en dépendance
     forcée ; l'hôte qui veut l'oracle l'assemble lui-même ;
   - `provider-gradle` : script d'initialisation Gradle, bureau
     uniquement ;
   - `testing` : le harnais de test des server-*.
3. **`ecj-art` reste compileOnly dans engine-java** : l'hôte l'ajoute
   LUI-MÊME (`com.github.jjoblab.forge:ecj-art:3.40.0-1`, JitPack) — le
   miroir exact du compagnon de code-lsp (le serveur embarquait le jar
   ECJ, l'hôte de bureau aussi). Le POM ne l'entraîne pas.
4. **`tools/publier-maven.sh`** régénère la branche : neuf publications
   vers le staging, clone propre, branche orpheline `maven` (README du
   dépôt + `jo/forge/lsp/**`), poussée. L'URL d'origine (et son éventuel
   jeton) reste dans la configuration git — jamais dans le script ni
   dans la branche publiée.
5. **`--sans-pousser`** : le script sait s'arrêter avant la poussée
   (revue locale de la branche avant publication).

## Conséquences

- joide consomme par un dépôt Maven standard :
  `maven(url = "https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/")`
  avec `content { includeGroup("jo.forge.lsp") }`.
- AGP d8 dexe les jars dans l'app (minSdk 26, la même voie que code-lsp
  — le pack ART reste la distribution vérifiée pour les autres hôtes).
- Chaque version du dépôt doit REPUBLIER la branche (le script, appelé
  depuis la racine à jour) — la branche n'est jamais automatique.
- La branche `maven` est de la SORTIE de build : aucune revue de code
  dessus, son README documente ce qu'elle sert et comment la régénérer.
