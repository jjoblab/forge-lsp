# Journal de travail — forge-lsp

> Règle §2bis.5 du prompt : chaque push est consigné (lot, commit, date).

## Lot L0 — les fondations (2026-12-07)

- Commit `33415e2` sur `main` (dépôt inauguré), poussé le 2026-12-07.
- Squelette 15 modules, ADR 0001 (architecture + garde `checkArchitecture`
  vérifiant dépendances, coordonnées, bytecode, cycles), CI GitHub Actions
  (tests + architecture + test négatif d'injection), inventaire code-lsp,
  matrice de parité (vide), registre de provenance, AGENTS.md.
- CI verte (run 1).

## Lot L1 — `workspace-model` (2026-12-08)

- Branche `lot/L1-workspace-model`.
- ADR 0002 : bibliothèque JSON = kotlinx-serialization-json 1.9.0 en mode
  DOM (aucun codegen, aucune réflexion — identifiants anglais partout, D8).
- ADR 0003 : politique erreurs bloquantes / avertissements tolérés / notes
  (champs inconnus ignorés mais comptés) ; messages français avec pointeur
  JSON ; `dependsOn`/`dependencies.modules` qui ne résolvent pas = erreurs.
- Schéma `schemas/workspace-model.schema.json` (2020-12, famille 1.x,
  URL stable pour le vendorage par Forge — partie I-B) embarqué en
  ressource du jar.
- Bibliothèque `jo.forge.lsp.model` : types, `ModelReader` (validation
  complète, l'inventaire des problèmes ne s'arrête pas à la première
  faute), `ModelWriter` (écriture déterministe : ordre de clés fixe,
  listes triées — exception `freeCompilerArgs`, point fixe prouvé par
  les golden), `ContractVersion`/migrations (famille 1 inaugurale),
  `ModelIo` (UTF-8, BOM toléré, écriture atomique), CLI `model validate`.
- 6 échantillons golden générés par le rédacteur (régénération
  `-DforgeLsp.golden.regenerate=true`) ; 34 tests verts :
  golden/roundtrip/déterminisme, conformité au schéma (networknt, test
  seul), rejets clairs (13 cas), champs inconnus, migrations, CLI.
- `checkArchitecture` vert (15 modules, 34 dépendances autorisées).
- Correctifs en cours de lot (trouvés par les tests) : pointeurs racine
  en double slash ; `checkPath` court-circuitait l'antislash derrière le
  chemin relatif (un chemin Windows cumule maintenant les deux
  signalements) ; `dependsOn` fantôme rétrogradé en avertissement par
  erreur — remonté en erreur (ADR) ; CLI : fichier illisible = sortie 2.
