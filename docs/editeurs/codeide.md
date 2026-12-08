# CodeIDE — embarquer forge-lsp sur Android (ART)

CodeIDE est l'hôte Android de la famille : il embarque le serveur dans
son application et lui fournit les flux. Le lot L8 livre DEUX chemins.

## 1. Le pack ART

`forge-lsp-art-<version>.zip` (tâche `packsArt` du build) contient les
classes dexées (`classes.dex`, min-api 26, d8 `--release` — la
combinaison mesurée par l'ADR 0004) plus `LISEZMOI-ART.md` et les
licences. C'est ce que l'hôte charge sur son classloader :

- `classes*.dex` → classloader de l'application (aucun JDK requis :
  ART exécute le bytecode dexé) ;
- le serveur démarre par sa classe principale
  (`jo.forge.lsp.server.all.ServeurTousKt` — la distribution
  trois-langages `forge-lsp`) ;
- le protocole circule sur les flux que l'HÔTE fournit — un
  `connectStdio(built, entree, sortie)` sur des flux internes, ou le
  tuyau local du processus.

## 2. La distribution JVM (poste de travail)

Pour l'éditeur de bureau de CodeIDE (ou ses tests), la distribution
`forge-lsp-<version>.zip` (bin/, lib/, `java -jar`) marche telle
quelle — voir les autres fiches éditeurs.

## 3. Le modèle d'espace de travail

Sur l'appareil, le modèle vient de Forge (partie I-B de la feuille de
route : le moteur de build l'écrit) ou du fournisseur embarqué : un
fournisseur intégré peut implémenter `ModelSource` directement SANS
passer par un fichier (`docs/fournisseurs.md`, § L'adaptation vers le
serveur) — la classe `SourceModeleFournisseurs` de server-common reste
disponible pour la chaîne fichier > statique > conventions.

## 4. Les particularités appareil

- `--low-memory` : ordonnanceur réduit (1 fil), budget mémoire basse
  priorité — le mode appareil citoyen du prompt.
- `--max-heap <Mo>` : plafond de tas visé par le budget mémoire.
- `--cache-dir <rép>` : les index persistants (Java) vivent sous le
  répertoire donné (défaut XDG), inutilisé pour le moment par les
  moteurs XML/Kotlin (index en mémoire, ADR 0009). **La fabrique pose
  elle-même la propriété système `forge.lsp.cache.dir`** (ADR 0012) —
  l'hôte qui appelle `LspServerFactory.build` avec l'option n'a plus
  rien à faire ; un hôte qui monte PLUSIEURS serveurs aux caches
  différents pose la propriété entre deux assemblages.
- **Le modèle peut passer EN LIGNE** (ADR 0012) : un hôte sans système
  de fichiers réel (SAF) envoie le modèle dans
  `initializationOptions.workspaceModel` — l'objet JSON lui-même, ou le
  chemin d'un miroir. Cette annonce PRIME sur la découverte de fichiers.

## Limites honnêtes

- Le pack ART est vérifié par le BUILD (d8 doit réussir, dex non vides)
  — pas encore par un test SUR appareil : le banc émulateur reste à
  venir (limites.md).
- L'étage 2 Kotlin (K2) n'est pas câblé (lot L9) ; l'étage 1 sert déjà
  complétion, diagnostics sûrs, hover, navigation, renommage,
  formatage, jetons sémantiques, inlay hints, hiérarchies (ADR 0009).
