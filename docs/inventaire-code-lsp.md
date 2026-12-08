# Inventaire de `code-lsp` — la spécification à porter

> Établi au lot L0 (2026-12-07) depuis le dépôt `jjoblab/code-lsp` (lecture
> seule, Apache-2.0, même propriétaire) à l'étiquette `v2.2.0`, branche
> `refonte/forge-bridge` (commit `bb5d2c8`). Les tests de `code-lsp` sont la
> spécification de comportement : chaque fonctionnalité portée reprend ses
> tests. Cet inventaire est le plan de reprise ; la matrice de suivi vit
> dans [`parite.md`](parite.md).

## 1. Modules et volumes

| Module Gradle | Répertoire | Fichiers principaux | Fichiers de test | Rôle |
|---|---|---|---|---|
| `:java` | `lsp-java/moteur` | 138 | 154 | Le moteur Java (ECJ) : étages N1–N8+T, 890 tests verts déclarés, banc projet réel S01–S13 |
| `:kotlin` | `lsp-kotlin/moteur` | 123 | 114 | Le moteur Kotlin (voie C hybride, ADR 0100) : étages 0–6+T clos, 690 tests verts, grammaire JetBrains vendorée |
| `:xml` | `lsp-xml/moteur` | 51 | 30 | Le moteur XML : repris de codeide-lsp puis renommé, 283 tests verts, banc S01–S10 |
| `:ecj-art` | `socle/ecj-art` | 5 | 5 | Le patcheur build-time d'ECJ pour ART (ASM 9, shims, re-scan) — **reprise prévue par la partie I-A dans le dépôt Forge** |
| `:forge-bridge` | `pont/forge-bridge` | 13 | — | Le pont du protocole espace de travail (protocole 15) vers Forge — **ne se porte pas** : remplacé par `provider-file` + le contrat `workspace-model` |

Lecture : `lsp-java`, `lsp-kotlin`, `lsp-xml` totalisent ~312 fichiers
principaux et ~298 fichiers de test. Les chiffres « tests verts » (890/690/283)
viennent du README de `code-lsp` (leurs chiffres d'étiquette, pas un décompte
nôtre — le décompte exact par suite se fera au moment du portage de chaque
lot moteur, et se consignera dans `parite.md`).

## 2. Ce que code-lsp fait déjà (les fonctionnalités LSP visées)

D'après leurs README/USAGE et le plan de refonte (`docs/REFONTE-*`) :

- **Java** (`lspjava` 2.0.1) : complétion, diagnostics, navigation,
 .rename, quickfixes, index persistant (CIDX historique, retiré du socle),
  ECJ patché pour ART, distributions autonomes (JDK 21, stdio).
  « Niveau Android Studio » revendiqué sur les étages livrés.
- **Kotlin** (`lspkotlin` 2.0.1) : grammaire JetBrains vendorée (syntax-api
  0.3.340 épinglé), résolveur maison, complétion, diagnostics sûrs
  (l'étage 1 ne devine jamais), scan ART, bancs projet réel.
- **XML** (`lspxml` 2.0.1) : XML générique + Android (layouts, valeurs,
  manifestes, `@id/`-`@string/`-`?attr/`, attributs de `attrs.xml`),
  formatage, renommage de ressource.
- **Hôte** (`lsp-host`, retiré du dépôt le 04/12) : l'AAR qui orchestrait
  les moteurs — c'est la « colle » à RÉÉCRIRE, pas à porter (régimes
  figé/vivant, états globaux : cf. §3 du prompt « Porter ≠ copier »).

## 3. Ce qui ne se porte pas (et pourquoi)

| Pièce | Devenir |
|---|---|
| `:forge-bridge` (le pont protocole 15) | Remplacé par `provider-file` lisant `.forge/workspace.json` (le contrat `workspace-model`) — le pont lie code-lsp à Forge, forge-lsp lit un FICHIER |
| `lsp-host` (déjà retiré de code-lsp) | Réécrit en `lsp-core` + `server-all` (un seul régime : l'instantané immuable) |
| Régimes « figé/vivant » | Supprimés par conception (§4.3 du prompt : un instantané immuable remplacé atomiquement) |
| socle/index CIDX (retiré) | L'index partagé renaît dans `lsp-core` (API de symboles + persistance versionnée + empreintes) |
| protocole tooling v8 (socle/model, retiré) | Remplacé par le contrat `workspace-model` (JSON, versionné, schéma public) |

## 4. Ce qui se porte (les moteurs et leurs tests)

- `engine-java` ← `lsp-java/moteur` (moins l'hôte, moins le pont) + le
  couple `ecj-art` en binaire (partie I-A).
- `engine-kotlin` ← `lsp-kotlin/moteur` (grammaire vendorée + résolveur,
  avec `VENDOR.md` repris et mis à jour) ; étage 2 (`engine-kotlin-k2`)
  dessiné au lot L9.
- `engine-xml` ← `lsp-xml/moteur` (XML générique séparé de la couche
  Android).
- `testing` ← les harnais de test (client LSP scripté, fixtures, golden) —
  adaptés aux nouveaux paquets, jamais affaiblis.

## 5. Points d'attention pour le portage

1. **Kotlin 2.2.10** partout (la version verrouillée par Forge chantier 10) ;
   code-lsp compile en 2.x — vérifier au portage si leur syntax-api
   vendorée (0.3.340) reste compatible.
2. **Java 17** : code-lsp vise JDK 21 pour ses distributions ; forge-lsp
   exige 17 (D8) — `--release 17` vérifiera chaque bavure d'API.
3. **Les noms publics sont en anglais depuis la rupture 2.0 de code-lsp**
   (04/12/2026) — le portage garde les identifiants, change les paquets
   (`jo.codeide.*` → `jo.forge.lsp.*`).
4. **ECJ 3.40.0** : la version épinglée par le prompt (D6) — celle que
   patche `ecj-art` (partie I-A).
5. **Le protocole espace de travail 15** (Forge chantier 8) devient le
   `workspace-model` 1.0.0 : la correspondance des champs se documentera
   dans `workspace-model.md` (L1).
