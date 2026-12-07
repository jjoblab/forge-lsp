# AGENTS.md — règles pour les agents (humains et IA) travaillant sur forge-lsp

Ce document reprend les conventions du prompt de mission fondateur
(`prompt-agent-forge-lsp.md`, 2026-12-07). Toute session future — humaine ou
agent — s'y tient. Les décisions déjà prises (§1 du prompt) ne se
rediscutent pas ; tout le reste se décide soi-même, se consigne en ADR et
continue.

## Les neufs décisions non négociables (résumé)

1. **D1** — Aucune dépendance vers `code-lsp` (lecture seule : référence de
   comportement, source de code à porter, même propriétaire, Apache-2.0).
2. **D2** — `ecj-art` (le patcheur ECJ pour ART) vit dans le dépôt Forge,
   publié comme artefact indépendant ; `forge-lsp` le consomme en binaire
   versionné, jamais comme code source du moteur.
3. **D3** — Jamais de dépendance au code du moteur Forge (`jo.forge.engine.*`,
   `api/`, `client/`). Seuls liens : l'artefact `ecj-art` et le schéma JSON
   du modèle d'espace de travail.
4. **D4** — Le schéma `workspace-model` appartient à `forge-lsp` ; Forge en
   vendore une copie (fichier + SHA-256, test de conformité).
5. **D5** — Gradle reste l'outil de build de l'utilisateur ; `forge-lsp` le
   lit, ne l'invoque pas en continu.
6. **D6** — ECJ reste le compilateur Java (3.40.0 patché pour ART).
7. **D7** — Kotlin à deux étages : moteur léger réactif (étage 1) ;
   étage « faisant autorité » optionnel basé sur le compilateur (étage 2,
   chargé à la demande).
8. **D8** — Kotlin 100 % (hors schémas et scripts Gradle), documentation en
   **français**, identifiants en **anglais**, **Java 17 uniquement**,
   `explicitApi()`, registre de provenance pour tout code ou donnée repris,
   notice EPL-2.0 pour ECJ.
9. **D9** — Le chantier 8 de la feuille de route Forge et
   `plan-refonte-code-lsp.md` sont remplacés par ce projet.

Valeurs par défaut (ajustables par ADR) : paquets `jo.forge.lsp.*`
(serveurs) et `jo.forge.ecjart.*` (patcheur), groupe JitPack
`com.github.jjoblab.forge-lsp`, licence Apache-2.0.

## Règles de travail

- **Les tests de `code-lsp` sont la spécification.** Pour chaque
  fonctionnalité portée : reprendre les tests existants, les adapter aux
  nouveaux paquets, les rendre verts. Ne JAMAIS supprimer ou affaiblir un
  test pour le faire passer ; un comportement qui change volontairement =
  ADR + test modifié.
- **Porter ≠ copier en vrac.** Réécrire la colle (hôte, régimes
  figé/vivant, ponts vers le moteur de build, états globaux). Tout fichier
  repris entre dans `docs/PROVENANCE.md` (origine, commit source, licence,
  date, modifications).
- **Dégradation honnête** : pas de modèle, modèle périmé, classpath
  incomplet, étage 2 absent → le serveur continue en mode limité et LE DIT
  (diagnostic d'information + `window/showMessage`), jamais de résultat
  faux silencieux.
- **Aucune décision silencieuse** : choix non trivial → ADR courte dans
  `docs/adr/` (contexte, options, choix, conséquences).
- **Mesurer avant d'optimiser** ; les cibles de performance sont
  provisoires jusqu'à la première mesure.
- **Mémoire** : budget de tas configurable, éviction des index, mode basse
  mémoire citoyen de première classe.
- **Sécurité** : un serveur n'exécute jamais de code du projet ; le script
  Gradle écrit un fichier, il ne démarre pas de serveur ; les chemins du
  modèle sont validés (pas d'écriture hors espace de travail).
- **Reproductibilité** : versions épinglées, builds hors ligne possibles
  après premier remplissage du cache, CI Linux.
- **Zéro test désactivé sans ticket** ; la CI échoue sur tout `@Ignore`
  sans ADR ou limite documentée.

## Règles Git (obligatoires)

1. **Identité avant tout push** : `git config user.name` = `jjoblab`,
   `user.email` = `olson12jb@gmail.com`, vérifier `git remote -v`. Au moindre
   écart : ne pas pousser, corriger localement au dépôt seulement.
   Ne jamais réécrire l'historique pour changer un auteur déjà poussé.
2. **Un lot terminé = commit + push immédiat** (branche par lot
   `lot/L1-workspace-model`, `chantier/ecj-art`…). En cours de lot long,
   pousser après chaque étape verte (au moins une fois par heure).
3. Commits en français, à l'impératif, sujet < 72 caractères, corps qui dit
   le pourquoi. Jamais de secret dans un commit ; vérifier `git status` et
   `git diff --cached` avant chaque commit.
4. Jamais `push --force` (si indispensable sur sa propre branche :
   `--force-with-lease`, consigné). Pas de push direct sur `main` : PR.
5. Après chaque push : vérifier (`git status -sb`, `git log origin/<branche>
   -1`) et consigner dans le journal de travail.

## Annonce avant chaque lot

Avant de commencer : 3 à 6 lignes en français (ce qui va être fait, les
fichiers touchés, la vérification). Puis coder immédiatement, sans attendre
de réponse. À la fin : une ligne sur le résultat (tests, commit, branche).

## Le garde-fou du build

`./gradlew checkArchitecture` échoue sur : dépendance de projet non
autorisée, coordonnée `code-lsp`, dépendance au moteur Forge, paquet
interdit dans le bytecode d'un jar produit, cycle entre modules. La table
des règles vit dans `build.gradle.kts` (racine) — la modifier = ADR.
