# Registre de provenance — forge-lsp

> Exigence D8 : tout code ou toute donnée repris d'un autre dépôt est
> inscrit ici (origine, commit source, licence, date, modifications).
> Le dépôt `jjoblab/code-lsp` est en lecture seule : référence de
> comportement et source de code à porter (même propriétaire, Apache-2.0).

| Date | Fichier/ensemble destination | Origine (dépôt @ commit) | Licence | Modifications |
|---|---|---|---|---|
| 2026-12-07 | *aucun code porté à ce jour* — le lot L0 ne reprend que de la documentation (cet inventaire cite code-lsp) | — | — | — |
| 2026-12-08 | Lot L1 (`workspace-model/` : schéma, bibliothèque, CLI, échantillons) | **code neuf** — rien de porté ; la structure de l'exemple JSON du prompt de mission (§5.2) inspire les échantillons golden | — (Apache-2.0 du dépôt) | — |
| 2026-12-08 | Lot L2 (`lsp-core/`, `provider-api/`, `provider-static/`, `provider-file/`, `testing/`) | **code neuf** — rien de porté de code-lsp ; dépendances tierces : lsp4j 0.21.2 + gson (EPL-2.0, ADR 0004, bibliothèque publiée — pas du code repris), kotlinx-serialization-json (L1) | — (Apache-2.0 du dépôt) | — |

## Méthode

1. Avant de porter un fichier : noter la ligne ci-dessus (chemin source
   exact, commit, licence).
2. « Modifier » = tout : renommage de paquet, adaptation d'API,
   suppression de la colle hôte. Décrire les modifications en une ligne
   par nature (pas ligne à ligne).
3. Les données (grammaire vendorée, fixtures, golden) suivent la même
   règle — avec l'empreinte du contenu source quand il existe.
4. La notice EPL-2.0 d'ECJ vit dans le dépôt Forge (artefact `ecj-art`) ;
   `forge-lsp` cite l'artefact binaire, il ne redistribue pas ECJ en
   source.

| 2026-12-08 | `provider-gradle/src/main/resources/forge-lsp/forge-lsp-model.init.gradle` + tests | code neuf (aucune reprise) | — | écrit pour le lot L7 ; l'algorithme d'empreinte des fichiers de build est la réimplémentation EXPLICITE de l'algorithme-contrat documenté dans `provider-api:BuildFilesHash.kt` (parité prouvée par double implémentation dans les tests) |
