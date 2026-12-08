# Rapport final — forge-lsp 0.1.0

> Le bilan de la mission (prompt du 2026-12-07) : quinze modules, onze
> lots, les serveurs LSP Java, Kotlin (deux étages) et XML distribués et
> fumés, le modèle d'espace de travail ÉMIS PAR FORGE et CONSOMMÉ de bout
> en bout. Ce rapport ferme la mission ; la suite vit dans
> [`limites.md`](limites.md).

## 1. La promesse, tenue

« Un utilisateur a déjà son IDE et son Gradle. Il installe forge-lsp
(+ un script d'initialisation Gradle), et obtient complétion,
diagnostics et navigation Java, Kotlin et XML (Android) — sur JVM au
poste de travail comme sur ART. Il n'installe ni Forge ni son moteur, et
ne dépend jamais de code-lsp. »

- **Distribué** : `java -jar` suffit (quatre distributions : java,
  kotlin, xml, les trois langues) — fumées SOUS-PROCESSUS sur le jar
  déployé (version, usage, session complète : initialize → découverte du
  modèle → didOpen → diagnostics → shutdown → exit 0).
- **Sur ART** : packs dexés (d8, min-api 26) pour les quatre serveurs.
- **Nourri** : Forge ÉMET `.forge/workspace.json` (partie I-B, dépôt
  Forge — `WorkspaceModelFile`, conformité au schéma prouvée sur quatre
  exemples) ou le script Gradle `forgeLspModel` l'écrit (lot L7) —
  l'extrémité à l'autre est TESTÉE (`ModeleForgeTest` : le modèle émis
  par Forge nourrit le vrai serveur, l'étage 2 y publie le verdict du
  compilateur).
- **Indépendant** : `checkArchitecture` le PROUVE à chaque build —
  aucune dépendance code-lsp (D1), aucune dépendance au moteur Forge
  (D3) hors l'artefact binaire `ecj-art` (D2), aucun lsp4j dans le cœur
  des moteurs (ADR 0004/0007), aucun cycle.

## 2. Les lots

| Lot | Contenu | État |
|---|---|---|
| L0 | Fondations, ADR 0001, CI, garde d'architecture | fusionné (PR #1) |
| L1 | `workspace-model` : schéma 1.0.0, bibliothèque, 6 échantillons golden, `model validate` | fusionné (PR #1) |
| L2 | `lsp-core` + `testing` + `provider-api/static/file` | fusionné (PR #2) |
| L3 | Partie I-A : `ecj-art` propre dans Forge, publié (tag `3.40.0-1`, JitPack) | fusionné (PR Forge #4) |
| L4 | `engine-java` : 677 tests du cahier, adaptateur, routage, index persistant | fusionné (PR #6, ADR 0007) |
| L5 | `engine-xml` : générique + Android, 262 tests | fusionné (PR #8, ADR 0008) |
| L6 | `engine-kotlin` étage 1 : 638 tests, grammaire vendorée, banc de fidélité K2 | fusionné (PR #9, ADR 0009) |
| L7 | `provider-gradle` : script d'initialisation + tâche `forgeLspModel`, fixtures Gradle réelles | fusionné (PR #5, ADR 0006) |
| L8 | `server-*` : socle des lanceurs, transports (stdio/socket/tuyau), reprise après crash, distributions JVM + packs ART, docs éditeurs | fusionné (PR #10, ADR 0010) |
| L9 | `engine-kotlin-k2` : l'oracle K2 en sous-processus, décorateur de l'étage 1, `--no-k2` consommé, le banc de panne en requête | fusionné (PR #11, ADR 0011) |
| L10 | Partie I-B dans Forge : schéma vendoré + émetteur + conformité + extrémité à l'autre | livré (dépôt Forge, branche `chantier/8-emission-modele`, D-43) |
| L11 | Documentation finale, guide de migration, notes de version, ce rapport | ce lot |

## 3. Les chiffres

- **17 modules Gradle**, la table ADR 0001 vérifiée par le build
  (57 dépendances autorisées, 4 préfixes et 3 coordonnées interdits,
  aucun cycle, aucun lsp4j dans le cœur des moteurs).
- **1737 tests exécutés, 0 échec** au filage réel (comptage du lot L11,
  tous modules) : moteur Java 677 + moteur Kotlin 638 (dont le banc de
  fidélité en sous-processus) + moteur XML 262 + étage 2, socle,
  fournisseurs et serveurs le reste — 55 sauts honnêtes (corpus externes,
  portes de sortie SDK documentées : l'exécution sans SDK local les
  compte, la CI avec SDK en exécute davantage).
- **94 fichiers repris de code-lsp** consignés dans
  [`PROVENANCE.md`](PROVENANCE.md) (moteurs, tests, grammaire vendorée
  octet pour octet) — le reste est code neuf.
- **11 ADR** (0001–0011) : chaque choix non trivial est daté, motivé,
  avec ses options et ses conséquences.

## 4. Les décisions qui structurent le dépôt

1. **Le contrat avant les moteurs** (L1) : `workspace-model` 1.0.0,
   schéma JSON 2020-12 public, bibliothèque Kotlin, migrations à venir.
2. **Les moteurs possèdent leur adaptateur** (L4, ADR 0007) : lsp-core
   ROUTE par langage et FUSIONNE les capacités — les cœurs restent
   libres de lsp4j (garde du build, contrôle 3c).
3. **La grammaire Kotlin vendorée** (L6, ADR 0009) : syntax-api
   épinglé, exemptée d'explicitApi LOCALEMENT, octet pour octet.
4. **Deux étages Kotlin** (L6/L9, ADR 0011) : l'étage 1 réactif ne
   devine jamais ; l'étage 2 fait autorité PAR LE COMPILATEUR, en
   sous-processus, à la sauvegarde — le tas du serveur n'y touche
   jamais.
5. **Un fichier, pas un pont** (L7/L10) : le modèle d'espace de travail
   est un FAIT PUBLÉ (`.forge/workspace.json`, écriture atomique) —
   Gradle ou Forge l'écrivent, le serveur le surveille et le recharge.
6. **La reprise après crash** (L8, ADR 0010) : un moteur fautif est
   arrêté, RECRÉÉ, rebranché, renourri — le serveur survit ; une panne
   EN REQUÊTE se voit comme `-32603` et n'empoisonne rien (L9).

## 5. Les limites restantes (l'honnêteté à l'écrit)

La liste complète vit dans [`limites.md`](limites.md) — les suites de
travail assumées :

- les suites `protocol/` de code-lsp (Kotlin, 10 fichiers) : les
  scénarios SERVIS sont éprouvés au vrai filage (assemblage, fumées,
  étage 2) ; le portage EXHAUSTIF des scénarios historiques reste un
  travail de maintenance documenté ;
- les bancs « projet réel » des distributions (S01–S13 du cahier
  code-lsp) : les fumées en tiennent lieu à échelle fixture — les vrais
  bancs restent la suite ;
- l'étage 2 sur ART : le compilateur (55 Mo à dexer) est exclu du pack —
  l'hôte le provisionne (dégradation annoncée) ;
- hover/inlay EXACTS par l'étage 2 (l'Analysis API en sous-processus) :
  non livré — l'oracle CLI sert les diagnostics faisant autorité.

## 6. Utiliser forge-lsp

- Démarrage : [`editeurs/`](editeurs/) (VS Code, Neovim, Helix, Emacs,
  CodeIDE) — 5 minutes.
- Écrire un fournisseur de modèle : [`fournisseurs.md`](fournisseurs.md).
- Le contrat des champs : [`workspace-model.md`](workspace-model.md).
- Migrer depuis code-lsp : [`migration-depuis-code-lsp.md`](migration-depuis-code-lsp.md).

## 7. Notes de version 0.1.0 (2026-12-08)

Première version assemblée du dépôt. Les quatre distributions (JVM +
packs ART), les trois moteurs (Java 677 tests, Kotlin étage 1 638 +
étage 2, XML 262), le contrat `workspace-model` 1.0.0, les fournisseurs
(fichier, statique, script Gradle), la reprise après crash, le tuyau
nommé, `--no-k2`. Le modèle d'espace de travail émis par Forge
(dépôt frère, D-43) et consommé de bout en bout. Apache-2.0 (ECJ :
EPL-2.0, notice dans `NOTICE`).
