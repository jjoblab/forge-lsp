# ADR 0012 — Le modèle annoncé par le client : `initializationOptions.workspaceModel`, et `--cache-dir` rendu à la fabrique

- **Date** : 2026-12-09 (lot L12 — adapté au consommateur unique, joide)
- **Statut** : acceptée

## Contexte

La mission forge-lsp (L0→L11) est close ; son unique consommateur est
l'IDE Android **joide**. La doctrine du projet directeur est claire :
c'est forge-lsp qui s'adapte aux besoins de joide. Deux écarts bloquaient
l'intégration :

1. `docs/workspace-model.md` promettait `initializationOptions.workspaceModel`
   (« chemin ou contenu ») — le code ne lisait JAMAIS les
   initializationOptions. Or joide, hôte SAF, n'a pas toujours de racine
   de fichiers réelle à annoncer : il lui faut passer le modèle EN LIGNE
   (contenu) ou via un miroir (chemin).
2. `--cache-dir` était analysé (L2) mais jamais propagé : la doc demandait
   à l'hôte de poser LUI-MÊME la propriété système `forge.lsp.cache.dir`.
   Un hôte qui utilise `LspServerFactory` directement (la voie ART,
   docs/editeurs/codeide.md §1) ne passait donc jamais par la seule
   mécanique qui consommait l'option (le lanceur CLI).

## Options

Pour le modèle client :

1. **Nouvelle option CLI** (`--model <chemin>`). Rejeté : sans système de
   fichiers réel, un chemin ne suffit pas à un hôte SAF ; et la doc
   annonçait déjà la sémantique initializationOptions.
2. **`didChangeConfiguration` avec settings.workspaceModel** (modèle
   changeant après initialize). Rejeté pour ce lot : la sémantique du
   modèle REMPLACÉ est déjà couverte par la surveillance du fichier et
   `forgeLsp/workspace/refresh` ; une voie de re-annonce ajouterait un
   second mécanisme de changement de modèle pour le même besoin.
3. **`initializationOptions.workspaceModel` (chemin OU contenu), rendu à
   la source par un SPI optionnel** — retenu : la volonté explicite du
   client prime sur la découverte (comme `--workspace` prime sur
   `rootUri`), au moment où elle est connue (initialize, avant le
   chargement de fond de initialized).

Pour le cache :

- Propager dans `LspServerFactory.build` (le point d'assemblage commun du
  CLI ET des hôtes) plutôt que dans le lanceur CLI seul — retenu : tout
  assemblage remplit l'option, la propriété suit.

## Décision

1. **`ModelSource.onClientModel(chemin, contenu)`** (no-op par défaut,
   lsp-core) : le SPI optionnel de l'annonce. `ModelManager.announceClientModel`
   le relaie (tolérant : une source qui crie est ignorée et journalisée).
   `ForgeLspServer.initialize` analyse `initializationOptions` via
   `ModeleInitialClient` : une chaîne est un CHEMIN (sauf accolade
   ouvrante : le modèle EN LIGNE), un objet est le CONTENU (resérialisé
   tel que reçu), toute autre forme n'est PAS une annonce (jamais
   d'interprétation hasardeuse — la règle de ServerOptions).
2. **`SourceModeleFournisseurs` fait PRIMER l'annonce client** sur toute
   la chaîne de découverte (fichier > statique > conventions). Un chemin
   est lu et surveillé comme un fichier de modèle (il peut vivre hors de
   l'espace de travail — un miroir). Un contenu est validé par le MÊME
   lecteur (`ModelIo`), non surveillé (le client possède le cycle de vie :
   il réannonce par une nouvelle session ou rafraîchit), fraîcheur
   `UNKNOWN` pour un contenu. Un chemin absent : dégradation honnête
   (modèle nul + problème rapporté), jamais fatal.
3. **`LspServerFactory.build` pose `forge.lsp.cache.dir`** quand
   `options.cacheDir` est rempli — le CLI (`--cache-dir`) et l'hôte ART
   (option directe) n'ont plus qu'à remplir l'option ; la constante
   publique `LspServerFactory.PROP_CACHE_DIR` en est le contrat.

## Conséquences

- La promesse de `docs/workspace-model.md` est tenue par le code.
- Un hôte sans système de fichiers réel (SAF) peut nourrir le serveur :
  le modèle passe en ligne à initialize.
- Les sources existantes (tests, harnais) ne changent pas : le SPI a un
  no-op par défaut.
- La fraîcheur d'un modèle CONTENU est `UNKNOWN` (le client en possède
  le cycle de vie) : `forgeLsp/workspace/status` le dira honnêtement
  (`freshnessUpToDate: null`) — à la charge du client de réannoncer ou
  de relancer le générateur, puis d'appeler `forgeLsp/workspace/refresh`.
- La propriété système est un état global de la JVM : sur un hôte qui
  monte PLUSIEURS serveurs avec des caches différents, la dernière
  fabrique gagne (le premier `build` pose la sienne). Les hôtes multi-
  serveurs posent la propriété eux-mêmes entre deux assemblages —
  documenté ici.
