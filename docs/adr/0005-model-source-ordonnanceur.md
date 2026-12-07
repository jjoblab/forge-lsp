# ADR 0005 — Injection du modèle dans lsp-core : `ModelSource` neutre ; ordonnanceur priorisé

## Contexte

L'ADR 0001 (règles de dépendance, reprises du prompt §4.2) interdit à
`lsp-core` toute dépendance autre que `workspace-model`. Or lsp-core doit
charger le modèle d'espace de travail, le recharger sur changement et
signaler sa fraîcheur — pendant que les fournisseurs (provider-api et
suivants) savent LIRE et TROUVER les modèles mais ne peuvent pas être vus
par lsp-core. Il fallait un point de couture.

Par ailleurs le prompt (§8) exige un planificateur : file par priorité
(saisie > diagnostics > index), annulation coopérative (`$/cancelRequest`),
aucun traitement long sur le fil de lecture.

## Options

1. Assouplir l'ADR 0001 (`lsp-core` → `provider-api`) : contredit le
   prompt ; les moteurs resteraient isolés mais lsp-core se couplerait à
   la couche fournisseurs.
2. lsp-core définit une **interface neutre** de source de modèle ; les
   adaptateurs (fournisseur → source) vivent dans `server-*` (L8), qui
   dépendent déjà des deux côtés. Les tests injectent des sources
   scriptées sans processus externe.

## Décision

**Option 2.** `lsp-core` expose `ModelSource` :

- `initialLoad()` : premier instantané (modèle complet, modèle dégradé
  par conventions, ou échec documenté) ;
- `freshness(snapshot)` : état de fraîcheur (l'algorithme d'empreinte des
  fichiers de build appartient au FOURNISSEUR, qui sait quels fichiers il
  a hachés — lsp-core n'a pas à dupiquer la convention) ;
- `startWatching(onChange)` / `stop()` : surveillance du fichier de modèle
  (le serveur ne dépend pas de `workspace/didChangeWatchedFiles`, il
  regarde lui-même — fonctionne même avec un client minimal) ;
- `description` : traçabilité (« .forge/workspace.json », « conventions »).

`WorkspaceSnapshot` (immuable) remplace atomiquement le précédent
(`ModelManager`) ; les moteurs reçoivent `onSnapshot` ; le client reçoit
la notification `forgeLsp/workspace/changed` (modules touchés).

**Ordonnanceur** (`Scheduler`) : un service exécuteur unique à file
priorisée (SAISIE > DIAGNOSTICS > INDEX), registre des requêtes en cours
pour `$/cancelRequest` (achèvement en erreur `-32800 RequestCancelled`),
jeton d'annulation coopératif vérifié par le travail lui-même ; le fil de
lecture JSON-RPC ne fait jamais de travail long — chaque requête soumet.

## Conséquences

- lsp-core reste testable isolément (l'acceptation L2 « charge un modèle,
  le recharge » se prouve avec une source scriptée, sans provider) ;
- les fournisseurs restent des modules autonomes, testables seuls ;
- l'assemblage (quelle source gagne : Forge > .forge-lsp.json >
  conventions) est une responsabilité des `server-*` (L8), ordre documenté
  au prompt §5.3 ;
- un serveur embarqué dans une application Android (L8, pack ART) pourra
  injecter sa propre source (fournisseur interne CodeIDE) sans toucher
  lsp-core.
