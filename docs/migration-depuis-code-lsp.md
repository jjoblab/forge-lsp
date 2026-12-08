# Migrer depuis `code-lsp` vers `forge-lsp`

> Pour les utilisateurs de `lspjava` / `lspkotlin` / `lspxml` 2.x (le
> dépôt `jjoblab/code-lsp`) : ce qui change, ce qui se mappe, ce qui
> reste. forge-lsp est le successeur assumé — même propriétaire, même
> philosophie (diagnostics sûrs, dégradation honnête), un nouveau socle
> (mission 2026-12-07, décision D9 : forge-lsp remplace le chantier 8 de
> la feuille de route Forge et `plan-refonte-code-lsp.md`).

## 1. La table de correspondance

| code-lsp 2.x | forge-lsp 0.1.0 | Notes |
|---|---|---|
| `lspjava` (jar autonome, JDK 21) | `forge-lsp-java` | JDK 17 MINIMUM ET CIBLE (décision D8). ECJ patché consommé en binaire (`ecj-art` 3.40.0-1, publié par le dépôt Forge — partie I-A). |
| `lspkotlin` (jar autonome) | `forge-lsp-kotlin` | Étage 1 (grammaire vendorée + résolveur, 638 tests portés) **+ étage 2** (compilateur K2 en sous-processus à la sauvegarde — lot L9, ADR 0011). |
| `lspxml` (jar autonome) | `forge-lsp-xml` | XML générique + Android (262 tests portés). |
| — (un process par langue) | `forge-lsp` (server-all) | Les TROIS langues dans un processus — la distribution recommandée des éditeurs généralistes. |
| jars du cache Gradle (`~/.gradle/caches/transforms-*`) sur l'appareil | `.forge/workspace.json` + les distributions | Le moteur de build ÉMET le modèle (Forge, partie I-B) ou le script Gradle l'écrit (lot L7) — plus jamais de cache Gradle requis sur l'appareil. |
| `forge-bridge` (protocole 15) | `provider-file` | Le pont ne se porte pas (mission §3) : forge-lsp LIT un FICHIER, surveillé et rechargé. |
| `lsp-host` (retiré du dépôt) | `lsp-core` + `server-*` | La colle réécrite : un seul régime (l'instantané immuable), pas de figé/vivant. |
| CIDX (index historique, retiré) | `IndexJarPersistant` (Java) | Cache disque versionné, invalidation par empreinte de jar (code NEUF, lot L4). |

## 2. Ce qui change pour l'éditeur

**Le lancement.** Même convention qu'avant — une commande par serveur —
mais les options sont unifiées (§9) :

```
java -jar forge-lsp-kotlin.jar --stdio
java -jar forge-lsp-java.jar --socket 2089
java -jar forge-lsp.jar --pipe /tmp/forge-lsp.sock --workspace ~/mon/app
```

Les options : `--workspace`, `--stdio|--socket <port>|--pipe <chemin>`,
`--max-heap <Mo>`, `--low-memory`, `--cache-dir <rép>`, `--log-level`,
`--no-k2` (coupe l'étage 2 Kotlin), `--version`, `--aide`. Codes de
sortie : 0 (fin, aide, version), 1 (échec d'exécution), 2 (usage).

**Le modèle.** Là où lspjava attendait un classpath résolu par un pont,
forge-lsp découvre `.forge/workspace.json` (écrit par Forge ou par le
script d'initialisation Gradle `forgeLspModel`), puis `.forge-lsp.json`
(écrit à la main), puis les conventions (mode limité annoncé). Le
contrat est le schéma public `workspace-model` 1.0.0 — la table des
champs vit dans `docs/workspace-model.md`.

**Sur l'appareil (ART).** Les packs `*-art-<version>.zip` (d8, min-api
26) remplacent les dex historiques — l'hôte Android (CodeIDE) charge le
pack et démarre le serveur par sa classe principale (ADR 0010). Pour
l'étage 2 Kotlin, le compilateur (55 Mo à dexer) est EXCLU du pack :
l'hôte qui veut l'autorité embarquée provisionne le jar dexé à côté
(dégradation annoncée sinon).

## 3. Ce qui reste (et où le voir)

La matrice complète vit dans [`parite.md`](parite.md) — une ligne par
fonctionnalité × langue, avec la suite source de code-lsp qui la
spécifie. En résumé :

- **Java** : parité complète (initialize/diagnostics/complétion/hover/
  navigation/rename/code actions/imports/semantic tokens/inlay/folding,
  index persistant, classes Android) — 677 tests du cahier.
- **Kotlin étage 1** : grammaire, résolveur, diagnostics sûrs,
  complétion, hover, navigation, formatage, métadonnées, Compose,
  renommage/actions/imports — 638 tests + le banc de fidélité K2 (faux
  positifs à ZÉRO asserté).
- **Kotlin étage 2** : diagnostics faisant autorité par le compilateur
  VÉRITABLE (lot L9).
- **XML** : générique + Android (layouts, values, manifestes, `@id/`-
  `@string/`-`?attr/`, renommage de ressource) — 262 tests.

## 4. Ce qui ne se porte pas (et pourquoi)

- **Les suites `protocol/` de code-lsp (Kotlin, 10 fichiers)** : elles
  éprouvaient `ServerLanguageKotlin` en DIRECT — remplacées par les
  tests d'assemblage au VRAI filage JSON-RPC (matrice de capacités,
  complétion inter-fichiers, when non exhaustif publié, étage 2). Le
  portage exhaustif des scénarios reste un travail de maintenance
  documenté (limites.md, rapport final) — jamais une promesse silencieuse.
- **La validation XSD/DTD** : code-lsp n'en avait PAS non plus (parseur
  tolérant maison — décision X1 conservée).
- **Le cross-language par index commun** : les moteurs ne se connaissent
  pas — l'index commun est le MODÈLE (décision d'architecture, parité
  « hors périmètre par conception »).
- **`didChangeWorkspaceFolders`** : ignoré honnêtement (un espace de
  travail par serveur — D5).

## 5. Le registre

Tout code ou donnée repris de code-lsp est consigné dans
[`PROVENANCE.md`](PROVENANCE.md) : origine, commit source (`bb5d2c8`,
tag v2.2.0), licence (Apache-2.0, même propriétaire), modifications.
La règle D1 tient : AUCUNE dépendance vers code-lsp — lecture seule,
source de spécification et de code à porter, vérifiée par
`checkArchitecture`.
