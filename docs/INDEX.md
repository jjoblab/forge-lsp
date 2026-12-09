# INDEX de la documentation — forge-lsp

| Document | Rôle |
|---|---|
| [`../AGENTS.md`](../AGENTS.md) | Les règles pour tout agent travaillant ici (reprend le prompt de mission) |
| [`../README.md`](../README.md) | La promesse, la carte d'architecture, les règles d'or |
| [`adr/0001-architecture.md`](adr/0001-architecture.md) | Modules, règles de dépendance, vérification par le build |
| [`adr/0002-bibliotheque-json.md`](adr/0002-bibliotheque-json.md) | Bibliothèque JSON : DOM kotlinx-serialization-json, sans codegen |
| [`adr/0003-politique-validation.md`](adr/0003-politique-validation.md) | Erreurs bloquantes, avertissements tolérés, notes (champs inconnus) |
| [`adr/0004-lsp4j.md`](adr/0004-lsp4j.md) | Protocole LSP : lsp4j 0.21.2 (mesure d'empreinte et dexage d8) |
| [`adr/0005-model-source-ordonnanceur.md`](adr/0005-model-source-ordonnanceur.md) | Source de modèle neutre injectée ; ordonnanceur priorisé et annulation coopérative |
| [`adr/0007-moteurs-adaptateurs-routage.md`](adr/0007-moteurs-adaptateurs-routage.md) | Les moteurs possèdent leur adaptateur ; lsp-core route par langage et fusionne les capacités (lot L4) |
| [`adr/0008-portage-moteur-xml.md`](adr/0008-portage-moteur-xml.md) | Le portage du moteur XML (lot L5) : suite JUnit 4 sur engine vintage, sync incrémentale assumée, nourrissage par le modèle |
| [`adr/0009-portage-moteur-kotlin.md`](adr/0009-portage-moteur-kotlin.md) | Le portage du moteur Kotlin étage 1 (lot L6) |
| [`adr/0010-distributions-serveurs.md`](adr/0010-distributions-serveurs.md) | Les distributions des serveurs (lot L8) : socle des lanceurs, transports, reprise après crash, empaquetage JVM et ART |
| [`adr/0011-etage-2-kotlin.md`](adr/0011-etage-2-kotlin.md) | L'étage 2 Kotlin (lot L9) : le compilateur K2 en sous-processus, décorateur de l'étage 1, `--no-k2` consommé, budget du FILS |
| [`workspace-model.md`](workspace-model.md) | Le contrat neutre : principes, table de tous les champs, golden, migrations (L1) |
| [`../schemas/workspace-model.schema.json`](../schemas/workspace-model.schema.json) | Le schéma JSON 2020-12 — la référence structurelle (à vendorer par Forge) |
| [`fournisseurs.md`](fournisseurs.md) | Écrire un fournisseur de modèle (SPI, surveillance, empreinte des fichiers de build) (L2) |
| [`limites.md`](limites.md) | Ce que les serveurs ne font pas encore, lot par lot — et les mesures de référence (L2) |
| [`JOURNAL.md`](JOURNAL.md) | Le journal des lots : commit, push, date (règle §2bis.5) |
| [`inventaire-code-lsp.md`](inventaire-code-lsp.md) | L'inventaire du dépôt `code-lsp` (modules, tests, fonctionnalités) — la spécification à porter |
| [`parite.md`](parite.md) | La matrice de parité fonctionnalité × test (générée/complétée au fil des lots) |
| [`PROVENANCE.md`](PROVENANCE.md) | Le registre de provenance de tout code ou donnée repris (exigence D8) |

## Documents à venir (le plan du prompt, lots L1–L11)

- `architecture.md` (L4+) — le détail des flux internes.
- `moteurs/java.md` (L4+, ADR 0007 en attendant) — kotlin/xml couverts par les ADR 0008/0009.
- ~~`editeurs/*.md` (L8)~~ LIVRÉS : [`editeurs/vscode.md`](editeurs/vscode.md), [`editeurs/neovim.md`](editeurs/neovim.md), [`editeurs/helix.md`](editeurs/helix.md), [`editeurs/emacs.md`](editeurs/emacs.md), [`editeurs/codeide.md`](editeurs/codeide.md), [`editeurs/pigma.md`](editeurs/pigma.md) (L15 — le pont in-process et l'aller-retour des correctifs).
- ~~`performances.md` (L4+)~~ LIVRÉ (L11) : [`performances.md`](performances.md) — les mesures de référence.
- ~~`migration-depuis-code-lsp.md` (L11)~~ LIVRÉ : [`migration-depuis-code-lsp.md`](migration-depuis-code-lsp.md).
- `moteurs/kotlin-k2.md` : couvert par l'ADR 0011 (le décorateur, l'oracle, le budget).
- `rapport-final.md` (L11) : LIVRÉ — [`rapport-final.md`](rapport-final.md), le bilan de la mission.

## Journal des lots

| Lot | Contenu | État |
|---|---|---|
| L0 | Fondations : squelette, ADR 0001, CI + garde, inventaire, parité (vide), provenance | **terminé, poussé** (2026-12-07, `33415e2`) |
| L1 | `workspace-model` : schéma 1.0.0, bibliothèque, 6 échantillons golden, `model validate` | **terminé, fusionné** (2026-12-08, PR #1, `8f048a0`) |
| L2 | `lsp-core` + `testing` + `provider-api` + `provider-static` + `provider-file` | **terminé, fusionné** (2026-12-08, PR #2, `6daa13f`) |
| L3 | Partie I-A dans Forge (`ecj-art` propre, publié) | **terminé, fusionné** (2026-12-08, PR forge #4, tag `3.40.0-1` servi par JitPack) |
| L4 | `engine-java` (parité puis P0/P1) | **terminé, fusionné** (2026-12-08, PR #6, ADR 0007) |
| L5 | `engine-xml` (générique puis Android) | **terminé** (2026-12-08, ADR 0008) |
| L6 | `engine-kotlin` étage 1 | **terminé** (2026-12-08, ADR 0009) |
| L7 | `provider-gradle` | **terminé, fusionné** (2026-12-08, PR #5, ADR 0006) |
| L8 | `server-*`, empaquetage JVM et ART, docs éditeurs | **terminé** (2026-12-08, ADR 0010 — socle `server-common`, transports stdio/socket/tuyau, reprise après crash, distributions + fumées sous-processus, packs ART, docs éditeurs) |
| L9 | `engine-kotlin-k2` (optionnel) | **terminé** (2026-12-08, ADR 0011 — oracle K2 en sous-processus, décorateur de l'étage 1, union dédupliquée à la sauvegarde, `--no-k2` consommé, compilateur embarqué dans la distribution, pack ART sans lui — dégradation annoncée) |
| L10 | Partie I-B dans Forge (émission du modèle) | **terminé** (2026-12-08, dépôt Forge branche `chantier/8-emission-modele` : schéma vendoré + test d'empreinte, émetteur `WorkspaceModelFile` à l'import et d'après-build, conformité sur 4 exemples, fixture d'extrémité `ModeleForgeTest`) |
| L11 | Documentation finale, guide de migration, bilan | **terminé** (2026-12-08 : `migration-depuis-code-lsp.md`, `performances.md`, `rapport-final.md`, notes de version 0.1.0 — le rapport ferme la mission) |
