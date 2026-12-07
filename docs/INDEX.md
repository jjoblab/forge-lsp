# INDEX de la documentation — forge-lsp

| Document | Rôle |
|---|---|
| [`../AGENTS.md`](../AGENTS.md) | Les règles pour tout agent travaillant ici (reprend le prompt de mission) |
| [`../README.md`](../README.md) | La promesse, la carte d'architecture, les règles d'or |
| [`adr/0001-architecture.md`](adr/0001-architecture.md) | Modules, règles de dépendance, vérification par le build |
| [`adr/0002-bibliotheque-json.md`](adr/0002-bibliotheque-json.md) | Bibliothèque JSON : DOM kotlinx-serialization-json, sans codegen |
| [`adr/0003-politique-validation.md`](adr/0003-politique-validation.md) | Erreurs bloquantes, avertissements tolérés, notes (champs inconnus) |
| [`workspace-model.md`](workspace-model.md) | Le contrat neutre : principes, table de tous les champs, golden, migrations (L1) |
| [`../schemas/workspace-model.schema.json`](../schemas/workspace-model.schema.json) | Le schéma JSON 2020-12 — la référence structurelle (à vendorer par Forge) |
| [`JOURNAL.md`](JOURNAL.md) | Le journal des lots : commit, push, date (règle §2bis.5) |
| [`inventaire-code-lsp.md`](inventaire-code-lsp.md) | L'inventaire du dépôt `code-lsp` (modules, tests, fonctionnalités) — la spécification à porter |
| [`parite.md`](parite.md) | La matrice de parité fonctionnalité × test (générée/complétée au fil des lots) |
| [`PROVENANCE.md`](PROVENANCE.md) | Le registre de provenance de tout code ou donnée repris (exigence D8) |

## Documents à venir (le plan du prompt, lots L1–L11)

- `architecture.md` (L2+) — le détail des flux internes.
- `fournisseurs.md` (L2) — écrire un fournisseur de modèle.
- `moteurs/java.md`, `moteurs/kotlin.md`, `moteurs/xml.md` (L4–L6).
- `editeurs/*.md` (L8) — VS Code, Neovim, Helix, Emacs, CodeIDE.
- `performances.md`, `limites.md` (L8+), `migration-depuis-code-lsp.md` (L11).

## Journal des lots

| Lot | Contenu | État |
|---|---|---|
| L0 | Fondations : squelette, ADR 0001, CI + garde, inventaire, parité (vide), provenance | **terminé, poussé** (2026-12-07, `33415e2`) |
| L1 | `workspace-model` : schéma 1.0.0, bibliothèque, 6 échantillons golden, `model validate` | **en cours** (branche `lot/L1-workspace-model`, 2026-12-08) |
| L2 | `lsp-core` + `testing` + `provider-api` + `provider-static` + `provider-file` | à faire |
| L3 | Partie I-A dans Forge (`ecj-art` propre, publié) | à faire (parallèle) |
| L4 | `engine-java` (parité puis P0/P1) | à faire |
| L5 | `engine-xml` (générique puis Android) | à faire |
| L6 | `engine-kotlin` étage 1 | à faire |
| L7 | `provider-gradle` | à faire |
| L8 | `server-*`, empaquetage JVM et ART, docs éditeurs | à faire |
| L9 | `engine-kotlin-k2` (optionnel) | à faire |
| L10 | Partie I-B dans Forge (émission du modèle) | à faire |
| L11 | Documentation finale, guide de migration, bilan | à faire |
